package com.videosite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.videosite.entity.CollectGroup;
import org.apache.ibatis.annotations.Mapper;

/**
 * 收藏夹 Mapper，继承 BaseMapper，单表增删改查。
 */
@Mapper
public interface CollectGroupMapper extends BaseMapper<CollectGroup> {
}
