package com.videosite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.videosite.entity.Danmaku;
import org.apache.ibatis.annotations.Mapper;

/**
 * 弹幕 Mapper，继承 MyBatis Plus BaseMapper，单表增删改查无需自定义 SQL。
 */
@Mapper
public interface DanmakuMapper extends BaseMapper<Danmaku> {
}
