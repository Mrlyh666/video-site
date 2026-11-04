package com.videosite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.videosite.dto.IdCount;
import com.videosite.entity.Follow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 关注 Mapper。
 * 提供单条计数与批量 GROUP BY 计数，避免列表页 N+1 查询。
 */
@Mapper
public interface FollowMapper extends BaseMapper<Follow> {

    /**
     * 统计某用户的粉丝数（被多少人关注）。
     */
    @Select("SELECT COUNT(*) FROM follows WHERE followee_id = #{userId}")
    Long countFollowers(@Param("userId") Long userId);

    /**
     * 统计某用户的关注数（关注了多少人）。
     */
    @Select("SELECT COUNT(*) FROM follows WHERE follower_id = #{userId}")
    Long countFollowing(@Param("userId") Long userId);

    /**
     * 批量统计多个用户的粉丝数：按 followee_id 分组。
     */
    @Select("<script>" +
            "SELECT followee_id AS id, COUNT(*) AS count FROM follows WHERE followee_id IN " +
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "GROUP BY followee_id" +
            "</script>")
    List<IdCount> countFollowersByIds(@Param("ids") List<Long> ids);

    /**
     * 批量统计多个用户的关注数：按 follower_id 分组。
     */
    @Select("<script>" +
            "SELECT follower_id AS id, COUNT(*) AS count FROM follows WHERE follower_id IN " +
            "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> " +
            "GROUP BY follower_id" +
            "</script>")
    List<IdCount> countFollowingByIds(@Param("ids") List<Long> ids);
}
