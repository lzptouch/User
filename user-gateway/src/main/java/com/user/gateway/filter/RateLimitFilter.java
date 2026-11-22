package com.user.gateway.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.user.common.constant.CacheKeys;
import com.user.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/**
 * 登录/验证码接口的 IP 级令牌桶限流（Lua 一次 RTT 完成）。
 * 防爆破第一道闸：/api/auth/login 2 次/秒，/api/auth/captcha 5 次/秒。
 */
@Component
@RequiredArgsConstructor
public class RateLimitFilter implements GlobalFilter, Ordered {

    private static final String LUA =
            "local cap, rate, now = tonumber(ARGV[1]), tonumber(ARGV[2]), tonumber(ARGV[3]) " +
            "local b = redis.call('HMGET', KEYS[1], 'tokens', 'ts') " +
            "local tokens = tonumber(b[1]) or cap " +
            "local ts = tonumber(b[2]) or now " +
            "tokens = math.min(cap, tokens + (now - ts) / 1000.0 * rate) " +
            "local allowed = 0 " +
            "if tokens >= 1 then tokens = tokens - 1; allowed = 1 end " +
            "redis.call('HMSET', KEYS[1], 'tokens', tokens, 'ts', now) " +
            "redis.call('PEXPIRE', KEYS[1], 60000) " +
            "return allowed";

    private final ReactiveStringRedisTemplate redis;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DefaultRedisScript<Long> script = new DefaultRedisScript<>(LUA, Long.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        boolean login = path.equals("/api/auth/login");
        boolean captcha = path.equals("/api/auth/captcha");
        boolean register = path.equals("/api/auth/register");
        if (!login && !captcha && !register) {
            return chain.filter(exchange);
        }
        int capacity = login ? 4 : 10;
        int ratePerSecond = login ? 2 : 5;
        String key = CacheKeys.rate(clientIp(exchange), path);
        return redis.execute(script, Collections.singletonList(key),
                        java.util.Arrays.asList(String.valueOf(capacity), String.valueOf(ratePerSecond),
                                String.valueOf(System.currentTimeMillis())))
                .next()
                .flatMap(allowed -> {
                    if (allowed != null && allowed == 1L) {
                        return chain.filter(exchange);
                    }
                    return writeBack(exchange);
                });
    }

    private Mono<Void> writeBack(ServerWebExchange exchange) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        try {
            byte[] bytes = objectMapper.writeValueAsString(
                    Result.fail(429, "请求过于频繁，请稍后重试")).getBytes(StandardCharsets.UTF_8);
            DataBuffer buffer = response.bufferFactory().wrap(bytes);
            return response.writeWith(Mono.just(buffer));
        } catch (Exception e) {
            return response.setComplete();
        }
    }

    private String clientIp(ServerWebExchange exchange) {
        String forwarded = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
        if (forwarded != null && !forwarded.isEmpty()) {
            return forwarded.split(",")[0].trim();
        }
        String realIp = exchange.getRequest().getHeaders().getFirst("X-Real-IP");
        if (realIp != null && !realIp.isEmpty()) {
            return realIp;
        }
        InetSocketAddress addr = exchange.getRequest().getRemoteAddress();
        return addr == null ? "unknown" : addr.getHostString();
    }

    @Override
    public int getOrder() {
        return -200;
    }
}
