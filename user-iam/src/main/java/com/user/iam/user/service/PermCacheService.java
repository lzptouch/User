package com.user.iam.user.service;

import cn.hutool.crypto.digest.DigestUtil;
import com.user.common.constant.CacheKeys;
import com.user.iam.mapper.PermQueryMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 权限缓存：Redis 优先（perm:user:{uid}），miss 回源 DB 三表关联并回填 30min。
 * 权限变更时主动 evict()；permHash 基于权限集计算，天然跟随变更。
 */
@Service
@RequiredArgsConstructor
public class PermCacheService {

    private static final Duration PERM_TTL = Duration.ofMinutes(30);

    private final StringRedisTemplate redis;
    private final PermQueryMapper permQueryMapper;

    public Set<String> permsOf(Long userId) {
        Set<String> cached = redis.opsForSet().members(CacheKeys.permUser(userId));
        if (cached != null && !cached.isEmpty()) {
            return cached;
        }
        List<String> db = permQueryMapper.permCodes(userId);
        Set<String> perms = new HashSet<>(db == null ? Collections.emptyList() : db);
        if (!perms.isEmpty()) {
            redis.opsForSet().add(CacheKeys.permUser(userId), perms.toArray(new String[0]));
            redis.expire(CacheKeys.permUser(userId), PERM_TTL);
        }
        return perms;
    }

    /** 权限集摘要：md5(排序后权限码拼接)，与 token 内 ph 比较可识别"权限快照过期" */
    public String permHashOf(Long userId) {
        List<String> sorted = new ArrayList<>(permsOf(userId));
        Collections.sort(sorted);
        return DigestUtil.md5Hex(String.join(",", sorted));
    }

    public List<String> roleCodesOf(Long userId) {
        List<String> roles = permQueryMapper.roleCodes(userId);
        return roles == null ? Collections.emptyList() : roles;
    }

    /** 权限/角色变更后调用：强制下次请求回源 */
    public void evict(Long userId) {
        redis.delete(CacheKeys.permUser(userId));
    }

    /** 角色-权限关系变更影响面未知（可能多个用户）：清全部权限缓存 */
    public void evictAll() {
        Set<String> keys = redis.keys("perm:user:*");
        if (keys != null && !keys.isEmpty()) {
            redis.delete(keys);
        }
    }
}
