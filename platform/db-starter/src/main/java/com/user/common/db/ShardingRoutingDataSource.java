package com.user.common.db;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;

import javax.sql.DataSource;
import java.util.Map;

/**
 * 分片路由数据源：按分片键（org_id）选择物理库。
 *
 * <p>两个物理库是<b>同一 MySQL 实例下的两个 schema</b>（user_biz_0 / user_biz_1）：
 * 演示「分库」的路由机制与数据分布；生产把两个 schema 换成两个实例即可，代码不变
 * （连接池通过 {@code setTargetDataSources} 注入）。</p>
 *
 * <p>路由规则见 {@link ShardingRouter}；分片键来自 {@link ShardingContext}。</p>
 */
public class ShardingRoutingDataSource extends AbstractRoutingDataSource {

    public ShardingRoutingDataSource(Map<Object, Object> targetDataSources) {
        setTargetDataSources(targetDataSources);
        // 后备数据源：无分片上下文时（如启动自检、后台任务）走 ds0
        setDefaultTargetDataSource(targetDataSources.get("ds0"));
    }

    @Override
    protected Object determineCurrentLookupKey() {
        Integer orgId = ShardingContext.getOrgId();
        if (orgId == null) {
            return "ds0";
        }
        return ShardingRouter.dataSourceName(orgId);
    }
}
