package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.videosite.common.JwtUtil;
import com.videosite.dto.LoginRequest;
import com.videosite.dto.LoginResponse;
import com.videosite.dto.RegisterRequest;
import com.videosite.dto.UserProfileRequest;
import com.videosite.entity.User;
import com.videosite.mapper.UserMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.UUID;

@Service
public class UserService {

    private final UserMapper userMapper;
    private final BCryptPasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final String avatarUploadPath;

    private static final long MAX_AVATAR_SIZE = 5L * 1024 * 1024; // 5MB
    private static final Set<String> ALLOWED_AVATAR_EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif", "webp");

    public UserService(UserMapper userMapper, BCryptPasswordEncoder passwordEncoder, JwtUtil jwtUtil,
                       @Value("${avatar.upload-path:uploads/avatars/}") String avatarUploadPath) {
        this.userMapper = userMapper;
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
     *
     * @throws IllegalArgumentException if user does not exist or password is wrong
     */
    public LoginResponse login(LoginRequest request) {
        User user = userMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getUsername, request.getUsername())
        );
        if (user == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new IllegalArgumentException("密码错误");
        }
        String token = jwtUtil.generateToken(user.getId(), user.getUsername());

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
}
