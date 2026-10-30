package com.videosite.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class CommentResponse {

    private Long id;

    private Long videoId;

    private Long userId;

    private String username;

    private String avatar;

    private String content;

    private LocalDateTime createdAt;
}
