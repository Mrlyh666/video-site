package com.videosite.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.videosite.dto.AuditRuleRequest;
import com.videosite.entity.AuditRule;
import com.videosite.mapper.AuditRuleMapper;
import com.videosite.service.ai.AiAuditService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 审核规则维护服务单测（第二十六章）：CRUD、30 条启用上限、字段长度、规则向量缓存失效。
 * <p>
 * 断言的是真实行为：统计条件必须落在 {@code enabled=1}；编辑 / 开关只 set 业务列、<b>不能</b>显式回写
 * {@code created_at/updated_at}（否则 MySQL 的 ON UPDATE 不触发，AI 的 rulesVersion 不前进，编辑规则后
 * 「重新分析」会被去重跳过）。
 */
@ExtendWith(MockitoExtension.class)
class AuditRuleServiceTest {

    @Mock
    private AuditRuleMapper auditRuleMapper;

    @Mock
    private AiAuditService aiAuditService;

    private AuditRuleService service;

    /**
     * Lambda 条件包装器需要实体元数据才能把 {@code AuditRule::getEnabled} 解析成列名，
     * 单测没有 Spring/MyBatis 启动流程，这里手动注册。
     */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, AuditRule.class);
    }

    @BeforeEach
    void setUp() {
        service = new AuditRuleService(auditRuleMapper, aiAuditService);
    }

    // ===== 新增 =====

    @Test
    @DisplayName("新增规则默认启用，标题正文去空白，分类缺省 general，并清空规则向量缓存")
    void test_createDefaultsEnabled() {
        stubEnabledCount(0);

        AuditRule created = service.create(request("  标题党  ", "  标题夸大，与正文不符  ", null));

        assertEquals(1, created.getEnabled(), "新增规则默认启用");
        assertEquals("标题党", created.getTitle(), "标题要 trim");
        assertEquals("标题夸大，与正文不符", created.getContent(), "正文要 trim");
        assertEquals("general", created.getCategory(), "分类缺省为 general");
        verify(auditRuleMapper).insert(created);
        verify(aiAuditService).invalidateRuleCache();
    }

    @Test
    @DisplayName("空白标题或正文被拒绝，且不写库、不清缓存")
    void test_create_rejectsBlankTitleOrContent() {
        IllegalArgumentException blankTitle = assertThrows(IllegalArgumentException.class,
                () -> service.create(request("   ", "正文", "general")));
        assertEquals("规则标题不能为空", blankTitle.getMessage());

        IllegalArgumentException blankContent = assertThrows(IllegalArgumentException.class,
                () -> service.create(request("标题", "  ", "general")));
        assertEquals("规则正文不能为空", blankContent.getMessage());

        verify(auditRuleMapper, never()).insert(any(AuditRule.class));
        verify(aiAuditService, never()).invalidateRuleCache();
    }

    @Test
    @DisplayName("标题 / 正文 / 分类超过列长度被拒绝（防打穿 VARCHAR），且不写库不清缓存")
    void test_create_rejectsTooLongFields() {
        String tooLongTitle = "标".repeat(AuditRuleService.MAX_TITLE_LENGTH + 1);
        IllegalArgumentException titleError = assertThrows(IllegalArgumentException.class,
                () -> service.create(request(tooLongTitle, "正文", null)));
        assertEquals("规则标题不能超过 100 个字符", titleError.getMessage());

        String tooLongContent = "文".repeat(AuditRuleService.MAX_CONTENT_LENGTH + 1);
        IllegalArgumentException contentError = assertThrows(IllegalArgumentException.class,
                () -> service.create(request("标题", tooLongContent, null)));
        assertEquals("规则正文不能超过 2000 个字符", contentError.getMessage());

        String tooLongCategory = "c".repeat(AuditRuleService.MAX_CATEGORY_LENGTH + 1);
        IllegalArgumentException categoryError = assertThrows(IllegalArgumentException.class,
                () -> service.create(request("标题", "正文", tooLongCategory)));
        assertEquals("规则分类不能超过 32 个字符", categoryError.getMessage());

        verify(auditRuleMapper, never()).insert(any(AuditRule.class));
        verify(aiAuditService, never()).invalidateRuleCache();
    }

    @Test
    @DisplayName("已有 30 条启用规则时，新增（默认启用）被拒绝")
    void test_createBeyond30Rejected() {
        stubEnabledCount(AuditRuleService.MAX_ENABLED_RULES);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.create(request("新规则", "新正文", null)));

        assertTrue(error.getMessage().contains("30"), "错误消息要说明 30 条上限：" + error.getMessage());
        verify(auditRuleMapper, never()).insert(any(AuditRule.class));
        verify(aiAuditService, never()).invalidateRuleCache();
    }

    @Test
    @DisplayName("已有 29 条启用规则时，新增放行（上限是 >30 才拒）")
    void test_createAllowedAt29Enabled() {
        stubEnabledCount(AuditRuleService.MAX_ENABLED_RULES - 1);

        AuditRule created = service.create(request("第 30 条", "正文", "other"));

        assertEquals(1, created.getEnabled());
        verify(auditRuleMapper).insert(created);
        verify(aiAuditService).invalidateRuleCache();
    }

    // ===== 列表 =====

    @Test
    @DisplayName("列表返回全部规则（含停用），按 id 升序")
    void test_listReturnsAllRulesOrderedById() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of(rule(2L, 1), rule(1L, 0)));

        List<AuditRule> rules = service.list();

        assertEquals(2, rules.size(), "停用的规则也要返回");
        assertEquals(List.of(2L, 1L), rules.stream().map(AuditRule::getId).toList());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<AuditRule>> captor =
                (ArgumentCaptor<LambdaQueryWrapper<AuditRule>>) (ArgumentCaptor<?>)
                        ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(auditRuleMapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("ORDER BY"), "列表要按 id 稳定排序：" + sql);
        assertTrue(sql.contains("id"), "排序键必须是 id：" + sql);
        assertFalse(sql.contains("DESC"), "要与 AI 检索的规则顺序一致，用升序：" + sql);
    }

    // ===== 编辑 =====

    @Test
    @DisplayName("编辑只 set 标题/正文/分类（不回写时间戳），并清空规则向量缓存")
    void test_updateClearsRuleCache() {
        when(auditRuleMapper.selectById(3L)).thenReturn(rule(3L, 1));

        AuditRule updated = service.update(3L, request("改后标题", "改后正文", "medical"));

        assertEquals("改后标题", updated.getTitle());
        assertEquals("改后正文", updated.getContent());
        assertEquals("medical", updated.getCategory());
        assertEquals(1, updated.getEnabled(), "编辑正文不改变启用状态");

        LambdaUpdateWrapper<AuditRule> wrapper = captureUpdatedWrapper();
        String sqlSet = wrapper.getSqlSet();
        assertTrue(sqlSet.contains("title"), "要写入新标题：" + sqlSet);
        assertTrue(sqlSet.contains("content"), "要写入新正文：" + sqlSet);
        assertTrue(sqlSet.contains("category"), "要写入新分类：" + sqlSet);
        String where = wrapper.getSqlSegment();
        assertTrue(where.contains("id ="), "WHERE 必须按 id 收窄：" + where);
        assertTrue(wrapper.getParamNameValuePairs().containsValue(3L), "WHERE 绑的必须是当前规则 id");
        assertTrue(wrapper.getParamNameValuePairs().containsValue("改后标题"), "SQL 参数里要带新标题");
        assertTrue(wrapper.getParamNameValuePairs().containsValue("改后正文"), "SQL 参数里要带新正文");
        assertTrue(wrapper.getParamNameValuePairs().containsValue("medical"), "SQL 参数里要带新分类");
        // 关键：显式 set created_at / updated_at 会被当成"显式赋当前值"，MySQL 的 ON UPDATE 不触发，
        // updated_at 不前进 → rulesVersion 不变 → 编辑后的「重新分析」被 AI 去重跳过。
        assertFalse(sqlSet.contains("updated_at"),
                "不能显式回写 updated_at，否则 MySQL 的 ON UPDATE 不触发：" + sqlSet);
        assertFalse(sqlSet.contains("created_at"), "不能回写 created_at：" + sqlSet);

        verify(auditRuleMapper, never()).updateById(any(AuditRule.class));
        verify(aiAuditService).invalidateRuleCache();
    }

    @Test
    @DisplayName("编辑不存在的规则给业务错误")
    void test_updateNotFound() {
        when(auditRuleMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.update(99L, request("新标题", "新正文", null)));

        assertEquals("规则不存在", error.getMessage());
        verify(auditRuleMapper, never()).update(any(), any());
        verify(aiAuditService, never()).invalidateRuleCache();
    }

    // ===== 启用 / 停用 =====

    @Test
    @DisplayName("已有 30 条启用规则时，再启用一条被拒绝，消息带上限 30")
    void test_enableBeyond30Rejected() {
        when(auditRuleMapper.selectById(7L)).thenReturn(rule(7L, 0));
        stubEnabledCount(AuditRuleService.MAX_ENABLED_RULES);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.setEnabled(7L, true));

        assertTrue(error.getMessage().contains("30"), "错误消息要说明 30 条上限：" + error.getMessage());
        verify(auditRuleMapper, never()).update(any(), any());
        verify(aiAuditService, never()).invalidateRuleCache();
    }

    @Test
    @DisplayName("停用规则不校验 30 条上限，只 set enabled 一列并清空规则向量缓存")
    void test_disableClearsRuleCache() {
        when(auditRuleMapper.selectById(6L)).thenReturn(rule(6L, 1));

        AuditRule updated = service.setEnabled(6L, false);

        assertEquals(0, updated.getEnabled());
        LambdaUpdateWrapper<AuditRule> wrapper = captureUpdatedWrapper();
        String sqlSet = wrapper.getSqlSet();
        // 先渲染 WHERE：MP 的 eq 参数是惰性写入 paramNameValuePairs 的，不渲染就拿不到
        String where = wrapper.getSqlSegment();
        assertTrue(sqlSet.contains("enabled"), "要写入新开关值：" + sqlSet);
        assertFalse(sqlSet.contains("updated_at"),
                "不能显式回写 updated_at，否则 MySQL 的 ON UPDATE 不触发：" + sqlSet);
        assertFalse(sqlSet.contains("created_at"), "不能回写 created_at：" + sqlSet);
        assertTrue(where.contains("id ="), "WHERE 必须按 id 收窄：" + where);
        assertTrue(wrapper.getParamNameValuePairs().containsValue(0), "SQL 参数要带 0（停用）");
        assertTrue(wrapper.getParamNameValuePairs().containsValue(6L),
                "WHERE 绑的必须是当前规则 id：" + wrapper.getParamNameValuePairs());
        verify(auditRuleMapper, never()).selectCount(any());
        verify(aiAuditService).invalidateRuleCache();
    }

    @Test
    @DisplayName("开关值没变时直接返回：不写库、不查上限、不清缓存")
    void test_setEnabledSameValueIsNoop() {
        when(auditRuleMapper.selectById(8L)).thenReturn(rule(8L, 1));

        AuditRule same = service.setEnabled(8L, true);

        assertEquals(1, same.getEnabled());
        verify(auditRuleMapper, never()).update(any(), any());
        verify(auditRuleMapper, never()).selectCount(any());
        verify(aiAuditService, never()).invalidateRuleCache();
    }

    @Test
    @DisplayName("启用 / 停用不存在的规则给业务错误")
    void test_setEnabledNotFound() {
        when(auditRuleMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.setEnabled(99L, false));

        assertEquals("规则不存在", error.getMessage());
        verify(aiAuditService, never()).invalidateRuleCache();
    }

    // ===== 删除 =====

    @Test
    @DisplayName("删除不存在的规则给业务错误，不是 500 堆栈")
    void test_deleteNotFound() {
        when(auditRuleMapper.selectById(99L)).thenReturn(null);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.delete(99L));

        assertEquals("规则不存在", error.getMessage());
        verify(auditRuleMapper, never()).deleteById(anyLong());
        verify(aiAuditService, never()).invalidateRuleCache();
    }

    @Test
    @DisplayName("删除规则后清空规则向量缓存")
    void test_deleteClearsRuleCache() {
        when(auditRuleMapper.selectById(5L)).thenReturn(rule(5L, 1));

        service.delete(5L);

        verify(auditRuleMapper).deleteById(5L);
        verify(aiAuditService).invalidateRuleCache();
    }

    // ===== 工具 =====

    private AuditRule rule(Long id, Integer enabled) {
        AuditRule rule = new AuditRule();
        rule.setId(id);
        rule.setTitle("旧标题");
        rule.setContent("旧正文");
        rule.setCategory("general");
        rule.setEnabled(enabled);
        return rule;
    }

    private AuditRuleRequest request(String title, String content, String category) {
        AuditRuleRequest request = new AuditRuleRequest();
        request.setTitle(title);
        request.setContent(content);
        request.setCategory(category);
        return request;
    }

    /**
     * 只认「统计 enabled=1 的条数」这一个查询：条件换成"统计全部规则"或其它列，stub 就不生效
     * （严格 stub 会以 UnnecessaryStubbing 报错），从而把 30 条上限绑定到真实条件上。
     */
    private void stubEnabledCount(long count) {
        when(auditRuleMapper.selectCount(argThat(AuditRuleServiceTest::asksEnabledCount))).thenReturn(count);
    }

    private static boolean asksEnabledCount(Wrapper<AuditRule> wrapper) {
        if (!(wrapper instanceof LambdaQueryWrapper<?> query)) {
            return false;
        }
        return query.getSqlSegment().contains("enabled")
                && query.getParamNameValuePairs().containsValue(1);
    }

    @SuppressWarnings("unchecked")
    private LambdaUpdateWrapper<AuditRule> captureUpdatedWrapper() {
        ArgumentCaptor<LambdaUpdateWrapper<AuditRule>> captor =
                ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(auditRuleMapper).update(isNull(), captor.capture());
        return captor.getValue();
    }
}