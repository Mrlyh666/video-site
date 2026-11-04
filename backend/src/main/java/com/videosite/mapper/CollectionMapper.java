package com.videosite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.videosite.entity.Collection;
import org.apache.ibatis.annotations.Mapper;

/**
 * 合集 Mapper，继承 BaseMapper，单表增删改查。
 */
@Mapper
public interface CollectionMapper extends BaseMapper<Collection> {
}
