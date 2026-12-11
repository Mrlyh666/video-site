package com.videosite.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 上传页「AI 建议」请求：标题必填，简介可选。
 * 只用于生成建议，不落库；真正的落库发生在分片上传 merge 之后的元数据流程。
 */
@Data
public class AiSuggestRequest {

    @NotBlank(message = "标题不能为空")
    @Size(max = 100, message = "标题最多100字符")
    private String title;

    @Size(max = 2000, message = "简介最多2000字符")
    private String description;
}