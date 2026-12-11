package com.videosite.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 异步任务线程池配置。
 * <p>
 * 默认线程池用于视频上传后的缩略图生成、时长探测等耗时操作，避免阻塞 HTTP 请求线程。
 * 核心线程数 4，最大 8，队列容量 200，拒绝策略为 CallerRunsPolicy（降级为同步执行，保证不丢任务）。
 * <p>
 * 另有一个独立的 {@code aiAuditExecutor}：AI 审核要调嵌入与对话模型，单次可能耗时数秒到十几秒，
 * 与缩略图/时长任务共用线程池会让用户上传后的缩略图排队干等，因此拆开（核心 2、最大 4、队列 100）。
 */
@Configuration
public class AsyncConfig implements AsyncConfigurer {

    private static final Logger log = LoggerFactory.getLogger(AsyncConfig.class);

    @Bean(name = "taskExecutor")
    @Override
    public Executor getAsyncExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("video-meta-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
        return executor;
    }

    /**
     * AI 审核专用线程池（{@code AiAuditService.schedule} 使用）。
     * <p>
     * 必须具名：容器里已有名为 {@code taskExecutor} 的 Executor，{@code @Async} 又会按方法名兜底找池子，
     * 给 {@code aiAuditExecutor} 一个固定名字最不容易被其它改造踩坏。核心 2、最大 4、队列 100，
     * 拒绝策略同为 CallerRunsPolicy（降级同步执行，保证审核任务不丢）。
     */
    @Bean(name = "aiAuditExecutor")
    public Executor aiAuditExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("ai-audit-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    @Override
    public org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        return (ex, method, params) ->
                log.error("异步任务执行失败：method={}, params={}", method.getName(), params, ex);
    }
}
