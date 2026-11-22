package com.user.common.datascope;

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

/**
 * 数据权限 SQL 改写拦截器（行级）。
 *
 * 为什么放在 SQL 层而不是每个接口手写 WHERE：
 *   漏写一个接口就是一次越权。拦截器保证「默认安全」——新增接口零成本获得数据权限。
 *
 * fail-closed 语义：拿不到 scope 上下文（内部调用/定时任务/网关未注入）时，
 * 按「仅本人」处理而不是放行全部；确需放行的内部任务请显式使用内部专用 Mapper。
 */
@Slf4j
@Component
@Intercepts(@Signature(type = StatementHandler.class, method = "prepare", args = {Connection.class, Integer.class}))
public class DataScopeInterceptor implements Interceptor {

    @Value("${user.datascope.enabled:true}")
    private boolean enabled = true;

    @Value("${user.datascope.fail-closed:true}")
    private boolean failClosed = true;

    @Value("${user.datascope.controlled-tables:biz_order,opt_log}")
    private String controlledTables = "biz_order,opt_log";

    private java.util.regex.Pattern controlledPattern;

    /** 数据访问审计钩子（可选，by setter 注入避免与具体服务耦合） */
    private DataScopeAuditSink auditSink;

    /**
     * 审计实现的延迟提供者。
     *
     * <p>注意：这里<b>只能保存 provider，不能在注入时调用 getIfAvailable()</b>——
     * 否则会形成循环依赖：auditService → auditMapper → SqlSessionFactory → 本拦截器 → auditService。
     * 改为运行时（每次审计时）解析，容器已完全就绪，无循环。</p>
     */
    private org.springframework.beans.factory.ObjectProvider<DataScopeAuditSink> auditSinkProvider;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAuditSinkProvider(org.springframework.beans.factory.ObjectProvider<DataScopeAuditSink> provider) {
        this.auditSinkProvider = provider;
    }

    public void setAuditSink(DataScopeAuditSink auditSink) {
        this.auditSink = auditSink;
    }

    /** 运行时取审计实现（首次调用时缓存） */
    private DataScopeAuditSink resolveAuditSink() {
        if (auditSink != null) {
            return auditSink;
        }
        if (auditSinkProvider != null) {
            DataScopeAuditSink resolved = auditSinkProvider.getIfAvailable();
            if (resolved != null) {
                auditSink = resolved;
            }
        }
        return auditSink;
    }

    @Override
    public void setProperties(Properties properties) {
        // no-op
    }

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
        long start = System.currentTimeMillis();
        String rewritten = rewrite(sql);
        if (rewritten != null && !rewritten.equals(sql)) {
            MetaObject bsMeta = SystemMetaObject.forObject(boundSql);
            bsMeta.setValue("sql", rewritten);
            log.debug("[DataScope] SQL 改写: {} -> {}", sql, rewritten);
            audit(rewritten, start);
        }
        return invocation.proceed();
    }

    /**
     * 数据访问审计（可选实现，异常一律吞掉：审计失败不能影响业务）。
     */
    private void audit(String rewrittenSql, long start) {
        DataScopeAuditSink sink = resolveAuditSink();
        if (sink == null) {
            return;
        }
        try {
            DataScopeHolder holder = DataScopeContext.get();
            String table = firstControlledTable(rewrittenSql.toLowerCase(Locale.ROOT));
            sink.record(holder, table, rewrittenSql, System.currentTimeMillis() - start);
        } catch (Exception ignored) {
            // 审计是旁路，异常不影响主流程
        }
    }

    /** 取 SQL 中命中的受控表名（用于审计归类） */
    private String firstControlledTable(String lower) {
        if (controlledPattern == null) {
            hitsControlledTable(lower);          // 触发 pattern 初始化
        }
        if (controlledPattern == null) {
            return null;
        }
        java.util.regex.Matcher m = controlledPattern.matcher(lower);
        return m.find() ? m.group(1) : null;
    }

    private String rewrite(String sql) {
        if (sql == null) {
            return null;
        }
        String lower = sql.toLowerCase(Locale.ROOT);
        if (!lower.trim().startsWith("select")) {
            return null;                                    // 只改写 SELECT
        }
        if (!hitsControlledTable(lower)) {
            return null;
        }
        DataScopeHolder holder = DataScopeContext.get();
        if (holder == null) {
            if (!failClosed) {
                return null;                                // 显式关闭 fail-closed 时放行
            }
            holder = new DataScopeHolder();                 // 默认 SELF（user_id = null → 查不到数据）
            holder.setScope(DataScope.SELF);
        }
        String condition = holder.toCondition("user_id", "org_id");
        if (condition == null) {
            return null;                                    // ALL 范围不改写
        }
        return ScopeSqlRewriter.appendCondition(sql, condition);
    }

    /**
     * 受控表命中判定：词边界匹配。
     * 为什么不用 contains：受控表 biz_order 会误命中 biz_order_stat / biz_order_detail，
     * 给没有 user_id/org_id 列的表追加条件会直接 500（实测踩过）。
     */
    private boolean hitsControlledTable(String lower) {
        if (controlledPattern == null) {
            StringBuilder sb = new StringBuilder("(?<![\\w])(");
            boolean first = true;
            for (String t : controlledTables.split(",")) {
                String tt = t.trim().toLowerCase(Locale.ROOT);
                if (tt.isEmpty()) {
                    continue;
                }
                if (!first) {
                    sb.append('|');
                }
                sb.append(java.util.regex.Pattern.quote(tt));
                first = false;
            }
            sb.append(")(?![\\w])");
            controlledPattern = first
                    ? java.util.regex.Pattern.compile("(?!)")
                    : java.util.regex.Pattern.compile(sb.toString());
        }
        return controlledPattern.matcher(lower).find();
    }
}
