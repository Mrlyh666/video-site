package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.JwtUtil;
import com.videosite.dto.LoginRequest;
import com.videosite.dto.LoginResponse;
import com.videosite.dto.RegisterRequest;
import com.videosite.dto.UserProfileRequest;
import com.videosite.dto.UserSearchResponse;
import com.videosite.entity.Comment;
import com.videosite.entity.Danmaku;
import com.videosite.entity.Message;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.entity.VideoUpload;
import com.videosite.mapper.CommentMapper;
import com.videosite.mapper.DanmakuMapper;
import com.videosite.mapper.MessageMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoMapper;
import com.videosite.mapper.VideoUploadMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class UserService {

    private final UserMapper userMapper;
    private final MessageMapper messageMapper;
    private final CommentMapper commentMapper;
    private final DanmakuMapper danmakuMapper;
    private final VideoUploadMapper videoUploadMapper;
    private final VideoMapper videoMapper;
    private final BCryptPasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final String avatarUploadPath;

    private static final long MAX_AVATAR_SIZE = 5L * 1024 * 1024; // 5MB
    private static final Set<String> ALLOWED_AVATAR_EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif", "webp");

    public UserService(UserMapper userMapper, MessageMapper messageMapper, CommentMapper commentMapper,
                       DanmakuMapper danmakuMapper, VideoUploadMapper videoUploadMapper, VideoMapper videoMapper,
                       BCryptPasswordEncoder passwordEncoder, JwtUtil jwtUtil,
                       @Value("${avatar.upload-path:uploads/avatars/}") String avatarUploadPath) {
        this.userMapper = userMapper;
        this.messageMapper = messageMapper;
        this.commentMapper = commentMapper;
        this.danmakuMapper = danmakuMapper;
        this.videoUploadMapper = videoUploadMapper;
        this.videoMapper = videoMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.avatarUploadPath = avatarUploadPath;
    }

    /**
     * Register a new user.
     * Checks for duplicate username, BCrypt-encrypts password, and inserts the user.
     *
     * @throws IllegalArgumentException if username already exists
     */
    public void register(RegisterRequest request) {
        User existingUser = userMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getUsername, request.getUsername())
        );
        if (existingUser != null) {
            throw new IllegalArgumentException("用户名已存在");
        }

        User user = new User();
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setEmail(request.getEmail());
        userMapper.insert(user);
    }

    /**
     * Login with username and password.
     * Verifies credentials and returns a JWT token on success.
     * Rejects banned users.
     *
     * @throws IllegalArgumentException if user does not exist, is banned, or password is wrong
     */
    public LoginResponse login(LoginRequest request) {
        User user = userMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getUsername, request.getUsername())
        );
        if (user == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        if (user.getIsBanned() != null && user.getIsBanned() == 1) {
            throw new IllegalArgumentException("账号已被封禁");
        }
        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new IllegalArgumentException("密码错误");
        }
        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), "USER");

        LoginResponse response = new LoginResponse();
        response.setToken(token);
        response.setUserId(user.getId());
        response.setUsername(user.getUsername());
        response.setAvatar(user.getAvatar());
        return response;
    }

    /**
     * Get a user by ID. Returns null if user does not exist.
     */
    public User getUserById(Long id) {
        return userMapper.selectById(id);
    }

    /**
     * Update a user's profile. Only updates fields that are provided (non-null).
     *
     * @throws IllegalArgumentException if user does not exist
     */
    public void updateProfile(Long userId, UserProfileRequest request) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        if (request.getEmail() != null) {
            user.setEmail(request.getEmail());
        }
        if (request.getAvatar() != null) {
            user.setAvatar(request.getAvatar());
        }
        if (request.getBio() != null) {
            user.setBio(request.getBio());
        }
        userMapper.updateById(user);
    }

    /**
     * 按用户名搜索用户（第十二章：用户搜索）。
     * 转义 LIKE 通配符防止注入，空关键词直接返回空结果。
     *
     * @param keyword  搜索关键词
     * @param pageNum  页码（1-based）
     * @param pageSize 每页大小
     * @return Page<UserSearchResponse> 匹配的用户列表
     */
    public Page<UserSearchResponse> searchUsers(String keyword, int pageNum, int pageSize) {
        // 空关键词直接返回空结果，不查数据库
        if (keyword == null || keyword.trim().isEmpty()) {
            return new Page<>(pageNum, pageSize, 0);
        }

        // 转义 LIKE 通配符：先转义反斜杠，再转义 % 和 _
        String escaped = keyword.trim()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");

        Page<User> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        wrapper.like(User::getUsername, escaped)
               .orderByDesc(User::getCreatedAt);
        userMapper.selectPage(page, wrapper);

        List<UserSearchResponse> records = new ArrayList<>();
        for (User user : page.getRecords()) {
            UserSearchResponse resp = new UserSearchResponse();
            resp.setUserId(user.getId());
            resp.setUsername(user.getUsername());
            resp.setAvatar(user.getAvatar());
            resp.setBio(user.getBio());
            records.add(resp);
        }

        Page<UserSearchResponse> result = new Page<>(pageNum, pageSize, page.getTotal());
        result.setRecords(records);
        return result;
    }

    /**
     * Upload an avatar image file.
     * Validates file type and size, stores the file on disk, and returns the URL.
     *
     * @param file the uploaded image file
     * @return avatar URL like "/avatars/xxx.png"
     * @throws IllegalArgumentException if file is empty, type is invalid, or size exceeds limit
     * @throws IOException if file storage fails
     */
    public String uploadAvatar(Long userId, MultipartFile file) throws IOException {
        // 1. Validate file not empty
        if (file.isEmpty()) {
            throw new IllegalArgumentException("文件不能为空");
        }

        // 2. Validate file size
        if (file.getSize() > MAX_AVATAR_SIZE) {
            throw new IllegalArgumentException("文件大小超过5MB限制");
        }

        // 3. Validate file type
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null) {
            throw new IllegalArgumentException("文件名不能为空");
        }
        String extension = originalFilename.substring(originalFilename.lastIndexOf(".") + 1).toLowerCase();
        if (!ALLOWED_AVATAR_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的图片格式");
        }

        // 4. Generate unique filename
        String uniqueFilename = UUID.randomUUID() + "." + extension;

        // 5. Write file to disk
        Path filePath = Paths.get(avatarUploadPath, uniqueFilename);
        Files.createDirectories(filePath.getParent());
        file.transferTo(filePath);

        // 6. Return URL
        return "/avatars/" + uniqueFilename;
    }

    /**
     * 删除用户及其所有关联数据。
     * 手动清理无 CASCADE 的表（messages、comments、danmaku、video_uploads、videos），
     * 其余有 CASCADE 的表由数据库自动清理。
     *
     * @param userId user ID to delete
     * @throws IllegalArgumentException if user does not exist
     */
    @Transactional
    public void deleteUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        // 1. 获取该用户上传的视频 ID
        List<Long> videoIds = videoMapper.selectList(new LambdaQueryWrapper<Video>()
                .eq(Video::getUploaderId, userId))
                .stream().map(Video::getId).toList();

        // 2. 清理上传任务（user_id 或 video_id 为该用户的上传任务）
        QueryWrapper<VideoUpload> uploadWrapper = new QueryWrapper<>();
        uploadWrapper.eq("user_id", userId);
        if (!videoIds.isEmpty()) {
            uploadWrapper.or().in("video_id", videoIds);
        }
        videoUploadMapper.delete(uploadWrapper);

        // 3. 清理该用户在他人视频下的评论和弹幕
        commentMapper.delete(new LambdaQueryWrapper<Comment>()
                .eq(Comment::getUserId, userId));
        danmakuMapper.delete(new LambdaQueryWrapper<Danmaku>()
                .eq(Danmaku::getUserId, userId));

        // 4. 物理删除该用户的视频（CASCADE 自动清理这些视频下的评论、弹幕、点赞、收藏、通知）
        videoMapper.physicalDeleteByUploaderId(userId);

        // 5. 清理私信（sender 或 receiver 为该用户）
        messageMapper.delete(new LambdaQueryWrapper<Message>()
                .eq(Message::getSenderId, userId)
                .or()
                .eq(Message::getReceiverId, userId));

        // 6. 删除用户（CASCADE 自动清理 video_likes、collect_groups、video_collects、follows、notifications）
        userMapper.deleteById(userId);
    }
}
