package com.videosite.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 通知列表项响应 DTO（第十三章消息通知）。
 * 附带触发行为者的用户名/头像，便于前端直接渲染。
 */
@Data
public class NotificationResponse {

    private Long id;

    private Long receiverId;

    private Long actorId;

    private String type;

    private Long videoId;

    private String content;

    private Integer isRead;

    private LocalDateTime createdAt;

    /** 触发行为者用户名 */
    private String actorUsername;

    /** 触发行为者头像 */
    private String actorAvatar;
}
