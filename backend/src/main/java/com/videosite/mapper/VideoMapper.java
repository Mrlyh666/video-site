package com.videosite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.videosite.entity.Video;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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

    /**
     * 关键词搜索（综合排序）：标题命中优先，其次按播放量、发布时间。
     * <p>
     * 标题/描述匹配用 LIKE 占位符传参（pattern 已由 Service 转义 % 和 _），
     * 分页由 MyBatis-Plus 的 PaginationInnerInterceptor 处理。
     * 因为按 @TableLogic 的字段手写了 is_deleted 条件，所以这里显式过滤；
     * ch29：公开搜索同样只出 PUBLIC 视频（与 wrapper 路径的公开谓词保持一致）。
     */
    @Select("SELECT * FROM videos "
            + "WHERE is_deleted = 0 AND is_hidden = 0 AND review_status = 'APPROVED' AND visibility = 'PUBLIC' "
            + "AND (title LIKE #{pattern} OR description LIKE #{pattern}) "
            + "ORDER BY CASE WHEN title LIKE #{pattern} THEN 0 ELSE 1 END, views DESC, created_at DESC")
    IPage<Video> searchByRelevance(IPage<Video> page, @Param("pattern") String pattern);
}
