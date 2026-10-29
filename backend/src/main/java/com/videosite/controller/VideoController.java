package com.videosite.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.videosite.common.Result;
import com.videosite.dto.RecommendResponse;
import com.videosite.dto.VideoDetailResponse;
import com.videosite.dto.VideoListResponse;
import com.videosite.dto.VideoUploadResponse;
import com.videosite.service.VideoService;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@RequestMapping("/api/videos")
public class VideoController {

    private final VideoService videoService;

    public VideoController(VideoService videoService) {
        this.videoService = videoService;
    }

    @PostMapping("/upload")
    public Result<VideoUploadResponse> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam("title") String title,
            @RequestParam(value = "description", required = false) String description
    ) throws IOException {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        VideoUploadResponse response = videoService.uploadVideo(file, title, description, userId);
        return Result.success(response);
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
}
