package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("comments")
public class Comment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long videoId;

    private Long userId;

    private String content;

    private LocalDateTime createdAt;

    /** 是否因作者被封禁而隐藏：0/null=可见，1=隐藏（解封后自动恢复，不删数据） */
    private Integer hiddenByBan;
}
