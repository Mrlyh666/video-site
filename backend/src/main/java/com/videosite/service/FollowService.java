package com.videosite.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.videosite.dto.FollowStatusResponse;
import com.videosite.dto.FollowerListResponse;
import com.videosite.dto.IdCount;
import com.videosite.entity.Follow;
import com.videosite.entity.User;
import com.videosite.mapper.FollowMapper;
import com.videosite.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 关注服务。
 * 关注/取关切换；粉丝数、关注数用 GROUP BY 实时统计（不存计数字段，避免计数漂移）。
 * 关注成功时触发通知推送给被关注者（第十三章）。
 */
@Service
public class FollowService {

    private final FollowMapper followMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;

    public FollowService(FollowMapper followMapper, UserMapper userMapper,
                         NotificationService notificationService) {
        this.followMapper = followMapper;
        this.userMapper = userMapper;
        this.notificationService = notificationService;
    }

    /**
     * 切换关注状态：已关注则取关，未关注则关注。
     * 不能关注自己。
     *
     * @param targetUserId 被关注者 ID
     * @param userId       当前用户 ID
     * @return true 表示已关注，false 表示已取关
     */
    @Transactional
    public boolean toggleFollow(Long targetUserId, Long userId) {
        if (targetUserId.equals(userId)) {
            throw new IllegalArgumentException("不能关注自己");
        }
        // 校验目标用户存在
        if (userMapper.selectById(targetUserId) == null) {
            throw new IllegalArgumentException("用户不存在");
        }

        LambdaQueryWrapper<Follow> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Follow::getFollowerId, userId)
               .eq(Follow::getFolloweeId, targetUserId);
        Follow existing = followMapper.selectOne(wrapper);

        if (existing != null) {
            followMapper.delete(wrapper);
            return false; // 已取关
        } else {
            Follow follow = new Follow();
            follow.setFollowerId(userId);
            follow.setFolloweeId(targetUserId);
            followMapper.insert(follow);
            // 通知被关注者（第十三章：关注通知）
            notificationService.createAndPush(targetUserId, userId, "follow", null, "关注了你");
            return true; // 已关注
        }
    }

    /**
     * 查询当前用户对目标用户的关注状态及双方计数。
     * userId 为 null（匿名）时 following 返回 false。
     */
    public FollowStatusResponse getFollowStatus(Long targetUserId, Long userId) {
        boolean following = false;
        if (userId != null) {
            LambdaQueryWrapper<Follow> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(Follow::getFollowerId, userId)
                   .eq(Follow::getFolloweeId, targetUserId);
            following = followMapper.selectCount(wrapper) > 0;
        }

        FollowStatusResponse resp = new FollowStatusResponse();
        resp.setFollowing(following);
        resp.setFansCount(followMapper.countFollowers(targetUserId));
        resp.setFolloweeCount(followMapper.countFollowing(targetUserId));
        return resp;
    }

    /**
     * 获取某用户的粉丝列表（关注了该用户的人），附带每人的粉丝/关注数。
     */
    public List<FollowerListResponse> getFollowers(Long userId) {
        // follower_id = userId 的关注记录，取其 followee 视角即粉丝
        List<Follow> follows = followMapper.selectList(
                new LambdaQueryWrapper<Follow>()
                        .eq(Follow::getFolloweeId, userId)
                        .orderByDesc(Follow::getCreatedAt));
        return buildUserList(follows, Follow::getFollowerId);
    }

    /**
     * 获取某用户的关注列表（该用户关注的人）。
     */
    public List<FollowerListResponse> getFollowing(Long userId) {
        List<Follow> follows = followMapper.selectList(
                new LambdaQueryWrapper<Follow>()
                        .eq(Follow::getFollowerId, userId)
                        .orderByDesc(Follow::getCreatedAt));
        return buildUserList(follows, Follow::getFolloweeId);
    }

    /**
     * 由关注记录列表构建用户列表，批量填充用户信息与粉丝/关注数，避免 N+1。
     */
    private List<FollowerListResponse> buildUserList(List<Follow> follows, Function<Follow, Long> userIdExtractor) {
        if (follows.isEmpty()) {
            return List.of();
        }
        // 提取去重的用户 ID
        List<Long> userIds = follows.stream()
                .map(userIdExtractor)
                .distinct()
                .toList();

        // 批量取用户信息
        List<User> users = userMapper.selectBatchIds(userIds);
        Map<Long, User> userMap = users.stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        // 批量统计粉丝数与关注数
        Map<Long, Long> fansMap = toMap(followMapper.countFollowersByIds(userIds));
        Map<Long, Long> followingMap = toMap(followMapper.countFollowingByIds(userIds));

        List<FollowerListResponse> result = new ArrayList<>();
        for (Follow follow : follows) {
            Long uid = userIdExtractor.apply(follow);
            User user = userMap.get(uid);
            if (user == null) {
                continue;
            }
            FollowerListResponse resp = new FollowerListResponse();
            resp.setUserId(uid);
            resp.setUsername(user.getUsername());
            resp.setAvatar(user.getAvatar());
            resp.setFansCount(fansMap.getOrDefault(uid, 0L));
            resp.setFolloweeCount(followingMap.getOrDefault(uid, 0L));
            result.add(resp);
        }
        return result;
    }

    private Map<Long, Long> toMap(List<IdCount> list) {
        Map<Long, Long> map = new HashMap<>();
        for (IdCount ic : list) {
            map.put(ic.getId(), ic.getCount());
        }
        return map;
    }
}
