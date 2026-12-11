package com.videosite.service.ai;

/**
 * AI 服务不可用：未配置、网络失败、返回结果不符合契约。
 * <p>
 * 所有 AI 能力都必须"可降级"——调用方捕获本异常后回退到原有逻辑（关键词搜索、无建议、无提示），
 * 不允许把异常直接抛给用户。
 */
public class AiUnavailableException extends RuntimeException {

    public AiUnavailableException(String message) {
        super(message);
    }

    public AiUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}