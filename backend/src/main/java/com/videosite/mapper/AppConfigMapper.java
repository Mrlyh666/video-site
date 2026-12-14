package com.videosite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.videosite.entity.AppConfig;
import org.apache.ibatis.annotations.Mapper;

/**
 * 应用配置 Mapper（对应 app_config 表，ch28：AI 设置管理页）。
 */
@Mapper
public interface AppConfigMapper extends BaseMapper<AppConfig> {
}
