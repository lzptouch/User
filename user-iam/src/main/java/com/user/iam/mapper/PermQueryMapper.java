package com.user.iam.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * RBAC 关联查询：用户权限集、批量角色码。
 */
public interface PermQueryMapper {

    @Select("SELECT DISTINCT p.perm_code FROM sys_permission p " +
            "JOIN sys_role_permission rp ON rp.perm_id = p.id " +
            "JOIN sys_user_role ur ON ur.role_id = rp.role_id " +
            "WHERE ur.user_id = #{userId}")
    List<String> permCodes(@Param("userId") Long userId);

    @Select("SELECT DISTINCT r.role_code FROM sys_role r " +
            "JOIN sys_user_role ur ON ur.role_id = r.id " +
            "WHERE ur.user_id = #{userId}")
    List<String> roleCodes(@Param("userId") Long userId);

    /** 批量：一页用户的角色，避免 N+1 */
    @Select("<script>SELECT ur.user_id AS userId, r.role_code AS roleCode FROM sys_user_role ur " +
            "JOIN sys_role r ON r.id = ur.role_id WHERE ur.user_id IN " +
            "<foreach collection='userIds' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
    List<Map<String, Object>> roleCodesOf(@Param("userIds") Collection<Long> userIds);
}
