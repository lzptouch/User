package com.user.common.datascope;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 解析后的数据范围持有者：由网关解析 token 后注入请求头，下游服务解析为上下文。
 */
@Data
public class DataScopeHolder {

    /** 数据范围枚举 */
    private DataScope scope = DataScope.SELF;

    /** 当前用户 id */
    private Long userId;

    /** 本人所属机构 */
    private Integer orgId;

    /** 可见机构集合（ORG_AND_CHILD / CUSTOM） */
    private List<Integer> orgs = new ArrayList<>();

    /** 范围摘要（写入 token 的 ds claim），用于权限变更即时失效 */
    private String hash;

    /** 是否放行全部数据（管理员） */
    private boolean permitAll;

    /**
     * 生成 SQL 过滤条件（不含 AND 前缀）。
     *
     * @param userColumn 用户列名（默认 user_id）
     * @param orgColumn  机构列名（默认 org_id）
     */
    public String toCondition(String userColumn, String orgColumn) {
        if (permitAll || scope == DataScope.ALL) {
            return null;
        }
        switch (scope) {
            case ORG:
                // orgs 由网关下发（可见机构集合）；缺失时退回本人机构
                if (orgs != null && !orgs.isEmpty()) {
                    return orgColumn + " IN (" + join(orgs) + ")";
                }
                return orgColumn + " = " + (orgId == null ? "-1" : orgId);
            case ORG_AND_CHILD:
            case CUSTOM:
                return orgColumn + " IN (" + join(orgs) + ")";
            case SELF:
            default:
                return userColumn + " = " + userId;
        }
    }

    private String join(List<Integer> values) {
        if (values == null || values.isEmpty()) {
            return "-1";                        // 空集合 → 永不命中（而不是 IN () 语法错）
        }
        StringBuilder sb = new StringBuilder();
        for (Integer v : values) {
            if (v == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(v.intValue());
        }
        return sb.length() == 0 ? "-1" : sb.toString();
    }
}
