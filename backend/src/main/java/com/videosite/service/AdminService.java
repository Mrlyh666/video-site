package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.JwtUtil;
import com.videosite.common.ReviewStatus;
import com.videosite.common.Visibility;
import com.videosite.dto.AdminLoginRequest;
import com.videosite.dto.AdminLoginResponse;
import com.videosite.dto.AdminStatsResponse;
import com.videosite.entity.Admin;
import com.videosite.entity.Comment;
import com.videosite.entity.Danmaku;
import com.videosite.entity.Message;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.entity.VideoUpload;
import com.videosite.mapper.AdminMapper;
import com.videosite.mapper.CommentMapper;
import com.videosite.mapper.DanmakuMapper;
import com.videosite.mapper.FollowMapper;
import com.videosite.mapper.MessageMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoMapper;
import com.videosite.mapper.VideoUploadMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * 管理员后台服务。
 * 提供管理员登录、数据统计、用户/视频/评论管理等功能。
 */
@Service
public class AdminService {

    private final AdminMapper adminMapper;
    private final UserMapper userMapper;
    private final VideoMapper videoMapper;
    private final CommentMapper commentMapper;
    private final DanmakuMapper danmakuMapper;
    private final MessageMapper messageMapper;
    private final VideoUploadMapper videoUploadMapper;
    private final FollowMapper followMapper;
    private final BCryptPasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final UserService userService;
    private final BanStatusService banStatusService;
    private final NotificationService notificationService;

    @Value("${video.upload-path:uploads/videos/}")
    private String uploadPath;

    /**
     * 可选依赖：封禁/删除用户时踢掉该用户已建立的实时连接。
     * 用字段注入 + required=false，避免改构造器影响既有单测。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.videosite.handler.WsHandler wsHandler;

    /**
     * 可选依赖：视频向量索引（第二十四章）。未装配时为 null，重建索引接口返回 0。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.videosite.service.ai.VideoEmbeddingService videoEmbeddingService;

    /**
     * 重建视频向量索引（第二十四章）：把已审核通过的视频分批向量化。
     *
     * @return 成功写入的条数；AI 未配置时返回 0
     */
    public int reindexVideoEmbeddings() {
        if (videoEmbeddingService == null || !videoEmbeddingService.isEnabled()) {
            return 0;
        }
        List<Video> videos = videoMapper.selectList(new LambdaQueryWrapper<Video>()
                .eq(Video::getIsDeleted, 0)
                .eq(Video::getIsHidden, 0)
                .eq(Video::getReviewStatus, ReviewStatus.APPROVED));
        if (videos == null || videos.isEmpty()) {
            return 0;
        }
        int saved = 0;
        // 每批 10 条，避免单次请求体过大（Embedding 接口单次上限 16 条）
        for (int i = 0; i < videos.size(); i += 10) {
            saved += videoEmbeddingService.indexAll(videos.subList(i, Math.min(i + 10, videos.size())));
        }
        return saved;
    }

    private static final Logger log = LoggerFactory.getLogger(AdminService.class);

    public AdminService(AdminMapper adminMapper, UserMapper userMapper, VideoMapper videoMapper,
                        CommentMapper commentMapper, DanmakuMapper danmakuMapper,
                        MessageMapper messageMapper, VideoUploadMapper videoUploadMapper,
                        FollowMapper followMapper, BCryptPasswordEncoder passwordEncoder,
                        JwtUtil jwtUtil, UserService userService, BanStatusService banStatusService,
                        NotificationService notificationService) {
        this.adminMapper = adminMapper;
        this.userMapper = userMapper;
        this.videoMapper = videoMapper;
        this.commentMapper = commentMapper;
        this.danmakuMapper = danmakuMapper;
        this.messageMapper = messageMapper;
        this.videoUploadMapper = videoUploadMapper;
        this.followMapper = followMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.userService = userService;
        this.banStatusService = banStatusService;
        this.notificationService = notificationService;
    }

    /**
     * 管理员登录。
     * 验证管理员凭据，生成带 ADMIN 角色的 JWT token。
     */
    public AdminLoginResponse login(AdminLoginRequest request) {
        Admin admin = adminMapper.selectOne(
                new LambdaQueryWrapper<Admin>().eq(Admin::getUsername, request.getUsername())
        );
        if (admin == null) {
            throw new IllegalArgumentException("管理员不存在");
        }
        if (!passwordEncoder.matches(request.getPassword(), admin.getPassword())) {
            throw new IllegalArgumentException("密码错误");
        }
        String token = jwtUtil.generateToken(admin.getId(), admin.getUsername(), "ADMIN");

        AdminLoginResponse resp = new AdminLoginResponse();
        resp.setToken(token);
        resp.setAdminId(admin.getId());
        resp.setUsername(admin.getUsername());
        return resp;
    }

    /**
     * 获取数据统计。
     * 返回用户/视频/评论/播放/弹幕/关注等统计信息，以及最近5条视频和用户。
     */
    public AdminStatsResponse getStats() {
        AdminStatsResponse resp = new AdminStatsResponse();
        resp.setTotalUsers(userMapper.selectCount(null));
        resp.setTotalVideos(videoMapper.selectCount(
                new LambdaQueryWrapper<Video>().eq(Video::getIsDeleted, 0)));
        resp.setTotalComments(commentMapper.selectCount(null));
        resp.setTotalViews(videoMapper.selectList(
                        new LambdaQueryWrapper<Video>().eq(Video::getIsDeleted, 0))
                .stream().mapToLong(v -> v.getViews() == null ? 0 : v.getViews()).sum());
        resp.setTotalDanmaku(danmakuMapper.selectCount(null));
        resp.setTotalFollows(followMapper.selectCount(null));
        resp.setBannedUsers(userMapper.selectCount(
                new LambdaQueryWrapper<User>().eq(User::getIsBanned, 1)));
        resp.setRecentVideos(videoMapper.selectList(
                new LambdaQueryWrapper<Video>().eq(Video::getIsDeleted, 0)
                        .orderByDesc(Video::getCreatedAt).last("LIMIT 5")));
        resp.setRecentUsers(userMapper.selectList(
                new LambdaQueryWrapper<User>().orderByDesc(User::getCreatedAt).last("LIMIT 5")));
        return resp;
    }

    /**
     * 分页查询用户（支持关键词搜索 + 封禁状态过滤）。
     * 返回结果中密码字段已清空。
     */
    public Page<User> listUsers(String keyword, Integer isBanned, int pageNum, int pageSize) {
        Page<User> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.trim().isEmpty()) {
            wrapper.like(User::getUsername, keyword.trim());
        }
        if (isBanned != null) {
            wrapper.eq(User::getIsBanned, isBanned);
        }
        wrapper.orderByDesc(User::getCreatedAt);
        userMapper.selectPage(page, wrapper);
        page.getRecords().forEach(u -> u.setPassword(null));
        return page;
    }

    /**
     * 封禁用户。
     * <p>
     * 封禁是"软处置"：人不能登录，同时把其已发布内容标记为不可见（可恢复）——
     * 视频置为下架并记录来源 BAN，评论/弹幕标记 hidden_by_ban；解封时按来源恢复。
     */
    @Transactional
    public void banUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        user.setIsBanned(1);
        userMapper.updateById(user);
        hideUserContent(userId);
        banStatusService.evict(userId);
        // 已连上的 WebSocket 不会被 HTTP 拦截，封禁时主动断开
        if (wsHandler != null) {
            wsHandler.disconnectUser(userId);
        }
    }

    /**
     * 封禁处置：下架该用户的视频（只处理仍可见的，不动管理员已下架的），隐藏其评论与弹幕。
     */
    private void hideUserContent(Long userId) {
        int hiddenVideos = videoMapper.update(null, new LambdaUpdateWrapper<Video>()
                .eq(Video::getUploaderId, userId)
                .eq(Video::getIsHidden, 0)
                .set(Video::getIsHidden, 1)
                .set(Video::getHiddenBy, "BAN"));
        int hiddenComments = commentMapper.update(null, new LambdaUpdateWrapper<Comment>()
                .eq(Comment::getUserId, userId)
                .set(Comment::getHiddenByBan, 1));
        int hiddenDanmaku = danmakuMapper.update(null, new LambdaUpdateWrapper<Danmaku>()
                .eq(Danmaku::getUserId, userId)
                .set(Danmaku::getHiddenByBan, 1));
        log.info("封禁处置：userId={} 下架视频 {} 条，隐藏评论 {} 条、弹幕 {} 条",
                userId, hiddenVideos, hiddenComments, hiddenDanmaku);
    }

    /**
     * 解封处置：只恢复因封禁下架的内容（管理员手动下架的保持原样）。
     */
    private void restoreUserContent(Long userId) {
        int restoredVideos = videoMapper.update(null, new LambdaUpdateWrapper<Video>()
                .eq(Video::getUploaderId, userId)
                .eq(Video::getHiddenBy, "BAN")
                .set(Video::getIsHidden, 0)
                .set(Video::getHiddenBy, null));
        commentMapper.update(null, new LambdaUpdateWrapper<Comment>()
                .eq(Comment::getUserId, userId)
                .set(Comment::getHiddenByBan, 0));
        danmakuMapper.update(null, new LambdaUpdateWrapper<Danmaku>()
                .eq(Danmaku::getUserId, userId)
                .set(Danmaku::getHiddenByBan, 0));
        log.info("解封恢复：userId={} 恢复因封禁下架的视频 {} 条，并恢复其评论/弹幕", userId, restoredVideos);
    }

    /**
     * 解封用户。
     */
    @Transactional
    public void unbanUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        user.setIsBanned(0);
        userMapper.updateById(user);
        restoreUserContent(userId);
        banStatusService.evict(userId);
    }

    /**
     * 删除用户（复用 UserService.deleteUser 的级联清理逻辑）。
     */
    @Transactional
    public void deleteUser(Long userId) {
        userService.deleteUser(userId);
        banStatusService.evict(userId);
        if (wsHandler != null) {
            wsHandler.disconnectUser(userId);
        }
    }

    /**
     * 分页查询视频（支持标题关键词搜索 + 上传者用户名筛选 + 状态筛选 + 排序）。
     * 返回结果中附带上传者用户名/头像（批量填充避免 N+1）。
     *
     * @param isHidden   状态筛选：null=全部，0=正常，1=已下架
     * @param sortBy     排序字段："latest"（上传时间，默认）/ "views" / "likes" / "duration"，非法值回退到 latest
     */
    public Page<Video> listVideos(String keyword, String uploaderKeyword, Integer isHidden, String sortBy, int pageNum, int pageSize) {
        return listVideos(keyword, uploaderKeyword, isHidden, null, sortBy, pageNum, pageSize);
    }

    /**
     * 视频管理列表（支持审核状态筛选）。
     *
     * @param reviewStatus 审核状态筛选：null=全部，PENDING/APPROVED/REJECTED
     */
    public Page<Video> listVideos(String keyword, String uploaderKeyword, Integer isHidden,
                                  String reviewStatus, String sortBy, int pageNum, int pageSize) {
        Page<Video> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Video> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Video::getIsDeleted, 0);
        if (keyword != null && !keyword.trim().isEmpty()) {
            wrapper.like(Video::getTitle, keyword.trim());
        }
        // 按上传者用户名筛选：先查用户ID，再按 uploader_id 过滤
        if (uploaderKeyword != null && !uploaderKeyword.trim().isEmpty()) {
            List<Long> uploaderIds = userMapper.selectList(
                    new LambdaQueryWrapper<User>().like(User::getUsername, uploaderKeyword.trim()))
                    .stream().map(User::getId).toList();
            if (uploaderIds.isEmpty()) {
                // 无匹配用户，返回空页
                page.setRecords(List.of());
                page.setTotal(0);
                return page;
            }
            wrapper.in(Video::getUploaderId, uploaderIds);
        }
        // 状态筛选：null 表示全部
        if (isHidden != null) {
            wrapper.eq(Video::getIsHidden, isHidden);
        }
        // 审核状态筛选：非法值直接忽略（白名单校验，避免任意字符串进 SQL）
        if (com.videosite.common.ReviewStatus.isValid(reviewStatus)) {
            wrapper.eq(Video::getReviewStatus, reviewStatus);
        }
        applyVideoSort(wrapper, sortBy);
        videoMapper.selectPage(page, wrapper);
        // 批量填充上传者信息
        List<Video> records = page.getRecords();
        if (!records.isEmpty()) {
            List<Long> uploaderIds = records.stream()
                    .map(Video::getUploaderId).distinct().toList();
            List<User> uploaders = userMapper.selectBatchIds(uploaderIds);
            java.util.Map<Long, User> uploaderMap = uploaders.stream()
                    .collect(java.util.stream.Collectors.toMap(User::getId, u -> u));
            records.forEach(v -> {
                User uploader = uploaderMap.get(v.getUploaderId());
                if (uploader != null) {
                    v.setUploader(uploader);
                }
            });
            // 批量填充审核人用户名（审核痕迹，仅管理端列表需要）
            List<Long> reviewerIds = records.stream()
                    .map(Video::getReviewerId).filter(java.util.Objects::nonNull).distinct().toList();
            if (!reviewerIds.isEmpty()) {
                java.util.Map<Long, com.videosite.entity.Admin> reviewerMap = adminMapper
                        .selectBatchIds(reviewerIds).stream()
                        .collect(java.util.stream.Collectors.toMap(com.videosite.entity.Admin::getId, a -> a));
                records.forEach(v -> {
                    com.videosite.entity.Admin reviewer = reviewerMap.get(v.getReviewerId());
                    if (reviewer != null) {
                        v.setReviewerName(reviewer.getUsername());
                    }
                });
            }
        }
        return page;
    }

    /**
     * 删除视频（物理删除，级联清理评论/弹幕/点赞/收藏/通知）。
     */
    @Transactional
    public void deleteVideo(Long videoId) {
        Video video = videoMapper.selectById(videoId);
        if (video == null) {
            throw new IllegalArgumentException("视频不存在");
        }
        // 清理上传任务
        videoUploadMapper.delete(new QueryWrapper<VideoUpload>().eq("video_id", videoId));
        // 物理删除（comments/danmaku/video_likes/video_collects/notifications 有 CASCADE）
        videoMapper.physicalDeleteById(videoId);

        // 事务提交后删除物理文件（避免事务回滚后文件已删但 DB 记录还在）
        final String filename = video.getFilename();
        final String thumbnail = video.getThumbnail();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deletePhysicalFiles(filename, thumbnail);
                }
            });
        } else {
            // 无事务上下文（如单元测试），直接删除
            deletePhysicalFiles(filename, thumbnail);
        }
    }

    /**
     * 删除视频物理文件和缩略图。best-effort：失败仅记录日志，不影响删除流程。
     */
    private void deletePhysicalFiles(String filename, String thumbnail) {
        if (filename == null) return;
        try {
            Path videoFile = Paths.get(uploadPath, filename);
            if (Files.deleteIfExists(videoFile)) {
                log.debug("视频文件已删除：" + filename);
            }
        } catch (IOException e) {
            log.warn("视频文件删除失败：" + filename + " - " + e.getMessage());
        }
        // 删除缩略图
        if (thumbnail != null && thumbnail.startsWith("/thumbnails/")) {
            String thumbName = thumbnail.substring("/thumbnails/".length());
            try {
                Path thumbFile = Paths.get(uploadPath, "thumbnails", thumbName);
                Files.deleteIfExists(thumbFile);
            } catch (IOException e) {
                log.warn("缩略图删除失败：" + thumbName + " - " + e.getMessage());
            }
        }
    }

    /**
     * 下架视频（标记 is_hidden=1，保存下架原因，不删除数据，可恢复）。
     * 通知上传者视频已被下架，通知文案中包含下架原因（如填写）。
     *
     * @param reason 下架原因，可空；为空时通知使用默认文案
     */
    @Transactional
    public void hideVideo(Long videoId, String reason) {
        Video video = videoMapper.selectById(videoId);
        if (video == null || (video.getIsDeleted() != null && video.getIsDeleted() == 1)) {
            throw new IllegalArgumentException("视频不存在");
        }
        video.setIsHidden(1);
        video.setHiddenBy("ADMIN");
        if (reason != null && !reason.trim().isEmpty()) {
            video.setHideReason(reason.trim());
        }
        videoMapper.updateById(video);
        // 通知上传者（填写原因时通知文案中包含原因）
        String content = (video.getHideReason() != null)
                ? "您的视频《" + video.getTitle() + "》已被管理员下架，原因：" + video.getHideReason() + "。如有异议请联系管理员。"
                : "您的视频《" + video.getTitle() + "》已被管理员下架，如有异议请联系管理员。";
        notificationService.createAndPush(video.getUploaderId(), null, "video_hidden",
                videoId, content);
    }

    /**
     * 上架视频（标记 is_hidden=0，恢复可见，同时清空下架原因）。
     * <p>
     * 因作者被封禁而自动下架的视频不允许单独上架——否则等于让被封禁用户的内容继续可见，
     * 必须在「用户管理」里解封作者，由解封逻辑统一恢复。
     */
    @Transactional
    public void unhideVideo(Long videoId) {
        Video video = videoMapper.selectById(videoId);
        if (video == null || (video.getIsDeleted() != null && video.getIsDeleted() == 1)) {
            throw new IllegalArgumentException("视频不存在");
        }
        if ("BAN".equals(video.getHiddenBy())) {
            throw new IllegalArgumentException("该视频因作者被封禁而隐藏，请先在用户管理中解封作者，解封后会自动恢复");
        }
        // 使用 UpdateWrapper 同时清空 hide_reason（updateById 无法将字段置 null）
        videoMapper.update(null, new LambdaUpdateWrapper<Video>()
                .eq(Video::getId, videoId)
                .set(Video::getIsHidden, 0)
                .set(Video::getHideReason, null)
                .set(Video::getHiddenBy, null));
    }

    /**
     * 审核通过：标记 APPROVED，清空驳回原因，通知作者视频已上线。
     * <p>
     * 审核通过不改变 is_hidden（下架中的视频仍保持下架，由管理员单独上架）。
     */
    @Transactional
    @org.springframework.cache.annotation.CacheEvict(cacheNames = "recommendations", allEntries = true)
    public void approveVideo(Long videoId, Long reviewerId) {
        Video video = videoMapper.selectById(videoId);
        if (video == null || (video.getIsDeleted() != null && video.getIsDeleted() == 1)) {
            throw new IllegalArgumentException("视频不存在");
        }
        videoMapper.update(null, new LambdaUpdateWrapper<Video>()
                .eq(Video::getId, videoId)
                .set(Video::getReviewStatus, com.videosite.common.ReviewStatus.APPROVED)
                .set(Video::getReviewReason, null)
                .set(Video::getReviewerId, reviewerId)
                .set(Video::getReviewedAt, java.time.LocalDateTime.now()));
        notificationService.createAndPush(video.getUploaderId(), null, "video_approved",
                videoId, approveNotificationContent(video));
        refreshEmbedding(video);
    }

    /**
     * 批量审核通过：只处理仍是 PENDING 的视频，跳过已删除/已审过的，返回实际通过数量。
     */
    @Transactional
    @org.springframework.cache.annotation.CacheEvict(cacheNames = "recommendations", allEntries = true)
    public int approveVideos(List<Long> videoIds, Long reviewerId) {
        if (videoIds == null || videoIds.isEmpty()) {
            return 0;
        }
        List<Video> videos = videoMapper.selectBatchIds(videoIds).stream()
                .filter(v -> v.getIsDeleted() == null || v.getIsDeleted() == 0)
                .filter(v -> com.videosite.common.ReviewStatus.PENDING.equals(v.getReviewStatus()))
                .toList();
        if (videos.isEmpty()) {
            return 0;
        }
        List<Long> ids = videos.stream().map(Video::getId).toList();
        videoMapper.update(null, new LambdaUpdateWrapper<Video>()
                .in(Video::getId, ids)
                .set(Video::getReviewStatus, com.videosite.common.ReviewStatus.APPROVED)
                .set(Video::getReviewReason, null)
                .set(Video::getReviewerId, reviewerId)
                .set(Video::getReviewedAt, java.time.LocalDateTime.now()));
        for (Video video : videos) {
            notificationService.createAndPush(video.getUploaderId(), null, "video_approved",
                    video.getId(), approveNotificationContent(video));
            refreshEmbedding(video);
        }
        return ids.size();
    }

    /**
     * 审核通过通知文案（ch29）：按视频可见性区分。
     * 公开视频 → 已公开；私密视频 → 提示可在我的主页管理（两处审批共用，保持同一格式）。
     */
    private String approveNotificationContent(Video video) {
        return Visibility.PRIVATE.equals(video.getVisibility())
                ? String.format("你上传的视频《%s》已设为私密，可在我的主页管理", video.getTitle())
                : String.format("你上传的视频《%s》审核通过，已公开", video.getTitle());
    }

    /**
     * 审核驳回：标记 REJECTED，保留驳回原因，通知作者。
     */
    @Transactional
    @org.springframework.cache.annotation.CacheEvict(cacheNames = "recommendations", allEntries = true)
    public void rejectVideo(Long videoId, String reason, Long reviewerId) {
        Video video = videoMapper.selectById(videoId);
        if (video == null || (video.getIsDeleted() != null && video.getIsDeleted() == 1)) {
            throw new IllegalArgumentException("视频不存在");
        }
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("驳回原因不能为空");
        }
        videoMapper.update(null, new LambdaUpdateWrapper<Video>()
                .eq(Video::getId, videoId)
                .set(Video::getReviewStatus, com.videosite.common.ReviewStatus.REJECTED)
                .set(Video::getReviewReason, trimmed)
                .set(Video::getReviewerId, reviewerId)
                .set(Video::getReviewedAt, java.time.LocalDateTime.now()));
        notificationService.createAndPush(video.getUploaderId(), null, "video_rejected",
                videoId, "您上传的视频《" + video.getTitle() + "》未通过审核，原因：" + trimmed);
        dropEmbedding(videoId);
    }

    /**
     * 审核通过后刷新向量（第二十四章）：尽力而为——AI 未配置或调用失败只记日志，不影响审核结果。
     */
    private void refreshEmbedding(Video video) {
        if (videoEmbeddingService == null) {
            return;
        }
        try {
            // isEnabled 也可能抛异常（如 AI 配置密文损坏），必须一并纳入 best-effort
            if (videoEmbeddingService.isEnabled()) {
                videoEmbeddingService.indexVideo(video);
            }
        } catch (Exception e) {
            log.warn("审核通过后刷新视频向量失败 videoId={}: {}", video.getId(), e.getMessage());
        }
    }

    /**
     * 驳回后删除向量：被驳回的视频不该再出现在语义搜索结果里。
     * <p>
     * 下架（is_hidden）不删向量——搜索结果会按可见性过滤，临时下架再上架不需要重新花一次 embedding 调用。
     */
    private void dropEmbedding(Long videoId) {
        if (videoEmbeddingService == null) {
            return;
        }
        try {
            videoEmbeddingService.delete(videoId);
        } catch (Exception e) {
            log.warn("删除视频向量失败 videoId={}: {}", videoId, e.getMessage());
        }
    }

    /**
     * 视频管理列表排序：白名单映射排序字段，非法值回退到上传时间降序（防 SQL 注入）。
     */
    private void applyVideoSort(LambdaQueryWrapper<Video> wrapper, String sortBy) {
        switch (sortBy == null ? "latest" : sortBy) {
            case "views" -> wrapper.orderByDesc(Video::getViews);
            case "likes" -> wrapper.orderByDesc(Video::getLikes);
            case "duration" -> wrapper.orderByDesc(Video::getDuration);
            default -> wrapper.orderByDesc(Video::getCreatedAt);
        }
    }

    /**
     * 获取视频详情（管理端）。
     * 与用户端详情不同：不递增播放量，且已下架的视频也能查看详情。
     *
     * @param videoId 视频 ID
     * @return 完整 Video 信息（含上传者、下架状态与原因）
     * @throws IllegalArgumentException 视频不存在或已删除
     */
    public Video getVideoDetail(Long videoId) {
        Video video = videoMapper.selectById(videoId);
        if (video == null || (video.getIsDeleted() != null && video.getIsDeleted() == 1)) {
            throw new IllegalArgumentException("视频不存在");
        }
        User uploader = userMapper.selectById(video.getUploaderId());
        if (uploader != null) {
            video.setUploader(uploader);
        }
        return video;
    }

    /**
     * 分页查询评论。
     */
    public Page<Comment> listComments(String keyword, int pageNum, int pageSize) {
        Page<Comment> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Comment> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.trim().isEmpty()) {
            wrapper.like(Comment::getContent, keyword.trim());
        }
        wrapper.orderByDesc(Comment::getCreatedAt);
        commentMapper.selectPage(page, wrapper);
        return page;
    }

    /**
     * 删除评论。
     */
    public void deleteComment(Long commentId) {
        Comment comment = commentMapper.selectById(commentId);
        if (comment == null) {
            throw new IllegalArgumentException("评论不存在");
        }
        commentMapper.deleteById(commentId);
    }
}
