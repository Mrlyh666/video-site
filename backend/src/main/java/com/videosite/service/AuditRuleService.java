package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.videosite.dto.AuditRuleRequest;
import com.videosite.entity.AuditRule;
import com.videosite.mapper.AuditRuleMapper;
import com.videosite.service.ai.AiAuditService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/**
 * 审核规则库维护（第二十六章 AI 审核辅助）。
 * <p>
 * 规则是 AI 提示词的知识来源：{@code enabled=1} 的规则参与向量检索（{@link AiAuditService}），
 * 命中后把编号与正文注入 prompt。本服务只维护规则本身，不参与任何审核状态流转。
 * <p>
 * 契约：
 * <ul>
 *   <li><b>启用上限 30 条</b>：新增（默认启用）与"停用 → 启用"都要检查，超过抛
 *       {@link IllegalArgumentException}（中文消息由 {@code GlobalExceptionHandler} 转成业务错误，
 *       不是 500 堆栈）。停用方向不设限。</li>
 *   <li><b>任何增删改都必须清规则向量缓存</b>：{@link AiAuditService#invalidateRuleCache()}，
 *       否则 AI 路径最长 1 小时内仍用旧规则。值没变的开关操作不算变更，不清缓存。</li>
 *   <li><b>改规则必须让 {@code updated_at} 前进</b>：{@link AiAuditService} 的 rulesVersion 由
 *       {@code 启用数:最大id:最大updated_at} 组成，是 AI 防重复计算的去重键。所以编辑 / 开关一律走
 *       {@link LambdaUpdateWrapper} 只 set 业务列，<b>不能</b> {@code updateById(整行实体)}——实体里带着
 *       旧的 {@code created_at/updated_at}，会被显式写回，MySQL 的 {@code ON UPDATE CURRENT_TIMESTAMP}
 *       就不触发，updated_at 永不前进，编辑规则后「重新分析」会被当成没变化跳过。</li>
 *   <li><b>字段长度与表定义对齐</b>（防 Task 6 规则页 allow-create 打穿 DB）：title ≤ 100、
 *       content ≤ 2000、category ≤ 32。</li>
 *   <li><b>规则不存在</b>：update / setEnabled / delete 抛 {@link IllegalArgumentException}("规则不存在")。</li>
 * </ul>
 */
@Service
public class AuditRuleService {

    /** 参与检索的启用规则上限（与 {@link AiAuditService} 的检索上限一致，多出来的本来也不会用上）。 */
    static final int MAX_ENABLED_RULES = 30;

    /** 与 {@code audit_rules.title VARCHAR(100)} 对齐 */
    static final int MAX_TITLE_LENGTH = 100;
    /** 与 {@code audit_rules.category VARCHAR(32)} 对齐 */
    static final int MAX_CATEGORY_LENGTH = 32;
    /** B 方案规则正文只取 300 字注入 prompt，这里留足余量但不允许无限大 */
    static final int MAX_CONTENT_LENGTH = 2000;

    private static final String DEFAULT_CATEGORY = "general";

    private final AuditRuleMapper auditRuleMapper;
    private final AiAuditService aiAuditService;

    public AuditRuleService(AuditRuleMapper auditRuleMapper, AiAuditService aiAuditService) {
        this.auditRuleMapper = auditRuleMapper;
        this.aiAuditService = aiAuditService;
    }

    /** 全部规则（含已停用），按 id 升序——与 AI 检索的规则顺序一致，方便对照。 */
    public List<AuditRule> list() {
        List<AuditRule> rules = auditRuleMapper.selectList(
                Wrappers.<AuditRule>lambdaQuery().orderByAsc(AuditRule::getId));
        return rules == null ? List.of() : rules;
    }

    /**
     * 新增规则，默认启用。
     *
     * @throws IllegalArgumentException 标题/正文空白或超长、分类超长，或启用规则已达 30 条
     */
    public AuditRule create(AuditRuleRequest request) {
        String title = requireText(request == null ? null : request.getTitle(), "标题", MAX_TITLE_LENGTH);
        String content = requireText(request == null ? null : request.getContent(), "正文", MAX_CONTENT_LENGTH);
        String category = categoryOrDefault(request == null ? null : request.getCategory());
        checkEnabledLimit();

        AuditRule rule = new AuditRule();
        rule.setTitle(title);
        rule.setContent(content);
        rule.setCategory(category);
        rule.setEnabled(1);
        auditRuleMapper.insert(rule);
        aiAuditService.invalidateRuleCache();
        return rule;
    }

    /**
     * 全量编辑标题 / 正文 / 分类（不动启用状态，因此不会突破 30 条上限）。
     * <p>
     * 用 update wrapper 只 set 这三列，让 MySQL 的 {@code ON UPDATE} 推进 {@code updated_at}，
     * 否则 AI 的 rulesVersion 不变、编辑后的「重新分析」会被去重跳过。
     *
     * @throws IllegalArgumentException 规则不存在，或标题/正文空白、字段超长
     */
    public AuditRule update(Long id, AuditRuleRequest request) {
        AuditRule rule = requireRule(id);
        String title = requireText(request == null ? null : request.getTitle(), "标题", MAX_TITLE_LENGTH);
        String content = requireText(request == null ? null : request.getContent(), "正文", MAX_CONTENT_LENGTH);
        String category = categoryOrDefault(request == null ? null : request.getCategory());

        auditRuleMapper.update(null, new LambdaUpdateWrapper<AuditRule>()
                .set(AuditRule::getTitle, title)
                .set(AuditRule::getContent, content)
                .set(AuditRule::getCategory, category)
                .eq(AuditRule::getId, id));
        aiAuditService.invalidateRuleCache();

        rule.setTitle(title);
        rule.setContent(content);
        rule.setCategory(category);
        return rule;
    }

    /**
     * 启用 / 停用规则。启用方向受 30 条上限约束；值没变时直接返回，不写库也不清缓存。
     * <p>
     * 同样只 set {@code enabled} 一列，保证 {@code updated_at} 由 MySQL 推进。
     *
     * @throws IllegalArgumentException 规则不存在，或启用后超过 30 条
     */
    public AuditRule setEnabled(Long id, boolean enabled) {
        AuditRule rule = requireRule(id);
        int target = enabled ? 1 : 0;
        if (Objects.equals(rule.getEnabled(), target)) {
            return rule;
        }
        if (target == 1) {
            checkEnabledLimit();
        }

        auditRuleMapper.update(null, new LambdaUpdateWrapper<AuditRule>()
                .set(AuditRule::getEnabled, target)
                .eq(AuditRule::getId, id));
        aiAuditService.invalidateRuleCache();

        rule.setEnabled(target);
        return rule;
    }

    /**
     * 删除规则。
     *
     * @throws IllegalArgumentException 规则不存在（业务错误，不是 500 堆栈）
     */
    public void delete(Long id) {
        AuditRule rule = requireRule(id);
        auditRuleMapper.deleteById(rule.getId());
        aiAuditService.invalidateRuleCache();
    }

    // ===== 校验与工具 =====

    private AuditRule requireRule(Long id) {
        AuditRule rule = id == null ? null : auditRuleMapper.selectById(id);
        if (rule == null) {
            throw new IllegalArgumentException("规则不存在");
        }
        return rule;
    }

    /** 当前启用规则数（条件必须是 {@code enabled=1}）；mock / 空库返回 null 时按 0 处理。 */
    private long countEnabled() {
        Long count = auditRuleMapper.selectCount(
                Wrappers.<AuditRule>lambdaQuery().eq(AuditRule::getEnabled, 1));
        return count == null ? 0 : count;
    }

    private void checkEnabledLimit() {
        long enabledCount = countEnabled();
        if (enabledCount >= MAX_ENABLED_RULES) {
            throw new IllegalArgumentException("启用规则不能超过 " + MAX_ENABLED_RULES + " 条，请先停用其它规则");
        }
    }

    /** 去空白后不能为空，也不能超过表列长度（长度按码点数算，中文一个字算一个）。 */
    private static String requireText(String text, String fieldName, int maxLength) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("规则" + fieldName + "不能为空");
        }
        if (trimmed.codePointCount(0, trimmed.length()) > maxLength) {
            throw new IllegalArgumentException("规则" + fieldName + "不能超过 " + maxLength + " 个字符");
        }
        return trimmed;
    }

    private static String categoryOrDefault(String category) {
        String trimmed = category == null ? "" : category.trim();
        if (trimmed.isEmpty()) {
            return DEFAULT_CATEGORY;
        }
        if (trimmed.codePointCount(0, trimmed.length()) > MAX_CATEGORY_LENGTH) {
            throw new IllegalArgumentException("规则分类不能超过 " + MAX_CATEGORY_LENGTH + " 个字符");
        }
        return trimmed;
    }
}
