package com.videosite.dto;

import lombok.Data;

import java.util.List;

/**
 * 管理员批量审核请求。
 */
@Data
public class VideoBatchReviewRequest {

    /** 要审核的视频 ID 列表（只处理其中仍是待审核状态的） */
    private List<Long> videoIds;
}