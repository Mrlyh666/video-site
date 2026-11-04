package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 关注实体，对应 follows 表。
 * follower_id（粉丝，关注发起方）关注 followee_id（被关注者）。
 */
@Data
@TableName("follows")
public class Follow {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 粉丝 ID（关注发起方） */
    private Long followerId;

    /** 被关注者 ID */
    private Long followeeId;

    private LocalDateTime createdAt;
}
