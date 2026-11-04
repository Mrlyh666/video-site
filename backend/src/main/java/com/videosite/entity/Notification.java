package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 通知实体，对应 notifications 表。
 * 点赞/收藏/关注/评论等行为触发，存库供离线后查看，在线时经 WebSocket 实时推送（第十三章）。
 */
@Data
@TableName("notifications")
public class Notification {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 接收者 ID */
    private Long receiverId;

    /** 触发行为者 ID */
    private Long actorId;

    /** 通知类型：like / collect / follow / comment */
    private String type;

    /** 关联视频 ID（follow 类型可空） */
    private Long videoId;

    /** 通知摘要文本 */
    private String content;

    /** 是否已读 0未读1已读 */
    private Integer isRead;

    private LocalDateTime createdAt;
}
