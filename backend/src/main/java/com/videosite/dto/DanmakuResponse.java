package com.videosite.dto;

import com.videosite.entity.Danmaku;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 弹幕响应，附带发送者信息。
 */
@Data
public class DanmakuResponse {

    private Long id;
    private Long videoId;
    private Long userId;
    private String content;
    private Integer timeOffset;
    private String type;
    private String color;
    private LocalDateTime createdAt;

    /** 发送者用户名 */
    private String username;

    /** 发送者头像 */
    private String avatar;

    /**
     * 由实体构造响应（不含用户信息，用户信息由 Service 填充）。
     */
    public static DanmakuResponse from(Danmaku danmaku) {
        DanmakuResponse resp = new DanmakuResponse();
        resp.setId(danmaku.getId());
        resp.setVideoId(danmaku.getVideoId());
        resp.setUserId(danmaku.getUserId());
        resp.setContent(danmaku.getContent());
        resp.setTimeOffset(danmaku.getTimeOffset());
        resp.setType(danmaku.getType());
        resp.setColor(danmaku.getColor());
        resp.setCreatedAt(danmaku.getCreatedAt());
        return resp;
    }
}
