package com.videosite.dto;

import lombok.Data;

/**
 * 下架视频请求。
 */
@Data
public class HideVideoRequest {

    /** 下架原因（可选，最多255字符；为空时通知使用默认文案） */
    private String reason;
}
