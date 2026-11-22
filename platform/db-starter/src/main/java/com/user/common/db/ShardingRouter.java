package com.user.common.db;

/**
 * 分片路由计算（自研轻量版）。
 *
 * <p><b>分片键为什么选 org_id</b>：数据权限的行级过滤条件就是 org_id
 * （{@code org_id IN (...) }）。分片键与过滤维度一致 → 权限条件只会命中<b>一个分片</b>，
 * 不会退化成「笛卡尔路由」（遍历所有分片再归并），这是分布式查询最常见也最贵的性能坑。</p>
 *
 * <p><b>路由规则</b>：</p>
 * <pre>
 *   库下标 = org_id % 2   → ds0(user_biz_0) / ds1(user_biz_1)
 *   表下标 = org_id % 4   → biz_order_0..3
 *   同一个 org_id 永远落在同一库同一表 → 单库单表事务可用，不需要分布式事务
 * </pre>
 *
 * <p><b>取舍</b>：本项目只有「按 org_id 查询」这一类访问，规则简单到不值得引入
 * ShardingSphere（它与 Spring Boot 2.7 的 snakeyaml 版本冲突，且本机镜像源缺件）；
 * 生产若要扩到多维分片/弹性再换 ShardingSphere，规则与接入点保持不变即可平滑迁移。</p>
 */
public final class ShardingRouter {

    /** 库数量（2 个分片库） */
    public static final int DB_COUNT = 2;
    /** 每个库的逻辑表分片数（4 张物理表） */
    public static final int TABLE_COUNT = 4;

    /** 受分片控制的逻辑表 */
    public static final String LOGICAL_ORDER = "biz_order";
    public static final String LOGICAL_ORDER_STAT = "biz_order_stat";

    private ShardingRouter() {
    }

    /** 库下标：org_id % 2 */
    public static int dbIndex(int orgId) {
        return Math.abs(orgId % DB_COUNT);
    }

    /** 物理数据源名：ds0 / ds1 */
    public static String dataSourceName(int orgId) {
        return "ds" + dbIndex(orgId);
    }

    /** 表下标：org_id % 4 */
    public static int tableIndex(int orgId) {
        return Math.abs(orgId % TABLE_COUNT);
    }

    /** 物理表名：biz_order → biz_order_2 */
    public static String physicalTable(String logicalTable, int orgId) {
        if (!isSharded(logicalTable)) {
            return logicalTable;
        }
        return logicalTable + "_" + tableIndex(orgId);
    }

    /** 是否属于受分片控制的表 */
    public static boolean isSharded(String logicalTable) {
        return LOGICAL_ORDER.equals(logicalTable) || LOGICAL_ORDER_STAT.equals(logicalTable);
    }
}
