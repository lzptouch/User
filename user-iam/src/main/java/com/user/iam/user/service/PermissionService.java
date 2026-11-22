package com.user.iam.user.service;

import com.user.common.entity.SysPermission;
import com.user.iam.user.dto.PermissionSaveDTO;

import java.util.List;

public interface PermissionService {

    List<SysPermission> list();

    SysPermission create(PermissionSaveDTO dto);

    void update(Long id, PermissionSaveDTO dto);

    void delete(Long id);
}
