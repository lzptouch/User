package com.user.gateway.circuit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 熔断器状态机单测（纯逻辑，不依赖 Spring 容器）。
 */
class SimpleCircuitBreakerTest {

    @Test
    @DisplayName("连续失败达到阈值后打开熔断，拒绝后续请求")
    void 连续失败达阈值后打开熔断() {
        SimpleCircuitBreaker cb = new SimpleCircuitBreaker("biz", 3, 2, 10_000L);
        assertTrue(cb.allowRequest());
        cb.recordFailure();
        cb.recordFailure();
        assertEquals(SimpleCircuitBreaker.State.CLOSED, cb.getState());
        cb.recordFailure();                       // 第 3 次失败 → 打开
        assertEquals(SimpleCircuitBreaker.State.OPEN, cb.getState());
        assertFalse(cb.allowRequest(), "熔断打开后必须快速失败");
    }

    @Test
    @DisplayName("成功一次即清零连续失败计数")
    void 成功清零失败计数() {
        SimpleCircuitBreaker cb = new SimpleCircuitBreaker("biz", 3, 2, 10_000L);
        cb.recordFailure();
        cb.recordFailure();
        cb.recordSuccess();
        assertEquals(0, cb.getFailureCount());
        assertEquals(SimpleCircuitBreaker.State.CLOSED, cb.getState());
    }

    @Test
    @DisplayName("冷却结束后转半开，连续成功即恢复关闭")
    void 半开恢复() throws InterruptedException {
        SimpleCircuitBreaker cb = new SimpleCircuitBreaker("biz", 1, 2, 200L);
        cb.recordFailure();
        assertFalse(cb.allowRequest());
        Thread.sleep(260);
        assertEquals(SimpleCircuitBreaker.State.HALF_OPEN, cb.getState());
        assertTrue(cb.allowRequest(), "半开状态放行试探请求");
        cb.recordSuccess();
        cb.recordSuccess();
        assertEquals(SimpleCircuitBreaker.State.CLOSED, cb.getState());
    }

    @Test
    @DisplayName("半开状态试探失败则重新打开")
    void 半开失败重新打开() throws InterruptedException {
        SimpleCircuitBreaker cb = new SimpleCircuitBreaker("biz", 1, 2, 200L);
        cb.recordFailure();
        Thread.sleep(260);
        assertEquals(SimpleCircuitBreaker.State.HALF_OPEN, cb.getState());
        cb.recordFailure();
        assertEquals(SimpleCircuitBreaker.State.OPEN, cb.getState());
        assertFalse(cb.allowRequest());
    }
}
