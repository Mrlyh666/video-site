package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.videosite.common.ReviewStatus;
import com.videosite.common.Visibility;
import com.videosite.dto.CommentRequest;
import com.videosite.dto.CommentResponse;
import com.videosite.entity.Comment;
import com.videosite.entity.User;
import com.videosite.entity.Video;
import com.videosite.mapper.CommentMapper;
import com.videosite.mapper.UserMapper;
import com.videosite.mapper.VideoMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class CommentService {

    private final CommentMapper commentMapper;
    private final UserMapper userMapper;
    private final VideoMapper videoMapper;
    private final NotificationService notificationService;

    public CommentService(CommentMapper commentMapper, UserMapper userMapper,
                          VideoMapper videoMapper, NotificationService notificationService) {
        this.commentMapper = commentMapper;
        this.userMapper = userMapper;
        this.videoMapper = videoMapper;
        this.notificationService = notificationService;
    }

    /**
     * Add a comment to a video.
     *
     * @param request  comment request with videoId and content
     * @param userId   the ID of the commenting user (from security principal)
     * @return CommentResponse with comment info and user info
     * @throws IllegalArgumentException if video doesn't exist (insert fails)
     */
    public CommentResponse addComment(CommentRequest request, Long userId) {
        // 先校验视频可评论：不存在、已删除、已下架、未过审的视频都不接受新评论
        Video video = videoMapper.selectById(request.getVideoId());
        if (video == null) {
            throw new IllegalArgumentException("视频不存在");
        }
        if ((video.getIsHidden() != null && video.getIsHidden() == 1)
                || !ReviewStatus.isPublic(video.getReviewStatus())
                || Visibility.PRIVATE.equals(video.getVisibility())) {
            throw new IllegalArgumentException("视频已下架或未通过审核，无法评论");
        }

        Comment comment = new Comment();
        comment.setVideoId(request.getVideoId());
        comment.setUserId(userId);
        comment.setContent(request.getContent());

        int rows = commentMapper.insert(comment);
        if (rows == 0) {
            throw new IllegalArgumentException("视频不存在");
        }

        // 通知视频上传者（第十三章：评论通知）
        if (video.getUploaderId() != null && !video.getUploaderId().equals(userId)) {
            String summary = request.getContent() != null && request.getContent().length() > 50
                    ? request.getContent().substring(0, 50) + "..."
                    : request.getContent();
            notificationService.createAndPush(video.getUploaderId(), userId, "comment",
                    request.getVideoId(), "评论了你的视频：" + summary);
        }

        User commenter = userMapper.selectById(userId);

        CommentResponse response = new CommentResponse();
        response.setId(comment.getId());
        response.setVideoId(comment.getVideoId());
        response.setUserId(userId);
        response.setUsername(commenter != null ? commenter.getUsername() : null);
        response.setAvatar(commenter != null ? commenter.getAvatar() : null);
        response.setContent(comment.getContent());
        response.setCreatedAt(comment.getCreatedAt());
        return response;
    }

    /**
     * Get all comments for a video, ordered by created_at DESC.
     *
     * @param videoId video ID
     * @return list of CommentResponse with user info
     */
    public List<CommentResponse> getCommentsByVideo(Long videoId) {
        LambdaQueryWrapper<Comment> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Comment::getVideoId, videoId)
               // 因作者被封禁而隐藏的评论（hidden_by_ban=1）不对观众展示
               .ne(Comment::getHiddenByBan, 1)
               .orderByDesc(Comment::getCreatedAt);

        List<Comment> comments = commentMapper.selectList(wrapper);

        List<CommentResponse> responses = new ArrayList<>();
        for (Comment comment : comments) {
            User commenter = userMapper.selectById(comment.getUserId());

            CommentResponse resp = new CommentResponse();
            resp.setId(comment.getId());
            resp.setVideoId(comment.getVideoId());
            resp.setUserId(comment.getUserId());
            resp.setUsername(commenter != null ? commenter.getUsername() : null);
            resp.setAvatar(commenter != null ? commenter.getAvatar() : null);
            resp.setContent(comment.getContent());
            resp.setCreatedAt(comment.getCreatedAt());
            responses.add(resp);
        }
        return responses;
    }
}
