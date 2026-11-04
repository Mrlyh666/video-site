package com.videosite.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 收藏夹响应。
 */
@Data
public class CollectGroupResponse {
    private Long id;
    private Long userId;
    private String name;
    private LocalDateTime createdAt;
    /** 该收藏夹内的视频数量 */
    private Integer videoCount;
    /** 当前用户是否已将指定视频收藏到此夹（视频页展示用，可为 null） */
    private Boolean hasCollected;
}
