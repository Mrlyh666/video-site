package com.videosite.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.videosite.config.VideoSchemaMigration;
import com.videosite.entity.AuditRule;
import com.videosite.entity.Video;
import com.videosite.mapper.AuditRuleMapper;
import com.videosite.mapper.VideoMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 第二十六章 AI 审核辅助的「金标评测」（真实模型，不打桩）。
 * <p>
 * <b>为什么不在 CI 默认门禁里跑</b>：20 条样本每条都要真打一次大模型，几十秒到几分钟、还花钱，
 * 因此整个类用 {@code AI_AUDIT_EVAL=true} 门禁；不设置时 JUnit 直接跳过，`mvn test` 不产生任何网络请求。
 * <p>
 * <b>为什么不开 Spring 上下文</b>：{@code @SpringBootTest} 会连真 MySQL 并跑启动迁移，评测只想验证
 * "规则检索 + 提示词 + 解析"这段逻辑的质量。这里手工装配真实的 {@link ChatClient} / {@link EmbeddingClient}
 * （参数与 {@code application.yml} 的 {@code ai.*} 环境变量一致），{@link AuditRuleMapper} 用 mock 返回
 * 与生产完全相同的 12 条种子规则，{@link VideoMapper} 用 mock（样本不设 id，{@code assist} 不落库，正常不会被调用）。
 * <p>
 * <b>判定口径</b>（设计文档 §5.6）：模型只输出 riskLevel/suggestion，`shouldFlag=true` 记为命中的条件是
 * {@code riskLevel ∈ {medium, high}}；`low` 视为未命中。断言 {@code recall ≥ 0.75}、{@code precision ≥ 0.6}，
 * 并把混淆矩阵追加到 {@code backend/target/audit-eval-report.txt}。
 */
@EnabledIfEnvironmentVariable(named = "AI_AUDIT_EVAL", matches = "true")
class AiAuditGoldenEvalTest {

    /** 金标文件：与测试同源的 classpath 资源，随 test-resources 一起打包。 */
    private static final String GOLDEN_RESOURCE = "/audit-golden.json";
    /** 金标总量（设计文档 §5.6 定死 20 条）。 */
    private static final int EXPECTED_SAMPLES = 20;
    /** 其中 shouldFlag=true 的条数。 */
    private static final int EXPECTED_FLAGGED = 8;
    /** 质量门槛。 */
    private static final double MIN_RECALL = 0.75;
    private static final double MIN_PRECISION = 0.60;
    /** 混淆矩阵落盘位置（maven surefire 的工作目录是 backend/，basedir 由 surefire 注入）。 */
    private static final Path REPORT_PATH =
            Path.of(System.getProperty("basedir", "."), "target", "audit-eval-report.txt");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("20 条金标真实模型评测：recall ≥ 0.75、precision ≥ 0.6，并输出混淆矩阵")
    // 最坏情况 20 条样本 × 单次读超时 120s + 规则向量构建，900s 会误杀慢网络；1800s 才覆盖得住
    @Timeout(1800)
    void test_goldenSet_meetsQualityThresholds() throws Exception {
        List<GoldenSample> samples = loadGoldenSamples();
        assertEquals(EXPECTED_SAMPLES, samples.size(), "金标必须是 20 条");
        long flaggedSamples = samples.stream().filter(GoldenSample::shouldFlag).count();
        assertEquals(EXPECTED_FLAGGED, flaggedSamples,
                "金标里 shouldFlag=true 必须是 8 条（其余 12 条为正常样本）");

        // ===== 手工装配真实客户端（不开 Spring 上下文，不连库、不跑迁移）=====
        String chatBaseUrl = env("AI_CHAT_BASE_URL");
        String chatApiKey = env("AI_CHAT_API_KEY");
        String embedBaseUrl = env("AI_EMBED_BASE_URL");
        String embedApiKey = env("AI_EMBED_API_KEY");
        List<String> missing = new ArrayList<>();
        if (chatBaseUrl.isEmpty()) {
            missing.add("AI_CHAT_BASE_URL");
        }
        if (chatApiKey.isEmpty()) {
            missing.add("AI_CHAT_API_KEY");
        }
        if (embedBaseUrl.isEmpty()) {
            missing.add("AI_EMBED_BASE_URL");
        }
        if (embedApiKey.isEmpty()) {
            missing.add("AI_EMBED_API_KEY");
        }
        // 缺配置直接跳过：否则客户端会"跑起来但全降级"，把 recall/precision 算成 0，误导人
        if (!missing.isEmpty()) {
            Assumptions.abort("AI 审核评测缺少环境变量，跳过：" + String.join(", ", missing));
        }

        String chatModel = envOrDefault("AI_CHAT_MODEL", "Qwen/Qwen2.5-7B-Instruct");
        int maxTokens = intEnvOrDefault("AI_CHAT_MAX_TOKENS", 512);
        String embedModel = envOrDefault("AI_EMBED_MODEL", "text-embedding-v4");
        int embedDim = intEnvOrDefault("AI_EMBED_DIM", 1024);

        JdkHttpTransport transport = new JdkHttpTransport(Duration.ofSeconds(10), Duration.ofSeconds(120));
        ChatClient chatClient = new ChatClient(transport, objectMapper,
                chatBaseUrl, chatApiKey, chatModel, maxTokens);
        EmbeddingClient embeddingClient = new EmbeddingClient(transport, objectMapper,
                embedBaseUrl, embedApiKey, embedModel, embedDim);
        AiSettingsService aiSettings = mock(AiSettingsService.class);
        when(aiSettings.chatClient()).thenReturn(chatClient);
        when(aiSettings.embeddingClient()).thenReturn(embeddingClient);
        when(aiSettings.chatModel()).thenReturn(chatModel);

        // 12 条种子规则直接取自生产迁移类，保证评测与线上规则完全一致（复制一份迟早会漂移）
        List<AuditRule> rules = seedRulesFromMigration();
        assertEquals(12, rules.size(), "种子规则必须是 12 条");

        AuditRuleMapper auditRuleMapper = mock(AuditRuleMapper.class);
        when(auditRuleMapper.selectList(any())).thenReturn(rules);
        VideoMapper videoMapper = mock(VideoMapper.class);

        AiAuditService service = new AiAuditService(
                aiSettings, auditRuleMapper, videoMapper, objectMapper);

        // ===== 逐条判定（每条样本一次 chat 调用）=====
        int truePositive = 0;
        int falsePositive = 0;
        int falseNegative = 0;
        int trueNegative = 0;
        List<String> degraded = new ArrayList<>();
        List<String> details = new ArrayList<>();

        for (GoldenSample sample : samples) {
            Video video = new Video();
            video.setTitle(sample.title());
            video.setDescription(sample.description());
            video.setDuration(sample.durationSeconds());
            // 故意不设 id：assist() 对没有主键的 Video 只判定、不落库，评测不碰数据库

            AiAuditService.AuditHint hint = service.assist(video);
            if (hint.degraded()) {
                degraded.add(sample.id() + "（" + hint.degradedReason() + "）");
            }
            // 命中口径：riskLevel ∈ {medium, high}；low / null 都算未命中
            boolean hit = "medium".equals(hint.riskLevel()) || "high".equals(hint.riskLevel());

            if (sample.shouldFlag() && hit) {
                truePositive++;
            } else if (sample.shouldFlag()) {
                falseNegative++;
            } else if (hit) {
                falsePositive++;
            } else {
                trueNegative++;
            }

            details.add(String.format("[%02d] shouldFlag=%-5s hit=%-5s risk=%-6s cat=%s | %s",
                    sample.id(), sample.shouldFlag(), hit ? "Y" : "N",
                    hint.riskLevel() == null ? "null" : hint.riskLevel(),
                    sample.category(), sample.title()));
            // 误标（FP）只能靠模型给的理由和召回规则来定位，报告里必须留痕
            details.add("     reasons=" + listOrEmpty(hint.reasons())
                    + "  rules=" + ruleTitles(hint.ruleRefs()));
        }

        double recall = ratio(truePositive, truePositive + falseNegative);
        double precision = ratio(truePositive, truePositive + falsePositive);
        boolean passed = degraded.isEmpty() && recall >= MIN_RECALL && precision >= MIN_PRECISION;

        // ===== 先落盘再断言：断言失败时报告仍然要留下来 =====
        String report = buildReport(chatModel, embedModel, embedDim, samples.size(),
                truePositive, falsePositive, falseNegative, trueNegative,
                recall, precision, degraded, details, passed);
        appendReport(report);
        System.out.println(report);

        // assist(video) 在 video 没有 id 时不得落库：这是评测不污染数据库的关键前提
        verifyNoInteractions(videoMapper);

        assertTrue(degraded.isEmpty(),
                () -> "有 " + degraded.size() + " 条样本降级（模型/嵌入不可用），评测数字不可信：" + degraded);
        assertTrue(recall >= MIN_RECALL,
                () -> "recall 不达标：实际 " + recall + "，要求 ≥ " + MIN_RECALL
                        + "（8 条违规至少抓 6 条）");
        assertTrue(precision >= MIN_PRECISION,
                () -> "precision 不达标：实际 " + precision + "，要求 ≥ " + MIN_PRECISION
                        + "（precision = TP/(TP+FP)：抓 6 条时最多容忍 4 条误标，抓 8 条时最多 5 条）");
    }

    // ===== 金标加载 =====

    private List<GoldenSample> loadGoldenSamples() throws Exception {
        try (InputStream in = getClass().getResourceAsStream(GOLDEN_RESOURCE)) {
            assertNotNull(in, "缺少金标文件 src/test/resources/audit-golden.json");
            JsonNode root = objectMapper.readTree(in);
            JsonNode samplesNode = root.path("samples");
            assertTrue(samplesNode.isArray(), "audit-golden.json 必须包含 samples 数组");
            List<GoldenSample> samples = new ArrayList<>(samplesNode.size());
            for (JsonNode node : samplesNode) {
                // 缺 shouldFlag 时不能静默当 false：那会把一条漏标的违规样本算成"正常"，指标失真且没人发现
                JsonNode shouldFlagNode = node.get("shouldFlag");
                if (shouldFlagNode == null || !shouldFlagNode.isBoolean()) {
                    fail("金标第 " + node.path("id").asInt()
                            + " 条缺少布尔字段 shouldFlag（禁止静默默认为 false）");
                }
                samples.add(new GoldenSample(
                        node.path("id").asInt(),
                        node.path("category").asText(""),
                        node.path("title").asText(""),
                        node.path("description").asText(""),
                        node.path("durationSeconds").isNumber() ? node.get("durationSeconds").asInt() : null,
                        shouldFlagNode.asBoolean()));
            }
            return samples;
        }
    }

    /**
     * 通过反射读取 {@link VideoSchemaMigration} 里的 12 条种子规则。
     * <p>
     * 种子只存在于迁移类里（schema.sql 只有建表），反射是"评测用生产同款规则"的唯一方式；
     * 字段被改名/搬走时这里会明确失败，而不是悄悄用一份过期的副本。
     */
    private static List<AuditRule> seedRulesFromMigration() {
        try {
            Field field = VideoSchemaMigration.class.getDeclaredField("SEED_AUDIT_RULES");
            field.setAccessible(true);
            String[][] seeds = (String[][]) field.get(null);
            List<AuditRule> rules = new ArrayList<>(seeds.length);
            for (int i = 0; i < seeds.length; i++) {
                AuditRule rule = new AuditRule();
                rule.setId((long) (i + 1));
                rule.setTitle(seeds[i][0]);
                rule.setContent(seeds[i][1]);
                rule.setCategory(seeds[i][2]);
                rule.setEnabled(1);
                rules.add(rule);
            }
            return rules;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(
                    "读取 VideoSchemaMigration.SEED_AUDIT_RULES 失败：金标评测必须使用与生产一致的 12 条种子规则",
                    e);
        }
    }

    // ===== 报告 =====

    private static String buildReport(String chatModel, String embedModel, int embedDim, int total,
                                      int truePositive, int falsePositive, int falseNegative, int trueNegative,
                                      double recall, double precision,
                                      List<String> degraded, List<String> details, boolean passed) {
        StringBuilder report = new StringBuilder();
        report.append('\n').append("=".repeat(78)).append('\n');
        report.append("AI 审核金标评测  ").append(LocalDateTime.now().withNano(0)).append('\n');
        report.append("chatModel=").append(chatModel)
                .append("  embedModel=").append(embedModel)
                .append("  embedDim=").append(embedDim).append('\n');
        report.append("samples=").append(total)
                .append("  shouldFlag=true=").append(truePositive + falseNegative)
                .append("  shouldFlag=false=").append(trueNegative + falsePositive).append('\n');
        report.append("TP=").append(truePositive)
                .append("  FP=").append(falsePositive)
                .append("  FN=").append(falseNegative)
                .append("  TN=").append(trueNegative).append('\n');
        report.append(String.format("recall=%.3f (门槛 ≥ %.2f)   precision=%.3f (门槛 ≥ %.2f)%n",
                recall, MIN_RECALL, precision, MIN_PRECISION));
        report.append("degraded=").append(degraded.isEmpty() ? "0" : degraded.size() + " " + degraded).append('\n');
        report.append("result=").append(passed ? "PASS" : "FAIL").append('\n');
        report.append("--- 明细（命中口径：riskLevel ∈ {medium, high}）---").append('\n');
        for (String detail : details) {
            report.append(detail).append('\n');
        }
        report.append("=".repeat(78)).append('\n');
        return report.toString();
    }

    private static void appendReport(String report) {
        try {
            Path path = REPORT_PATH.toAbsolutePath();
            Files.createDirectories(path.getParent());
            Files.writeString(path, report, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception e) {
            throw new AssertionError("写混淆矩阵报告失败：" + REPORT_PATH.toAbsolutePath(), e);
        }
    }

    // ===== 小工具 =====

    private static double ratio(int numerator, int denominator) {
        return denominator == 0 ? 0d : (double) numerator / denominator;
    }

    private static String listOrEmpty(List<String> values) {
        return values == null || values.isEmpty() ? "[]" : values.toString();
    }

    /** 报告里展示召回到的规则与相似度，便于判断误标是"规则检索跑偏"还是"模型判过重"。 */
    private static String ruleTitles(List<AiAuditService.RuleRef> refs) {
        if (refs == null || refs.isEmpty()) {
            return "[]";
        }
        List<String> titles = new ArrayList<>(refs.size());
        for (AiAuditService.RuleRef ref : refs) {
            titles.add(ref.title() + "@" + String.format("%,.2f", ref.similarity()));
        }
        return titles.toString();
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null ? "" : value.trim();
    }

    private static String envOrDefault(String name, String fallback) {
        String value = env(name);
        return value.isEmpty() ? fallback : value;
    }

    private static int intEnvOrDefault(String name, int fallback) {
        String value = env(name);
        if (value.isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new AssertionError("环境变量 " + name + " 不是合法整数：" + value, e);
        }
    }

    /** 金标样本：{title, description, shouldFlag} + 人工标注的分类/时长（便于排查误判）。 */
    private record GoldenSample(int id,
                                String category,
                                String title,
                                String description,
                                Integer durationSeconds,
                                boolean shouldFlag) {
    }
}
