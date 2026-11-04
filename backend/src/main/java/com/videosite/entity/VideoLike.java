package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 点赞实体，对应 video_likes 表。
 * 一条记录代表一次点赞，唯一约束 (video_id, user_id) 防止重复点赞。
 */
@Data
@TableName("video_likes")
public class VideoLike {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long videoId;

    private Long userId;

    private LocalDateTime createdAt;
}
