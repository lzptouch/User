package com.user.iam.auth.support;

import com.user.common.constant.CacheKeys;
import com.user.common.exception.BizException;
import com.user.common.result.ResultCode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 登录失败锁定：INCR 计数，仅在第一次失败时设 TTL（避免 TTL 被反复重置导致永不解锁）。
 */
@Component
@RequiredArgsConstructor
public class LoginFailLock {

    private final StringRedisTemplate redis;

    @Value("${user.login.max-fail:5}")
    private int maxFail;

    @Value("${user.login.lock-seconds:900}")
    private long lockSeconds;

    public void checkLocked(String username) {
        String v = redis.opsForValue().get(CacheKeys.loginFail(username));
        if (v != null && Integer.parseInt(v) >= maxFail) {
            throw new BizException(ResultCode.LOGIN_LOCKED);
        }
    }

    public void onFail(String username) {
        Long n = redis.opsForValue().increment(CacheKeys.loginFail(username));
        if (n != null && n == 1L) {
            redis.expire(CacheKeys.loginFail(username), Duration.ofSeconds(lockSeconds));
        }
    }

    public void onSuccess(String username) {
        redis.delete(CacheKeys.loginFail(username));
    }
}
