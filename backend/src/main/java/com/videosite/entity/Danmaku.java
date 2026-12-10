package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 弹幕实体，对应 danmaku 表。
 * 弹幕在视频播放到指定时间点（time_offset）时叠加显示。
 */
@Data
@TableName("danmaku")
public class Danmaku {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属视频 ID */
    private Long videoId;

    /** 发送用户 ID */
    private Long userId;

    /** 弹幕内容 */
    private String content;

    /** 弹幕在视频中的时间偏移（毫秒） */
    private Integer timeOffset;

    /** 弹幕类型：scroll 滚动 / top 顶部 / bottom 底部 */
    private String type;

    /** 弹幕颜色，十六进制，如 #ffffff */
    private String color;

    private LocalDateTime createdAt;

    /** 是否因作者被封禁而隐藏：0/null=可见，1=隐藏（解封后自动恢复，不删数据） */
    private Integer hiddenByBan;
}
