package com.user.common.datascope;

/**
 * 数据权限请求级上下文（ThreadLocal）。
 *
 * 纪律：必须在请求过滤器 finally 中调用 clear()，否则线程池复用会把上一个请求的范围带给下一个请求。
 */
public final class DataScopeContext {

    private static final ThreadLocal<DataScopeHolder> HOLDER = new ThreadLocal<>();

    private DataScopeContext() {
    }

    public static void set(DataScopeHolder holder) {
        HOLDER.set(holder);
    }

    public static DataScopeHolder get() {
        return HOLDER.get();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
