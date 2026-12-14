package com.videosite.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 应用配置实体，对应 app_config 表（ch28：AI 设置管理页）。
 * 键值表：config_key 为业务主键，由代码显式指定（故 IdType.INPUT）；
 * is_secret=1 表示 config_value 是经 SecretCipher 加密的密文，接口只回掩码。
 */
@Data
@TableName("app_config")
public class AppConfig {

    /** 配置键，如 ai.chat.api-key */
    @TableId(type = IdType.INPUT)
    private String configKey;

    /** 配置值（is_secret=1 时为 AES-GCM 密文） */
    private String configValue;

    /** 是否密文存储 0明文 1密文 */
    private Integer isSecret;

    private LocalDateTime updatedAt;

    /** 最后修改人 */
    private String updatedBy;
}
