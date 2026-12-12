package com.videosite.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 编辑合集请求（ch16 补：合集建好后原本无法修改名称/简介）。
 * 两个字段都可选：只传要改的那个；description 传空串表示清空简介。
 */
@Data
public class UpdateCollectionRequest {

    @Size(max = 100, message = "合集名称最多100字符")
    private String name;

    @Size(max = 2000, message = "合集描述最多2000字符")
    private String description;
}
