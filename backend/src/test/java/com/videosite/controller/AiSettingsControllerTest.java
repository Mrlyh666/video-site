package com.videosite.controller;

import com.videosite.common.GlobalExceptionHandler;
import com.videosite.dto.AiSettingsUpdateRequest;
import com.videosite.dto.AiSettingsView;
import com.videosite.service.ai.AiSettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 第二十八章：管理端「AI 设置」接口。
 * <p>
 * 用 standalone MockMvc 验证路由与 JSON 形状（不起 Spring 上下文）。
 * 管理员权限由 SecurityConfig 的 {@code /api/admin/** -> hasRole("ADMIN")} 统一兜底，不在本测试内。
 * 业务校验（group 白名单、baseUrl 格式等）在 {@code AiSettingsService} 内，本测试用 mock 抛
 * {@link IllegalArgumentException} 验证 GlobalExceptionHandler 转业务错误（HTTP 200 + code=500）的仓库约定。
 */
@ExtendWith(MockitoExtension.class)
class AiSettingsControllerTest {

    /** 仅供断言「全文不出现」的假明文 key（不会真正发给任何服务）。 */
    private static final String FULL_KEY = "sk-1234567890abcd";

    @Mock
    private AiSettingsService aiSettingsService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        AiSettingsController controller = new AiSettingsController(aiSettingsService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    /** 构造完整四段视图；apiKeyMasked 是掩码，任何字段都不承载全文。 */
    private AiSettingsView sampleView() {
        AiSettingsView view = new AiSettingsView();

        AiSettingsView.CapabilityView chat = new AiSettingsView.CapabilityView();
        chat.setAvailable(true);
        chat.setEnabled(true);
        chat.setBaseUrl("https://api.example.com/v1");
        chat.setModel("Qwen/Qwen2.5-7B-Instruct");
        chat.setApiKeyMasked("sk-****abcd");
        chat.setMaxTokens(512);
        view.setChat(chat);

        AiSettingsView.CapabilityView embed = new AiSettingsView.CapabilityView();
        embed.setAvailable(false);
        embed.setEnabled(true);
        embed.setBaseUrl("");
        embed.setModel("text-embedding-v4");
        embed.setApiKeyMasked("");
        embed.setDim(1024);
        view.setEmbed(embed);

        AiSettingsView.CapabilityView rerank = new AiSettingsView.CapabilityView();
        rerank.setAvailable(false);
        rerank.setEnabled(true);
        rerank.setBaseUrl("");
        rerank.setModel("BAAI/bge-reranker-v2-m3");
        rerank.setApiKeyMasked("");
        view.setRerank(rerank);

        AiSettingsView.GlobalView global = new AiSettingsView.GlobalView();
        global.setConnectTimeoutSeconds(5);
        global.setReadTimeoutSeconds(30);
        global.setSuggestTags(List.of("游戏", "攻略"));
        global.setSuggestCacheMinutes(30);
        view.setGlobal(global);
        return view;
    }

    @Test
    @DisplayName("GET /api/admin/ai-settings 返回 JSON 形状（掩码与 baseUrl 存在）")
    void view_returnsJsonShape() throws Exception {
        when(aiSettingsService.view()).thenReturn(sampleView());

        mockMvc.perform(get("/api/admin/ai-settings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.chat.apiKeyMasked").exists())
                .andExpect(jsonPath("$.data.chat.baseUrl").exists())
                .andExpect(jsonPath("$.data.chat.baseUrl").value("https://api.example.com/v1"))
                .andExpect(jsonPath("$.data.embed.dim").value(1024))
                .andExpect(jsonPath("$.data.global.connectTimeoutSeconds").value(5));
    }

    @Test
    @DisplayName("GET 永不泄露完整 key：只有 apiKeyMasked，无 apiKey 字段、无全文")
    void view_masksApiKey() throws Exception {
        when(aiSettingsService.view()).thenReturn(sampleView());

        String body = mockMvc.perform(get("/api/admin/ai-settings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.chat.apiKeyMasked").value("sk-****abcd"))
                .andExpect(jsonPath("$.data.chat.apiKey").doesNotExist())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertFalse(body.contains(FULL_KEY), "响应不得出现完整 key");
    }

    @Test
    @DisplayName("PUT /api/admin/ai-settings/chat 带 apiKey 保存后返回最新视图")
    void updateChat_savesAndReturnsView() throws Exception {
        when(aiSettingsService.view()).thenReturn(sampleView());

        mockMvc.perform(put("/api/admin/ai-settings/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"apiKey\":\"" + FULL_KEY + "\",\"baseUrl\":\"https://api.example.com/v1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.chat.apiKeyMasked").value("sk-****abcd"))
                .andExpect(jsonPath("$.data.chat.baseUrl").value("https://api.example.com/v1"));

        ArgumentCaptor<AiSettingsUpdateRequest> captor =
                ArgumentCaptor.forClass(AiSettingsUpdateRequest.class);
        verify(aiSettingsService).updateGroup(eq("chat"), captor.capture());
        assertEquals(FULL_KEY, captor.getValue().getApiKey(), "请求里的新 key 应原样交给 service");
    }

    @Test
    @DisplayName("PUT 非法 group 返回业务错误 code=500")
    void updateGroup_unknownGroupReturnsBusinessError() throws Exception {
        doThrow(new IllegalArgumentException("未知的配置分组：nope"))
                .when(aiSettingsService).updateGroup(eq("nope"), any());

        mockMvc.perform(put("/api/admin/ai-settings/nope")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("未知的配置分组：nope"));
    }

    @Test
    @DisplayName("PUT chat 非法 baseUrl 返回业务错误")
    void updateChat_invalidBaseUrlReturnsBusinessError() throws Exception {
        doThrow(new IllegalArgumentException("baseUrl 必须以 http:// 或 https:// 开头"))
                .when(aiSettingsService).updateGroup(eq("chat"), any());

        mockMvc.perform(put("/api/admin/ai-settings/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseUrl\":\"ftp://x\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value("baseUrl 必须以 http:// 或 https:// 开头"));
    }

    @Test
    @DisplayName("POST /api/admin/ai-settings/test 缺 capability 返回业务错误")
    void test_missingCapabilityReturnsBusinessError() throws Exception {
        mockMvc.perform(post("/api/admin/ai-settings/test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseUrl\":\"http://127.0.0.1:1\",\"model\":\"m\",\"apiKey\":\"k\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));
    }

    @Test
    @DisplayName("POST test 连不通的地址返回 ok=false 与失败消息（不抛错、不落库）")
    void test_unreachableEndpointReturnsOkFalse() throws Exception {
        mockMvc.perform(post("/api/admin/ai-settings/test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"capability\":\"chat\",\"baseUrl\":\"http://127.0.0.1:1\","
                                + "\"model\":\"test-model\",\"apiKey\":\"k\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.ok").value(false))
                .andExpect(jsonPath("$.data.latencyMs").exists())
                .andExpect(jsonPath("$.data.message").isNotEmpty());
    }

    @Test
    @DisplayName("POST test apiKey 为空时取已存值")
    void test_blankApiKeyFallsBackToStoredValue() throws Exception {
        when(aiSettingsService.get(AiSettingsService.KEY_CHAT_API_KEY)).thenReturn("stored-key");

        mockMvc.perform(post("/api/admin/ai-settings/test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"capability\":\"chat\",\"baseUrl\":\"http://127.0.0.1:1\","
                                + "\"model\":\"test-model\",\"apiKey\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ok").value(false));

        verify(aiSettingsService).get(AiSettingsService.KEY_CHAT_API_KEY);
    }

    @Test
    @DisplayName("测试连接的 chat 预算足够推理模型输出正文（防止 max_tokens 过小误判失败）")
    void test_chatTokenBudgetSurvivesReasoningModels() {
        assertTrue(AiSettingsController.TEST_MAX_TOKENS >= 256,
                "推理模型会先消耗 reasoning_content，预算过小会 finish_reason=length 且 content=null");
    }
}
