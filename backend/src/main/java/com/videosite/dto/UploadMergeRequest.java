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
}
