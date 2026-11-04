package com.videosite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.videosite.entity.Video;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

public interface VideoMapper extends BaseMapper<Video> {

    /**
     * 物理删除用户上传的视频（绕过 @TableLogic 软删除）。
     */
    @Delete("DELETE FROM videos WHERE uploader_id = #{userId}")
    int physicalDeleteByUploaderId(@Param("userId") Long userId);

    /**
     * 物理删除单个视频（绕过 @TableLogic 软删除）。
     */
    @Delete("DELETE FROM videos WHERE id = #{videoId}")
    int physicalDeleteById(@Param("videoId") Long videoId);
}
