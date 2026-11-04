package com.videosite.dto;

import lombok.Data;

/**
 * 用户搜索结果（第十二章：用户搜索）。
 */
@Data
public class UserSearchResponse {

    private Long userId;

    private String username;

    private String avatar;

    private String bio;
}
