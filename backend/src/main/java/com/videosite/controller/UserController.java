package com.videosite.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.Result;
import com.videosite.dto.UserProfileRequest;
import com.videosite.dto.UserSearchResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.entity.User;
import com.videosite.service.UserService;
import com.videosite.service.VideoService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;
    private final VideoService videoService;

    public UserController(UserService userService, VideoService videoService) {
        this.userService = userService;
        this.videoService = videoService;
    }

    @GetMapping("/{id}")
    public Result<User> getUserById(@PathVariable Long id) {
        User user = userService.getUserById(id);
        if (user == null) {
            return Result.error("用户不存在");
        }
        user.setPassword(null);
        return Result.success(user);
    }

    /**
     * 按用户名搜索用户（第十二章：用户搜索）。
     * 路径 /search 为字面量，优先级高于 /{id}，不会被 id 路径变量吞掉。
     */
    @GetMapping("/search")
    public Result<Page<UserSearchResponse>> search(
            @RequestParam String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        if (keyword.trim().length() > 100) {
            return Result.error(400, "搜索关键词过长，最多100字符");
        }
        return Result.success(userService.searchUsers(keyword, pageNum, pageSize));
    }

    @GetMapping("/{id}/videos")
    public Result<Page<VideoListResponse>> getUserVideos(
            @PathVariable Long id,
            @RequestParam(required = false) String visibility,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        // 传当前登录者：作者看自己的主页时能一并看到待审核/已驳回/已下架的视频
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        Long viewerId = (authentication != null && authentication.getPrincipal() instanceof Long userId)
                ? userId : null;
        return Result.success(videoService.getVideosByUploaderId(id, viewerId, visibility, pageNum, pageSize));
    }

    @PutMapping("/profile")
    public Result<Void> updateProfile(@RequestBody @Valid UserProfileRequest request) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        userService.updateProfile(userId, request);
        return Result.success();
    }

    @PostMapping("/avatar")
    public Result<String> uploadAvatar(@RequestParam("file") MultipartFile file) throws IOException {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        String avatarUrl = userService.uploadAvatar(userId, file);
        return Result.success(avatarUrl);
    }

    /**
     * 删除用户及其所有关联数据。
     */
    @DeleteMapping("/{id}")
    public Result<Void> deleteUser(@PathVariable Long id) {
        Long currentUserId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        userService.deleteUser(id);
        return Result.success();
    }
}
