package com.videosite.service.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.videosite.entity.AuditRule;
import com.videosite.entity.Video;
import com.videosite.mapper.AuditRuleMapper;
import com.videosite.mapper.VideoMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI 审核提示的判定核心（第二十六章）。
 * <p>
 * 流程：启用规则向量检索（bge-m3，内存余弦，规则向量 Caffeine 缓存 1 小时）→ 把命中的规则编号与正文
 * 注入 prompt → {@link ChatClient} 输出强约束 JSON → 白名单/条数/编号校验 → 写 {@code videos.review_hint}。
 * <p>
 * 契约：
 * <ul>
 *   <li><b>只写 review_hint</b>：不改 review_status 或任何其它字段，AI 只提示、不参与通过/驳回。</li>
 *   <li><b>不抛异常</b>：{@link #assist(Video)}、{@link #rerun(Long)}、{@link #schedule(Long)} 在模型不可用 /
 *       返回坏 JSON / 向量检索失败时都返回 {@code degraded=true} 的 {@link AuditHint}（{@code riskLevel=null}）
 *       并记 WARN。唯一例外是 {@code rerun} 的视频不存在（{@link IllegalArgumentException}，管理端据此报错）。</li>
 *   <li><b>assist 对没有 id 的 Video 不落库</b>：金标评测 / 预判场景手工 new 出来的 Video 没有主键，
 *       只跑判定、不碰数据库；有 id 时才 UPDATE videos.review_hint。</li>
 *   <li><b>防重复烧钱</b>：已有 review_hint 的 contentHash 与 rulesVersion 都与当前一致、且上次分析成功
 *       （非 degraded）时直接复用，不再调用模型。</li>
 *   <li><b>同一个视频并发只算一次</b>：正在判定中的视频 id 记在 in-flight 表里（{@link ConcurrentHashMap#putIfAbsent}），
 *       提交瞬间上传回调 + 定时扫描 + 管理员狂点「重新分析」都不会同时打出多份模型请求；后到者直接返回
 *       当前已存 hint（没有就给 {@code degradedReason="in-flight"} 的降级值），不落库、不抛异常。</li>
 * </ul>
 */
@Service
public class AiAuditService {

    private static final Logger log = LoggerFactory.getLogger(AiAuditService.class);

    /** 注入 prompt 的规则条数上限 */
    static final int RULE_TOPK = 3;
    /** 规则相似度阈值，低于它视为未命中 */
    static final double RULE_MIN_SIMILARITY = 0.30;
    /** 参与检索的启用规则上限（与规则维护接口的 30 条上限一致） */
    static final int MAX_ENABLED_RULES = 30;
    /** 提示里最多列几条可疑原因 */
    static final int MAX_REASONS = 3;
    /** 每条可疑原因最多几个字 */
    static final int MAX_REASON_CHARS = 60;
    /** 简介送进 prompt 前的截断长度 */
    static final int MAX_DESCRIPTION_CHARS = 500;
    /** 规则正文送进 prompt 前的截断长度 */
    static final int MAX_RULE_CONTENT_CHARS = 300;

    private static final String RULE_CACHE_KEY = "rules";
    private static final String EMPTY_VALUE = "（无）";
    private static final String DEFAULT_SUGGESTION = "人工重点看";

    private static final Set<String> RISK_LEVELS = Set.of("low", "medium", "high");
    private static final Set<String> SUGGESTIONS = Set.of("通过", "人工重点看");

    private static final String SYSTEM_PROMPT = """
            你是视频网站的内容审核助手。审核员看你的提示后自己决定通过还是驳回，你不做最终决定。

            只输出一个 JSON 对象，不要输出解释、不要用 markdown 代码块：
            {"riskLevel":"low|medium|high","suggestion":"通过|人工重点看","reasons":["可疑原因"],"ruleRefs":[{"ruleId":1}]}

            硬约束（违反即视为无效输出）：
            1. riskLevel 只能是 low / medium / high；
            2. suggestion 只能是 通过 或 人工重点看；
            3. 拿不准时 riskLevel 不得高于 medium，且 suggestion 必须是 人工重点看；
            4. reasons 最多 3 条、每条不超过 60 字，必须具体指向标题或简介里的问题，不要空泛套话；
            5. ruleRefs 只能引用下面给出的规则编号，没有命中就给空数组；
            6. 不得输出任何"如何规避审核/规避检测"的建议。
            """;

    private final ChatClient chatClient;
    private final EmbeddingClient embeddingClient;
    private final AuditRuleMapper auditRuleMapper;
    private final VideoMapper videoMapper;
    private final ObjectMapper objectMapper;
    private final String chatModel;
    private final Cache<String, RuleVectors> ruleVectorCache;
    /** 正在判定的视频 id（in-flight 去重）：同一视频并发触发时只让一个真正调模型。 */
    private final ConcurrentHashMap<Long, Boolean> inFlight = new ConcurrentHashMap<>();

    public AiAuditService(ChatClient chatClient,
                          EmbeddingClient embeddingClient,
                          AuditRuleMapper auditRuleMapper,
                          VideoMapper videoMapper,
                          ObjectMapper objectMapper,
                          @Value("${ai.chat.model:}") String chatModel) {
        this.chatClient = chatClient;
        this.embeddingClient = embeddingClient;
        this.auditRuleMapper = auditRuleMapper;
        this.videoMapper = videoMapper;
        this.objectMapper = objectMapper;
        this.chatModel = chatModel;
        this.ruleVectorCache = Caffeine.newBuilder()
                .maximumSize(8)
                .expireAfterWrite(Duration.ofHours(1))
                .build();
    }

    /** 提示里引用的规则（只允许引用本次检索命中的规则）。 */
    public record RuleRef(long ruleId, String title, double similarity) {
    }

    /** 落进 {@code videos.review_hint} 的 JSON 契约，字段名与前端约定一致。 */
    public record AuditHint(String riskLevel,
                            String suggestion,
                            List<String> reasons,
                            List<RuleRef> ruleRefs,
                            String contentHash,
                            String rulesVersion,
                            String model,
                            String at,
                            long elapsedMs,
                            boolean degraded,
                            String degradedReason) {
    }

    /** 规则向量缓存项：version 变了（规则增删改）就视为失效。 */
    private record RuleVectors(String version, List<RuleVector> items) {
    }

    private record RuleVector(AuditRule rule, float[] vector) {
    }

    /** 本次检索命中的规则 + 相似度，prompt 与 ruleRefs 共用。 */
    private record RuleHit(AuditRule rule, double similarity) {
    }

    /** 解析后的中间结果，统一由 {@link #finish} 补上 contentHash / model / at / elapsedMs。 */
    private record HintDraft(String riskLevel,
                             String suggestion,
                             List<String> reasons,
                             List<RuleRef> ruleRefs,
                             boolean degraded,
                             String degradedReason) {

        static HintDraft degraded(String reason) {
            return new HintDraft(null, DEFAULT_SUGGESTION, List.of(), List.of(), true, reason);
        }
    }

    /**
     * 同步判定并返回提示（供金标评测与预判使用）。
     * <p>
     * 内容与规则集都没变、且上次分析成功时不重复调用模型；同一视频已有判定在跑时也不重复调用
     * （返回当前已存 hint，没有则返回 {@code degradedReason="in-flight"} 的降级值）。任何 AI / 检索 / 序列化
     * 失败都返回 {@code degraded=true} 的 {@link AuditHint}，<b>不抛异常</b>。
     * <p>
     * <b>落库规则</b>：{@code video.getId() != null} 时把 JSON 写入 {@code videos.review_hint}；
     * 没有 id 的 Video（金标评测手工构造）只返回结果、不落库。
     */
    public AuditHint assist(Video video) {
        return analyze(video, video != null && video.getId() != null);
    }

    /**
     * 管理端「重新分析」：载入视频 → 判定 → 落库，同步返回最新提示。
     * <p>
     * AI 失败时返回 degraded hint，不抛异常；上一次是 degraded 且内容未变时也会真正重跑一次。
     * 该视频已有一份判定在跑时直接返回当前已存 hint（没有则 in-flight 降级值），不重复烧模型。
     *
     * @throws IllegalArgumentException 视频不存在（唯一会外抛的情况，调用方据此提示「视频不存在」）
     */
    public AuditHint rerun(Long videoId) {
        Video video = videoId == null ? null : videoMapper.selectById(videoId);
        if (video == null) {
            throw new IllegalArgumentException("视频不存在");
        }
        return analyze(video, true);
    }

    /**
     * 上传完成 / 作者重新提交后异步触发（独立线程池 {@code aiAuditExecutor}，不占用缩略图线程）。
     * <p>
     * 异常绝不外抛：{@code @Async} 线程里抛了也没人接，只会污染日志。
     */
    @Async("aiAuditExecutor")
    public void schedule(Long videoId) {
        try {
            Video video = videoId == null ? null : videoMapper.selectById(videoId);
            if (video == null) {
                log.debug("AI 审核跳过：视频不存在，videoId={}", videoId);
                return;
            }
            analyze(video, true);
        } catch (Exception e) {
            log.warn("AI 审核异步执行失败：videoId={}, error={}", videoId, e.getMessage(), e);
        }
    }

    /** 规则增删改后清空规则向量缓存。 */
    public void invalidateRuleCache() {
        ruleVectorCache.invalidateAll();
    }

    // ===== 判定主流程 =====

    private AuditHint analyze(Video video, boolean persist) {
        long startedAt = System.currentTimeMillis();
        String hash = video == null ? "" : contentHash(video.getTitle(), video.getDescription());

        List<AuditRule> rules = List.of();
        String rulesVersion = "0:0:0";
        try {
            rules = loadEnabledRules();
            rulesVersion = rulesVersion(rules);
        } catch (Exception e) {
            log.warn("AI 审核：读取审核规则失败，降级为无规则命中：{}", e.getMessage());
        }

        if (video == null) {
            return finish(HintDraft.degraded("unexpected"), hash, rulesVersion, startedAt);
        }

        // 防重复计算：内容与规则集都没变、且上次分析成功 → 直接复用，不再调模型
        AuditHint stored = parseStoredHint(video.getReviewHint());
        if (stored != null
                && !stored.degraded()
                && hash.equals(stored.contentHash())
                && rulesVersion.equals(stored.rulesVersion())) {
            log.debug("AI 审核跳过：内容与规则集未变，videoId={}", video.getId());
            return stored;
        }

        Long videoId = video.getId();
        if (videoId != null && inFlight.putIfAbsent(videoId, Boolean.TRUE) != null) {
            // 同一视频已有一份判定在跑：不重复烧模型，直接给调用方一个可用结果
            log.debug("AI 审核跳过：该视频已有判定在跑，videoId={}", videoId);
            return currentHintOrDegraded(video, hash, rulesVersion, startedAt);
        }

        try {
            List<RuleHit> hits = List.of();
            String userPrompt;
            try {
                hits = retrieveRules(video, rules, rulesVersion);
                userPrompt = buildUserPrompt(video, hits);
            } catch (Exception e) {
                // 向量检索出任何意外都只是"少了规则提示"，不能拖垮整条判定
                log.warn("AI 审核：规则检索失败，降级为无规则命中：videoId={}, error={}", video.getId(), e.getMessage());
                hits = List.of();
                userPrompt = buildUserPrompt(video, hits);
            }

            HintDraft draft;
            try {
                String raw = chatClient.complete(SYSTEM_PROMPT, userPrompt);
                draft = parseModelOutput(raw, hits);
            } catch (AiUnavailableException e) {
                log.warn("AI 审核降级（模型不可用）：videoId={}, error={}", video.getId(), e.getMessage());
                draft = HintDraft.degraded("ai-unavailable");
            } catch (Exception e) {
                log.warn("AI 审核降级（未预期错误）：videoId={}, error={}", video.getId(), e.getMessage(), e);
                draft = HintDraft.degraded("unexpected");
            }

            AuditHint hint = finish(draft, hash, rulesVersion, startedAt);
            if (persist) {
                persist(video, hint);
            }
            return hint;
        } finally {
            if (videoId != null) {
                inFlight.remove(videoId);
            }
        }
    }

    /** 并发撞车时的兜底：优先返回库里已存的提示，没有就返回 in-flight 降级值。 */
    private AuditHint currentHintOrDegraded(Video video, String hash, String rulesVersion, long startedAt) {
        AuditHint stored = parseStoredHint(video.getReviewHint());
        if (stored != null) {
            return stored;
        }
        return finish(HintDraft.degraded("in-flight"), hash, rulesVersion, startedAt);
    }

    private AuditHint finish(HintDraft draft, String hash, String rulesVersion, long startedAt) {
        long elapsedMs = Math.max(0, System.currentTimeMillis() - startedAt);
        return new AuditHint(
                draft.riskLevel(),
                draft.suggestion(),
                draft.reasons(),
                draft.ruleRefs(),
                hash,
                rulesVersion,
                chatModel,
                LocalDateTime.now().withNano(0).toString(),
                elapsedMs,
                draft.degraded(),
                draft.degradedReason());
    }

    private void persist(Video video, AuditHint hint) {
        try {
            String json = objectMapper.writeValueAsString(hint);
            videoMapper.update(null, new LambdaUpdateWrapper<Video>()
                    .set(Video::getReviewHint, json)
                    .eq(Video::getId, video.getId()));
        } catch (Exception e) {
            log.warn("AI 审核结果落库失败：videoId={}, error={}", video.getId(), e.getMessage());
        }
    }

    // ===== 规则检索 =====

    private List<AuditRule> loadEnabledRules() {
        LambdaQueryWrapper<AuditRule> query = Wrappers.<AuditRule>lambdaQuery()
                .eq(AuditRule::getEnabled, 1)
                .orderByAsc(AuditRule::getId)
                .last("LIMIT " + MAX_ENABLED_RULES);
        List<AuditRule> rules = auditRuleMapper.selectList(query);
        return rules == null ? List.of() : rules;
    }

    /** {@code 启用规则数:最大id:最大updatedAt}，无规则时 {@code 0:0:0}。 */
    private static String rulesVersion(List<AuditRule> rules) {
        if (rules == null || rules.isEmpty()) {
            return "0:0:0";
        }
        long maxId = 0;
        LocalDateTime maxUpdatedAt = null;
        for (AuditRule rule : rules) {
            if (rule.getId() != null) {
                maxId = Math.max(maxId, rule.getId());
            }
            LocalDateTime updatedAt = rule.getUpdatedAt();
            if (updatedAt != null && (maxUpdatedAt == null || updatedAt.isAfter(maxUpdatedAt))) {
                maxUpdatedAt = updatedAt;
            }
        }
        return rules.size() + ":" + maxId + ":" + (maxUpdatedAt == null ? "0" : maxUpdatedAt.toString());
    }

    /**
     * 规则向量（Caffeine 缓存 1 小时）：构建失败说明嵌入服务不可用，降级为"无规则命中"但仍继续做纯判断。
     */
    private RuleVectors ruleVectors(List<AuditRule> rules, String version) {
        RuleVectors cached = ruleVectorCache.getIfPresent(RULE_CACHE_KEY);
        if (cached != null && cached.version().equals(version)) {
            return cached;
        }
        try {
            List<String> contents = new ArrayList<>(rules.size());
            for (AuditRule rule : rules) {
                contents.add(rule.getContent() == null ? "" : rule.getContent());
            }
            List<float[]> vectors = embeddingClient.embedAll(contents);
            if (vectors == null || vectors.size() != rules.size()) {
                throw new AiUnavailableException("规则向量条数不符：期望 " + rules.size()
                        + "，实际 " + (vectors == null ? 0 : vectors.size()));
            }
            List<RuleVector> items = new ArrayList<>(rules.size());
            for (int i = 0; i < rules.size(); i++) {
                items.add(new RuleVector(rules.get(i), vectors.get(i)));
            }
            RuleVectors built = new RuleVectors(version, List.copyOf(items));
            ruleVectorCache.put(RULE_CACHE_KEY, built);
            return built;
        } catch (Exception e) {
            log.warn("AI 审核：规则向量构建失败，降级为无规则命中：{}", e.getMessage());
            return new RuleVectors(version, List.of());
        }
    }

    private List<RuleHit> retrieveRules(Video video, List<AuditRule> rules, String version) {
        if (rules.isEmpty()) {
            return List.of();
        }
        RuleVectors ruleVectors = ruleVectors(rules, version);
        if (ruleVectors.items().isEmpty()) {
            return List.of();
        }
        float[] queryVector;
        try {
            queryVector = embeddingClient.embed(safe(video.getTitle()) + "\n" + safe(video.getDescription()));
        } catch (Exception e) {
            log.warn("AI 审核：查询向量生成失败，降级为无规则命中：{}", e.getMessage());
            return List.of();
        }
        List<RuleHit> scored = new ArrayList<>();
        for (RuleVector item : ruleVectors.items()) {
            double similarity = cosine(queryVector, item.vector());
            if (similarity >= RULE_MIN_SIMILARITY) {
                scored.add(new RuleHit(item.rule(), similarity));
            }
        }
        scored.sort(Comparator.comparingDouble(RuleHit::similarity).reversed());
        return List.copyOf(scored.subList(0, Math.min(RULE_TOPK, scored.size())));
    }

    // ===== Prompt =====

    private String buildUserPrompt(Video video, List<RuleHit> hits) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("标题：").append(blankToEmptyValue(video.getTitle())).append('\n');
        prompt.append("简介：").append(blankToEmptyValue(abbreviate(safe(video.getDescription()), MAX_DESCRIPTION_CHARS)))
                .append('\n');
        prompt.append("时长：").append(video.getDuration() == null ? "未知" : video.getDuration() + " 秒").append('\n');
        prompt.append("命中的社区规则：");
        if (hits.isEmpty()) {
            prompt.append(EMPTY_VALUE);
        } else {
            for (int i = 0; i < hits.size(); i++) {
                RuleHit hit = hits.get(i);
                prompt.append('\n')
                        .append(i + 1).append(". #").append(hit.rule().getId())
                        .append(' ').append(safe(hit.rule().getTitle()))
                        .append("：").append(abbreviate(safe(hit.rule().getContent()), MAX_RULE_CONTENT_CHARS));
            }
        }
        return prompt.toString();
    }

    // ===== 解析与校验（宽进严出）=====

    private HintDraft parseModelOutput(String raw, List<RuleHit> hits) {
        String json = extractJson(raw);
        if (json == null) {
            return HintDraft.degraded("bad-json");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (Exception e) {
            return HintDraft.degraded("bad-json");
        }
        if (root == null || !root.isObject()) {
            return HintDraft.degraded("bad-json");
        }

        String riskLevel = root.path("riskLevel").asText("").trim().toLowerCase(Locale.ROOT);
        if (!RISK_LEVELS.contains(riskLevel)) {
            riskLevel = "medium";
        }
        String suggestion = root.path("suggestion").asText("").trim();
        if (!SUGGESTIONS.contains(suggestion)) {
            suggestion = DEFAULT_SUGGESTION;
        }

        List<String> reasons = new ArrayList<>(MAX_REASONS);
        for (JsonNode node : root.path("reasons")) {
            if (reasons.size() >= MAX_REASONS) {
                break;
            }
            String reason = abbreviate(safe(node.asText("")), MAX_REASON_CHARS);
            if (!reason.isEmpty()) {
                reasons.add(reason);
            }
        }

        Map<Long, RuleHit> hitsById = new LinkedHashMap<>();
        for (RuleHit hit : hits) {
            if (hit.rule().getId() != null) {
                hitsById.put(hit.rule().getId(), hit);
            }
        }
        List<RuleRef> ruleRefs = new ArrayList<>(RULE_TOPK);
        for (JsonNode node : root.path("ruleRefs")) {
            if (ruleRefs.size() >= RULE_TOPK) {
                break;
            }
            long ruleId = node.path("ruleId").asLong(0);
            RuleHit hit = hitsById.get(ruleId);
            if (hit == null || ruleRefs.stream().anyMatch(ref -> ref.ruleId() == ruleId)) {
                continue;
            }
            ruleRefs.add(new RuleRef(ruleId, safe(hit.rule().getTitle()), roundSimilarity(hit.similarity())));
        }

        return new HintDraft(riskLevel, suggestion, List.copyOf(reasons), List.copyOf(ruleRefs), false, null);
    }

    /** 解析已落库的 review_hint（用于防重复计算）；解析不了返回 null，走正常重算。 */
    private AuditHint parseStoredHint(String reviewHint) {
        if (reviewHint == null || reviewHint.isBlank()) {
            return null;
        }
        String json = extractJson(reviewHint);
        if (json == null) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            if (root == null || !root.isObject()) {
                return null;
            }
            List<String> reasons = new ArrayList<>();
            for (JsonNode node : root.path("reasons")) {
                reasons.add(node.asText(""));
            }
            List<RuleRef> ruleRefs = new ArrayList<>();
            for (JsonNode node : root.path("ruleRefs")) {
                ruleRefs.add(new RuleRef(
                        node.path("ruleId").asLong(0),
                        node.path("title").asText(""),
                        node.path("similarity").asDouble(0)));
            }
            return new AuditHint(
                    root.hasNonNull("riskLevel") ? root.get("riskLevel").asText() : null,
                    root.path("suggestion").asText(""),
                    List.copyOf(reasons),
                    List.copyOf(ruleRefs),
                    root.path("contentHash").asText(""),
                    root.path("rulesVersion").asText(""),
                    root.path("model").asText(""),
                    root.path("at").asText(""),
                    root.path("elapsedMs").asLong(0),
                    root.path("degraded").asBoolean(false),
                    root.hasNonNull("degradedReason") ? root.get("degradedReason").asText() : null);
        } catch (Exception e) {
            return null;
        }
    }

    // ===== 静态工具 =====

    /** {@code sha256(title + "\n" + description)}，用于判断视频内容是否变化。 */
    public static String contentHash(String title, String description) {
        String text = safe(title) + "\n" + safe(description);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /** 从首个 {@code &#123;} 截到末个 {@code &#125;}（容忍代码块与前后废话）；找不到返回 null。 */
    public static String extractJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        return text.substring(start, end + 1);
    }

    /** 余弦相似度；向量缺失 / 长度不一致 / 零向量一律返回 0（视为未命中）。 */
    public static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length) {
            return 0;
        }
        double dot = 0;
        double normA = 0;
        double normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA <= 0 || normB <= 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private static double roundSimilarity(double similarity) {
        return Math.round(similarity * 1000) / 1000.0;
    }

    private static String abbreviate(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxChars ? text : text.substring(0, maxChars);
    }

    private static String blankToEmptyValue(String text) {
        String safe = safe(text);
        return safe.isEmpty() ? EMPTY_VALUE : abbreviate(safe, MAX_DESCRIPTION_CHARS);
    }

    private static String safe(String text) {
        return text == null ? "" : text.trim();
    }
}