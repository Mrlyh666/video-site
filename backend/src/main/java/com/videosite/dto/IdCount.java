package com.videosite.dto;

import lombok.Data;

/**
 * ID-计数 投影，用于 GROUP BY 批量统计（如粉丝数、关注数）。
 */
@Data
public class IdCount {
    private Long id;
    private Long count;
}
