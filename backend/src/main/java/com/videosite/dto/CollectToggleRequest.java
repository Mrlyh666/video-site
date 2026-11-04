package com.videosite.dto;

import lombok.Data;

/**
 * 收藏切换请求。
 */
@Data
public class CollectToggleRequest {
    /** 目标收藏夹 ID，为 null 时使用默认收藏夹 */
    private Long groupId;
}
