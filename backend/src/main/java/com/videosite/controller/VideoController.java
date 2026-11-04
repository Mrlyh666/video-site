package com.videosite.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.Result;
import com.videosite.dto.RecommendResponse;
import com.videosite.dto.VideoDetailResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.service.VideoService;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/videos")
public class VideoController {

    private final VideoService videoService;

    public VideoController(VideoService videoService) {
        this.videoService = videoService;
    }

    @GetMapping
    public Result<Page<VideoListResponse>> list(
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize,
            @RequestParam(value = "sortBy", defaultValue = "latest") String sortBy
    ) {
        Page<VideoListResponse> page = videoService.getVideoList(pageNum, pageSize, sortBy);
        return Result.success(page);
    }

    @GetMapping("/search")
    public Result<Page<VideoListResponse>> search(
            @RequestParam String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize
    ) {
        if (keyword.trim().length() > 100) {
            return Result.error("搜索关键词过长，最多100字符");
        }
        return Result.success(videoService.searchVideos(keyword, pageNum, pageSize));
    }

    @GetMapping("/recommendations")
    public Result<RecommendResponse> recommendations() {
        return Result.success(videoService.getRecommendations());
    }

    @GetMapping("/{id}")
    public Result<VideoDetailResponse> detail(@PathVariable Long id) {
        VideoDetailResponse detail = videoService.getVideoDetail(id);
        if (detail == null) {
            return Result.error("视频不存在");
        }
        return Result.success(detail);
    }

    @GetMapping("/{id}/stream")
    public ResponseEntity<Resource> stream(@PathVariable Long id) {
        Resource resource = videoService.getVideoStreamResource(id);
        if (resource == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("video/mp4"))
                .body(resource);
    }

    /**
     * 撤下视频（软删除）。仅上传者本人可操作。
     *
     * @param id 视频 ID
     * @return Result<Void>，成功返回 200，失败返回错误信息
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        videoService.deleteVideo(id, userId);
        return Result.success();
    }
}
