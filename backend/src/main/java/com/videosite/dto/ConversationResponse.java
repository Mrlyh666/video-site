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
}
