package com.videosite.controller;

import com.videosite.common.Result;
import com.videosite.dto.FollowStatusResponse;
import com.videosite.dto.FollowerListResponse;
import com.videosite.service.FollowService;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 关注接口。关注/取关切换 + 粉丝/关注列表。
 * 列表接口公开，状态接口对匿名用户返回 following=false。
 */
@RestController
@RequestMapping("/api/follows")
public class FollowController {

    private final FollowService followService;

    public FollowController(FollowService followService) {
        this.followService = followService;
    }

    /**
     * 切换关注状态（关注/取关）。
     */
    @PostMapping("/{userId}/toggle")
    public Result<Boolean> toggle(@PathVariable Long userId) {
        Long currentUserId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        boolean following = followService.toggleFollow(userId, currentUserId);
        return Result.success(following);
    }

    /**
     * 查询当前用户对目标用户的关注状态及双方计数。
     */
    @GetMapping("/{userId}")
    public Result<FollowStatusResponse> status(@PathVariable Long userId) {
        Long currentUserId = currentUserIdOrNull();
        return Result.success(followService.getFollowStatus(userId, currentUserId));
    }

    /**
     * 获取某用户的粉丝列表。
     */
    @GetMapping("/{userId}/followers")
    public Result<List<FollowerListResponse>> followers(@PathVariable Long userId) {
        return Result.success(followService.getFollowers(userId));
    }

    /**
     * 获取某用户的关注列表。
     */
    @GetMapping("/{userId}/following")
    public Result<List<FollowerListResponse>> following(@PathVariable Long userId) {
        return Result.success(followService.getFollowing(userId));
    }

    /**
     * 安全获取当前用户 ID，未登录返回 null。
     */
    private Long currentUserIdOrNull() {
        try {
            Object principal = SecurityContextHolder.getContext().getAuthentication().getPrincipal();
            return principal instanceof Long ? (Long) principal : null;
        } catch (Exception e) {
            return null;
        }
    }
}
