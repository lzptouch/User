package com.user.gateway.filter;

import com.user.gateway.circuit.CircuitBreakerRegistry;
import com.user.gateway.circuit.SimpleCircuitBreaker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collection;

/**
 * 熔断降级过滤器（按下游服务维度）。
 *
 * <p>职责：</p>
 * <ol>
 *   <li>请求进来先问断路器「放行吗」→ 不放行直接快速失败（503 + 统一 JSON），不再打下游</li>
 *   <li>请求结束后按结果记账：5xx / 网络异常记失败，其他记成功</li>
 * </ol>
 *
 * <p>实现中踩过的三个坑（都在注释里标了）：</p>
 * <ul>
 *   <li>状态码必须在<b>响应提交前</b>读（beforeCommit），doOnSuccess 时 status 还是 null；</li>
 *   <li>网关路由的 StripPrefix 已把 /api/biz 剥掉，要用<b>原始匹配路径</b>判定下游服务；</li>
 *   <li>{@code GATEWAY_ORIGINAL_REQUEST_URL_ATTR} 在 SCG 3.1 是 <b>Set&lt;URI&gt;</b>，直接强转 URI 会 ClassCastException。</li>
 * </ul>
 */
@Slf4j
@Component
public class CircuitBreakerFilter implements GlobalFilter, Ordered {

    private final CircuitBreakerRegistry registry;

    public CircuitBreakerFilter(CircuitBreakerRegistry registry) {
        this.registry = registry;
        log.info("[CircuitBreaker] 熔断过滤器已装载，enabled={}", registry.isEnabled());
    }

    @Override
    public int getOrder() {
        // 排在鉴权(-100)、限流(-200)之后：熔断是「下游健康度」问题
        return 10;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!registry.isEnabled()) {
            return chain.filter(exchange);
        }
        String service = resolveService(exchange);
        if (service == null) {
            return chain.filter(exchange);
        }
        SimpleCircuitBreaker breaker = registry.get(service);
        if (!breaker.allowRequest()) {
            return fastFail(exchange, service);
        }

        // 状态码必须在响应提交前一刻取：doOnSuccess 时响应还没提交，getStatusCode() 仍是 null，
        // 会被误判成 200 —— 下游 5xx 永远计不到失败（熔断打不开）。
        exchange.getResponse().beforeCommit(() -> {
            HttpStatus status = exchange.getResponse().getStatusCode();
            int code = status == null ? 200 : status.value();
            if (code >= 500) {
                breaker.recordFailure();
                log.warn("[CircuitBreaker] 下游 {} 返回 {}，连续失败={} 状态={}",
                        service, code, breaker.getFailureCount(), breaker.getState());
            } else {
                breaker.recordSuccess();
            }
            return Mono.empty();
        });

        // 网络异常（连接拒绝、超时）：直接记失败
        return chain.filter(exchange)
                .doOnError(e -> {
                    breaker.recordFailure();
                    log.warn("[CircuitBreaker] 下游 {} 调用异常：{}，连续失败={} 状态={}",
                            service, e.toString(), breaker.getFailureCount(), breaker.getState());
                });
    }

    /**
     * 按路径判定下游服务（熔断维度 = 下游服务，而不是单个接口）。
     *
     * <p>注意两点：</p>
     * <ol>
     *   <li>路由里的 {@code StripPrefix=2} 已把 {@code /api/biz} 剥掉，当前路径是 {@code /after/...}，
     *       所以优先用 SCG 保存的「原始匹配路径」{@code GATEWAY_PREDICATE_MATCHED_PATH_ATTR}；</li>
     *   <li>{@code GATEWAY_ORIGINAL_REQUEST_URL_ATTR} 在 SCG 3.1 存的是 {@code Set<URI>}，
     *       强转 URI 会抛 ClassCastException（实测踩过），因此只做安全的类型判断。</li>
     * </ol>
     */
    private String resolveService(ServerWebExchange exchange) {
        String path = exchange.getRequest().getPath().value();

        Object matched = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_PREDICATE_MATCHED_PATH_ATTR);
        if (matched instanceof String && !((String) matched).isEmpty()) {
            path = (String) matched;
        } else {
            Object original = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ORIGINAL_REQUEST_URL_ATTR);
            if (original instanceof URI) {
                path = ((URI) original).getPath();
            } else if (original instanceof Collection) {
                for (Object o : (Collection<?>) original) {
                    if (o instanceof URI) {
                        path = ((URI) o).getPath();
                        break;
                    }
                }
            }
        }

        if (path.startsWith("/api/biz/") || path.startsWith("/before/") || path.startsWith("/after/")) {
            return "biz";
        }
        if (path.startsWith("/api/")) {
            return "iam";
        }
        return null;
    }

    /** 快速失败：503 + 统一 JSON（前端可直接提示"服务繁忙"） */
    private Mono<Void> fastFail(ServerWebExchange exchange, String service) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"code\":10503,\"message\":\"服务繁忙，请稍后重试（下游 " + service + " 已熔断）\",\"data\":null}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }
}
