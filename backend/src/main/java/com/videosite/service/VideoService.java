package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.dto.RecommendResponse;
import com.videosite.dto.VideoDetailResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.dto.VideoUploadResponse;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoMapper;
import org.jcodec.api.FrameGrab;
import org.jcodec.common.model.Picture;
import org.jcodec.scale.AWTUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class VideoService {

    private static final long MAX_FILE_SIZE = 1024L * 1024 * 1024; // 1GB
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("mp4", "avi", "mov", "mkv", "webm");

    private final VideoMapper videoMapper;
    private final UserMapper userMapper;
    private final String uploadPath;
    private final CacheManager cacheManager;

    public VideoService(VideoMapper videoMapper, UserMapper userMapper,
                        @Value("${video.upload-path:uploads/videos/}") String uploadPath,
                        CacheManager cacheManager) {
        this.videoMapper = videoMapper;
        this.userMapper = userMapper;
        this.uploadPath = uploadPath;
        this.cacheManager = cacheManager;
    }

    /**
     * Upload a video file.
     * Validates file type and size, stores the file on disk, and inserts metadata into the database.
     *
     * @param file         the uploaded video file
     * @param title        video title
     * @param description  video description (optional)
     * @param uploaderId   the ID of the uploading user
     * @return VideoUploadResponse with videoId, filename, and url
     * @throws IllegalArgumentException if file is empty, type is invalid, or size exceeds limit
     * @throws IOException if file storage fails
     */
    public VideoUploadResponse uploadVideo(MultipartFile file, String title, String description, Long uploaderId) throws IOException {
        // 1. Validate file not empty
        if (file.isEmpty()) {
            throw new IllegalArgumentException("文件不能为空");
        }

        // 2. Validate file size
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("文件大小超过1GB限制");
        }

        // 3. Validate file type
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null) {
            throw new IllegalArgumentException("文件名不能为空");
        }
        String extension = originalFilename.substring(originalFilename.lastIndexOf(".") + 1).toLowerCase();
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的视频格式");
        }

        // 4. Generate unique filename: UUID + original extension
        String uniqueFilename = UUID.randomUUID() + "." + extension;

        // 5. Write file to disk
        Path filePath = Paths.get(uploadPath, uniqueFilename);
        Files.createDirectories(filePath.getParent());
        file.transferTo(filePath);

        // 6. Generate thumbnail (best-effort, skip if fails)
        String thumbnailUrl = generateThumbnail(filePath, uniqueFilename);

        // 7. Build Video object
        Video video = new Video();
        video.setTitle(title);
        video.setDescription(description);
        video.setFilename(uniqueFilename);
        video.setUrl("/videos/" + uniqueFilename);
        video.setThumbnail(thumbnailUrl);
        video.setUploaderId(uploaderId);
        video.setFileSize(file.getSize());
        videoMapper.insert(video);

        // 清除推荐缓存，使新视频立即出现在推荐中
        org.springframework.cache.Cache recCache = cacheManager.getCache("recommendations");
        if (recCache != null) {
            recCache.clear();
        }

        // 8. Return response
        VideoUploadResponse response = new VideoUploadResponse();
        response.setVideoId(video.getId());
        response.setFilename(uniqueFilename);
        response.setUrl(video.getUrl());
        return response;
    }

    /**
     * Generate a thumbnail from a video file using JCodec.
     * Extracts the first frame and saves it as PNG.
     * Best-effort: returns null if thumbnail generation fails.
     *
     * @param videoPath     path to the video file
     * @param videoFilename original video filename (for deriving thumbnail name)
     * @return thumbnail URL like "/thumbnails/xxx.png", or null if failed
     */
    private String generateThumbnail(Path videoPath, String videoFilename) {
        try {
            String thumbFilename = "thumb_" + UUID.randomUUID() + ".png";
            Path thumbDir = Paths.get(uploadPath, "thumbnails");
            Files.createDirectories(thumbDir);
            Path thumbPath = thumbDir.resolve(thumbFilename);

            // Try multiple frame positions for robustness
            Picture picture = null;
            try {
                picture = FrameGrab.getFrameAtSec(videoPath.toFile(), 1.0);
            } catch (Exception ignored) {
                // Fall through to frame 0
            }
            if (picture == null) {
                picture = FrameGrab.getFrameFromFile(videoPath.toFile(), 0);
            }
            if (picture == null) {
                return null;
            }
            BufferedImage image = AWTUtil.toBufferedImage(picture);
            ImageIO.write(image, "png", thumbPath.toFile());

            return "/thumbnails/" + thumbFilename;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Get paginated video list.
     *
     * @param pageNum  page number (1-based)
     * @param pageSize page size
     * @param sortBy   sort field: "latest" (newest first) or "views" (most viewed first)
     * @return Page<VideoListResponse> with uploader names
     */
    public Page<VideoListResponse> getVideoList(int pageNum, int pageSize, String sortBy) {
        Page<Video> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Video> wrapper = new LambdaQueryWrapper<>();
        if ("views".equals(sortBy)) {
            wrapper.orderByDesc(Video::getViews);
        } else {
            wrapper.orderByDesc(Video::getCreatedAt);
        }
        videoMapper.selectPage(page, wrapper);

        List<VideoListResponse> records = new ArrayList<>();
        for (Video video : page.getRecords()) {
            User uploader = userMapper.selectById(video.getUploaderId());
            VideoListResponse resp = new VideoListResponse();
            resp.setId(video.getId());
            resp.setTitle(video.getTitle());
            resp.setDescription(video.getDescription());
            resp.setThumbnail(video.getThumbnail());
            resp.setUploaderId(video.getUploaderId());
            resp.setUploaderName(uploader != null ? uploader.getUsername() : null);
            resp.setUploaderAvatar(uploader != null ? uploader.getAvatar() : null);
            resp.setViews(video.getViews());
            resp.setLikes(video.getLikes());
            resp.setDuration(video.getDuration());
            resp.setCreatedAt(video.getCreatedAt());
            records.add(resp);
        }

        Page<VideoListResponse> result = new Page<>(pageNum, pageSize, page.getTotal());
        result.setRecords(records);
        return result;
    }

    /**
     * Get video detail by ID, incrementing views.
     *
     * @param id video ID
     * @return VideoDetailResponse, or null if video does not exist
     */
    public VideoDetailResponse getVideoDetail(Long id) {
        Video video = videoMapper.selectById(id);
        if (video == null) {
            return null;
        }

        // Increment views
        video.setViews(video.getViews() + 1);
        videoMapper.updateById(video);

        User uploader = userMapper.selectById(video.getUploaderId());

        VideoDetailResponse resp = new VideoDetailResponse();
        resp.setId(video.getId());
        resp.setTitle(video.getTitle());
        resp.setDescription(video.getDescription());
        resp.setUrl(video.getUrl());
        resp.setThumbnail(video.getThumbnail());
        resp.setUploaderId(video.getUploaderId());
        resp.setUploaderName(uploader != null ? uploader.getUsername() : null);
        resp.setUploaderAvatar(uploader != null ? uploader.getAvatar() : null);
        resp.setViews(video.getViews());
        resp.setLikes(video.getLikes());
        resp.setDuration(video.getDuration());
        resp.setFileSize(video.getFileSize());
        resp.setCreatedAt(video.getCreatedAt());
        return resp;
    }

    /**
     * Get video file resource for streaming.
     *
     * @param videoId video ID
     * @return FileSystemResource for the video file, or null if not found
     */
    public Resource getVideoStreamResource(Long videoId) {
        Video video = videoMapper.selectById(videoId);
        if (video == null || video.getFilename() == null) {
            return null;
        }
        Path filePath = Paths.get(uploadPath, video.getFilename());
        if (!Files.exists(filePath)) {
            return null;
        }
        return new FileSystemResource(filePath);
    }

    /**
     * Search videos by title keyword using LIKE query.
     * Escapes LIKE wildcards (%, _) to prevent injection.
     * Returns empty page for blank keywords (no database query).
     *
     * @param keyword  search keyword
     * @param pageNum  page number (1-based)
     * @param pageSize page size
     * @return Page<VideoListResponse> with matching videos, or empty page for blank keyword
     */
    public Page<VideoListResponse> searchVideos(String keyword, int pageNum, int pageSize) {
        // 空关键词直接返回空结果，不查数据库
        if (keyword == null || keyword.trim().isEmpty()) {
            return new Page<>(pageNum, pageSize, 0);
        }

        // 转义 LIKE 通配符：MySQL 默认 LIKE 转义符为 \
        // 先转义反斜杠本身，再转义 % 和 _
        String escaped = keyword.trim()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");

        Page<Video> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Video> wrapper = new LambdaQueryWrapper<>();
        wrapper.like(Video::getTitle, escaped)
               .orderByDesc(Video::getCreatedAt);
        videoMapper.selectPage(page, wrapper);

        // 复用 getVideoList 中的 uploader 填充逻辑
        List<VideoListResponse> records = new ArrayList<>();
        for (Video video : page.getRecords()) {
            User uploader = userMapper.selectById(video.getUploaderId());
            VideoListResponse resp = new VideoListResponse();
            resp.setId(video.getId());
            resp.setTitle(video.getTitle());
            resp.setDescription(video.getDescription());
            resp.setThumbnail(video.getThumbnail());
            resp.setUploaderId(video.getUploaderId());
            resp.setUploaderName(uploader != null ? uploader.getUsername() : null);
            resp.setUploaderAvatar(uploader != null ? uploader.getAvatar() : null);
            resp.setViews(video.getViews());
            resp.setLikes(video.getLikes());
            resp.setDuration(video.getDuration());
            resp.setCreatedAt(video.getCreatedAt());
            records.add(resp);
        }

        Page<VideoListResponse> result = new Page<>(pageNum, pageSize, page.getTotal());
        result.setRecords(records);
        return result;
    }

    /**
     * Get video recommendations: hot (by views) and latest (by created_at).
     * Cached for 5 minutes via Caffeine (TTL configured in CacheConfig).
     * Each list contains up to 10 videos with uploader info.
     *
     * @return RecommendResponse with hotVideos and latestVideos lists
     */
    @Cacheable(cacheNames = "recommendations")
    public RecommendResponse getRecommendations() {
        // 热门推荐：views DESC，取前 10
        Page<Video> hotPage = new Page<>(1, 10);
        LambdaQueryWrapper<Video> hotWrapper = new LambdaQueryWrapper<>();
        hotWrapper.orderByDesc(Video::getViews);
        videoMapper.selectPage(hotPage, hotWrapper);

        // 最新推荐：created_at DESC，取前 10
        Page<Video> latestPage = new Page<>(1, 10);
        LambdaQueryWrapper<Video> latestWrapper = new LambdaQueryWrapper<>();
        latestWrapper.orderByDesc(Video::getCreatedAt);
        videoMapper.selectPage(latestPage, latestWrapper);

        RecommendResponse response = new RecommendResponse();
        response.setHotVideos(toResponseList(hotPage.getRecords()));
        response.setLatestVideos(toResponseList(latestPage.getRecords()));
        return response;
    }

    /**
     * Convert Video entities to VideoListResponse with uploader info.
     * Extracted for reuse across getVideoList, searchVideos, and getRecommendations.
     */
    private List<VideoListResponse> toResponseList(List<Video> videos) {
        List<VideoListResponse> records = new ArrayList<>();
        for (Video video : videos) {
            User uploader = userMapper.selectById(video.getUploaderId());
            VideoListResponse resp = new VideoListResponse();
            resp.setId(video.getId());
            resp.setTitle(video.getTitle());
            resp.setDescription(video.getDescription());
            resp.setThumbnail(video.getThumbnail());
            resp.setUploaderId(video.getUploaderId());
            resp.setUploaderName(uploader != null ? uploader.getUsername() : null);
            resp.setUploaderAvatar(uploader != null ? uploader.getAvatar() : null);
            resp.setViews(video.getViews());
            resp.setLikes(video.getLikes());
            resp.setDuration(video.getDuration());
            resp.setCreatedAt(video.getCreatedAt());
            records.add(resp);
        }
        return records;
    }

    /**
     * Get paginated video list by uploader ID.
     *
     * @param uploaderId  the ID of the user whose videos to fetch
     * @param pageNum     page number (1-based)
     * @param pageSize    page size
     * @return Page<VideoListResponse> with uploader info
     */
    public Page<VideoListResponse> getVideosByUploaderId(Long uploaderId, int pageNum, int pageSize) {
        Page<Video> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Video> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Video::getUploaderId, uploaderId)
               .orderByDesc(Video::getCreatedAt);
        videoMapper.selectPage(page, wrapper);

        List<VideoListResponse> records = toResponseList(page.getRecords());

        Page<VideoListResponse> result = new Page<>(pageNum, pageSize, page.getTotal());
        result.setRecords(records);
        return result;
    }
}
