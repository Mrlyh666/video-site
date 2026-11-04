package com.videosite.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 发送弹幕请求。
 */
@Data
public class DanmakuRequest {

    /** 视频 ID */
    @NotNull(message = "视频ID不能为空")
    private Long videoId;

    /** 弹幕内容 */
    @NotBlank(message = "弹幕内容不能为空")
    @Size(max = 500, message = "弹幕内容最多500字符")
    private String content;

    /** 弹幕时间偏移（毫秒），0 表示立即发送 */
    @Min(value = 0, message = "时间偏移不能为负")
    private Integer timeOffset;

    /** 弹幕类型：scroll/top/bottom，默认 scroll */
    private String type;

    /** 弹幕颜色，默认 #ffffff */
    private String color;
}
