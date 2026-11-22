package com.user.common.db;

import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 分片表名改写拦截器（把逻辑表名改写为物理分表名）。
 *
 * <p>流程：</p>
 * <ol>
 *   <li>从 SQL 中解析出分片键 org_id 的值（{@code org_id = 12}）；</li>
 *   <li>把逻辑表名替换为物理表名（{@code biz_order} → {@code biz_order_0}）；</li>
 *   <li>把分片键写入 {@link ShardingContext}，供路由数据源选择物理库。</li>
 * </ol>
 *
 * <p><b>fail-fast 原则</b>：若 SQL 命中受分片表但<b>没有 org_id 条件</b>，
 * 直接抛异常（而不是广播查所有分片）——因为这意味着一次跨分片全表扫描，
 * 在生产上必然拖垮 DB；宁可报错让开发补条件，也不做笛卡尔路由。</p>
 */
@Slf4j
@Component
@Intercepts(@Signature(type = StatementHandler.class, method = "prepare", args = {Connection.class, Integer.class}))
public class ShardingTableInterceptor implements Interceptor {

    /** 形参 org_id = 数字 */
    private static final Pattern ORG_ID_PATTERN = Pattern.compile(
            "(?i)\\borg_id\\s*=\\s*(\\d+)");
    /** FROM / JOIN / INTO / UPDATE 后的表名 */
    private static final Pattern TABLE_PATTERN = Pattern.compile(
            "(?i)(\\bfrom\\s+|\\bjoin\\s+|\\binto\\s+|\\bupdate\\s+)(biz_order_stat|biz_order)\\b");

    @Value("${user.sharding.enabled:false}")
    private boolean enabled = false;

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        if (!enabled) {
            return invocation.proceed();
        }
        StatementHandler handler = (StatementHandler) invocation.getTarget();
        MetaObject meta = SystemMetaObject.forObject(handler);
        Object boundSqlObj = meta.getValue("boundSql");
        if (!(boundSqlObj instanceof org.apache.ibatis.mapping.BoundSql)) {
            return invocation.proceed();
        }
        org.apache.ibatis.mapping.BoundSql boundSql = (org.apache.ibatis.mapping.BoundSql) boundSqlObj;
        String sql = boundSql.getSql();
        String lower = sql.toLowerCase(Locale.ROOT);

        boolean hitSharded = lower.contains(ShardingRouter.LOGICAL_ORDER + " ")
                || lower.contains(ShardingRouter.LOGICAL_ORDER + "\n")
                || lower.contains(ShardingRouter.LOGICAL_ORDER + "\t")
                || lower.contains(ShardingRouter.LOGICAL_ORDER + ",")
                || lower.contains(ShardingRouter.LOGICAL_ORDER + ";")
                || lower.contains(ShardingRouter.LOGICAL_ORDER_STAT);
        if (!hitSharded) {
            return invocation.proceed();
        }

        Matcher orgMatcher = ORG_ID_PATTERN.matcher(sql);
        if (!orgMatcher.find()) {
            throw new IllegalStateException(
                    "[Sharding] 查询命中分片表但缺少 org_id 条件，会导致跨分片全表扫描，已拒绝执行。SQL: " + sql);
        }
        int orgId = Integer.parseInt(orgMatcher.group(1));
        ShardingContext.setOrgId(orgId);

        // Java 8 兼容：不能用 Matcher.replaceAll(Function)（Java 9+）
        StringBuffer sb = new StringBuffer();
        Matcher tableMatcher = TABLE_PATTERN.matcher(sql);
        while (tableMatcher.find()) {
            String prefix = tableMatcher.group(1);
            String logical = tableMatcher.group(2);
            tableMatcher.appendReplacement(sb,
                    Matcher.quoteReplacement(prefix + ShardingRouter.physicalTable(logical, orgId)));
        }
        tableMatcher.appendTail(sb);
        String rewritten = sb.toString();
        MetaObject bsMeta = SystemMetaObject.forObject(boundSql);
        bsMeta.setValue("sql", rewritten);
        log.debug("[Sharding] 表名改写: {} -> {}", sql, rewritten);
        return invocation.proceed();
    }

    @Override
    public void setProperties(Properties properties) {
        // no-op
    }
}
