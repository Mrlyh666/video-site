package com.videosite.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ConversationResponse {

    private Long otherUserId;

    private String otherUserName;

    private String otherUserAvatar;

    private String lastMessageContent;

    private LocalDateTime lastMessageTime;

    private Integer unreadCount;

    /** 对方是否在线（基于 WebSocket 连接状态） */
    private Boolean online;
}
