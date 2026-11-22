package com.user.common.datascope;

/**
 * 数据访问审计钩子（可选实现）。
 *
 * <p>放在 common 层是为了让<b>拦截器不依赖具体服务</b>：拦截器只负责「这次查询被数据权限改写过、谁查的、什么范围」，
 * 真正怎么落库由各服务自行实现（iam 落 iam 库、biz 落 biz 库）。</p>
 *
 * <p>实现方必须保证<b>异步且不抛异常</b>：审计写失败绝不能影响业务查询。</p>
 */
public interface DataScopeAuditSink {

    /**
     * 记录一次被数据权限约束的数据访问。
     *
     * @param holder    本次生效的数据范围（可能为 null，表示未被约束）
     * @param tableCode 被访问的业务表（受控表名）
     * @param sql       改写后的 SQL（供审计留痕，调用方需自行截断）
     * @param costMs    本次查询耗时（ms）
     */
    void record(DataScopeHolder holder, String tableCode, String sql, long costMs);
}
