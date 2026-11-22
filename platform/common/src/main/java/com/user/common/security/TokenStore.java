package com.user.common.security;

import cn.hutool.core.util.IdUtil;
import com.user.common.constant.CacheKeys;
import com.user.common.exception.BizException;
import com.user.common.result.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * refresh token 全生命周期管理：
 * 签发（登记到用户索引）→ 旋转（GETDEL 保证并发只有一个请求能换到新令牌）→
 * 踢下线（禁用/改密/登出：删 refresh + 记录 kickAt 时间戳 + 单 jti 黑名单）。
 */
@Component
@RequiredArgsConstructor
public class TokenStore {

    private static final long REFRESH_TTL_SECONDS = 7 * 24 * 3600;

    private final StringRedisTemplate redis;

    /** 签发：jti 为随机串，value 存 userId；同时登记到用户 jti 集合，便于按用户踢下线 */
    public String issueRefresh(Long userId) {
        String jti = IdUtil.fastSimpleUUID();
        redis.opsForValue().set(CacheKeys.refresh(jti), String.valueOf(userId),
                Duration.ofSeconds(REFRESH_TTL_SECONDS));
        redis.opsForSet().add(CacheKeys.userRefresh(userId), jti);
        redis.expire(CacheKeys.userRefresh(userId), Duration.ofSeconds(REFRESH_TTL_SECONDS));
        return jti;
    }

    /** 旋转：GETDEL 原子消费，旧 refresh 立即失效 */
    public Long consumeRefresh(String jti) {
        String uid = redis.opsForValue().getAndDelete(CacheKeys.refresh(jti));
        if (uid == null) {
            throw new BizException(ResultCode.REFRESH_INVALID);
        }
        Long userId = Long.valueOf(uid);
        redis.opsForSet().remove(CacheKeys.userRefresh(userId), jti);
        return userId;
    }

    /** 登出 / 禁用 / 改密 / 重置密码：refresh 全删 + 记录踢下线时间戳 */
    public void kickOff(Long userId, long accessRemainSeconds) {
        Set<String> jtis = redis.opsForSet().members(CacheKeys.userRefresh(userId));
        if (jtis != null && !jtis.isEmpty()) {
            redis.delete(jtis.stream().map(CacheKeys::refresh).collect(Collectors.toList()));
        }
        redis.delete(CacheKeys.userRefresh(userId));
        redis.opsForValue().set(CacheKeys.kickAt(userId), String.valueOf(System.currentTimeMillis()),
                Duration.ofSeconds(Math.max(accessRemainSeconds, 60)));
    }

    /** 网关调用：access 的签发时间早于踢下线时间则作废 */
    public boolean isKicked(Long userId, long issuedAtMillis) {
        String kickAt = redis.opsForValue().get(CacheKeys.kickAt(userId));
        return kickAt != null && issuedAtMillis < Long.parseLong(kickAt);
    }

    /** 仅登出当前设备：把该 access 的 jti 加入黑名单 */
    public void blacklistJti(String jti, long remainSeconds) {
        redis.opsForValue().set(CacheKeys.blacklistJti(jti), "1",
                Duration.ofSeconds(Math.max(remainSeconds, 1)));
    }

    public boolean isJtiBlacklisted(String jti) {
        return Boolean.TRUE.equals(redis.hasKey(CacheKeys.blacklistJti(jti)));
    }
}
