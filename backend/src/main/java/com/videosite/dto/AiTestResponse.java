package com.videosite.dto;

import lombok.Data;

/**
 * AI 测试连接响应（ch28：AI 设置管理页）。
 * <p>
 * 失败时 {@code message} 为异常信息缩略至 300 字符（沿用 {@code ChatClient.abbreviate} 风格），
 * 不会包含请求里的 api-key。
 */
@Data
public class AiTestResponse {

    /** 是否连通 */
    private boolean ok;

    /** 耗时毫秒 */
    private long latencyMs;

    /** 成功提示 / 失败原因（异常信息缩略至 300 字符） */
    private String message;
}
