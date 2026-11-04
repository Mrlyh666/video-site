package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.dto.CollectionResponse;
import com.videosite.dto.RecommendResponse;
import com.videosite.dto.VideoDetailResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.dto.VideoUploadResponse;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class VideoService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("mp4", "avi", "mov", "mkv", "webm");
    private static final Logger log = LoggerFactory.getLogger(VideoService.class);

    private final VideoMapper videoMapper;
    private final UserMapper userMapper;
    private final CollectionService collectionService;
    private final VideoMetadataService videoMetadataService;
    private final String uploadPath;
    private final CacheManager cacheManager;

    public VideoService(VideoMapper videoMapper, UserMapper userMapper, CollectionService collectionService,
                        VideoMetadataService videoMetadataService,
                        @Value("${video.upload-path:uploads/videos/}") String uploadPath,
                        CacheManager cacheManager) {
        this.videoMapper = videoMapper;
        this.userMapper = userMapper;
        this.collectionService = collectionService;
        this.videoMetadataService = videoMetadataService;
        this.uploadPath = uploadPath;
        this.cacheManager = cacheManager;
    }

    /**
     * 将已合并的视频文件完成入库（第十一章：分片上传合并流程复用）。
     * 校验扩展名 → 生成唯一文件名并移动到存储目录 → 生成缩略图 → 插入 Video 实体 → 清除推荐缓存。
     * 替代旧的单文件 uploadVideo，由 ChunkedUploadService.merge 调用。
     *
     * @param mergedFile       已合并的临时视频文件路径
     * @param originalFilename 原始文件名（用于推导扩展名）
     * @param title            视频标题
     * @param description      视频简介（可选）
     * @param uploaderId       上传者 ID
     * @return VideoUploadResponse with videoId, filename, and url
     * @throws IllegalArgumentException if 文件格式不支持
     * @throws IOException if 文件操作失败
     */
    public VideoUploadResponse finalizeVideo(Path mergedFile, String originalFilename, String title, String description, Long uploaderId, Long collectionId) throws IOException {
        // 1. 校验文件类型
        if (originalFilename == null) {
            throw new IllegalArgumentException("文件名不能为空");
        }
        String extension = originalFilename.substring(originalFilename.lastIndexOf(".") + 1).toLowerCase();
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的视频格式");
        }

        // 2. 生成唯一文件名，按 userId/collectionId 子路径移动到存储目录
        String uniqueFilename = UUID.randomUUID() + "." + extension;
        // 构建相对路径：userId/collectionId/uuid.ext（collectionId 为空时跳过该层）
        StringBuilder subDir = new StringBuilder(uploaderId.toString());
        if (collectionId != null) {
            subDir.append('/').append(collectionId);
        }
        String relativePath = subDir + "/" + uniqueFilename;
        Path target = Paths.get(uploadPath, relativePath);
        Files.createDirectories(target.getParent());
        Files.move(mergedFile, target, StandardCopyOption.REPLACE_EXISTING);

        // 3. 插入 Video 实体（缩略图和时长由 VideoMetadataService 异步生成，不阻塞上传响应）
        Video video = new Video();
        video.setTitle(title);
        video.setDescription(description);
        video.setFilename(relativePath);
        video.setUrl("/videos/" + relativePath);
        video.setUploaderId(uploaderId);
        video.setFileSize(Files.size(target));
        videoMapper.insert(video);

        // 4. 异步生成缩略图 + 时长（不阻塞上传响应，异常不影响上传结果）
        try {
            videoMetadataService.generateMetadata(video.getId(), target);
        } catch (Exception e) {
            log.warn("异步元数据生成触发失败：videoId={}, error={}", video.getId(), e.getMessage());
        }

        // 若指定了合集，建立单归属关联（校验合集归属）
        if (collectionId != null) {
            collectionService.addVideoToCollection(video.getId(), collectionId, uploaderId);
        }

        // 5. 清除推荐缓存，使新视频立即出现在推荐中
        org.springframework.cache.Cache recCache = cacheManager.getCache("recommendations");
        if (recCache != null) {
            recCache.clear();
        }

        // 6. 返回响应
        VideoUploadResponse response = new VideoUploadResponse();
        response.setVideoId(video.getId());
        response.setFilename(relativePath);
        response.setUrl(video.getUrl());
        return response;
    }

    /**
     * 获取视频列表（分页）。
     *
     * @param pageNum  页码（1-based）
     * @param pageSize 每页大小
     * @param sortBy   排序字段："latest"（最新）或 "views"（播放量）
     * @return Page<VideoListResponse>，包含上传者信息
     */
    public Page<VideoListResponse> getVideoList(int pageNum, int pageSize, String sortBy) {
        Page<Video> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Video> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Video::getIsDeleted, 0)
               .eq(Video::getIsHidden, 0);
        if ("views".equals(sortBy)) {
            wrapper.orderByDesc(Video::getViews);
        } else if ("random".equals(sortBy)) {
            wrapper.last("ORDER BY RAND()");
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
     * 获取视频详情，同时递增播放量。
     *
     * @param id 视频 ID
     * @return VideoDetailResponse，视频不存在或已撤下时返回 null
     */
    public VideoDetailResponse getVideoDetail(Long id) {
        Video video = videoMapper.selectById(id);
        // 视频不存在、已删除或已下架
        if (video == null || (video.getIsDeleted() != null && video.getIsDeleted() == 1)
                || (video.getIsHidden() != null && video.getIsHidden() == 1)) {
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
        // 查询所属合集（用于播放器页"本视频属于X合集"入口）
        CollectionResponse collection = collectionService.getVideoCollection(video.getId());
        if (collection != null) {
            resp.setCollectionId(collection.getId());
            resp.setCollectionName(collection.getName());
        }
        return resp;
    }

    /**
     * 获取视频流资源用于播放。
     *
     * @param videoId 视频 ID
     * @return 视频文件的 FileSystemResource，未找到或已撤下返回 null
     */
    public Resource getVideoStreamResource(Long videoId) {
        Video video = videoMapper.selectById(videoId);
        // 视频不存在、已删除、已下架或无文件名
        if (video == null || video.getFilename() == null
                || (video.getIsDeleted() != null && video.getIsDeleted() == 1)
                || (video.getIsHidden() != null && video.getIsHidden() == 1)) {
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
        // 第十二章增强：标题 OR 描述匹配（description 为 NULL 时 LIKE 返回 NULL，不误判）
        // 第十三章增强：排除已撤下视频
        wrapper.and(w -> w.like(Video::getTitle, escaped).or().like(Video::getDescription, escaped))
               .eq(Video::getIsDeleted, 0)
               .eq(Video::getIsHidden, 0)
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
     * 获取视频推荐：热门（按播放量）和最新（按创建时间）。
     * 通过 Caffeine 缓存 5 分钟（TTL 在 CacheConfig 中配置）。
     * 每个列表最多 10 个视频，附带上传者信息。
     * 已撤下视频不出现在推荐中。
     *
     * @return RecommendResponse，包含 hotVideos 和 latestVideos 列表
     */
    @Cacheable(cacheNames = "recommendations")
    public RecommendResponse getRecommendations() {
        // 热门推荐：views DESC，取前 10
        Page<Video> hotPage = new Page<>(1, 10);
        LambdaQueryWrapper<Video> hotWrapper = new LambdaQueryWrapper<>();
        hotWrapper.eq(Video::getIsDeleted, 0)
                  .eq(Video::getIsHidden, 0)
                  .orderByDesc(Video::getViews);
        videoMapper.selectPage(hotPage, hotWrapper);

        // 最新推荐：created_at DESC，取前 10
        Page<Video> latestPage = new Page<>(1, 10);
        LambdaQueryWrapper<Video> latestWrapper = new LambdaQueryWrapper<>();
        latestWrapper.eq(Video::getIsDeleted, 0)
                     .eq(Video::getIsHidden, 0)
                     .orderByDesc(Video::getCreatedAt);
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
     * 获取某上传者的视频列表（分页）。
     *
     * @param uploaderId  上传者 ID
     * @param pageNum     页码（1-based）
     * @param pageSize    每页大小
     * @return Page<VideoListResponse>，包含上传者信息
     */
    public Page<VideoListResponse> getVideosByUploaderId(Long uploaderId, int pageNum, int pageSize) {
        Page<Video> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<Video> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Video::getUploaderId, uploaderId)
               .eq(Video::getIsDeleted, 0)
               .eq(Video::getIsHidden, 0)
               .orderByDesc(Video::getCreatedAt);
        videoMapper.selectPage(page, wrapper);

        List<VideoListResponse> records = toResponseList(page.getRecords());

        Page<VideoListResponse> result = new Page<>(pageNum, pageSize, page.getTotal());
        result.setRecords(records);
        return result;
    }

    /**
     * 撤下视频（软删除）。
     *
     * 仅允许上传者本人操作。通过 @TableLogic 将 deleteById 转为
     * UPDATE videos SET is_deleted = 1 WHERE id = ? AND is_deleted = 0。
     * 不删除物理文件和关联数据，撤下后视频从首页、搜索、推荐、播放页均不可见。
     *
     * @param videoId 视频 ID
     * @param userId  当前操作用户 ID
     * @throws IllegalArgumentException if 视频不存在、已撤下或无权操作
     */
    public void deleteVideo(Long videoId, Long userId) {
        // @TableLogic 使 selectById 自动过滤 is_deleted=1，已撤下的视频返回 null
        Video video = videoMapper.selectById(videoId);
        if (video == null) {
            throw new IllegalArgumentException("视频不存在或已撤下");
        }
        // 权限校验：仅上传者本人可撤下
        if (!video.getUploaderId().equals(userId)) {
            throw new IllegalArgumentException("无权操作该视频");
        }

        // 软删除：@TableLogic 将 deleteById 转为 UPDATE is_deleted=1
        // 注意：不能使用 setIsDeleted(1) + updateById，因为 @TableLogic 的
        // updateStrategy=NEVER 会阻止 is_deleted 出现在 UPDATE SET 语句中
        videoMapper.deleteById(videoId);

        // 清除推荐缓存，使已撤下视频立即从推荐中消失
        org.springframework.cache.Cache recCache = cacheManager.getCache("recommendations");
        if (recCache != null) {
            recCache.clear();
        }
    }
}
