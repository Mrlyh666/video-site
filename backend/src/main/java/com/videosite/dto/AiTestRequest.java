package com.videosite.dto;

import lombok.Data;

/**
 * AI 测试连接请求（ch28：AI 设置管理页）。
 * <p>
 * 前端把表单当前值原样传来，后端据此构建<b>临时</b>客户端发一次最小真实请求；
 * {@code apiKey} 为空时取已存值（页面只显示掩码、拿不到明文）。
 * 本请求不落库、不打日志，密钥只在内存里短暂存在。
 */
@Data
public class AiTestRequest {

    /** 能力类型：chat / embed / rerank */
    private String capability;

    /** 服务地址（表单当前值） */
    private String baseUrl;

    /** 模型名（表单当前值） */
    private String model;

    /** api-key（表单当前值；空 = 用已存值） */
    private String apiKey;
}
