package com.videosite.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.videosite.dto.AiSettingsUpdateRequest;
import com.videosite.dto.AiSettingsView;
import com.videosite.entity.AppConfig;
import com.videosite.mapper.AppConfigMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * AI 设置服务（ch28：AI 设置管理页）——配置读取层 + 客户端热重建。
 * <p>
 * 生效语义：<b>DB 行存在即生效（含空串），无行才回落 env/yml 默认</b>。启动时由
 * {@code AiSettingsInitializer} 把当时的 env 默认补种进表中不存在的键（密钥加密入库），
 * 绝不改写已存在的行——之后页面即事实上的配置源。清除 api-key = 写入空串
 * （粘滞：不回落 env、重启补种后仍为空）；停用某路能力用 {@code enabled} 开关。
 * <p>
 * 读取带 Caffeine 缓存（60s TTL）；任何写操作 {@code invalidateAll()} 并递增版本号。
 * 客户端（transport / ChatClient / EmbeddingClient / RerankClient）按版本号惰性重建为
 * 不可变实例——配置变更后下一次访问即用新配置，无需重启；客户端类文件零改动。
 * <p>
 * 掩码规则：长度 ≥ 8 → {@code 前3位****后4位}，否则 {@code ****}。任何日志与接口响应
 * 不得出现完整 key。
 */
@Service
public class AiSettingsService {

    private static final Logger log = LoggerFactory.getLogger(AiSettingsService.class);

    public static final String KEY_CHAT_ENABLED = "ai.chat.enabled";
    public static final String KEY_CHAT_BASE_URL = "ai.chat.base-url";
    public static final String KEY_CHAT_API_KEY = "ai.chat.api-key";
    public static final String KEY_CHAT_MODEL = "ai.chat.model";
    public static final String KEY_CHAT_MAX_TOKENS = "ai.chat.max-tokens";

    public static final String KEY_EMBED_ENABLED = "ai.embed.enabled";
    public static final String KEY_EMBED_BASE_URL = "ai.embed.base-url";
    public static final String KEY_EMBED_API_KEY = "ai.embed.api-key";
    public static final String KEY_EMBED_MODEL = "ai.embed.model";
    public static final String KEY_EMBED_DIM = "ai.embed.dim";

    public static final String KEY_RERANK_ENABLED = "ai.rerank.enabled";
    public static final String KEY_RERANK_BASE_URL = "ai.rerank.base-url";
    public static final String KEY_RERANK_API_KEY = "ai.rerank.api-key";
    public static final String KEY_RERANK_MODEL = "ai.rerank.model";

    public static final String KEY_CONNECT_TIMEOUT_SECONDS = "ai.connect-timeout-seconds";
    public static final String KEY_READ_TIMEOUT_SECONDS = "ai.read-timeout-seconds";
    public static final String KEY_SUGGEST_TAGS = "ai.suggest.tags";
    public static final String KEY_SUGGEST_CACHE_MINUTES = "ai.suggest.cache-minutes";

    /** 全部 18 个配置键（补种与失效用）。 */
    private static final List<String> ALL_KEYS = List.of(
            KEY_CHAT_ENABLED, KEY_CHAT_BASE_URL, KEY_CHAT_API_KEY, KEY_CHAT_MODEL, KEY_CHAT_MAX_TOKENS,
            KEY_EMBED_ENABLED, KEY_EMBED_BASE_URL, KEY_EMBED_API_KEY, KEY_EMBED_MODEL, KEY_EMBED_DIM,
            KEY_RERANK_ENABLED, KEY_RERANK_BASE_URL, KEY_RERANK_API_KEY, KEY_RERANK_MODEL,
            KEY_CONNECT_TIMEOUT_SECONDS, KEY_READ_TIMEOUT_SECONDS, KEY_SUGGEST_TAGS, KEY_SUGGEST_CACHE_MINUTES);

    private static final int BASE_URL_MAX = 300;
    private static final int MODEL_MAX = 100;
    private static final int API_KEY_MAX = 200;
    private static final int MAX_TOKENS_MIN = 64;
    private static final int MAX_TOKENS_MAX = 4096;
    private static final int TIMEOUT_MIN = 1;
    private static final int TIMEOUT_MAX = 60;
    private static final int TAGS_MAX_COUNT = 50;
    private static final int TAG_MAX_LENGTH = 20;
    private static final int CACHE_MINUTES_MIN = 1;
    private static final int CACHE_MINUTES_MAX = 1440;

    private static final long CACHE_TTL_SECONDS = 60;

    private final AppConfigMapper mapper;
    private final SecretCipher cipher;

    // env 默认层（构造器 @Value 注入；仅当表中无对应行时生效）
    private final boolean chatEnabled;
    private final String chatBaseUrl;
    private final String chatApiKey;
    private final String chatModel;
    private final int chatMaxTokens;
    private final boolean embedEnabled;
    private final String embedBaseUrl;
    private final String embedApiKey;
    private final String embedModel;
    private final int embedDim;
    private final boolean rerankEnabled;
    private final String rerankBaseUrl;
    private final String rerankApiKey;
    private final String rerankModel;
    private final int connectTimeoutSeconds;
    private final int readTimeoutSeconds;
    private final String suggestTagsCsv;
    private final int suggestCacheMinutes;

    /** 值缓存：Optional.of = DB 行存在（含空串粘滞），Optional.empty = 无行（回落 env 默认）。 */
    private final Cache<String, Optional<String>> cache;

    /** 客户端 bundle 版本号：每次写操作 +1，触发惰性重建。 */
    private final AtomicLong version = new AtomicLong();

    private volatile Clients clients;

    /**
     * @param mapper            app_config 表访问
     * @param cipher            api-key 加解密
     * @param chatEnabled       env 默认：AI_CHAT_ENABLED
     * @param chatBaseUrl       env 默认：AI_CHAT_BASE_URL
     * @param chatApiKey        env 默认：AI_CHAT_API_KEY
     * @param chatModel         env 默认：AI_CHAT_MODEL
     * @param chatMaxTokens     env 默认：AI_CHAT_MAX_TOKENS
     * @param embedEnabled      env 默认：AI_EMBED_ENABLED
     * @param embedBaseUrl      env 默认：AI_EMBED_BASE_URL
     * @param embedApiKey       env 默认：AI_EMBED_API_KEY
     * @param embedModel        env 默认：AI_EMBED_MODEL
     * @param embedDim          env 默认：AI_EMBED_DIM
     * @param rerankEnabled     env 默认：AI_RERANK_ENABLED
     * @param rerankBaseUrl     env 默认：AI_RERANK_BASE_URL
     * @param rerankApiKey      env 默认：AI_RERANK_API_KEY
     * @param rerankModel       env 默认：AI_RERANK_MODEL
     * @param connectTimeoutSeconds ai.connect-timeout-seconds
     * @param readTimeoutSeconds    ai.read-timeout-seconds
     * @param suggestTagsCsv        ai.suggest.tags
     * @param suggestCacheMinutes   ai.suggest.cache-minutes
     */
    public AiSettingsService(
            AppConfigMapper mapper,
            SecretCipher cipher,
            @Value("${AI_CHAT_ENABLED:true}") boolean chatEnabled,
            @Value("${AI_CHAT_BASE_URL:}") String chatBaseUrl,
            @Value("${AI_CHAT_API_KEY:}") String chatApiKey,
            @Value("${AI_CHAT_MODEL:Qwen/Qwen2.5-7B-Instruct}") String chatModel,
            @Value("${AI_CHAT_MAX_TOKENS:512}") int chatMaxTokens,
            @Value("${AI_EMBED_ENABLED:true}") boolean embedEnabled,
            @Value("${AI_EMBED_BASE_URL:}") String embedBaseUrl,
            @Value("${AI_EMBED_API_KEY:}") String embedApiKey,
            @Value("${AI_EMBED_MODEL:text-embedding-v4}") String embedModel,
            @Value("${AI_EMBED_DIM:1024}") int embedDim,
            @Value("${AI_RERANK_ENABLED:true}") boolean rerankEnabled,
            @Value("${AI_RERANK_BASE_URL:}") String rerankBaseUrl,
            @Value("${AI_RERANK_API_KEY:}") String rerankApiKey,
            @Value("${AI_RERANK_MODEL:BAAI/bge-reranker-v2-m3}") String rerankModel,
            @Value("${ai.connect-timeout-seconds:5}") int connectTimeoutSeconds,
            @Value("${ai.read-timeout-seconds:30}") int readTimeoutSeconds,
            @Value("${ai.suggest.tags:游戏,攻略,动画,音乐,科技,生活,影视,美食,旅行,学习,搞笑,体育}") String suggestTagsCsv,
            @Value("${ai.suggest.cache-minutes:30}") int suggestCacheMinutes) {
        this.mapper = mapper;
        this.cipher = cipher;
        this.chatEnabled = chatEnabled;
        this.chatBaseUrl = chatBaseUrl;
        this.chatApiKey = chatApiKey;
        this.chatModel = chatModel;
        this.chatMaxTokens = chatMaxTokens;
        this.embedEnabled = embedEnabled;
        this.embedBaseUrl = embedBaseUrl;
        this.embedApiKey = embedApiKey;
        this.embedModel = embedModel;
        this.embedDim = embedDim;
        this.rerankEnabled = rerankEnabled;
        this.rerankBaseUrl = rerankBaseUrl;
        this.rerankApiKey = rerankApiKey;
        this.rerankModel = rerankModel;
        this.connectTimeoutSeconds = connectTimeoutSeconds;
        this.readTimeoutSeconds = readTimeoutSeconds;
        this.suggestTagsCsv = suggestTagsCsv;
        this.suggestCacheMinutes = suggestCacheMinutes;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(CACHE_TTL_SECONDS))
                .build();
    }

    // ===== 读取层 =====

    /**
     * 读一个配置值：DB 行存在（is_secret=1 先解密）用 DB 值（含空串），否则 env 默认。
     */
    public String get(String key) {
        Optional<String> cached = cache.getIfPresent(key);
        if (cached != null) {
            return cached.orElse(envDefault(key));
        }
        AppConfig row = mapper.selectById(key);
        Optional<String> resolved = row == null
                ? Optional.empty()
                : Optional.of(resolveRow(row));
        cache.put(key, resolved);
        return resolved.orElse(envDefault(key));
    }

    /** 读一个整型配置值；DB 值非法时回落 env 默认。 */
    public int getInt(String key) {
        String raw = get(key);
        if (raw != null) {
            try {
                return Integer.parseInt(raw.trim());
            } catch (NumberFormatException ignored) {
                // 落到 env 默认
            }
        }
        return envIntDefault(key);
    }

    /** 建议标签白名单（每次调用读取，供 AiSuggestService 动态使用）。 */
    public List<String> suggestTags() {
        return parseTags(get(KEY_SUGGEST_TAGS));
    }

    /**
     * 可用判定：{@code enabled && baseUrl 非空 && apiKey 非空}（与客户端 isEnabled() 语义一致）。
     *
     * @param capability chat / embed / rerank
     */
    public boolean available(String capability) {
        return switch (capability) {
            case "chat" -> getBoolean(KEY_CHAT_ENABLED)
                    && !get(KEY_CHAT_BASE_URL).isBlank()
                    && !get(KEY_CHAT_API_KEY).isBlank();
            case "embed" -> getBoolean(KEY_EMBED_ENABLED)
                    && !get(KEY_EMBED_BASE_URL).isBlank()
                    && !get(KEY_EMBED_API_KEY).isBlank();
            case "rerank" -> getBoolean(KEY_RERANK_ENABLED)
                    && !get(KEY_RERANK_BASE_URL).isBlank()
                    && !get(KEY_RERANK_API_KEY).isBlank();
            default -> throw new IllegalArgumentException("未知的能力类型：" + capability);
        };
    }

    /** 掩码：长度 ≥ 8 → 前3位****后4位，否则 ****；空 key 返回空串。 */
    public String mask(String apiKey) {
        if (apiKey == null || apiKey.isEmpty()) {
            return "";
        }
        return apiKey.length() >= 8
                ? apiKey.substring(0, 3) + "****" + apiKey.substring(apiKey.length() - 4)
                : "****";
    }

    // ===== 客户端访问（按版本号惰性重建） =====

    public AiTransport transport() {
        return bundle().transport();
    }

    public ChatClient chatClient() {
        return bundle().chatClient();
    }

    public EmbeddingClient embeddingClient() {
        return bundle().embeddingClient();
    }

    public RerankClient rerankClient() {
        return bundle().rerankClient();
    }

    public String chatModel() {
        return get(KEY_CHAT_MODEL);
    }

    /** 不可变客户端集合：version 不符即整体重建。 */
    private record Clients(long version, AiTransport transport, ChatClient chatClient,
                           EmbeddingClient embeddingClient, RerankClient rerankClient) {
    }

    /** 双重检查：fast path 只做两次 volatile 读。 */
    private Clients bundle() {
        Clients current = this.clients;
        if (current != null && current.version == version.get()) {
            return current;
        }
        synchronized (this) {
            current = this.clients;
            if (current != null && current.version == version.get()) {
                return current;
            }
            Clients rebuilt = buildClients();
            this.clients = rebuilt;
            return rebuilt;
        }
    }

    /** 装配方式与 AiConfig 原有 @Bean 完全一致（客户端构造器原样搬运）。 */
    private Clients buildClients() {
        AiTransport transport = new JdkHttpTransport(
                Duration.ofSeconds(getInt(KEY_CONNECT_TIMEOUT_SECONDS)),
                Duration.ofSeconds(getInt(KEY_READ_TIMEOUT_SECONDS)));
        ChatClient chat = new ChatClient(transport, new ObjectMapper(),
                get(KEY_CHAT_BASE_URL), get(KEY_CHAT_API_KEY), get(KEY_CHAT_MODEL),
                getInt(KEY_CHAT_MAX_TOKENS));
        EmbeddingClient embed = new EmbeddingClient(transport, new ObjectMapper(),
                get(KEY_EMBED_BASE_URL), get(KEY_EMBED_API_KEY), get(KEY_EMBED_MODEL),
                getInt(KEY_EMBED_DIM));
        RerankClient rerank = new RerankClient(transport, new ObjectMapper(),
                get(KEY_RERANK_BASE_URL), get(KEY_RERANK_API_KEY), get(KEY_RERANK_MODEL));
        return new Clients(version.get(), transport, chat, embed, rerank);
    }

    // ===== 写入层 =====

    /**
     * 分组保存。校验全部通过才开始写库（一条失败整体不写），写完失效缓存并递增版本号。
     *
     * @param group chat / embed / rerank / global
     */
    public synchronized void updateGroup(String group, AiSettingsUpdateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        switch (group == null ? "" : group) {
            case "chat" -> updateChat(request);
            case "embed" -> updateEmbed(request);
            case "rerank" -> updateRerank(request);
            case "global" -> updateGlobal(request);
            default -> throw new IllegalArgumentException("未知的配置分组：" + group);
        }
        cache.invalidateAll();
        version.incrementAndGet();
    }

    private void updateChat(AiSettingsUpdateRequest request) {
        validateCommon(request);
        if (request.getMaxTokens() != null
                && (request.getMaxTokens() < MAX_TOKENS_MIN || request.getMaxTokens() > MAX_TOKENS_MAX)) {
            throw new IllegalArgumentException("maxTokens 必须在 " + MAX_TOKENS_MIN + "–" + MAX_TOKENS_MAX + " 之间");
        }
        writeCapability(KEY_CHAT_ENABLED, KEY_CHAT_BASE_URL, KEY_CHAT_API_KEY, KEY_CHAT_MODEL, request);
        if (request.getMaxTokens() != null) {
            write(KEY_CHAT_MAX_TOKENS, String.valueOf(request.getMaxTokens()), false);
        }
    }

    private void updateEmbed(AiSettingsUpdateRequest request) {
        validateCommon(request);
        writeCapability(KEY_EMBED_ENABLED, KEY_EMBED_BASE_URL, KEY_EMBED_API_KEY, KEY_EMBED_MODEL, request);
    }

    private void updateRerank(AiSettingsUpdateRequest request) {
        validateCommon(request);
        writeCapability(KEY_RERANK_ENABLED, KEY_RERANK_BASE_URL, KEY_RERANK_API_KEY, KEY_RERANK_MODEL, request);
    }

    private void updateGlobal(AiSettingsUpdateRequest request) {
        if (request.getConnectTimeoutSeconds() != null
                && (request.getConnectTimeoutSeconds() < TIMEOUT_MIN || request.getConnectTimeoutSeconds() > TIMEOUT_MAX)) {
            throw new IllegalArgumentException("连接超时必须在 " + TIMEOUT_MIN + "–" + TIMEOUT_MAX + " 秒之间");
        }
        if (request.getReadTimeoutSeconds() != null
                && (request.getReadTimeoutSeconds() < TIMEOUT_MIN || request.getReadTimeoutSeconds() > TIMEOUT_MAX)) {
            throw new IllegalArgumentException("读取超时必须在 " + TIMEOUT_MIN + "–" + TIMEOUT_MAX + " 秒之间");
        }
        List<String> tags = null;
        if (request.getSuggestTags() != null) {
            tags = normalizeTags(request.getSuggestTags());
        }
        if (request.getSuggestCacheMinutes() != null
                && (request.getSuggestCacheMinutes() < CACHE_MINUTES_MIN || request.getSuggestCacheMinutes() > CACHE_MINUTES_MAX)) {
            throw new IllegalArgumentException("建议缓存时长必须在 " + CACHE_MINUTES_MIN + "–" + CACHE_MINUTES_MAX + " 分钟之间");
        }
        if (request.getConnectTimeoutSeconds() != null) {
            write(KEY_CONNECT_TIMEOUT_SECONDS, String.valueOf(request.getConnectTimeoutSeconds()), false);
        }
        if (request.getReadTimeoutSeconds() != null) {
            write(KEY_READ_TIMEOUT_SECONDS, String.valueOf(request.getReadTimeoutSeconds()), false);
        }
        if (tags != null) {
            write(KEY_SUGGEST_TAGS, String.join(",", tags), false);
        }
        if (request.getSuggestCacheMinutes() != null) {
            write(KEY_SUGGEST_CACHE_MINUTES, String.valueOf(request.getSuggestCacheMinutes()), false);
        }
    }

    /** 能力分组共用校验：baseUrl / model / apiKey 长度与格式（空白 = 保持，不校验）。 */
    private void validateCommon(AiSettingsUpdateRequest request) {
        if (request.getBaseUrl() != null && !request.getBaseUrl().isBlank()) {
            String baseUrl = request.getBaseUrl().trim();
            if (baseUrl.length() > BASE_URL_MAX) {
                throw new IllegalArgumentException("baseUrl 长度不能超过 " + BASE_URL_MAX + " 字符");
            }
            if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
                throw new IllegalArgumentException("baseUrl 必须以 http:// 或 https:// 开头");
            }
        }
        if (request.getModel() != null && !request.getModel().isBlank()
                && request.getModel().trim().length() > MODEL_MAX) {
            throw new IllegalArgumentException("model 长度不能超过 " + MODEL_MAX + " 字符");
        }
        if (request.getApiKey() != null && request.getApiKey().trim().length() > API_KEY_MAX) {
            throw new IllegalArgumentException("apiKey 长度不能超过 " + API_KEY_MAX + " 字符");
        }
    }

    /**
     * 能力分组写库。apiKey 语义：null/"" = 保持；"-" = 清除（写空串，粘滞）；其它 = 新密钥（加密入库）。
     */
    private void writeCapability(String enabledKey, String baseUrlKey, String apiKeyKey,
                                 String modelKey, AiSettingsUpdateRequest request) {
        if (request.getEnabled() != null) {
            write(enabledKey, String.valueOf(request.getEnabled()), false);
        }
        if (request.getBaseUrl() != null && !request.getBaseUrl().isBlank()) {
            write(baseUrlKey, request.getBaseUrl().trim(), false);
        }
        if (request.getModel() != null && !request.getModel().isBlank()) {
            write(modelKey, request.getModel().trim(), false);
        }
        if (request.getApiKey() != null) {
            String apiKey = request.getApiKey().trim();
            if ("-".equals(apiKey)) {
                write(apiKeyKey, "", false);
            } else if (!apiKey.isEmpty()) {
                write(apiKeyKey, cipher.encrypt(apiKey), true);
            }
        }
    }

    /** 标签 trim 去重去空；≤50 个且每个 ≤20 字。 */
    private List<String> normalizeTags(List<String> tags) {
        Set<String> distinct = new LinkedHashSet<>();
        for (String tag : tags) {
            String trimmed = tag == null ? "" : tag.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.length() > TAG_MAX_LENGTH) {
                throw new IllegalArgumentException("单个标签长度不能超过 " + TAG_MAX_LENGTH + " 字符");
            }
            distinct.add(trimmed);
        }
        if (distinct.size() > TAGS_MAX_COUNT) {
            throw new IllegalArgumentException("建议标签最多 " + TAGS_MAX_COUNT + " 个");
        }
        return new ArrayList<>(distinct);
    }

    /**
     * 单行写入：无行插入、有行更新。更新时必须把 updatedAt 置 null（MyBatis-Plus NOT_NULL 策略
     * 会从 SET 子句省略该列），让 MySQL 的 ON UPDATE CURRENT_TIMESTAMP 触发——带着实体里加载的
     * 旧时间戳回写会把 updated_at 钉死在创建时刻（AuditRuleService 同款踩坑）。
     */
    private void write(String key, String value, boolean secret) {
        AppConfig existing = mapper.selectById(key);
        AppConfig row = existing != null ? existing : new AppConfig();
        if (existing == null) {
            row.setConfigKey(key);
        } else {
            row.setUpdatedAt(null);
        }
        row.setConfigValue(value);
        row.setIsSecret(secret ? 1 : 0);
        row.setUpdatedBy("admin");
        if (existing == null) {
            mapper.insert(row);
        } else {
            mapper.updateById(row);
        }
    }

    // ===== 补种 =====

    /**
     * 启动补种：对全部键逐个检查，表中不存在才插入 env 默认值（api-key 加密），
     * 绝不改写已存在的行——清除后的粘滞空串因此能在重启后存活。
     */
    public synchronized void seedMissingKeys() {
        boolean inserted = false;
        for (String key : ALL_KEYS) {
            if (mapper.selectById(key) != null) {
                continue;
            }
            boolean secret = isSecretKey(key);
            String value = envDefault(key);
            String stored = secret ? cipher.encrypt(value) : value;
            if (stored == null) {
                // env 默认 key 为空：存空串（config_value 列 NOT NULL），等价于"未配置"
                stored = "";
                secret = false;
            }
            AppConfig row = new AppConfig();
            row.setConfigKey(key);
            row.setConfigValue(stored);
            row.setIsSecret(secret ? 1 : 0);
            row.setUpdatedBy("system");
            mapper.insert(row);
            inserted = true;
        }
        if (inserted) {
            cache.invalidateAll();
        }
    }

    private static boolean isSecretKey(String key) {
        return KEY_CHAT_API_KEY.equals(key) || KEY_EMBED_API_KEY.equals(key) || KEY_RERANK_API_KEY.equals(key);
    }

    // ===== 视图 =====

    /** 管理页视图：三路能力 + 全局参数；api-key 只回掩码。 */
    public AiSettingsView view() {
        AiSettingsView view = new AiSettingsView();
        view.setChat(capabilityView("chat"));
        view.setEmbed(capabilityView("embed"));
        view.setRerank(capabilityView("rerank"));

        AiSettingsView.GlobalView global = new AiSettingsView.GlobalView();
        global.setConnectTimeoutSeconds(getInt(KEY_CONNECT_TIMEOUT_SECONDS));
        global.setReadTimeoutSeconds(getInt(KEY_READ_TIMEOUT_SECONDS));
        global.setSuggestTags(suggestTags());
        global.setSuggestCacheMinutes(getInt(KEY_SUGGEST_CACHE_MINUTES));
        view.setGlobal(global);
        return view;
    }

    private AiSettingsView.CapabilityView capabilityView(String capability) {
        AiSettingsView.CapabilityView view = new AiSettingsView.CapabilityView();
        view.setAvailable(available(capability));
        switch (capability) {
            case "chat" -> {
                view.setEnabled(getBoolean(KEY_CHAT_ENABLED));
                view.setBaseUrl(get(KEY_CHAT_BASE_URL));
                view.setModel(get(KEY_CHAT_MODEL));
                view.setApiKeyMasked(mask(get(KEY_CHAT_API_KEY)));
                view.setMaxTokens(getInt(KEY_CHAT_MAX_TOKENS));
            }
            case "embed" -> {
                view.setEnabled(getBoolean(KEY_EMBED_ENABLED));
                view.setBaseUrl(get(KEY_EMBED_BASE_URL));
                view.setModel(get(KEY_EMBED_MODEL));
                view.setApiKeyMasked(mask(get(KEY_EMBED_API_KEY)));
                view.setDim(getInt(KEY_EMBED_DIM));
            }
            default -> {
                view.setEnabled(getBoolean(KEY_RERANK_ENABLED));
                view.setBaseUrl(get(KEY_RERANK_BASE_URL));
                view.setModel(get(KEY_RERANK_MODEL));
                view.setApiKeyMasked(mask(get(KEY_RERANK_API_KEY)));
            }
        }
        return view;
    }

    // ===== 内部 =====

    private String resolveRow(AppConfig row) {
        String stored = row.getConfigValue();
        if (row.getIsSecret() != null && row.getIsSecret() == 1) {
            try {
                String plain = cipher.decrypt(stored);
                return plain == null ? "" : plain;
            } catch (IllegalStateException e) {
                // 密文损坏 / 密钥不匹配（如密钥文件换过）：按未配置处理，页面仍可打开，
                // 重新填写 key 保存即以当前密钥重新加密。绝不能让 GET 设置页 500。
                log.warn("app_config[{}] 密文无法解密（密钥不匹配或已损坏），按未配置处理", row.getConfigKey());
                return "";
            }
        }
        return stored == null ? "" : stored;
    }

    private boolean getBoolean(String key) {
        String value = get(key);
        return "true".equalsIgnoreCase(value) || "1".equals(value);
    }

    private String envDefault(String key) {
        return switch (key) {
            case KEY_CHAT_ENABLED -> String.valueOf(chatEnabled);
            case KEY_CHAT_BASE_URL -> chatBaseUrl;
            case KEY_CHAT_API_KEY -> chatApiKey;
            case KEY_CHAT_MODEL -> chatModel;
            case KEY_CHAT_MAX_TOKENS -> String.valueOf(chatMaxTokens);
            case KEY_EMBED_ENABLED -> String.valueOf(embedEnabled);
            case KEY_EMBED_BASE_URL -> embedBaseUrl;
            case KEY_EMBED_API_KEY -> embedApiKey;
            case KEY_EMBED_MODEL -> embedModel;
            case KEY_EMBED_DIM -> String.valueOf(embedDim);
            case KEY_RERANK_ENABLED -> String.valueOf(rerankEnabled);
            case KEY_RERANK_BASE_URL -> rerankBaseUrl;
            case KEY_RERANK_API_KEY -> rerankApiKey;
            case KEY_RERANK_MODEL -> rerankModel;
            case KEY_CONNECT_TIMEOUT_SECONDS -> String.valueOf(connectTimeoutSeconds);
            case KEY_READ_TIMEOUT_SECONDS -> String.valueOf(readTimeoutSeconds);
            case KEY_SUGGEST_TAGS -> suggestTagsCsv;
            case KEY_SUGGEST_CACHE_MINUTES -> String.valueOf(suggestCacheMinutes);
            default -> "";
        };
    }

    private int envIntDefault(String key) {
        return switch (key) {
            case KEY_CHAT_MAX_TOKENS -> chatMaxTokens;
            case KEY_EMBED_DIM -> embedDim;
            case KEY_CONNECT_TIMEOUT_SECONDS -> connectTimeoutSeconds;
            case KEY_READ_TIMEOUT_SECONDS -> readTimeoutSeconds;
            case KEY_SUGGEST_CACHE_MINUTES -> suggestCacheMinutes;
            default -> 0;
        };
    }

    private static List<String> parseTags(String tagsCsv) {
        if (tagsCsv == null || tagsCsv.isBlank()) {
            return List.of();
        }
        return Arrays.stream(tagsCsv.split(","))
                .map(String::trim)
                .filter(tag -> !tag.isEmpty())
                .distinct()
                .toList();
    }
}
