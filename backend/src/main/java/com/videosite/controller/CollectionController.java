package com.videosite.controller;

import com.videosite.common.Result;
import com.videosite.dto.CollectionResponse;
import com.videosite.dto.CreateCollectionRequest;
import com.videosite.dto.UpdateCollectionRequest;
import com.videosite.dto.VideoListResponse;
import com.videosite.service.CollectionService;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 合集接口（第十六章）。合集管理 + 视频合集归属。
 * 读接口公开（合集对所有人可浏览），写接口需登录并校验归属。
 */
@RestController
@RequestMapping("/api/collections")
public class CollectionController {

    private final CollectionService collectionService;

    public CollectionController(CollectionService collectionService) {
        this.collectionService = collectionService;
    }

    /** 创建合集（需登录） */
    @PostMapping
    public Result<CollectionResponse> create(@Valid @RequestBody CreateCollectionRequest request) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(collectionService.createCollection(userId, request.getName(), request.getDescription()));
    }

    /** 编辑合集（需登录，校验归属；只改传入的字段） */
    @PutMapping("/{collectionId}")
    public Result<Void> update(@PathVariable Long collectionId,
                               @Valid @RequestBody UpdateCollectionRequest request) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        collectionService.updateCollection(userId, collectionId, request.getName(), request.getDescription());
        return Result.success();
    }

    /** 删除合集（需登录，校验归属） */
    @DeleteMapping("/{collectionId}")
    public Result<Void> delete(@PathVariable Long collectionId) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        collectionService.deleteCollection(userId, collectionId);
        return Result.success();
    }

    /** 列出我的合集（需登录，Upload.vue 下拉用） */
    @GetMapping("/mine")
    public Result<List<CollectionResponse>> mine() {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(collectionService.listCollections(userId));
    }

    /** 列出某UP主的合集（公开，UserProfile 合集Tab用） */
    @GetMapping("/users/{userId}")
    public Result<List<CollectionResponse>> byUser(@PathVariable Long userId) {
        return Result.success(collectionService.listCollections(userId));
    }

    /** 合集详情（公开） */
    @GetMapping("/{collectionId}")
    public Result<CollectionResponse> detail(@PathVariable Long collectionId) {
        return Result.success(collectionService.getCollectionDetail(collectionId));
    }

    /** 合集内视频列表（公开） */
    @GetMapping("/{collectionId}/videos")
    public Result<List<VideoListResponse>> videos(@PathVariable Long collectionId) {
        return Result.success(collectionService.getCollectionVideos(collectionId));
    }

    /** 查询某视频所属合集（公开，播放器页用） */
    @GetMapping("/video/{videoId}")
    public Result<CollectionResponse> videoCollection(@PathVariable Long videoId) {
        return Result.success(collectionService.getVideoCollection(videoId));
    }

    /** 把视频加入合集（需登录，校验归属） */
    @PostMapping("/videos/{videoId}")
    public Result<Void> addVideo(@PathVariable Long videoId, @RequestBody Map<String, Long> body) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        collectionService.addVideoToCollection(videoId, body.get("collectionId"), userId);
        return Result.success();
    }

    /** 移动视频到其他合集（需登录） */
    @PostMapping("/videos/{videoId}/move")
    public Result<Void> moveVideo(@PathVariable Long videoId, @RequestBody Map<String, Long> body) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        collectionService.changeVideoCollection(videoId, body.get("collectionId"), userId);
        return Result.success();
    }
}
