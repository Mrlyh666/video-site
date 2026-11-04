package com.videosite.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 创建合集请求。
 */
@Data
public class CreateCollectionRequest {

    @NotBlank(message = "合集名称不能为空")
    @Size(max = 100, message = "合集名称最多100字符")
    private String name;

    /** 合集描述（可选） */
    @Size(max = 2000, message = "合集描述最多2000字符")
    private String description;
}
