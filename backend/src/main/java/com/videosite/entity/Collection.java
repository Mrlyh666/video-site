package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 视频合集实体，对应 collections 表。
 * 每个 UP 主可创建多个合集，用于分类整理自己上传的视频。
 * 合集对所有人公开可浏览，仅拥有者可向其中添加视频。
 */
@Data
@TableName("collections")
public class Collection {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 合集拥有者（UP主）ID */
    private Long userId;

    private String name;

    private String description;

    private LocalDateTime createdAt;
}
