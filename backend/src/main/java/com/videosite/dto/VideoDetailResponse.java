package com.videosite.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class VideoDetailResponse {
    private Long id;
    private String title;
    private String description;
    private String url;
    private String thumbnail;
    private Long uploaderId;
    private String uploaderName;
    private String uploaderAvatar;
    private Integer views;
    private Integer likes;
    private Integer duration;
    private Long fileSize;
    private Long collectionId;
    private String collectionName;
    private LocalDateTime createdAt;
}
