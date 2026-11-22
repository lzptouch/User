package com.user.iam.user.service;

import com.user.common.entity.SysRole;
import com.user.iam.user.dto.BindPermsDTO;
import com.user.iam.user.dto.RoleSaveDTO;

import java.util.List;
import java.util.Map;

public interface RoleService {

    /** 全部角色 + 每个角色的 permIds */
    List<Map<String, Object>> list();

    SysRole create(RoleSaveDTO dto);

    void update(Long id, RoleSaveDTO dto);

    /** 删除角色并清理关联，权限缓存全量失效 */
    void delete(Long id);

    List<Long> permIds(Long roleId);

    void bindPermissions(Long roleId, BindPermsDTO dto);
}
