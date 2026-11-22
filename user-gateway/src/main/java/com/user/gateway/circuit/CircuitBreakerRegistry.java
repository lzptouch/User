package com.user.gateway.circuit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 断路器注册表：按「下游服务」维度维护熔断器实例。
 * 维度选择：按服务而不是按路径——同一服务的所有接口共享一个熔断器，
 * 否则「一个慢接口」不会拖垮整个下游（也避免误伤同服务的其它接口）。
 */
@Component
@ConfigurationProperties(prefix = "user.circuit-breaker")
public class CircuitBreakerRegistry {

    /** 每个下游服务的熔断参数（可单独覆盖默认值） */
    private Map<String, BreakerConfig> services = new ConcurrentHashMap<>();
    private boolean enabled = true;
    private int defaultFailureThreshold = 10;
    private int defaultSuccessThreshold = 2;
    private long defaultOpenWindowMillis = 10_000L;

    private final Map<String, SimpleCircuitBreaker> breakers = new ConcurrentHashMap<>();

    public SimpleCircuitBreaker get(String service) {
        return breakers.computeIfAbsent(service, s -> {
            BreakerConfig cfg = services.getOrDefault(s, new BreakerConfig());
            return new SimpleCircuitBreaker(s,
                    cfg.getFailureThreshold() > 0 ? cfg.getFailureThreshold() : defaultFailureThreshold,
                    cfg.getSuccessThreshold() > 0 ? cfg.getSuccessThreshold() : defaultSuccessThreshold,
                    cfg.getOpenWindowMillis() > 0 ? cfg.getOpenWindowMillis() : defaultOpenWindowMillis);
        });
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Map<String, BreakerConfig> getServices() {
        return services;
    }

    public void setServices(Map<String, BreakerConfig> services) {
        this.services = services;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getDefaultFailureThreshold() {
        return defaultFailureThreshold;
    }

    public void setDefaultFailureThreshold(int v) {
        this.defaultFailureThreshold = v;
    }

    public int getDefaultSuccessThreshold() {
        return defaultSuccessThreshold;
    }

    public void setDefaultSuccessThreshold(int v) {
        this.defaultSuccessThreshold = v;
    }

    public long getDefaultOpenWindowMillis() {
        return defaultOpenWindowMillis;
    }

    public void setDefaultOpenWindowMillis(long v) {
        this.defaultOpenWindowMillis = v;
    }

    /** 单个服务的熔断参数 */
    public static class BreakerConfig {
        private int failureThreshold = 0;      // 0 表示用默认值
        private int successThreshold = 0;
        private long openWindowMillis = 0L;

        public int getFailureThreshold() {
            return failureThreshold;
        }

        public void setFailureThreshold(int failureThreshold) {
            this.failureThreshold = failureThreshold;
        }

        public int getSuccessThreshold() {
            return successThreshold;
        }

        public void setSuccessThreshold(int successThreshold) {
            this.successThreshold = successThreshold;
        }

        public long getOpenWindowMillis() {
            return openWindowMillis;
        }

        public void setOpenWindowMillis(long openWindowMillis) {
            this.openWindowMillis = openWindowMillis;
        }
    }
}
