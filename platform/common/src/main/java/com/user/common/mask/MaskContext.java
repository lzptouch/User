package com.user.common.mask;

import java.util.HashMap;
import java.util.Map;

/**
 * 字段脱敏策略上下文（请求级）。
 * key = "表.列"，value = 脱敏类型（1 全脱敏 2 手机号 3 姓名 4 金额区间）
 */
public final class MaskContext {

    private static final ThreadLocal<Map<String, Integer>> POLICIES = new ThreadLocal<>();

    private MaskContext() {
    }

    public static void set(Map<String, Integer> policies) {
        POLICIES.set(policies == null ? new HashMap<>() : policies);
    }

    public static Map<String, Integer> get() {
        return POLICIES.get();
    }

    public static Integer policyOf(String table, String column) {
        Map<String, Integer> p = POLICIES.get();
        if (p == null || p.isEmpty()) {
            return null;
        }
        return p.get(table + "." + column);
    }

    public static void clear() {
        POLICIES.remove();
    }
}
