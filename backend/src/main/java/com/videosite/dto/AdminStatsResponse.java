package com.videosite.dto;

import com.videosite.entity.User;
import com.videosite.entity.Video;
import lombok.Data;

import java.util.List;

@Data
public class AdminStatsResponse {
    private Long totalUsers;
    private Long totalVideos;
    private Long totalComments;
    private Long totalViews;
    private Long totalDanmaku;
    private Long totalFollows;
    private Long bannedUsers;
    private List<Video> recentVideos;
    private List<User> recentUsers;
}
