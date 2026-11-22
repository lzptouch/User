package com.user.iam.service;

import com.user.common.constant.CacheKeys;
import com.user.common.datascope.DataScopeHolder;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据范围缓存（两级：Caffeine 本地 + Redis 集群）。
 *
 * 为什么要缓存：网关每个请求都要拿 scope 明细；每次查 IAM 库会打成瓶颈。
 * 为什么本地缓存只放 30s：权限收回要"尽快生效"，本地缓存 TTL 是最终一致性的下限；
 * Redis 侧变更时主动 DEL + Pub/Sub 广播，其余副本同步失效本地缓存。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScopeCacheService {

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 数据权限 Mapper（缓存 miss 时回源）。
     * 直接依赖 Mapper 而非 DataScopeService：DataScopeService 本身依赖本类，
     * 反向依赖会形成循环依赖。
     */
    private final com.user.iam.mapper.DataScopeMapper dataScopeMapper;

    /** 本地缓存（多副本各一份，靠广播失效） */
    private final Cache<Long, DataScopeHolder> local = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofSeconds(30))
            .build();

    @Value("${user.cache.local-ttl-seconds:30}")
    private long localTtlSeconds = 30L;

    /** 写入 scope（登录/刷新时） */
    public void put(Long userId, DataScopeHolder holder) {
        local.put(userId, holder);
        try {
            redis.opsForValue().set(CacheKeys.dataScope(userId), objectMapper.writeValueAsString(holder),
                    Duration.ofSeconds(1800));
        } catch (Exception e) {
            log.warn("写入 scope 缓存失败 userId={}", userId, e);
        }
    }

    /** 读取 scope（网关用；下游也可用于自检） */
    public DataScopeHolder get(Long userId) {
        DataScopeHolder hit = local.getIfPresent(userId);
        if (hit != null) {
            return hit;
        }
        try {
            String json = redis.opsForValue().get(CacheKeys.dataScope(userId));
            if (json == null) {
                return null;
            }
            DataScopeHolder holder = objectMapper.readValue(json, DataScopeHolder.class);
            local.put(userId, holder);
            return holder;
        } catch (Exception e) {
            log.warn("读取 scope 缓存失败 userId={}", userId, e);
            return null;
        }
    }

    /** 失效（权限/机构变更时）：删 Redis + 清本地 + 广播其它副本 */
    public void evict(Long userId) {
        local.invalidate(userId);
        redis.delete(CacheKeys.dataScope(userId));
        redis.delete(CacheKeys.fieldMask(userId));
        try {
            redis.convertAndSend(CacheKeys.channelPermEvict(), String.valueOf(userId));
        } catch (Exception e) {
            log.warn("广播权限失效失败 userId={}", userId, e);
        }
    }

    /** 广播收到（其它副本） */
    public void onEvictBroadcast(String userId) {
        try {
            local.invalidate(Long.valueOf(userId));
        } catch (NumberFormatException ignored) {
            // ignore
        }
    }

    /**
     * 字段脱敏策略（表.列 → 掩码类型）。
     *
     * <p><b>缓存 miss 必须回源</b>：之前只读 Redis、miss 直接返回空 map，
     * 而登录时并没有把策略写进缓存 → 字段级权限形同虚设（实测踩过：手机号一直原样返回）。
     * 现在 miss 时按「用户角色 → 角色字段策略」回源计算并回填缓存。</p>
     */
    public Map<String, Integer> maskPolicies(Long userId) {
        try {
            String json = redis.opsForValue().get(CacheKeys.fieldMask(userId));
            if (json != null) {
                return objectMapper.readValue(json, Map.class);
            }
        } catch (Exception e) {
            log.warn("读取脱敏策略缓存失败，回源 userId={}", userId, e);
        }
        Map<String, Integer> policies = loadMaskPolicies(userId);
        putMaskPolicies(userId, policies);
        return policies;
    }

    /** 回源：用户所属角色 → 角色字段策略（表.列 → 掩码类型） */
    private Map<String, Integer> loadMaskPolicies(Long userId) {
        Map<String, Integer> result = new LinkedHashMap<>();
        try {
            List<Long> roleIds = dataScopeMapper.roleIdsOf(userId);
            if (roleIds == null || roleIds.isEmpty()) {
                return result;
            }
            for (Long roleId : roleIds) {
                List<Map<String, Object>> rows = dataScopeMapper.fieldPoliciesOf(roleId);
                if (rows == null) {
                    continue;
                }
                for (Map<String, Object> row : rows) {
                    Object table = row.get("tableCode");
                    Object column = row.get("columnCode");
                    Object maskType = row.get("maskType");
                    if (table == null || column == null) {
                        continue;
                    }
                    int type = maskType instanceof Number ? ((Number) maskType).intValue() : 1;
                    result.put(table + "." + column, type);
                }
            }
        } catch (Exception e) {
            log.warn("回源字段脱敏策略失败 userId={}", userId, e);
        }
        return result;
    }

    public void putMaskPolicies(Long userId, Map<String, Integer> policies) {
        try {
            redis.opsForValue().set(CacheKeys.fieldMask(userId), objectMapper.writeValueAsString(policies),
                    Duration.ofSeconds(1800));
        } catch (Exception e) {
            log.warn("写入脱敏策略缓存失败 userId={}", userId, e);
        }
    }
}
