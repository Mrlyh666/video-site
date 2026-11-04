package com.videosite.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 合集响应。用于合集列表、合集详情。
 */
@Data
public class CollectionResponse {
    private Long id;
    private Long userId;
    private String uploaderName;
    private String name;
    private String description;
    private String coverThumbnail;
    private Integer videoCount;
    private LocalDateTime createdAt;
}
