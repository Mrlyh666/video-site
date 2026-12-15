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
    private String hiddenBy; // 下架来源：ADMIN 管理员手动下架 / BAN 因作者被封禁自动下架（解封后自动恢复）

    private String reviewStatus; // 审核状态：PENDING 待审核 / APPROVED 已通过 / REJECTED 已驳回

    private String reviewReason; // 驳回原因（管理员操作，重新上传前一直保留）

    private Long reviewerId; // 审核人（管理员）ID，留存审核痕迹

    private LocalDateTime reviewedAt; // 审核时间

    private String reviewHint; // AI 审核提示（JSON，旁挂字段，不参与审核状态流转）

    private String visibility; // 可见性：PUBLIC 公开 / PRIVATE 仅作者可见（ch29 私密视频）

    @TableField(exist = false)
    private String reviewerName; // 审核人用户名（仅管理端列表回显，不落库）

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableField(exist = false)
    private com.videosite.entity.User uploader;
}
