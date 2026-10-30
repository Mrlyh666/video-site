package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.videosite.dto.CommentRequest;
import com.videosite.dto.CommentResponse;
import com.videosite.entity.Comment;
import com.videosite.entity.User;
import com.videosite.mapper.CommentMapper;
import com.videosite.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class CommentService {

    private final CommentMapper commentMapper;
    private final UserMapper userMapper;

    public CommentService(CommentMapper commentMapper, UserMapper userMapper) {
        this.commentMapper = commentMapper;
        this.userMapper = userMapper;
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
        Comment comment = new Comment();
        comment.setVideoId(request.getVideoId());
        comment.setUserId(userId);
        comment.setContent(request.getContent());

        int rows = commentMapper.insert(comment);
        if (rows == 0) {
            throw new IllegalArgumentException("视频不存在");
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
