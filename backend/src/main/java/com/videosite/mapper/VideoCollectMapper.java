package com.videosite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.videosite.entity.VideoCollect;
import org.apache.ibatis.annotations.Mapper;

/**
 * 收藏关系 Mapper，继承 BaseMapper，单表增删改查。
 */
@Mapper
public interface VideoCollectMapper extends BaseMapper<VideoCollect> {
}
