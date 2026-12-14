package com.videosite.service.ai;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.videosite.entity.AuditRule;
import com.videosite.entity.Video;
import com.videosite.mapper.AuditRuleMapper;
import com.videosite.mapper.VideoMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link AiAuditService} 判定核心的单测。
 * <p>
 * 全部 mock，不连库、不连模型：断言的是<b>真实行为</b>——解析后的字段值、降级值、防重复计算、
 * 以及落到 {@code videos.review_hint} 的 JSON 内容。
 */
@ExtendWith(MockitoExtension.class)
class AiAuditServiceTest {

    private static final String MODEL = "Qwen/Qwen2.5-7B-Instruct";

    @Mock
    private ChatClient chatClient;
    @Mock
    private EmbeddingClient embeddingClient;
    @Mock
    private AiSettingsService settings;
    @Mock
    private AuditRuleMapper auditRuleMapper;
    @Mock
    private VideoMapper videoMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private AiAuditService service;

    /**
     * LambdaUpdateWrapper 需要实体元数据才能把 {@code Video::getReviewHint} 解析成列名，
     * 单测没有 Spring/MyBatis 启动流程，这里手动注册。
     */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Video.class);
        TableInfoHelper.initTableInfo(assistant, AuditRule.class);
    }

    @BeforeEach
    void setUp() {
        lenient().when(settings.chatClient()).thenReturn(chatClient);
        lenient().when(settings.embeddingClient()).thenReturn(embeddingClient);
        lenient().when(settings.chatModel()).thenReturn(MODEL);
        service = new AiAuditService(settings, auditRuleMapper, videoMapper, objectMapper);
    }

    // ===== 解析与降级 =====

    @Test
    @DisplayName("模型返回合法 JSON：reasons 截断到 3 条、ruleRefs 只留命中规则、JSON 落库")
    void test_assist_parsesValidJson() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of(rule(1L, "政治敏感", "禁止涉及政治立场的内容")));
        // 规则向量与查询向量的余弦 0.8，在阈值 0.30 之上 → 规则 1 是命中项
        when(embeddingClient.embedAll(anyList())).thenReturn(List.of(vectorWithCosine(0.8)));
        when(embeddingClient.embed(anyString())).thenReturn(new float[]{1f, 0f});
        when(chatClient.complete(anyString(), anyString())).thenReturn("""
                {"riskLevel":"high","suggestion":"人工重点看",
                 "reasons":["标题夸大","疑似赌博","联系方式引流","第四条不该出现"],
                 "ruleRefs":[{"ruleId":1},{"ruleId":999}]}
                """);

        AiAuditService.AuditHint hint = service.assist(video(7L, "最新内幕", "加微信领福利"));

        assertEquals("high", hint.riskLevel());
        assertEquals("人工重点看", hint.suggestion());
        assertEquals(List.of("标题夸大", "疑似赌博", "联系方式引流"), hint.reasons());
        assertEquals(1, hint.ruleRefs().size(), "模型编造的 ruleId=999 必须被丢掉");
        assertEquals(1L, hint.ruleRefs().get(0).ruleId());
        assertEquals("政治敏感", hint.ruleRefs().get(0).title());
        assertFalse(hint.degraded());
        assertNull(hint.degradedReason());
        assertEquals(MODEL, hint.model());
        assertFalse(hint.at().isBlank());

        String persisted = capturePersistedHint(7L);
        assertTrue(persisted.contains("\"riskLevel\":\"high\""), persisted);
        assertTrue(persisted.contains("\"degraded\":false"), persisted);
        assertFalse(persisted.contains("999"), persisted);
    }

    @Test
    @DisplayName("模型给出非法 riskLevel：兜底为 medium，suggestion 兜底为人工重点看")
    void test_assist_illegalRiskLevelFallsBackToMedium() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of());
        when(chatClient.complete(anyString(), anyString())).thenReturn("""
                {"riskLevel":"严重","suggestion":"随便","reasons":[]}
                """);

        AiAuditService.AuditHint hint = service.assist(video(8L, "标题", "简介"));

        assertEquals("medium", hint.riskLevel());
        assertEquals("人工重点看", hint.suggestion());
        assertTrue(hint.reasons().isEmpty());
        assertTrue(hint.ruleRefs().isEmpty());
    }

    @Test
    @DisplayName("模型不可用：不抛异常，返回 degraded 提示（riskLevel=null）并落库")
    void test_assist_aiUnavailableWritesDegradedHint() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of());
        when(chatClient.complete(anyString(), anyString())).thenThrow(new AiUnavailableException("timeout"));

        AiAuditService.AuditHint hint = service.assist(video(9L, "标题", "简介"));

        assertTrue(hint.degraded());
        assertNull(hint.riskLevel());
        assertEquals("人工重点看", hint.suggestion());
        assertTrue(hint.reasons().isEmpty());
        assertTrue(hint.degradedReason().contains("ai-unavailable"));
        assertTrue(capturePersistedHint(9L).contains("\"degraded\":true"));
    }

    // ===== 防重复计算 =====

    @Test
    @DisplayName("内容与规则集都没变、上次成功：不调模型、不重复落库")
    void test_assist_skipsWhenHashAndRulesVersionMatch() {
        AuditRule rule = rule(1L, "规则", "内容");
        rule.setUpdatedAt(LocalDateTime.of(2026, 12, 11, 21, 0));
        when(auditRuleMapper.selectList(any())).thenReturn(List.of(rule));

        Video video = video(10L, "标题", "简介");
        video.setReviewHint(storedHint("1:1:2026-12-11T21:00", false));

        AiAuditService.AuditHint hint = service.assist(video);

        assertFalse(hint.degraded());
        assertEquals("low", hint.riskLevel());
        verify(chatClient, never()).complete(anyString(), anyString());
        verify(videoMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("规则集变了（版本不同）：即使内容没变也重新分析")
    void test_assist_recomputesWhenRulesVersionChanged() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of());
        when(chatClient.complete(anyString(), anyString())).thenReturn("""
                {"riskLevel":"low","suggestion":"通过","reasons":[]}
                """);

        Video video = video(11L, "标题", "简介");
        // 库里存的是旧规则集版本（当前规则为空 → "0:0:0"）
        video.setReviewHint(storedHint("1:1:2026-12-11T21:00", false));

        service.assist(video);

        verify(chatClient, times(1)).complete(anyString(), anyString());
    }

    // ===== 规则检索 =====

    @Test
    @DisplayName("规则检索：低于阈值 0.30 的被滤掉，top3 按相似度降序（与 id 大小无关）")
    void test_ruleRetrieval_top3AboveThreshold() {
        // 规则 id 与相似度顺序故意交叉：id 大的不一定更像，避免"碰巧按 id 排序"也能过
        when(auditRuleMapper.selectList(any())).thenReturn(List.of(
                rule(30L, "C", "c"),   // 0.6
                rule(10L, "A", "a"),   // 0.9
                rule(40L, "D", "d"),   // 0.1，低于阈值
                rule(20L, "B", "b"))); // 0.4
        when(embeddingClient.embedAll(anyList())).thenReturn(List.of(
                vectorWithCosine(0.6), vectorWithCosine(0.9), vectorWithCosine(0.1), vectorWithCosine(0.4)));
        when(embeddingClient.embed(anyString())).thenReturn(new float[]{1f, 0f});
        when(chatClient.complete(anyString(), anyString())).thenReturn("""
                {"riskLevel":"medium","suggestion":"人工重点看","reasons":["擦边"],
                 "ruleRefs":[{"ruleId":10},{"ruleId":30},{"ruleId":20},{"ruleId":40}]}
                """);

        AiAuditService.AuditHint hint = service.assist(video(12L, "深夜", "陪聊"));

        List<Long> ruleIds = hint.ruleRefs().stream().map(AiAuditService.RuleRef::ruleId).toList();
        assertEquals(List.of(10L, 30L, 20L), ruleIds, "0.9 → 0.6 → 0.4；0.1 被阈值滤掉，模型引用它也不算命中");
        assertEquals(List.of("A", "C", "B"), hint.ruleRefs().stream().map(AiAuditService.RuleRef::title).toList());
        assertEquals(0.9, hint.ruleRefs().get(0).similarity(), 0.001);
        assertEquals(0.6, hint.ruleRefs().get(1).similarity(), 0.001);
        assertEquals(0.4, hint.ruleRefs().get(2).similarity(), 0.001);

        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(chatClient).complete(anyString(), prompt.capture());
        String text = prompt.getValue();
        int first = text.indexOf("#10");
        int second = text.indexOf("#30");
        int third = text.indexOf("#20");
        assertTrue(first > 0 && second > first && third > second,
                "prompt 里规则必须按相似度降序：#10 → #30 → #20，实际：" + text);
        assertFalse(text.contains("#40"), "top3 之外的规则不进 prompt：" + text);
    }

    @Test
    @DisplayName("规则全低于阈值：prompt 规则段为空，但仍然调模型做纯判断")
    void test_ruleRetrieval_allBelowThresholdYieldsEmpty() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of(
                rule(1L, "A", "a"), rule(2L, "B", "b")));
        when(embeddingClient.embedAll(anyList())).thenReturn(List.of(
                vectorWithCosine(0.2), vectorWithCosine(0.1)));
        when(embeddingClient.embed(anyString())).thenReturn(new float[]{1f, 0f});
        when(chatClient.complete(anyString(), anyString())).thenReturn("""
                {"riskLevel":"low","suggestion":"通过","reasons":[],"ruleRefs":[]}
                """);

        AiAuditService.AuditHint hint = service.assist(video(13L, "风景", "航拍"));

        assertTrue(hint.ruleRefs().isEmpty());
        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> userPrompt = ArgumentCaptor.forClass(String.class);
        verify(chatClient).complete(systemPrompt.capture(), userPrompt.capture());
        assertTrue(userPrompt.getValue().contains("命中的社区规则：（无）"), userPrompt.getValue());
        assertTrue(systemPrompt.getValue().contains("\"riskLevel\":\"low|medium|high\""),
                "系统提示必须给出 JSON 契约");
    }

    @Test
    @DisplayName("阈值卡在 0.30：0.32 入选、0.28 被排除（改到 0.25 或 0.35 都必须红）")
    void test_ruleRetrieval_thresholdBoundAt030() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of(
                rule(50L, "差一点入选", "c"),  // 0.32，刚好在阈值上
                rule(60L, "阈值以下", "d"))); // 0.28，刚好被排除
        when(embeddingClient.embedAll(anyList())).thenReturn(List.of(
                vectorWithCosine(0.32), vectorWithCosine(0.28)));
        when(embeddingClient.embed(anyString())).thenReturn(new float[]{1f, 0f});
        when(chatClient.complete(anyString(), anyString())).thenReturn("""
                {"riskLevel":"medium","suggestion":"人工重点看","reasons":["擦边"],
                 "ruleRefs":[{"ruleId":50},{"ruleId":60}]}
                """);

        AiAuditService.AuditHint hint = service.assist(video(14L, "标题", "简介"));

        // 阈值调到 0.25 → 60 也会入选；调到 0.35 → 50 也会被排除；两种改动都在这里红
        List<Long> ruleIds = hint.ruleRefs().stream().map(AiAuditService.RuleRef::ruleId).toList();
        assertEquals(List.of(50L), ruleIds, "只有 0.32 命中，模型引用 0.28 的规则也不算命中：" + ruleIds);
        assertEquals(0.32, hint.ruleRefs().get(0).similarity(), 0.001);

        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(chatClient).complete(anyString(), prompt.capture());
        assertTrue(prompt.getValue().contains("#50"), prompt.getValue());
        assertFalse(prompt.getValue().contains("#60"), "0.28 不得进 prompt：" + prompt.getValue());
    }

    @Test
    @DisplayName("查询向量 embedding 失败：规则段降级为空，但判定本身仍完成且不抛")
    void test_embeddingQueryFailsDegradesToNoRuleHit() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of(rule(70L, "规则", "c")));
        when(embeddingClient.embedAll(anyList())).thenReturn(List.of(vectorWithCosine(0.9)));
        when(embeddingClient.embed(anyString())).thenThrow(new RuntimeException("embed boom"));
        when(chatClient.complete(anyString(), anyString())).thenReturn("""
                {"riskLevel":"low","suggestion":"通过","reasons":[],"ruleRefs":[{"ruleId":70}]}
                """);

        AiAuditService.AuditHint hint = service.assist(video(15L, "标题", "简介"));

        assertFalse(hint.degraded(), "embedding 失败只是少了规则提示，判定仍然有效");
        assertTrue(hint.ruleRefs().isEmpty(), "没有检索结果，模型引用 70 也不算命中");
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(chatClient).complete(anyString(), prompt.capture());
        assertTrue(prompt.getValue().contains("命中的社区规则：（无）"), prompt.getValue());
        assertFalse(prompt.getValue().contains("#70"), prompt.getValue());
    }

    // ===== 失败路径：模型输出坏了 / 嵌入不可用 / 上次是降级 =====

    @Test
    @DisplayName("模型用 markdown 代码块包裹 JSON：截取后正常解析，不降级")
    void test_assist_markdownWrappedJsonIsParsed() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of());
        when(chatClient.complete(anyString(), anyString())).thenReturn("""
                好的，结果如下：
                ```json
                {"riskLevel":"high","suggestion":"人工重点看","reasons":["标题党"],"ruleRefs":[]}
                ```
                以上。
                """);

        AiAuditService.AuditHint hint = service.assist(video(20L, "标题", "简介"));

        assertFalse(hint.degraded(), "前后有废话也要能从首个 { 截到末个 }");
        assertEquals("high", hint.riskLevel());
        assertEquals(List.of("标题党"), hint.reasons());
    }

    @Test
    @DisplayName("模型返回非法 JSON：降级为 bad-json，不抛异常并落库")
    void test_assist_badJsonDegradesWithoutThrowing() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of());
        when(chatClient.complete(anyString(), anyString())).thenReturn("抱歉，我无法判断这条视频。");

        AiAuditService.AuditHint hint = service.assist(video(21L, "标题", "简介"));

        assertTrue(hint.degraded());
        assertNull(hint.riskLevel());
        assertEquals("人工重点看", hint.suggestion());
        assertEquals("bad-json", hint.degradedReason());
        assertTrue(capturePersistedHint(21L).contains("\"degradedReason\":\"bad-json\""));
    }

    @Test
    @DisplayName("嵌入服务挂了：规则段降级为（无），仍做纯判断，不整体降级")
    void test_assist_embeddingFailureDegradesToNoRuleHit() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of(rule(1L, "A", "a")));
        when(embeddingClient.embedAll(anyList())).thenThrow(new RuntimeException("embedding down"));
        when(chatClient.complete(anyString(), anyString())).thenReturn("""
                {"riskLevel":"low","suggestion":"通过","reasons":[],"ruleRefs":[]}
                """);

        AiAuditService.AuditHint hint = service.assist(video(22L, "风景", "航拍"));

        assertFalse(hint.degraded(), "规则检索失败只降级为无规则命中，判定本身仍然有效");
        assertTrue(hint.ruleRefs().isEmpty());
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(chatClient).complete(anyString(), prompt.capture());
        assertTrue(prompt.getValue().contains("命中的社区规则：（无）"), prompt.getValue());
    }

    @Test
    @DisplayName("库里存的是 degraded 结果：即使 hash 与规则版本一致也要重算（降级值不能当结论复用）")
    void test_assist_recomputesWhenStoredHintDegraded() {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of());
        when(chatClient.complete(anyString(), anyString())).thenReturn("""
                {"riskLevel":"low","suggestion":"通过","reasons":[],"ruleRefs":[]}
                """);

        Video video = video(23L, "标题", "简介");
        video.setReviewHint(storedHint("0:0:0", true));

        AiAuditService.AuditHint hint = service.assist(video);

        verify(chatClient, times(1)).complete(anyString(), anyString());
        assertFalse(hint.degraded(), "重算成功就要覆盖掉旧的降级值");
    }

    // ===== 并发去重（in-flight 守卫）=====

    @Test
    @DisplayName("in-flight 守卫：同一视频重入判定只打一次模型，第二层返回 in-flight 降级值且不落库")
    void test_inFlightGuard_skipsConcurrentAnalysisOfSameVideo() throws Exception {
        when(auditRuleMapper.selectList(any())).thenReturn(List.of());

        Video video = video(5000L, "标题", "简介");
        AtomicBoolean firstRequest = new AtomicBoolean(true);
        AtomicReference<AiAuditService.AuditHint> nested = new AtomicReference<>();
        when(chatClient.complete(anyString(), anyString())).thenAnswer(invocation -> {
            // 只重入一次：第一层模型请求还没返回时重入同一 video id，第二层必须命中 in-flight 守卫
            if (firstRequest.getAndSet(false)) {
                nested.set(service.assist(video));
            }
            return """
                    {"riskLevel":"low","suggestion":"通过","reasons":[],"ruleRefs":[]}
                    """;
        });

        AiAuditService.AuditHint outer = service.assist(video);

        assertNotNull(nested.get(), "重入调用必须真的发生在第一层模型请求内");
        assertTrue(nested.get().degraded(), "第二层应拿到降级值：" + nested.get());
        assertEquals("in-flight", nested.get().degradedReason());
        assertEquals("人工重点看", nested.get().suggestion(), "in-flight 降级值也要是合法契约值");
        assertFalse(outer.degraded(), "外层必须正常判定完");

        // 全流程只调一次模型、只发生一次 UPDATE（第二层没有落库）
        verify(chatClient, times(1)).complete(anyString(), anyString());
        String persisted = capturePersistedHint(5000L);
        assertFalse(objectMapper.readTree(persisted).path("degraded").asBoolean(),
                "库里留的必须是外层的成功结果，不是第二层的降级值：" + persisted);
    }

    // ===== 内容指纹 =====

    @Test
    @DisplayName("contentHash：简介相同、标题不同 → 指纹不同")
    void test_contentHash_changesWithTitle() {
        String first = AiAuditService.contentHash("标题一", "同一个简介");
        String second = AiAuditService.contentHash("标题二", "同一个简介");

        assertNotEquals(first, second);
        assertEquals(first, AiAuditService.contentHash("标题一", "同一个简介"), "同样输入必须稳定");
        assertEquals(64, first.length(), "sha-256 十六进制 64 位");
    }

    @Test
    @DisplayName("contentHash：标题相同、简介不同 → 指纹不同（简介必须参与指纹）")
    void test_contentHash_includesDescription() {
        String first = AiAuditService.contentHash("同一个标题", "简介一");
        String second = AiAuditService.contentHash("同一个标题", "简介二");

        assertNotEquals(first, second);
        // 简介变了但没有重新分析的话，这就是"内容变了却复用了旧提示"的翻车点
        assertNotEquals(first, AiAuditService.contentHash("同一个标题", null));
    }

    // ===== 工具 =====

    private static Video video(Long id, String title, String description) {
        Video video = new Video();
        video.setId(id);
        video.setTitle(title);
        video.setDescription(description);
        video.setDuration(95);
        return video;
    }

    private static AuditRule rule(long id, String title, String content) {
        AuditRule rule = new AuditRule();
        rule.setId(id);
        rule.setTitle(title);
        rule.setContent(content);
        rule.setEnabled(1);
        return rule;
    }

    /** 与查询向量 [1,0] 的余弦恰好为 c 的单位向量。 */
    private static float[] vectorWithCosine(double c) {
        return new float[]{(float) c, (float) Math.sqrt(1 - c * c)};
    }

    /** 构造一段"已经落库的成功结果"，contentHash 用真实算法，避免手写指纹写错。 */
    private String storedHint(String rulesVersion, boolean degraded) {
        String hash = AiAuditService.contentHash("标题", "简介");
        return """
                {"riskLevel":"low","suggestion":"通过","reasons":["旧结论"],"ruleRefs":[],
                 "contentHash":"%s","rulesVersion":"%s","model":"%s","at":"2026-12-11T20:00:00",
                 "elapsedMs":12,"degraded":%s,"degradedReason":%s}
                """.formatted(hash, rulesVersion, MODEL, degraded, degraded ? "\"ai-unavailable\"" : "null");
    }

    /** 取出 videoMapper.update 里 set 进 review_hint 的 JSON 字符串，并校验 WHERE 只落在当前视频上。 */
    private String capturePersistedHint(long expectedVideoId) {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<Video>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(videoMapper).update(isNull(), captor.capture());
        LambdaUpdateWrapper<Video> wrapper = captor.getValue();
        assertTrue(wrapper.getSqlSet().contains("review_hint"),
                "只允许更新 review_hint 列：" + wrapper.getSqlSet());
        String where = wrapper.getSqlSegment();
        assertTrue(where.contains("id ="),
                "WHERE 必须按 id 收窄，否则会更新全表：" + where);
        assertTrue(wrapper.getParamNameValuePairs().containsValue(expectedVideoId),
                "WHERE 绑的必须是当前视频 id：" + wrapper.getParamNameValuePairs());
        return wrapper.getParamNameValuePairs().values().stream()
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .filter(value -> value.startsWith("{"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("没有把 JSON 参数传给 update"));
    }
}
