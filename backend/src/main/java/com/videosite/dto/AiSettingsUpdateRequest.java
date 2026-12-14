package com.videosite.dto;

import lombok.Data;

import java.util.List;

/**
 * AI 设置分组保存请求（ch28：AI 设置管理页）。
 * <p>
 * 字段全可空：{@code null} / 空串 = 保持不变（{@code baseUrl} / {@code model} 为空白时同样保持）；
 * {@code apiKey} 另有特殊语义：{@code "-"} = 清除（DB 写空串，粘滞、不回落 env）。
 * 校验在 {@code AiSettingsService} 内做（与项目其它 service 的风格一致，不用 Bean Validation）。
 * 非本分组字段（如 chat 请求里的 {@code suggestTags}）会被忽略。
 */
@Data
public class AiSettingsUpdateRequest {

    /** 启用开关（chat / embed / rerank 分组） */
    private Boolean enabled;

    /** 服务地址，http(s):// 开头且 ≤300 字符 */
    private String baseUrl;

    /** 模型名，≤100 字符 */
    private String model;

    /** api-key：null/""=保持，"-"=清除，其它=新密钥（≤200 字符，加密入库） */
    private String apiKey;

    /** chat 最大 token，64–4096（仅 chat 分组） */
    private Integer maxTokens;

    /** 连接超时秒数，1–60（仅 global 分组） */
    private Integer connectTimeoutSeconds;

    /** 读取超时秒数，1–60（仅 global 分组） */
    private Integer readTimeoutSeconds;

    /** 建议标签白名单，trim 去重去空后 ≤50 个且每个 ≤20 字（仅 global 分组） */
    private List<String> suggestTags;

    /** 建议缓存时长分钟，1–1440（仅 global 分组） */
    private Integer suggestCacheMinutes;
}
