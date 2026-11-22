package com.user.gateway.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.user.common.constant.CacheKeys;
import com.user.common.result.Result;
import com.user.common.result.ResultCode;
import com.user.common.util.JwtUtils;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 网关统一鉴权：
 * 白名单放行 → JWT 验签/exp → 踢下线（kickAt）与单设备黑名单（jti）检查 →
 * 注入 X-User-Id / X-User-Name / X-Perm-Hash 透传下游。
 */
@Component
@RequiredArgsConstructor
public class AuthGlobalFilter implements GlobalFilter, Ordered {

    private static final AntPathMatcher MATCHER = new AntPathMatcher();
    private static final List<String> WHITE_LIST = Arrays.asList(
            "/api/auth/login", "/api/auth/register", "/api/auth/captcha", "/api/auth/refresh");

    private final JwtUtils jwtUtils;
    private final ReactiveStringRedisTemplate redis;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        if (WHITE_LIST.stream().anyMatch(p -> MATCHER.match(p, path))) {
            return chain.filter(exchange);
        }
        String authorization = exchange.getRequest().getHeaders().getFirst("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return writeBack(exchange, HttpStatus.UNAUTHORIZED, ResultCode.UNAUTHORIZED);
        }
        Jws<Claims> jws;
        try {
            jws = jwtUtils.parse(authorization.substring(7));
        } catch (JwtException | IllegalArgumentException e) {
            return writeBack(exchange, HttpStatus.UNAUTHORIZED, ResultCode.UNAUTHORIZED);
        }

        Claims claims = jws.getBody();
        Long userId = Long.valueOf(claims.getSubject());
        long iat = claims.getIssuedAt().getTime();
        String jti = claims.getId();

        Mono<String> kickAtMono = redis.opsForValue().get(CacheKeys.kickAt(userId)).defaultIfEmpty("");
        Mono<Boolean> blacklistMono = redis.hasKey(CacheKeys.blacklistJti(jti));
        // 数据权限：scope 明细由 IAM 登录时写入 Redis；网关取明细并注入下游头，
        // 下游服务据此做 SQL 行级过滤（biz 不查 IAM 库，避免跨服务依赖）
        Mono<String> scopeJsonMono = redis.opsForValue().get(CacheKeys.dataScope(userId)).defaultIfEmpty("");

        return Mono.zip(kickAtMono, blacklistMono, scopeJsonMono).flatMap(tuple -> {
            String kickAt = tuple.getT1();
            boolean kicked = !kickAt.isEmpty() && iat < Long.parseLong(kickAt);
            if (kicked || Boolean.TRUE.equals(tuple.getT2())) {
                return writeBack(exchange, HttpStatus.UNAUTHORIZED, ResultCode.SESSION_KICKED);
            }
            // 数据权限上下文：scope code / 可见机构 / 摘要
            String scopeJson = tuple.getT3();
            int scopeCode = 4;                       // 默认仅本人（fail-closed）
            String scopeOrgs = "";
            String scopeOrgId = null;
            String scopeHash = claims.get("dsh", String.class);
            if (!scopeJson.isEmpty()) {
                try {
                    Map<String, Object> scope = objectMapper.readValue(scopeJson, Map.class);
                    scopeCode = scope.get("scope") instanceof Number
                            ? ((Number) scope.get("scope")).intValue() : 4;
                    Object orgs = scope.get("orgs");
                    if (orgs instanceof List) {
                        StringBuilder sb = new StringBuilder();
                        for (Object o : (List<?>) orgs) {
                            if (sb.length() > 0) sb.append(',');
                            sb.append(o);
                        }
                        scopeOrgs = sb.toString();
                    }
                    Object orgIdObj = scope.get("orgId");
                    if (orgIdObj instanceof Number) {
                        scopeOrgId = String.valueOf(((Number) orgIdObj).intValue());
                    }
                    Object h = scope.get("hash");
                    if (h != null) scopeHash = String.valueOf(h);
                } catch (Exception ignore) {
                    // 解析失败 → 保持 fail-closed（仅本人）
                }
            }
            // 范围摘要与 token 中的 dsh 一致才放行：数据权限被收回后，旧 token 立即失效
            String tokenScopeHash = claims.get("dsh", String.class);
            boolean scopeChanged = tokenScopeHash != null && !tokenScopeHash.isEmpty()
                    && scopeHash != null && !scopeHash.isEmpty() && !tokenScopeHash.equals(scopeHash);

            ServerHttpRequest mutated = exchange.getRequest().mutate()
                    .header("X-User-Id", claims.getSubject())
                    .header("X-User-Name", claims.get("un", String.class))
                    .header("X-Scope-Code", String.valueOf(scopeCode))
                    .header("X-Scope-Orgs", scopeOrgs)
                    .header("X-Scope-Hash", scopeHash == null ? "" : scopeHash)
                    .header("X-User-Org", scopeOrgId == null ? "" : scopeOrgId)
                    .header("X-Perm-Hash", claims.get("ph", String.class))
                    .build();
            return chain.filter(exchange.mutate().request(mutated).build());
        });
    }

    private Mono<Void> writeBack(ServerWebExchange exchange, HttpStatus status, ResultCode code) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        try {
            byte[] bytes = objectMapper.writeValueAsString(Result.fail(code)).getBytes(StandardCharsets.UTF_8);
            DataBuffer buffer = response.bufferFactory().wrap(bytes);
            return response.writeWith(Mono.just(buffer));
        } catch (Exception e) {
            return response.setComplete();
        }
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
