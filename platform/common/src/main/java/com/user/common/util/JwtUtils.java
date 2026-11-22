package com.user.common.util;

import cn.hutool.core.util.IdUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 签发与校验（HS256）。
 * access token 内含：sub=userId, jti, iat, exp, ph(权限集摘要), un(username)。
 * secret 通过环境变量注入，禁止硬编码进 git。
 */
@Component
public class JwtUtils {

    @Value("${jwt.secret:change-me-in-env-please-use-64-chars}")
    private String secret;

    @Value("${jwt.access-ttl:7200}")
    private long accessTtlSeconds;

    @Value("${jwt.issuer:user-center}")
    private String issuer;

    private SecretKey key;

    @PostConstruct
    void init() {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("jwt.secret 太短，HS256 至少需要 32 字节");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
    }

    /** 兼容旧签名（无数据范围声明） */
    public String createAccessToken(Long userId, String username, String permHash) {
        return createAccessToken(userId, username, permHash, null, null);
    }

    /**
     * 签发 access token。
     *
     * @param permHash 功能权限摘要（变更即失效）
     * @param dsScope  数据范围 code（1全部 2本机构 3本机构及下级 4仅本人 5自定义）
     * @param dsHash   数据范围摘要（机构/范围变化即失效，触发重新登录）
     */
    public String createAccessToken(Long userId, String username, String permHash, Integer dsScope, String dsHash) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .setId(IdUtil.fastSimpleUUID())
                .setSubject(String.valueOf(userId))
                .setIssuer(issuer)
                .claim("un", username)
                .claim("ph", permHash)
                .claim("ds", dsScope == null ? null : String.valueOf(dsScope))
                .claim("dsh", dsHash)
                .setIssuedAt(new Date(now))
                .setNotBefore(new Date(now))
                .setExpiration(new Date(now + accessTtlSeconds * 1000))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    /** 过期抛 ExpiredJwtException，篡改抛 SignatureException */
    public Jws<Claims> parse(String token) {
        return Jwts.parserBuilder().setSigningKey(key).build().parseClaimsJws(token);
    }

    public long getAccessTtlSeconds() {
        return accessTtlSeconds;
    }
}
