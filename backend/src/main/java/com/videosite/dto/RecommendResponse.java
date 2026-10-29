package com.videosite.dto;

import lombok.Data;
import java.util.List;

@Data
public class RecommendResponse {
    private List<VideoListResponse> hotVideos;    // 热门推荐（按播放量 DESC）
    private List<VideoListResponse> latestVideos;  // 最新推荐（按时间 DESC）
}
