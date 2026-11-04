package com.videosite.dto;

import lombok.Data;

/**
 * 粉丝/关注列表项响应，附带该用户的粉丝数与关注数（批量统计避免 N+1）。
 */
@Data
public class FollowerListResponse {
    private Long userId;
    private String username;
    private String avatar;
    /** 该用户的粉丝数 */
    private Long fansCount;
    /** 该用户的关注数 */
    private Long followeeCount;
}
