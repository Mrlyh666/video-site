package com.videosite.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.videosite.entity.User;
import com.videosite.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 封禁状态查询服务。
 * 使用 Caffeine 缓存封禁状态（30秒 TTL），避免每个请求都查库。
 * 封禁/解封/删除用户时主动失效缓存，确保立即生效。
 */
@Service
public class BanStatusService {

    private final UserMapper userMapper;
    private final Cache<Long, Boolean> banCache;

    public BanStatusService(UserMapper userMapper) {
        this.userMapper = userMapper;
        this.banCache = Caffeine.newBuilder()
                .expireAfterWrite(30, TimeUnit.SECONDS)
                .maximumSize(10_000)
                .build();
    }

    /**
     * 检查用户是否被封禁。
     * 用户不存在时返回 false（视为未封禁，与现有行为一致）。
     * 结果缓存 30 秒。
     */
    public boolean isBanned(Long userId) {
        Boolean result = banCache.get(userId, id -> {
            User user = userMapper.selectById(id);
            return user != null && user.getIsBanned() != null && user.getIsBanned() == 1;
        });
        return result != null && result;
    }

    /**
     * 失效指定用户的封禁状态缓存。
     * 在封禁/解封/删除用户后调用，确保下次请求立即读到最新状态。
     */
    public void evict(Long userId) {
        banCache.invalidate(userId);
    }
}
