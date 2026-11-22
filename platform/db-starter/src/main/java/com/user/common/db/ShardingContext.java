package com.user.common.db;

/**
 * 分片上下文（ThreadLocal）。
 *
 * <p>保存当前请求的分片键（org_id），供 {@link ShardingRoutingDataSource} 选择物理库、
 * 供 {@link ShardingTableInterceptor} 改写物理表名。</p>
 *
 * <p><b>必须清理</b>：Web 容器线程复用，若不清理会把上一个请求的 org_id 带到下一个请求
 * → 读错库（数据越权）。所有入口都要在 finally 里 {@link #clear()}。</p>
 */
public final class ShardingContext {

    private static final ThreadLocal<Integer> ORG_ID = new ThreadLocal<>();

    private ShardingContext() {
    }

    public static void setOrgId(Integer orgId) {
        ORG_ID.set(orgId);
    }

    public static Integer getOrgId() {
        return ORG_ID.get();
    }

    public static void clear() {
        ORG_ID.remove();
    }
}
