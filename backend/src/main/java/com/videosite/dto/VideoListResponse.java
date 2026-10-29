package com.videosite.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class VideoListResponse {
    private Long id;
    private String title;
    private String description;
    private String thumbnail;
    private Long uploaderId;
    private String uploaderName;
    private String uploaderAvatar;
    private Integer views;
    private Integer likes;
    private Integer duration;
    private LocalDateTime createdAt;
}
