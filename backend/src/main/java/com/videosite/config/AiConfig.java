package com.videosite.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.videosite.service.ai.AiTransport;
import com.videosite.service.ai.ChatClient;
import com.videosite.service.ai.EmbeddingClient;
import com.videosite.service.ai.HybridRanker;
import com.videosite.service.ai.JdkHttpTransport;
import com.videosite.service.ai.RerankClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * AI 能力（第二十四章）的装配：全部参数走环境变量，未配置时客户端自动判定为"不可用"，
 * 由调用方降级——启动不会因为缺 key 而失败。
 */
@Configuration
public class AiConfig {

    @Bean
    public AiTransport aiTransport(@Value("${ai.connect-timeout-seconds:5}") int connectTimeoutSeconds,
                                   @Value("${ai.read-timeout-seconds:30}") int readTimeoutSeconds) {
        return new JdkHttpTransport(Duration.ofSeconds(connectTimeoutSeconds), Duration.ofSeconds(readTimeoutSeconds));
    }

    @Bean
    public EmbeddingClient embeddingClient(AiTransport aiTransport,
                                           @Value("${ai.embed.base-url:}") String baseUrl,
                                           @Value("${ai.embed.api-key:}") String apiKey,
                                           @Value("${ai.embed.model:text-embedding-v4}") String model,
                                           @Value("${ai.embed.dim:1024}") int dim) {
        return new EmbeddingClient(aiTransport, new ObjectMapper(), baseUrl, apiKey, model, dim);
    }

    @Bean
    public RerankClient rerankClient(AiTransport aiTransport,
                                     @Value("${ai.rerank.base-url:}") String baseUrl,
                                     @Value("${ai.rerank.api-key:}") String apiKey,
                                     @Value("${ai.rerank.model:BAAI/bge-reranker-v2-m3}") String model) {
        return new RerankClient(aiTransport, new ObjectMapper(), baseUrl, apiKey, model);
    }

    @Bean
    public ChatClient chatClient(AiTransport aiTransport,
                                 @Value("${ai.chat.base-url:}") String baseUrl,
                                 @Value("${ai.chat.api-key:}") String apiKey,
                                 @Value("${ai.chat.model:}") String model,
                                 @Value("${ai.chat.max-tokens:512}") int maxTokens) {
        return new ChatClient(aiTransport, new ObjectMapper(), baseUrl, apiKey, model, maxTokens);
    }

    @Bean
    public HybridRanker hybridRanker() {
        return new HybridRanker();
    }
}