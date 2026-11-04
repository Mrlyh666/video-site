package com.videosite.controller;

import com.videosite.common.Result;
import com.videosite.dto.UploadInitRequest;
import com.videosite.dto.UploadInitResponse;
import com.videosite.dto.UploadMergeRequest;
import com.videosite.dto.UploadVerifyResponse;
import com.videosite.dto.VideoUploadResponse;
import com.videosite.service.ChunkedUploadService;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/**
 * 分片上传接口（第十一章：分片上传 + 断点续传）。
 * 全部需登录。流程：init → verify → chunk（逐片）→ merge。
 */
@RestController
@RequestMapping("/api/upload")
public class UploadController {

    private final ChunkedUploadService chunkedUploadService;

    public UploadController(ChunkedUploadService chunkedUploadService) {
        this.chunkedUploadService = chunkedUploadService;
    }

    /**
     * 初始化上传任务：创建任务 + 秒传检查 + 返回 uploadId。
     */
    @PostMapping("/init")
    public Result<UploadInitResponse> init(@Valid @RequestBody UploadInitRequest request) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(chunkedUploadService.init(request, userId));
    }

    /**
     * 断点续传验证：返回已上传分片列表，前端据此跳过。
     */
    @GetMapping("/verify")
    public Result<UploadVerifyResponse> verify(@RequestParam String uploadId) {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(chunkedUploadService.verify(uploadId, userId));
    }

    /**
     * 上传单个分片。
     */
    @PostMapping("/chunk")
    public Result<Map<String, Boolean>> uploadChunk(
            @RequestParam String uploadId,
            @RequestParam Integer chunkIndex,
            @RequestParam("chunk") MultipartFile chunk
    ) throws IOException {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        chunkedUploadService.uploadChunk(uploadId, chunkIndex, chunk, userId);
        return Result.success(Map.of("success", true));
    }

    /**
     * 合并分片并入库：触发合并、缩略图生成、Video 落库。
     */
    @PostMapping("/merge")
    public Result<VideoUploadResponse> merge(@Valid @RequestBody UploadMergeRequest request) throws IOException {
        Long userId = (Long) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return Result.success(chunkedUploadService.merge(request, userId));
    }
}
