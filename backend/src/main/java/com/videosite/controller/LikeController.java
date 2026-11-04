package com.videosite.controller;

import com.videosite.common.Result;
import com.videosite.dto.LikeResponse;
import com.videosite.service.LikeService;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 点赞接口。切换与查询当前用户点赞状态。
 */
@RestController
@RequestMapping("/api/likes")
public class LikeController {

    private final LikeService likeService;

    public LikeController(LikeService likeService) {
        this.likeService = likeService;
    }

    /**
     * 切换视频点赞状态（点赞/取消点赞）。
     */
    @PostMapping("/{videoId}/toggle")
    public Result<LikeResponse> toggle(@PathVariable Long videoId) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(likeService.toggleLike(videoId, userId));
    }

    /**
     * 查询当前用户对视频的点赞状态。
     */
    @GetMapping("/{videoId}")
    public Result<LikeResponse> status(@PathVariable Long videoId) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(likeService.getLikeStatus(videoId, userId));
    }
}
