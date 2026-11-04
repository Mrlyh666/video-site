package com.videosite.dto;

import lombok.Data;

/**
 * 关注状态响应。
 */
@Data
public class FollowStatusResponse {
    /** 当前用户是否已关注该用户 */
    private boolean following;
    /** 该用户的粉丝数 */
    private Long fansCount;
    /** 该用户的关注数 */
    private Long followeeCount;
}
