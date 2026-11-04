package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 收藏关系实体，对应 video_collects 表。
 * 记录用户将某视频收藏到某收藏夹，唯一约束防重复收藏。
 */
@Data
@TableName("video_collects")
public class VideoCollect {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long videoId;

    private Long userId;

    private Long collectGroupId;

    private LocalDateTime createdAt;
}
