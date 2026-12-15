package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.videosite.common.ReviewStatus;
import com.videosite.common.Visibility;
import com.videosite.dto.CollectionResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.entity.Collection;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.entity.VideoCollection;
import com.videosite.mapper.CollectionMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoCollectionMapper;
import com.videosite.mapper.VideoMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 视频合集服务（第十六章）。
 * UP主自建合集，单归属：一个视频只属于一个合集。
 * 合集对所有人公开可浏览，仅拥有者可向其中添加视频。
 */
@Service
public class CollectionService {

    private final CollectionMapper collectionMapper;
    private final VideoCollectionMapper videoCollectionMapper;
    private final VideoMapper videoMapper;
    private final UserMapper userMapper;

    public CollectionService(CollectionMapper collectionMapper, VideoCollectionMapper videoCollectionMapper,
                             VideoMapper videoMapper, UserMapper userMapper) {
        this.collectionMapper = collectionMapper;
        this.videoCollectionMapper = videoCollectionMapper;
        this.videoMapper = videoMapper;
        this.userMapper = userMapper;
    }

    /** 创建合集 */
    @Transactional
    public CollectionResponse createCollection(Long userId, String name, String description) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("合集名称不能为空");
        }
        Collection collection = new Collection();
        collection.setUserId(userId);
        collection.setName(name.trim());
        collection.setDescription(description);
        collectionMapper.insert(collection);

        User owner = userMapper.selectById(userId);
        CollectionResponse resp = new CollectionResponse();
        resp.setId(collection.getId());
        resp.setUserId(userId);
        resp.setUploaderName(owner != null ? owner.getUsername() : null);
        resp.setName(collection.getName());
        resp.setDescription(collection.getDescription());
        resp.setCreatedAt(collection.getCreatedAt());
        resp.setVideoCount(0);
        return resp;
    }

    /** 删除合集（ON DELETE CASCADE 自动删关联） */
    @Transactional
    public void deleteCollection(Long userId, Long collectionId) {
        Collection collection = collectionMapper.selectById(collectionId);
        if (collection == null || !collection.getUserId().equals(userId)) {
            throw new IllegalArgumentException("合集不存在或无权操作");
        }
        collectionMapper.deleteById(collectionId);
    }

    /** 编辑合集（ch16 补：名称/简介建好后原本无法修改）。只更新传入的字段，仅拥有者可操作 */
    @Transactional
    public void updateCollection(Long userId, Long collectionId, String name, String description) {
        Collection collection = collectionMapper.selectById(collectionId);
        if (collection == null || !collection.getUserId().equals(userId)) {
            throw new IllegalArgumentException("合集不存在或无权操作");
        }

        LambdaUpdateWrapper<Collection> update = new LambdaUpdateWrapper<Collection>()
                .eq(Collection::getId, collectionId);
        boolean changed = false;
        if (name != null) {
            String trimmed = name.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("合集名称不能为空");
            }
            update.set(Collection::getName, trimmed);
            changed = true;
        }
        if (description != null) {
            String trimmed = description.trim();
            // 空串表示清空简介，落库为 NULL
            update.set(Collection::getDescription, trimmed.isEmpty() ? null : trimmed);
            changed = true;
        }
        if (!changed) {
            return;
        }
        collectionMapper.update(null, update);
    }

    /** 列出某UP主的合集（含视频数 + 封面，内存分组避免 N+1） */
    public List<CollectionResponse> listCollections(Long userId) {
        List<Collection> collections = collectionMapper.selectList(
                new LambdaQueryWrapper<Collection>()
                        .eq(Collection::getUserId, userId)
                        .orderByDesc(Collection::getCreatedAt));
        if (collections.isEmpty()) return List.of();

        List<Long> collectionIds = collections.stream().map(Collection::getId).toList();

        // 批量取关联（按合集内加入时间倒序）
        List<VideoCollection> relations = videoCollectionMapper.selectList(
                new LambdaQueryWrapper<VideoCollection>()
                        .in(VideoCollection::getCollectionId, collectionIds)
                        .orderByDesc(VideoCollection::getCreatedAt));

        // 统计视频数 + 每合集取第一个（最新）videoId 作封面来源
        Map<Long, Long> countByCollection = relations.stream()
                .collect(Collectors.groupingBy(VideoCollection::getCollectionId, Collectors.counting()));
        Map<Long, Long> firstVideoByCollection = new HashMap<>();
        for (VideoCollection vc : relations) {
            firstVideoByCollection.putIfAbsent(vc.getCollectionId(), vc.getVideoId());
        }

        // 批量取封面视频缩略图（过滤已下架）
        Set<Long> coverVideoIds = new HashSet<>(firstVideoByCollection.values());
        Map<Long, String> thumbnailByVideo = new HashMap<>();
        if (!coverVideoIds.isEmpty()) {
            for (Video v : videoMapper.selectBatchIds(coverVideoIds)) {
                if (v.getIsHidden() == null || v.getIsHidden() == 0) {
                    thumbnailByVideo.put(v.getId(), v.getThumbnail());
                }
            }
        }

        User owner = userMapper.selectById(userId);
        String uploaderName = owner != null ? owner.getUsername() : null;

        List<CollectionResponse> result = new ArrayList<>();
        for (Collection c : collections) {
            CollectionResponse resp = new CollectionResponse();
            resp.setId(c.getId());
            resp.setUserId(c.getUserId());
            resp.setUploaderName(uploaderName);
            resp.setName(c.getName());
            resp.setDescription(c.getDescription());
            resp.setCreatedAt(c.getCreatedAt());
            resp.setVideoCount(countByCollection.getOrDefault(c.getId(), 0L).intValue());
            resp.setCoverThumbnail(thumbnailByVideo.get(firstVideoByCollection.get(c.getId())));
            result.add(resp);
        }
        return result;
    }

    /** 单个合集详情（含视频数 + 封面） */
    public CollectionResponse getCollectionDetail(Long collectionId) {
        Collection collection = collectionMapper.selectById(collectionId);
        if (collection == null) throw new IllegalArgumentException("合集不存在");

        long count = videoCollectionMapper.selectCount(
                new LambdaQueryWrapper<VideoCollection>()
                        .eq(VideoCollection::getCollectionId, collectionId));

        // 封面：取合集内最新可见视频缩略图
        List<VideoCollection> latest = videoCollectionMapper.selectList(
                new LambdaQueryWrapper<VideoCollection>()
                        .eq(VideoCollection::getCollectionId, collectionId)
                        .orderByDesc(VideoCollection::getCreatedAt)
                        .last("LIMIT 1"));
        String cover = null;
        if (!latest.isEmpty()) {
            Video v = videoMapper.selectById(latest.get(0).getVideoId());
            if (v != null && (v.getIsHidden() == null || v.getIsHidden() == 0)) {
                cover = v.getThumbnail();
            }
        }

        User owner = userMapper.selectById(collection.getUserId());
        CollectionResponse resp = new CollectionResponse();
        resp.setId(collection.getId());
        resp.setUserId(collection.getUserId());
        resp.setUploaderName(owner != null ? owner.getUsername() : null);
        resp.setName(collection.getName());
        resp.setDescription(collection.getDescription());
        resp.setCreatedAt(collection.getCreatedAt());
        resp.setVideoCount((int) count);
        resp.setCoverThumbnail(cover);
        return resp;
    }

    /** 合集内视频列表（过滤已撤下/已下架，按加入时间倒序） */
    public List<VideoListResponse> getCollectionVideos(Long collectionId) {
        Collection collection = collectionMapper.selectById(collectionId);
        if (collection == null) throw new IllegalArgumentException("合集不存在");

        List<VideoCollection> relations = videoCollectionMapper.selectList(
                new LambdaQueryWrapper<VideoCollection>()
                        .eq(VideoCollection::getCollectionId, collectionId)
                        .orderByDesc(VideoCollection::getCreatedAt));
        if (relations.isEmpty()) return List.of();

        List<Long> videoIds = relations.stream().map(VideoCollection::getVideoId).toList();
        // ch29：完整公开谓词下推到 SQL（is_deleted=0 由 @TableLogic 自动追加）——
        // 待审/已驳回/私密视频即使还挂在合集里也不对外展示
        List<Video> videos = videoMapper.selectList(new LambdaQueryWrapper<Video>()
                .in(Video::getId, videoIds)
                .eq(Video::getIsHidden, 0)
                .eq(Video::getReviewStatus, ReviewStatus.APPROVED)
                .eq(Video::getVisibility, Visibility.PUBLIC));

        Map<Long, Video> videoMap = videos.stream()
                .collect(Collectors.toMap(Video::getId, v -> v));

        // 合集内视频的 uploader 即合集拥有者，取一次复用，消除 N+1
        User owner = userMapper.selectById(collection.getUserId());
        String uploaderName = owner != null ? owner.getUsername() : null;
        String uploaderAvatar = owner != null ? owner.getAvatar() : null;

        List<VideoListResponse> result = new ArrayList<>();
        for (VideoCollection vc : relations) {
            Video v = videoMap.get(vc.getVideoId());
            if (v == null) continue; // 已撤下或已下架
            VideoListResponse resp = new VideoListResponse();
            resp.setId(v.getId());
            resp.setTitle(v.getTitle());
            resp.setDescription(v.getDescription());
            resp.setThumbnail(v.getThumbnail());
            resp.setUploaderId(v.getUploaderId());
            resp.setUploaderName(uploaderName);
            resp.setUploaderAvatar(uploaderAvatar);
            resp.setViews(v.getViews());
            resp.setLikes(v.getLikes());
            resp.setDuration(v.getDuration());
            resp.setCreatedAt(v.getCreatedAt());
            result.add(resp);
        }
        return result;
    }

    /** 查询某视频所属合集（返回 null 表示不在任何合集） */
    public CollectionResponse getVideoCollection(Long videoId) {
        VideoCollection vc = videoCollectionMapper.selectOne(
                new LambdaQueryWrapper<VideoCollection>()
                        .eq(VideoCollection::getVideoId, videoId)
                        .last("LIMIT 1"));
        if (vc == null) return null;
        Collection collection = collectionMapper.selectById(vc.getCollectionId());
        if (collection == null) return null;
        User owner = userMapper.selectById(collection.getUserId());
        CollectionResponse resp = new CollectionResponse();
        resp.setId(collection.getId());
        resp.setUserId(collection.getUserId());
        resp.setUploaderName(owner != null ? owner.getUsername() : null);
        resp.setName(collection.getName());
        resp.setDescription(collection.getDescription());
        resp.setCreatedAt(collection.getCreatedAt());
        return resp;
    }

    /** 把视频加入合集（上传时用，校验归属，单归属：先删后插） */
    @Transactional
    public void addVideoToCollection(Long videoId, Long collectionId, Long ownerId) {
        if (collectionId == null) return;
        Collection collection = collectionMapper.selectById(collectionId);
        if (collection == null || !collection.getUserId().equals(ownerId)) {
            throw new IllegalArgumentException("合集不存在或无权操作");
        }
        Video video = videoMapper.selectById(videoId);
        if (video == null || !video.getUploaderId().equals(ownerId)) {
            throw new IllegalArgumentException("视频不存在或无权操作");
        }
        // 单归属：先删后插
        videoCollectionMapper.delete(new LambdaQueryWrapper<VideoCollection>()
                .eq(VideoCollection::getVideoId, videoId));
        VideoCollection vc = new VideoCollection();
        vc.setVideoId(videoId);
        vc.setCollectionId(collectionId);
        videoCollectionMapper.insert(vc);
    }

    /** 移动视频到其他合集（单归属：UPDATE 记录） */
    @Transactional
    public void changeVideoCollection(Long videoId, Long newCollectionId, Long ownerId) {
        if (newCollectionId == null) {
            // 移出合集：删关联
            videoCollectionMapper.delete(new LambdaQueryWrapper<VideoCollection>()
                    .eq(VideoCollection::getVideoId, videoId));
            return;
        }
        Collection collection = collectionMapper.selectById(newCollectionId);
        if (collection == null || !collection.getUserId().equals(ownerId)) {
            throw new IllegalArgumentException("合集不存在或无权操作");
        }
        Video video = videoMapper.selectById(videoId);
        if (video == null || !video.getUploaderId().equals(ownerId)) {
            throw new IllegalArgumentException("视频不存在或无权操作");
        }
        VideoCollection vc = videoCollectionMapper.selectOne(
                new LambdaQueryWrapper<VideoCollection>()
                        .eq(VideoCollection::getVideoId, videoId));
        if (vc == null) {
            vc = new VideoCollection();
            vc.setVideoId(videoId);
            vc.setCollectionId(newCollectionId);
            videoCollectionMapper.insert(vc);
        } else {
            vc.setCollectionId(newCollectionId);
            videoCollectionMapper.updateById(vc);
        }
    }
}
