package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.videosite.common.ReviewStatus;
import com.videosite.common.Visibility;
import com.videosite.dto.LikeResponse;
import com.videosite.entity.Video;
import com.videosite.entity.VideoLike;
import com.videosite.mapper.VideoLikeMapper;
import com.videosite.mapper.VideoMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 点赞服务。
 * 切换点赞状态，并通过原子 SQL 同步 videos.likes 计数。
 * 防重复点赞由 video_likes 表唯一约束 (video_id, user_id) 保证。
 * 点赞成功时触发通知推送给视频上传者（第十三章）。
 */
@Service
public class LikeService {

    private final VideoLikeMapper videoLikeMapper;
    private final VideoMapper videoMapper;
    private final NotificationService notificationService;

    public LikeService(VideoLikeMapper videoLikeMapper, VideoMapper videoMapper,
                       NotificationService notificationService) {
        this.videoLikeMapper = videoLikeMapper;
        this.videoMapper = videoMapper;
        this.notificationService = notificationService;
    }

    /**
     * 切换视频点赞状态：已赞则取消，未赞则点赞。
     *
     * @param videoId 视频 ID
     * @param userId  当前用户 ID
     * @return 切换后的点赞状态（liked + 总点赞数）
     */
    @Transactional
    public LikeResponse toggleLike(Long videoId, Long userId) {
        // ch29 守卫：视频不存在（含 is_deleted=1，逻辑删除由 selectById 过滤）/已下架/
        // 未过审/私密视频一律不可互动——PRIVATE 即使审核通过也拒绝，作者本人同样不做例外
        Video video = videoMapper.selectById(videoId);
        if (video == null
                || (video.getIsHidden() != null && video.getIsHidden() == 1)
                || !ReviewStatus.isPublic(video.getReviewStatus())
                || Visibility.PRIVATE.equals(video.getVisibility())) {
            throw new IllegalArgumentException("视频不存在或已下架");
        }

        LambdaQueryWrapper<VideoLike> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(VideoLike::getVideoId, videoId)
               .eq(VideoLike::getUserId, userId);
        VideoLike existing = videoLikeMapper.selectOne(wrapper);

        boolean liked;
        if (existing != null) {
            // 取消点赞：删除记录 + 计数原子减一（防负）
            videoLikeMapper.delete(wrapper);
            updateLikeCount(videoId, -1);
            liked = false;
        } else {
            // 点赞：插入记录 + 计数原子加一
            VideoLike like = new VideoLike();
            like.setVideoId(videoId);
            like.setUserId(userId);
            videoLikeMapper.insert(like);
            updateLikeCount(videoId, 1);
            liked = true;
            // 通知视频上传者（第十三章：点赞通知）
            if (video.getUploaderId() != null) {
                notificationService.createAndPush(video.getUploaderId(), userId, "like", videoId, "赞了你的视频");
            }
        }

        return buildResponse(videoId, liked);
    }

    /**
     * 查询当前用户对视频的点赞状态。
     */
    public LikeResponse getLikeStatus(Long videoId, Long userId) {
        LambdaQueryWrapper<VideoLike> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(VideoLike::getVideoId, videoId)
               .eq(VideoLike::getUserId, userId);
        boolean liked = videoLikeMapper.selectCount(wrapper) > 0;
        return buildResponse(videoId, liked);
    }

    /**
     * 原子更新视频点赞计数：+1 或 -1（GREATEST 防负）。
     */
    private void updateLikeCount(Long videoId, int delta) {
        String sql = delta > 0
                ? "likes = likes + 1"
                : "likes = GREATEST(likes - 1, 0)";
        videoMapper.update(null, new LambdaUpdateWrapper<Video>()
                .setSql(sql)
                .eq(Video::getId, videoId));
    }

    /**
     * 构造响应，读取最新点赞计数。
     */
    private LikeResponse buildResponse(Long videoId, boolean liked) {
        Video video = videoMapper.selectById(videoId);
        LikeResponse resp = new LikeResponse();
        resp.setLiked(liked);
        resp.setLikes(video != null && video.getLikes() != null ? video.getLikes() : 0);
        return resp;
    }
}
