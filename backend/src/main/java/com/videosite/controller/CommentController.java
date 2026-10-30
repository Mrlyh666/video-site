package com.videosite.controller;

import com.videosite.common.Result;
import com.videosite.dto.CommentRequest;
import com.videosite.dto.CommentResponse;
import com.videosite.service.CommentService;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/comments")
public class CommentController {

    private final CommentService commentService;

    public CommentController(CommentService commentService) {
        this.commentService = commentService;
    }

    @PostMapping
    public Result<CommentResponse> addComment(@RequestBody @Valid CommentRequest request) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        CommentResponse response = commentService.addComment(request, userId);
        return Result.success(response);
    }

    @GetMapping("/video/{videoId}")
    public Result<List<CommentResponse>> getCommentsByVideo(@PathVariable Long videoId) {
        return Result.success(commentService.getCommentsByVideo(videoId));
    }
}
