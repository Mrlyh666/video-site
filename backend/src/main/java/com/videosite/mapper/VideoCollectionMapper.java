package com.videosite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.videosite.entity.VideoCollection;
import org.apache.ibatis.annotations.Mapper;

/**
 * 视频合集关系 Mapper，继承 BaseMapper，单表增删改查。
 */
@Mapper
public interface VideoCollectionMapper extends BaseMapper<VideoCollection> {
}
