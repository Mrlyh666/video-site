package com.videosite.config;

import com.videosite.service.ai.AiSettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * 启动补种 app_config（ch28：AI 设置管理页）。
 * <p>
 * schema.sql 先于所有 runner 建表，无顺序问题；这里只调
 * {@link AiSettingsService#seedMissingKeys()}——把当时的 env 默认填进表中<b>不存在的键</b>，
 * 绝不改写已存在的行（清除后的粘滞空串因此能存活过重启）。
 */
@Component
public class AiSettingsInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AiSettingsInitializer.class);

    private final AiSettingsService aiSettingsService;

    public AiSettingsInitializer(AiSettingsService aiSettingsService) {
        this.aiSettingsService = aiSettingsService;
    }

    @Override
    public void run(String... args) {
        aiSettingsService.seedMissingKeys();
        log.info("AI 配置补种完成（仅填充 app_config 中不存在的键，已存在的行不改动）");
    }
}
