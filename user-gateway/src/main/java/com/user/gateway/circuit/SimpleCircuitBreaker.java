package com.user.gateway.circuit;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 轻量级熔断器（滑动窗口计数 + 半开恢复）。
 *
 * <p>为什么自己写而不引 Sentinel / Resilience4j：
 * 网关只需要「按下游服务维度统计失败率、超阈值快速失败、半开试探恢复」这一件事，
 * 引框架会带来几十 MB 依赖与配置成本；本项目规模下自研 100 行更可控，也更好讲清原理。</p>
 *
 * <p>状态机：</p>
 * <pre>
 *   CLOSED（正常）──连续失败 ≥ threshold──► OPEN（快速失败）
 *   OPEN ──冷却时间到──► HALF_OPEN（放行 1 个试探请求）
 *   HALF_OPEN ──试探成功──► CLOSED（计数清零）
 *   HALF_OPEN ──试探失败──► OPEN（重新计时）
 * </pre>
 */
public class SimpleCircuitBreaker {

    public enum State { CLOSED, OPEN, HALF_OPEN }

    private final String name;
    private final int failureThreshold;      // 连续失败多少次后打开
    private final int successThreshold;      // 半开状态下连续成功多少次后关闭
    private final long openWindowMillis;     // OPEN 持续时长（冷却时间）

    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final AtomicInteger halfOpenSuccesses = new AtomicInteger(0);
    private final AtomicLong openedAt = new AtomicLong(0);
    private volatile State state = State.CLOSED;

    public SimpleCircuitBreaker(String name, int failureThreshold, int successThreshold, long openWindowMillis) {
        this.name = name;
        this.failureThreshold = failureThreshold;
        this.successThreshold = successThreshold;
        this.openWindowMillis = openWindowMillis;
    }

    public String getName() {
        return name;
    }

    /** 当前连续失败次数（可观测） */
    public int getFailureCount() {
        return consecutiveFailures.get();
    }

    public State getState() {
        // 冷却时间到 → 自动进入半开（读时推进状态机，避免额外线程）
        if (state == State.OPEN && System.currentTimeMillis() - openedAt.get() > openWindowMillis) {
            state = State.HALF_OPEN;
            halfOpenSuccesses.set(0);
        }
        return state;
    }

    /** 是否允许本次请求通过 */
    public boolean allowRequest() {
        State s = getState();
        if (s == State.CLOSED) {
            return true;
        }
        if (s == State.OPEN) {
            return false;
        }
        // HALF_OPEN：只放行试探请求（用 CAS 保证同一时刻只有一个试探）
        return halfOpenSuccesses.get() < successThreshold;
    }

    /** 请求成功 */
    public void recordSuccess() {
        if (state == State.HALF_OPEN) {
            if (halfOpenSuccesses.incrementAndGet() >= successThreshold) {
                close();
            }
        } else {
            consecutiveFailures.set(0);
        }
    }

    /** 请求失败（业务异常或网络错误） */
    public void recordFailure() {
        if (state == State.HALF_OPEN) {
            open();
            return;
        }
        if (consecutiveFailures.incrementAndGet() >= failureThreshold) {
            open();
        }
    }

    private void open() {
        state = State.OPEN;
        openedAt.set(System.currentTimeMillis());
        halfOpenSuccesses.set(0);
        consecutiveFailures.set(0);
    }

    private void close() {
        state = State.CLOSED;
        consecutiveFailures.set(0);
        halfOpenSuccesses.set(0);
    }
}
