package com.user.iam.service;

import com.user.common.datascope.DataScope;
import com.user.common.datascope.DataScopeHolder;

import java.util.List;
import java.util.Map;

/**
 * 数据权限计算服务。
 */
public interface DataScopeService {

    /**
     * 计算用户的最终数据范围（多角色取并集：任一角色 ALL → ALL；否则合并可见机构集合）。
     */
    DataScopeHolder resolve(Long userId, Integer userOrgId);

    /** 角色自定义范围 + 字段脱敏策略（管理端用） */
    void saveRoleDataScope(Long roleId, Integer dataScope, List<Integer> orgIds);

    /** 字段脱敏策略保存 */
    void saveFieldPolicy(Long roleId, String tableCode, String columnCode, Integer maskType);

    /** 用户的字段脱敏策略（表.列 → 类型） */
    Map<String, Integer> fieldPoliciesOf(Long userId);

    /** 角色的自定义机构范围（管理端回显用） */
    java.util.List<Integer> customOrgsOf(Long roleId);
}
