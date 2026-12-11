package com.videosite.dto;

import lombok.Data;

/**
 * 新增 / 编辑审核规则请求（第二十六章 AI 审核辅助）。
 * <p>
 * 字段校验在 {@code AuditRuleService} 内做（与项目其它 service 的风格一致，不用 Bean Validation）。
 * 规则正文会被向量检索命中后注入 AI 提示词。
 */
@Data
public class AuditRuleRequest {

    /** 规则短名，如"标题与内容不符" */
    private String title;

    /** 规则正文（喂给模型的原文） */
    private String content;

    /** 分类，缺省 general */
    private String category;
}