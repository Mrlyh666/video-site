package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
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

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableField(exist = false)
    private com.videosite.entity.User uploader;
}
