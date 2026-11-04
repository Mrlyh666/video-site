package com.videosite.dto;

import lombok.Data;

import java.util.List;

/**
 * 断点续传验证响应。
 * 返回该上传任务是否已完成、以及已上传的分片索引列表，前端据此跳过已传分片。
 */
@Data
public class UploadVerifyResponse {

    /** 是否已完成（秒传命中或全部分片已合并） */
    private boolean uploaded;

    /** 已完成时对应的视频 ID（秒传命中时直接返回该视频） */
    private Long videoId;

    /** 未完成时，已上传的分片索引列表（0-based） */
    private List<Integer> uploadedChunks;
}
