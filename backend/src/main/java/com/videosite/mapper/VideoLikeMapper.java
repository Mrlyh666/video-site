package com.videosite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.videosite.entity.VideoLike;
import org.apache.ibatis.annotations.Mapper;

/**
 * 点赞 Mapper，继承 BaseMapper，单表增删改查。
 */
@Mapper
public interface VideoLikeMapper extends BaseMapper<VideoLike> {
}
