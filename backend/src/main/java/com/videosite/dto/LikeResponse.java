package com.videosite.dto;

import lombok.Data;

/**
 * 点赞状态响应。
 */
@Data
public class LikeResponse {
    /** 当前用户是否已点赞 */
    private boolean liked;
    /** 视频总点赞数 */
    private Integer likes;
}
