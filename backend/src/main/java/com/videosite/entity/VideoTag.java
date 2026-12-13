package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 视频标签实体，对应 video_tags 表。
 * 视频与标签是多对多关系：一个视频可以有多个标签，一个标签只属于一个视频；
 * 排序由 sort_order 决定，同一视频内唯一（唯一键 video_id + name）。
 */
@Data
@TableName("video_tags")
public class VideoTag {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 视频 ID，与 videos.id 关联 */
    private Long videoId;

    /** 标签名称（同一视频内唯一） */
    private String name;

    /** 展示顺序，同一视频内从 0 递增 */
    private Integer sortOrder;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
