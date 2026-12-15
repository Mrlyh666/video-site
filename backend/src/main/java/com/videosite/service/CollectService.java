package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.videosite.common.ReviewStatus;
import com.videosite.common.Visibility;
import com.videosite.dto.CollectGroupResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.entity.CollectGroup;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.entity.VideoCollect;
import com.videosite.mapper.CollectGroupMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoCollectMapper;
import com.videosite.mapper.VideoMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 收藏服务。
 * 管理收藏夹（collect_groups）与收藏关系（video_collects）。
 * 首次收藏时自动创建默认收藏夹"我的收藏"，降低使用门槛。
 * 收藏成功时触发通知推送给视频上传者（第十三章）。
 */
@Service
public class CollectService {

    private static final String DEFAULT_GROUP_NAME = "我的收藏";

    private final CollectGroupMapper collectGroupMapper;
    private final VideoCollectMapper videoCollectMapper;
    private final VideoMapper videoMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;

    public CollectService(CollectGroupMapper collectGroupMapper, VideoCollectMapper videoCollectMapper,
                          VideoMapper videoMapper, UserMapper userMapper,
                          NotificationService notificationService) {
        this.collectGroupMapper = collectGroupMapper;
        this.videoCollectMapper = videoCollectMapper;
        this.videoMapper = videoMapper;
        this.userMapper = userMapper;
        this.notificationService = notificationService;
    }

    /**
     * 切换视频收藏状态（到指定收藏夹）。
     * 若未指定收藏夹或用户无任何收藏夹，自动创建默认收藏夹。
     *
     * @param videoId    视频 ID
     * @param userId     当前用户 ID
     * @param groupId    收藏夹 ID（可为 null，使用默认）
     * @return true 表示已收藏，false 表示已取消
     */
    @Transactional
    public boolean toggleCollect(Long videoId, Long userId, Long groupId) {
        // ch29 守卫：视频不存在（含 is_deleted=1，逻辑删除由 selectById 过滤）/已下架/
        // 未过审/私密视频一律不可收藏——PRIVATE 即使审核通过也拒绝，作者本人同样不做例外
        Video video = videoMapper.selectById(videoId);
        if (video == null
                || (video.getIsHidden() != null && video.getIsHidden() == 1)
                || !ReviewStatus.isPublic(video.getReviewStatus())
                || Visibility.PRIVATE.equals(video.getVisibility())) {
            throw new IllegalArgumentException("视频不存在或已下架");
        }

        // 1. 确定目标收藏夹：未指定时取第一个，没有则创建默认
        Long targetGroupId = groupId;
        if (targetGroupId == null) {
            CollectGroup existing = firstGroupOf(userId);
            if (existing == null) {
                existing = createGroupInternal(userId, DEFAULT_GROUP_NAME);
            }
            targetGroupId = existing.getId();
        } else {
            // 校验收藏夹归属
            CollectGroup group = collectGroupMapper.selectById(targetGroupId);
            if (group == null || !group.getUserId().equals(userId)) {
                throw new IllegalArgumentException("收藏夹不存在或无权操作");
            }
        }

        // 2. 查询是否已收藏
        LambdaQueryWrapper<VideoCollect> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(VideoCollect::getVideoId, videoId)
               .eq(VideoCollect::getUserId, userId)
               .eq(VideoCollect::getCollectGroupId, targetGroupId);
        VideoCollect existing = videoCollectMapper.selectOne(wrapper);

        if (existing != null) {
            videoCollectMapper.delete(wrapper);
            return false; // 已取消收藏
        } else {
            VideoCollect collect = new VideoCollect();
            collect.setVideoId(videoId);
            collect.setUserId(userId);
            collect.setCollectGroupId(targetGroupId);
            videoCollectMapper.insert(collect);
            // 通知视频上传者（第十三章：收藏通知）
            if (video.getUploaderId() != null) {
                notificationService.createAndPush(video.getUploaderId(), userId, "collect", videoId, "收藏了你的视频");
            }
            return true; // 已收藏
        }
    }

    /**
     * 查询当前用户对某视频的收藏状态（是否已收藏到任一夹）。
     */
    public boolean isCollected(Long videoId, Long userId) {
        LambdaQueryWrapper<VideoCollect> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(VideoCollect::getVideoId, videoId)
               .eq(VideoCollect::getUserId, userId);
        return videoCollectMapper.selectCount(wrapper) > 0;
    }

    /**
     * 列出用户的收藏夹，附带每个夹的视频数量。
     */
    public List<CollectGroupResponse> listGroups(Long userId) {
        List<CollectGroup> groups = collectGroupMapper.selectList(
                new LambdaQueryWrapper<CollectGroup>()
                        .eq(CollectGroup::getUserId, userId)
                        .orderByDesc(CollectGroup::getCreatedAt));

        // 批量统计每个夹的视频数（内存分组，避免 N+1）
        List<VideoCollect> allCollects = videoCollectMapper.selectList(
                new LambdaQueryWrapper<VideoCollect>().eq(VideoCollect::getUserId, userId));
        Map<Long, Long> countByGroup = allCollects.stream()
                .collect(Collectors.groupingBy(VideoCollect::getCollectGroupId, Collectors.counting()));

        List<CollectGroupResponse> result = new ArrayList<>();
        for (CollectGroup group : groups) {
            result.add(toResponse(group, countByGroup.getOrDefault(group.getId(), 0L).intValue()));
        }
        return result;
    }

    /**
     * 视频页展示用：列出用户收藏夹并标记该视频是否已收藏到各夹。
     */
    public List<CollectGroupResponse> getCollectGroupsForVideo(Long userId, Long videoId) {
        List<CollectGroupResponse> groups = listGroups(userId);
        // 查询该视频被收藏到哪些夹
        LambdaQueryWrapper<VideoCollect> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(VideoCollect::getVideoId, videoId)
               .eq(VideoCollect::getUserId, userId);
        List<VideoCollect> collects = videoCollectMapper.selectList(wrapper);
        Map<Long, Boolean> collectedByGroup = collects.stream()
                .collect(Collectors.toMap(VideoCollect::getCollectGroupId, c -> Boolean.TRUE));
        for (CollectGroupResponse g : groups) {
            g.setHasCollected(collectedByGroup.getOrDefault(g.getId(), Boolean.FALSE));
        }
        return groups;
    }

    /**
     * 创建收藏夹。
     */
    @Transactional
    public CollectGroupResponse createGroup(Long userId, String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("收藏夹名称不能为空");
        }
        CollectGroup group = createGroupInternal(userId, name.trim());
        return toResponse(group, 0);
    }

    /**
     * 删除收藏夹（级联删除其中的收藏记录）。
     */
    @Transactional
    public void deleteGroup(Long userId, Long groupId) {
        CollectGroup group = collectGroupMapper.selectById(groupId);
        if (group == null || !group.getUserId().equals(userId)) {
            throw new IllegalArgumentException("收藏夹不存在或无权操作");
        }
        collectGroupMapper.deleteById(groupId);
    }

    /**
     * 获取收藏夹内的视频列表。
     */
    public List<VideoListResponse> getGroupVideos(Long groupId) {
        List<VideoCollect> collects = videoCollectMapper.selectList(
                new LambdaQueryWrapper<VideoCollect>()
                        .eq(VideoCollect::getCollectGroupId, groupId)
                        .orderByDesc(VideoCollect::getCreatedAt));
        if (collects.isEmpty()) {
            return List.of();
        }
        List<Long> videoIds = collects.stream().map(VideoCollect::getVideoId).toList();
        // ch29：完整公开谓词下推到 SQL（is_deleted=0 由 @TableLogic 自动追加）——
        // 收藏夹对收藏者本人也隐藏 PRIVATE（spec §5.2 裁决），顺带修 PENDING/REJECTED 泄露
        List<Video> videos = videoMapper.selectList(new LambdaQueryWrapper<Video>()
                .in(Video::getId, videoIds)
                .eq(Video::getIsHidden, 0)
                .eq(Video::getReviewStatus, ReviewStatus.APPROVED)
                .eq(Video::getVisibility, Visibility.PUBLIC));

        // 填充上传者信息
        List<VideoListResponse> result = new ArrayList<>();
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
            result.add(resp);
        }
        return result;
    }

    private CollectGroup firstGroupOf(Long userId) {
        return collectGroupMapper.selectOne(
                new LambdaQueryWrapper<CollectGroup>()
                        .eq(CollectGroup::getUserId, userId)
                        .orderByAsc(CollectGroup::getId)
                        .last("LIMIT 1"));
    }

    private CollectGroup createGroupInternal(Long userId, String name) {
        CollectGroup group = new CollectGroup();
        group.setUserId(userId);
        group.setName(name);
        collectGroupMapper.insert(group);
        return group;
    }

    private CollectGroupResponse toResponse(CollectGroup group, int videoCount) {
        CollectGroupResponse resp = new CollectGroupResponse();
        resp.setId(group.getId());
        resp.setUserId(group.getUserId());
        resp.setName(group.getName());
        resp.setCreatedAt(group.getCreatedAt());
        resp.setVideoCount(videoCount);
        return resp;
    }
}
