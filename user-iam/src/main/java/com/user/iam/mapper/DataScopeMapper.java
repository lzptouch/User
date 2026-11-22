package com.user.iam.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 数据权限查询 Mapper：角色范围 / 自定义机构 / 字段脱敏策略。
 */
@Mapper
public interface DataScopeMapper {

    /** 用户拥有的角色 id 列表 */
    @Select("SELECT role_id FROM sys_user_role WHERE user_id = #{userId}")
    List<Long> roleIdsOf(@Param("userId") Long userId);

    /** 角色的 data_scope（多角色取并集，SQL 层用 MAX 表达"最大范围"） */
    @Select("SELECT r.id AS roleId, r.role_code AS roleCode, r.data_scope AS dataScope " +
            "FROM sys_role r JOIN sys_user_role ur ON ur.role_id = r.id WHERE ur.user_id = #{userId}")
    List<Map<String, Object>> roleScopesOf(@Param("userId") Long userId);

    /** 角色自定义机构范围 */
    @Select("SELECT org_id FROM sys_role_data_scope WHERE role_id = #{roleId}")
    List<Integer> customOrgsOf(@Param("roleId") Long roleId);

    /** 字段脱敏策略：role_id → {表.列: 类型} */
    @Select("SELECT table_code AS tableCode, column_code AS columnCode, mask_type AS maskType " +
            "FROM sys_field_permission WHERE role_id = #{roleId}")
    List<Map<String, Object>> fieldPoliciesOf(@Param("roleId") Long roleId);

    int deleteCustomOrgs(@Param("roleId") Long roleId);

    int insertCustomOrg(@Param("roleId") Long roleId, @Param("orgId") Integer orgId);

    int upsertFieldPolicy(@Param("roleId") Long roleId, @Param("tableCode") String tableCode,
                          @Param("columnCode") String columnCode, @Param("maskType") Integer maskType);

    int updateRoleDataScope(@Param("roleId") Long roleId, @Param("dataScope") Integer dataScope);
}
