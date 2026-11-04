package com.videosite.controller;

import com.videosite.common.Result;
import com.videosite.dto.CollectGroupResponse;
import com.videosite.dto.CollectToggleRequest;
import com.videosite.dto.VideoListResponse;
import com.videosite.service.CollectService;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 收藏接口。收藏夹管理 + 视频收藏切换。
 */
@RestController
@RequestMapping("/api/collects")
public class CollectController {

    private final CollectService collectService;

    public CollectController(CollectService collectService) {
        this.collectService = collectService;
    }

    /**
     * 切换视频收藏状态（到指定收藏夹，未指定则用默认夹）。
     */
    @PostMapping("/{videoId}/toggle")
    public Result<Map<String, Boolean>> toggle(@PathVariable Long videoId,
                                               @RequestBody(required = false) CollectToggleRequest request) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        Long groupId = request != null ? request.getGroupId() : null;
        boolean collected = collectService.toggleCollect(videoId, userId, groupId);
        return Result.success(Map.of("collected", collected));
    }

    /**
     * 查询当前用户是否已收藏某视频。
     */
    @GetMapping("/{videoId}")
    public Result<Map<String, Boolean>> collected(@PathVariable Long videoId) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(Map.of("collected", collectService.isCollected(videoId, userId)));
    }

    /**
     * 列出当前用户的收藏夹（含视频数）。
     */
    @GetMapping("/groups")
    public Result<List<CollectGroupResponse>> groups() {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(collectService.listGroups(userId));
    }

    /**
     * 视频页展示用：列出收藏夹并标记该视频是否已收藏到各夹。
     */
    @GetMapping("/groups/for-video/{videoId}")
    public Result<List<CollectGroupResponse>> groupsForVideo(@PathVariable Long videoId) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(collectService.getCollectGroupsForVideo(userId, videoId));
    }

    /**
     * 创建收藏夹。
     */
    @PostMapping("/groups")
    public Result<CollectGroupResponse> createGroup(@RequestBody Map<String, String> body) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(collectService.createGroup(userId, body.get("name")));
    }

    /**
     * 删除收藏夹。
     */
    @DeleteMapping("/groups/{groupId}")
    public Result<Void> deleteGroup(@PathVariable Long groupId) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        collectService.deleteGroup(userId, groupId);
        return Result.success();
    }

    /**
     * 获取收藏夹内的视频列表。
     */
    @GetMapping("/group/{groupId}/videos")
    public Result<List<VideoListResponse>> groupVideos(@PathVariable Long groupId) {
        return Result.success(collectService.getGroupVideos(groupId));
    }

    /**
     * 查看指定用户的收藏夹列表（个人主页收藏 Tab 用，公开）。
     */
    @GetMapping("/users/{userId}/groups")
    public Result<List<CollectGroupResponse>> groupsByUser(@PathVariable Long userId) {
        return Result.success(collectService.listGroups(userId));
    }
}
