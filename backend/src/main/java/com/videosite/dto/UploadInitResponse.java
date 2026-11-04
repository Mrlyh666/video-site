package com.videosite.dto;

import lombok.Data;

import java.util.List;

/**
 * 初始化分片上传响应。
 * 包含 uploadId；若秒传命中则 uploaded=true 并返回 videoId；否则返回已上传分片列表供断点续传跳过。
 */
@Data
public class UploadInitResponse {

    /** 上传任务标识 */
    private String uploadId;

    /** 是否已秒传命中（无需上传） */
    private boolean uploaded;

    /** 秒传命中时对应的视频 ID */
    private Long videoId;

    /** 未秒传时，已上传的分片索引列表（0-based），前端据此跳过 */
    private List<Integer> uploadedChunks;
}
