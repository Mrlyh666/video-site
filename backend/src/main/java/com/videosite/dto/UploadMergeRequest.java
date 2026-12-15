package com.videosite.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 合并分片请求。
 * 所有分片上传完成后调用，触发后端按序合并、生成缩略图、落库。
 */
@Data
public class UploadMergeRequest {

    /** 上传任务标识，init 时返回 */
    @NotBlank(message = "uploadId不能为空")
    private String uploadId;

    /** 文件 MD5，用于合并后完整性校验 */
    @NotBlank(message = "文件MD5不能为空")
    private String fileMd5;

    /**
     * ch27：合并时再次提交的标签（可空）。
    * 为空时用 init 阶段存在 video_uploads.tags 里的那份——断点续传/刷新页面后仍能带上标签。
    */
    private java.util.List<String> tags;

    /**
     * ch29：合并时再次提交的可见性（可空）：PUBLIC 公开 / PRIVATE 仅作者可见。
     * 为空时用 init 阶段存在 video_uploads.visibility 里的那份；非法值回落 PUBLIC，不报 400。
     */
    private String visibility;
}
