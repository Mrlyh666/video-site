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
    // 审核/下架状态：非 APPROVED 或已下架时前端显示提示并隐藏播放器
    private String reviewStatus;
    private String reviewReason;
    private Integer isHidden;
    private String hideReason;
    // ch29：可见性 PUBLIC 公开 / PRIVATE 仅作者可见
    private String visibility;
}
