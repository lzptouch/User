package com.user.common.web;

import com.user.common.constant.CacheKeys;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;

/**
 * Web 基座自动装配：
 *  ① 数据权限过滤器注册
 *  ② 两级缓存（Caffeine 本地 + Redis 集群）+ 权限失效广播订阅
 */
@Configuration
public class WebStarterAutoConfiguration {

    /** 数据权限过滤器（解析网关注入的 X-Scope-* 头） */
    @Bean
    public DataScopeFilter dataScopeFilter() {
        return new DataScopeFilter();
    }

    /** 本地缓存：权限/数据范围，TTL 30s，变更通过 Redis Pub/Sub 主动失效 */
    @Bean
    @ConditionalOnMissingBean
    public Cache<Long, Object> permLocalCache() {
        return Caffeine.newBuilder()
                .maximumSize(10_000)
                .expireAfterWrite(Duration.ofSeconds(30))
                .build();
    }

    /** 订阅权限失效广播：任一实例改了权限，其它副本同步清本地缓存 */
    @Bean
    public RedisMessageListenerContainer permEvictListener(RedisConnectionFactory factory,
            org.springframework.beans.factory.ObjectProvider<PermEvictHandler> handlerProvider) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener((message, pattern) -> {
            PermEvictHandler handler = handlerProvider.getIfAvailable();
            if (handler == null) {
                return;
            }
            String body = new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8);
            handler.onEvict(body);
        }, new PatternTopic(CacheKeys.channelPermEvict()));
        return container;
    }

    /** 失效处理器（各服务可覆写） */
    public interface PermEvictHandler {
        void onEvict(String userId);
    }
}
