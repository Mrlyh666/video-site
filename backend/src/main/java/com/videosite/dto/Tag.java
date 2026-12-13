package com.videosite.dto;

import lombok.Data;

/**
 * 首页标签栏的一项（ch27）。
 * <p>
 * 默认标签（最新 / 最多播放）只带 {@code sortBy}；视频标签只有 {@code name}。
 * 首页点标签时：有 {@code sortBy} 就换排序，否则按标签名筛选视频列表。
 */
@Data
public class Tag {

    private String name;

    /** 排序方式（latest / views / likes / hot / duration / random），默认标签才有 */
    private String sortBy;
}
