package com.videosite.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.videosite.common.Result;
import com.videosite.dto.AiSettingsUpdateRequest;
import com.videosite.dto.AiSettingsView;
import com.videosite.dto.AiTestRequest;
import com.videosite.dto.AiTestResponse;
import com.videosite.service.ai.AiSettingsService;
import com.videosite.service.ai.ChatClient;
import com.videosite.service.ai.EmbeddingClient;
import com.videosite.service.ai.JdkHttpTransport;
import com.videosite.service.ai.RerankClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

/**
 * 管理端 AI 设置接口（ch28：AI 设置管理页）。
 * <p>
 * 三个端点：查看（secret 只回掩码）、分组保存（校验在 {@code AiSettingsService}）、测试连接。
 * 测试连接用请求里的 baseUrl / model / apiKey 构建<b>临时</b>客户端发一次最小真实请求
 * （装配方式与 {@code AiSettingsService.buildClients()} 一致）：固定 10s 超时、chat 的
 * maxTokens 见 {@link #TEST_MAX_TOKENS}，不落库、不打印 key；任何异常都转成 {@code ok:false} +
 * 缩略至 300 字符的消息。
 * <p>
 * 权限：{@code /api/admin/**} 在 SecurityConfig 里统一要求 ROLE_ADMIN，无需额外安全接线。
 */
@RestController
@RequestMapping("/api/admin/ai-settings")
public class AiSettingsController {

    /** 测试连接专用：临时 transport 的固定超时（连接/读取各 10s），与正式配置无关。 */
    private static final Duration TEST_TIMEOUT = Duration.ofSeconds(10);

    /**
     * 测试连接专用：chat 临时客户端的 maxTokens。
     * <p>
     * 不能设成个位数：推理模型（qwen3.8-max / Atria-Dawn 等）会先消耗 reasoning_content，
     * 预算太小就会 finish_reason=length 且 content=null，测试连接被误判为失败（2026-12-19 实测）。
     * 512 在该类模型上 4/4 次都能拿到正文，token 成本仍然可忽略。
     */
    static final int TEST_MAX_TOKENS = 512;

    /** 失败消息缩略长度（沿用 ChatClient.abbreviate 风格）。 */
    private static final int MESSAGE_MAX = 300;

    private final AiSettingsService aiSettingsService;

    public AiSettingsController(AiSettingsService aiSettingsService) {
        this.aiSettingsService = aiSettingsService;
    }

    /**
     * 查看三路能力 + 全局配置。api-key 只回 {@code apiKeyMasked}，任何情况下不回全文。
     */
    @GetMapping
    public Result<AiSettingsView> view() {
        return Result.success(aiSettingsService.view());
    }

    /**
     * 分组保存（group ∈ chat / embed / rerank / global）。
     * 校验失败抛 {@link IllegalArgumentException}，由 GlobalExceptionHandler 转业务错误
     * （HTTP 200 + code=500，仓库既有约定）；成功后返回最新视图。
     */
    @PutMapping("/{group}")
    public Result<AiSettingsView> updateGroup(@PathVariable String group,
                                              @RequestBody AiSettingsUpdateRequest request) {
        aiSettingsService.updateGroup(group, request);
        return Result.success(aiSettingsService.view());
    }

    /**
     * 测试连接：发一次最小真实请求（chat 单条补全 / embed 单文本 / rerank 两文档），
     * 返回 {@code {ok, latencyMs, message}}。apiKey 空则用已存值；
     * 临时客户端与临时 transport 用完即弃，绝不写库。
     */
    @PostMapping("/test")
    public Result<AiTestResponse> test(@RequestBody AiTestRequest request) {
        if (request == null || request.getCapability() == null || request.getCapability().isBlank()) {
            throw new IllegalArgumentException("capability 不能为空");
        }
        String capability = request.getCapability().trim();
        if (!"chat".equals(capability) && !"embed".equals(capability) && !"rerank".equals(capability)) {
            throw new IllegalArgumentException("未知的能力类型：" + request.getCapability());
        }

        long start = System.currentTimeMillis();
        AiTestResponse response = new AiTestResponse();
        try {
            switch (capability) {
                case "chat" -> testChat(request);
                case "embed" -> testEmbed(request);
                default -> testRerank(request);
            }
            response.setOk(true);
            response.setMessage("连接成功");
        } catch (Exception e) {
            response.setOk(false);
            response.setMessage(abbreviate(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName()));
        }
        response.setLatencyMs(System.currentTimeMillis() - start);
        return Result.success(response);
    }

    /** chat 最小请求：临时客户端 complete 一句 "ping"。 */
    private void testChat(AiTestRequest request) {
        ChatClient client = new ChatClient(newTransport(), new ObjectMapper(),
                request.getBaseUrl(), resolveApiKey(request, AiSettingsService.KEY_CHAT_API_KEY),
                request.getModel(), TEST_MAX_TOKENS);
        client.complete("你是连接测试助手", "ping");
    }

    /** embed 最小请求：单文本 "ping"；dim 取已存值（响应用于校验维度必须一致）。 */
    private void testEmbed(AiTestRequest request) {
        EmbeddingClient client = new EmbeddingClient(newTransport(), new ObjectMapper(),
                request.getBaseUrl(), resolveApiKey(request, AiSettingsService.KEY_EMBED_API_KEY),
                request.getModel(), aiSettingsService.getInt(AiSettingsService.KEY_EMBED_DIM));
        client.embed("ping");
    }

    /** rerank 最小请求：两个文档、topN=2。 */
    private void testRerank(AiTestRequest request) {
        RerankClient client = new RerankClient(newTransport(), new ObjectMapper(),
                request.getBaseUrl(), resolveApiKey(request, AiSettingsService.KEY_RERANK_API_KEY),
                request.getModel());
        client.rerank("ping", List.of("文档A", "文档B"), 2);
    }

    /** 测试连接专用 transport：固定 10s 超时，与正式配置无关。 */
    private JdkHttpTransport newTransport() {
        return new JdkHttpTransport(TEST_TIMEOUT, TEST_TIMEOUT);
    }

    /** apiKey 空白 = 用已存值（页面只有掩码，拿不到明文）；否则用表单值。 */
    private String resolveApiKey(AiTestRequest request, String storedKey) {
        return request.getApiKey() == null || request.getApiKey().isBlank()
                ? aiSettingsService.get(storedKey)
                : request.getApiKey();
    }

    /** 异常信息缩略至 300 字符（沿用 ChatClient.abbreviate 风格）。 */
    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() > MESSAGE_MAX ? text.substring(0, MESSAGE_MAX) + "..." : text;
    }
}
