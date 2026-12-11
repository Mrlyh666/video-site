package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审核规则库（第二十六章 AI 审核辅助）。
 * <p>
 * 规则正文会被向量检索命中后注入 AI 提示词，AI 只给出提示，不改变审核状态流转。
 */
@Data
@TableName("audit_rules")
public class AuditRule {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title; // 规则短名，如"标题与内容不符"

    private String content; // 规则正文（喂给模型的原文）

    private String category; // 分类，默认 general

    private Integer enabled; // 是否参与检索 0停用 1启用

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}