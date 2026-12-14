package com.videosite.config;

import com.videosite.service.ai.HybridRanker;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * AI 能力装配（第二十四章）：仅保留无配置依赖的 {@link HybridRanker}。
 * <p>
 * ch28 起 AiTransport / ChatClient / EmbeddingClient / RerankClient 改由
 * {@link com.videosite.service.ai.AiSettingsService} 按 app_config 数据库配置动态构建
 * （页面改配置后下一次调用即生效），本类不再装配客户端 Bean。
 */
@Configuration
public class AiConfig {

    /**
     * 混合排序器（dense + BM25 + recency 线性加权），无外部配置。
     */
    @Bean
    public HybridRanker hybridRanker() {
        return new HybridRanker();
    }
}
