package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("videos")
public class Video {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;

    private String description;

    private String filename;

    private String url;

    private String thumbnail;

    private Long uploaderId;

    private Integer views;

    private Integer likes;

    private Integer duration;

    private Long fileSize;

    @TableLogic
    private Integer isDeleted; // 0=未删除 1=已删除（用户撤下，不可恢复）

    private Integer isHidden; // 0=可见 1=已下架（管理员操作，可恢复）

    private String hideReason; // 下架原因（管理员操作，上架后清空）

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableField(exist = false)
    private com.videosite.entity.User uploader;
}
