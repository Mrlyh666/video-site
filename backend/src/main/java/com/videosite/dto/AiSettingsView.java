package com.videosite.dto;

import lombok.Data;

import java.util.List;

/**
 * AI 设置视图（ch28：AI 设置管理页）：三路能力 + 全局参数。
 * <p>
 * api-key 只回 {@code apiKeyMasked} 掩码，本对象任何字段都不承载完整 key，
 * 可安全序列化为接口响应（ch28 反目标：完整 key 不回显到任何接口响应或日志）。
 */
@Data
public class AiSettingsView {

    private CapabilityView chat;

    private CapabilityView embed;

    private CapabilityView rerank;

    private GlobalView global;

    /** 单路能力视图。embed 的 dim 只读展示（改维度会使已存向量作废）；rerank 暂无调用方（预留）。 */
    @Data
    public static class CapabilityView {

        private boolean available;

        private boolean enabled;

        private String baseUrl;

        private String model;

        /** 掩码后的 api-key（长度 ≥8 → 前3位****后4位，否则 ****；无 key 时空串） */
        private String apiKeyMasked;

        /** 仅 chat 有值 */
        private Integer maxTokens;

        /** 仅 embed 有值（只读） */
        private Integer dim;
    }

    /** 全局参数视图（超时 + 建议标签白名单 + 建议缓存时长）。 */
    @Data
    public static class GlobalView {

        private Integer connectTimeoutSeconds;

        private Integer readTimeoutSeconds;

        private List<String> suggestTags;

        private Integer suggestCacheMinutes;
    }
}
