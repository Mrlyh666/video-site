package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 视频合集关系实体，对应 video_collections 表。
 * 单归属：一个视频只属于一个合集（uk_video 唯一约束）。
 */
@Data
@TableName("video_collections")
public class VideoCollection {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long videoId;

    private Long collectionId;

    private LocalDateTime createdAt;
}
