package com.videosite.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.videosite.dto.AiSettingsUpdateRequest;
import com.videosite.dto.AiSettingsView;
import com.videosite.entity.AppConfig;
import com.videosite.mapper.AppConfigMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

import static com.videosite.service.ai.AiSettingsService.KEY_CHAT_API_KEY;
import static com.videosite.service.ai.AiSettingsService.KEY_CHAT_MODEL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

/**
 * AiSettingsService 单测（ch28）：mock AppConfigMapper（内存 Map 模拟 app_config 表）+
 * 真实 SecretCipher（@TempDir 密钥文件）。
 * <p>
 * 覆盖计划要求的 10 个用例：DB 行优先 / 回落 env、粘滞空串（清除后补种不回落 env）、
 * 空 apiKey 保持旧值、客户端热重建、掩码不泄露、URL / 分组 / 全局项校验、可用判定。
 */
@ExtendWith(MockitoExtension.class)
class AiSettingsServiceTest {

    /** env 默认给非空值，专用于证明「清除 = 粘滞空串」不会回落到它。 */
    private static final String ENV_CHAT_API_KEY = "env-chat-key";

    @Mock
    private AppConfigMapper mapper;

    @TempDir
    Path tempDir;

    /** 内存版 app_config 表：selectById 读、insert / updateById 写。 */
    private final Map<String, AppConfig> store = new ConcurrentHashMap<>();

    private SecretCipher cipher;

    private AiSettingsService service;

    @BeforeEach
    void setUp() {
        cipher = new SecretCipher(null, tempDir.resolve("ai-config.key").toString());
        // 内存表是测试基础设施而非断言，用 lenient 避免校验类用例触发 UnnecessaryStubbing
        lenient().when(mapper.selectById(anyString())).thenAnswer(inv -> store.get(inv.getArgument(0)));
        lenient().when(mapper.insert(any(AppConfig.class))).thenAnswer(inv -> {
            AppConfig row = inv.getArgument(0);
            store.put(row.getConfigKey(), row);
            return 1;
        });
        lenient().when(mapper.updateById(any(AppConfig.class))).thenAnswer(inv -> {
            AppConfig row = inv.getArgument(0);
            store.put(row.getConfigKey(), row);
            return 1;
        });
        service = newService();
    }

    /** env 默认层显式传入（与 application.yml 现值一致），不经过 Spring。 */
    private AiSettingsService newService() {
        return new AiSettingsService(mapper, cipher,
                true, "", ENV_CHAT_API_KEY, "Qwen/Qwen2.5-7B-Instruct", 512,
                true, "", "", "text-embedding-v4", 1024,
                true, "", "", "BAAI/bge-reranker-v2-m3",
                5, 30, "游戏,攻略,动画", 30);
    }

    // ===== 1. DB 行优先 =====

    @Test
    @DisplayName("DB 行存在（含 is_secret=1 密文）时优先于 env 默认")
    void dbRow_wins_overEnv() {
        store.put(KEY_CHAT_MODEL, row(KEY_CHAT_MODEL, "qwen-test", 0));
        store.put(KEY_CHAT_API_KEY, row(KEY_CHAT_API_KEY, cipher.encrypt("sk-db-secret"), 1));

        assertEquals("qwen-test", service.get(KEY_CHAT_MODEL));
        assertEquals("sk-db-secret", service.get(KEY_CHAT_API_KEY), "is_secret=1 的行要先解密再返回");
    }

    // ===== 2. 回落 env =====

    @Test
    @DisplayName("无 DB 行时回落到构造器注入的 env 默认")
    void missingRow_fallsBackToEnv() {
        assertEquals("Qwen/Qwen2.5-7B-Instruct", service.get(KEY_CHAT_MODEL));
        assertEquals(ENV_CHAT_API_KEY, service.get(KEY_CHAT_API_KEY));
    }

    // ===== 3. 粘滞空串 =====

    @Test
    @DisplayName("清除 key=写空串：补种（模拟重启）后仍为空串，不回落 env")
    void update_clearKey_survivesSeed() {
        updateChat(reqWithApiKey("sk-secret"));
        assertEquals("sk-secret", service.get(KEY_CHAT_API_KEY));

        updateChat(reqWithApiKey("-"));
        AppConfig cleared = store.get(KEY_CHAT_API_KEY);
        assertEquals("", cleared.getConfigValue(), "清除应写入空串");
        assertEquals(0, cleared.getIsSecret(), "空串不是密文");

        service.seedMissingKeys();

        assertEquals("", service.get(KEY_CHAT_API_KEY),
                "补种只填不存在的键，清除后的空串必须保持（不能回落到 env 默认）");
        assertEquals("Qwen/Qwen2.5-7B-Instruct", service.get(KEY_CHAT_MODEL), "缺失的键由补种填入 env 默认");
    }

    // ===== 4. 空 apiKey 保持旧值 =====

    @Test
    @DisplayName("apiKey=null 或空串 = 保持库中旧值不覆盖")
    void update_keepKey_whenBlank() {
        updateChat(reqWithApiKey("sk-old"));

        updateChat(reqWithApiKey(null));
        assertEquals("sk-old", cipher.decrypt(store.get(KEY_CHAT_API_KEY).getConfigValue()),
                "apiKey=null 不应改写旧值");

        updateChat(reqWithApiKey(""));
        assertEquals("sk-old", cipher.decrypt(store.get(KEY_CHAT_API_KEY).getConfigValue()),
                "apiKey=空串同样保持旧值");
    }

    // ===== 4b. 密文损坏容错 =====

    @Test
    @DisplayName("密文损坏（密钥不匹配）时 get/view 不抛异常，按未配置处理，可重新填写恢复")
    void brokenCiphertext_tolerated_andRecoverable() {
        // 模拟换过密钥后留下的旧密文：合法 Base64、长度足够，但 GCM 校验必失败
        store.put(KEY_CHAT_API_KEY, row(KEY_CHAT_API_KEY,
                java.util.Base64.getEncoder().encodeToString(new byte[32]), 1));

        assertEquals("", service.get(KEY_CHAT_API_KEY), "损坏密文按未配置处理，不能抛异常");
        AiSettingsView view = service.view();
        assertEquals("", view.getChat().getApiKeyMasked(), "掩码应为空（等同未配置）");
        assertFalse(view.getChat().isAvailable(), "key 为空必须不可用");

        // 重新填写后以当前密钥加密，立即恢复可用
        AiSettingsUpdateRequest repair = new AiSettingsUpdateRequest();
        repair.setBaseUrl("http://chat.example.com/v1");
        repair.setApiKey("sk-new");
        updateChat(repair);
        assertEquals("sk-new", service.get(KEY_CHAT_API_KEY));
        assertTrue(service.available("chat"));
    }

    // ===== 5. 客户端热重建 =====

    @Test
    @DisplayName("updateGroup 改 baseUrl 后 chatClient() 返回新实例")
    void update_rebuildsClients() {
        ChatClient before = service.chatClient();

        AiSettingsUpdateRequest req = new AiSettingsUpdateRequest();
        req.setBaseUrl("http://new.example.com/v1");
        service.updateGroup("chat", req);

        ChatClient after = service.chatClient();
        assertNotSame(before, after, "配置变更后客户端必须重建为新实例");
    }

    // ===== 6. 掩码不泄露 =====

    @Test
    @DisplayName("view 只回掩码，序列化 JSON 不含完整 key")
    void view_masksApiKey() throws Exception {
        updateChat(reqWithApiKey("sk-1234567890abcd"));

        AiSettingsView view = service.view();
        assertEquals("sk-****abcd", view.getChat().getApiKeyMasked());

        String json = new ObjectMapper().writeValueAsString(view);
        assertFalse(json.contains("sk-1234567890abcd"), "view 的 JSON 不含完整 key");
    }

    // ===== 7. 非法 URL =====

    @Test
    @DisplayName("baseUrl 非 http(s) 开头 → IllegalArgumentException 且不写库")
    void update_rejectsBadUrl() {
        AiSettingsUpdateRequest req = new AiSettingsUpdateRequest();
        req.setBaseUrl("ftp://x");

        assertThrows(IllegalArgumentException.class, () -> service.updateGroup("chat", req));
        assertTrue(store.isEmpty(), "校验失败不应产生任何写入");
    }

    // ===== 8. 非法分组 =====

    @Test
    @DisplayName("未知分组 → IllegalArgumentException")
    void update_rejectsBadGroup() {
        assertThrows(IllegalArgumentException.class,
                () -> service.updateGroup("nope", new AiSettingsUpdateRequest()));
    }

    // ===== 9. 全局校验 =====

    @Test
    @DisplayName("全局校验：超时 0 / 标签 51 个 / 缓存 0 分钟均拒绝")
    void update_globalValidation() {
        AiSettingsUpdateRequest timeout = new AiSettingsUpdateRequest();
        timeout.setConnectTimeoutSeconds(0);
        assertThrows(IllegalArgumentException.class, () -> service.updateGroup("global", timeout),
                "超时下限 1 秒");

        AiSettingsUpdateRequest tags = new AiSettingsUpdateRequest();
        tags.setSuggestTags(IntStream.rangeClosed(1, 51).mapToObj(i -> "标签" + i).toList());
        assertThrows(IllegalArgumentException.class, () -> service.updateGroup("global", tags),
                "标签最多 50 个");

        AiSettingsUpdateRequest cache = new AiSettingsUpdateRequest();
        cache.setSuggestCacheMinutes(0);
        assertThrows(IllegalArgumentException.class, () -> service.updateGroup("global", cache),
                "缓存时长下限 1 分钟");
    }

    // ===== 10. 可用判定 =====

    @Test
    @DisplayName("available = enabled 且 baseUrl、apiKey 均非空")
    void available_requiresEnabledAndConfigured() {
        AiSettingsUpdateRequest full = new AiSettingsUpdateRequest();
        full.setEnabled(true);
        full.setBaseUrl("http://chat.example.com/v1");
        full.setApiKey("sk-1");
        updateChat(full);
        assertTrue(service.available("chat"));

        AiSettingsUpdateRequest off = new AiSettingsUpdateRequest();
        off.setEnabled(false);
        updateChat(off);
        assertFalse(service.available("chat"), "enabled=false 必须不可用");

        AiSettingsUpdateRequest on = new AiSettingsUpdateRequest();
        on.setEnabled(true);
        updateChat(on);
        assertTrue(service.available("chat"));

        updateChat(reqWithApiKey("-"));
        assertFalse(service.available("chat"), "key 为空（粘滞空串）必须不可用");

        AiSettingsUpdateRequest embedFull = new AiSettingsUpdateRequest();
        embedFull.setEnabled(true);
        embedFull.setBaseUrl("http://embed.example.com/v1");
        embedFull.setApiKey("sk-2");
        service.updateGroup("embed", embedFull);
        assertTrue(service.available("embed"));
    }

    // ===== 辅助 =====

    private void updateChat(AiSettingsUpdateRequest request) {
        service.updateGroup("chat", request);
    }

    private AiSettingsUpdateRequest reqWithApiKey(String apiKey) {
        AiSettingsUpdateRequest request = new AiSettingsUpdateRequest();
        request.setApiKey(apiKey);
        return request;
    }

    private AppConfig row(String key, String value, int isSecret) {
        AppConfig row = new AppConfig();
        row.setConfigKey(key);
        row.setConfigValue(value);
        row.setIsSecret(isSecret);
        row.setUpdatedAt(LocalDateTime.now());
        row.setUpdatedBy("admin");
        return row;
    }
}
