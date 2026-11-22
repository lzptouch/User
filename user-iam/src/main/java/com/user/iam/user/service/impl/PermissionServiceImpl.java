package com.user.iam.user.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.user.common.entity.SysPermission;
import com.user.common.entity.SysRolePermission;
import com.user.common.exception.BizException;
import com.user.common.result.ResultCode;
import com.user.iam.user.dto.PermissionSaveDTO;
import com.user.iam.mapper.SysPermissionMapper;
import com.user.iam.mapper.SysRolePermissionMapper;
import com.user.iam.user.service.PermCacheService;
import com.user.iam.user.service.PermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class PermissionServiceImpl implements PermissionService {

    private final SysPermissionMapper permissionMapper;
    private final SysRolePermissionMapper rolePermissionMapper;
    private final PermCacheService permCacheService;

    @Override
    public List<SysPermission> list() {
        return permissionMapper.selectList(
                Wrappers.<SysPermission>lambdaQuery()
                        .orderByAsc(SysPermission::getModule)
                        .orderByAsc(SysPermission::getId));
    }

    @Override
    public SysPermission create(PermissionSaveDTO dto) {
        SysPermission p = new SysPermission();
        p.setPermCode(dto.getPermCode());
        p.setPermName(dto.getPermName());
        p.setModule(dto.getModule());
        permissionMapper.insert(p);
        return p;
    }

    @Override
    public void update(Long id, PermissionSaveDTO dto) {
        mustExist(id);
        permissionMapper.update(null, Wrappers.<SysPermission>lambdaUpdate()
                .eq(SysPermission::getId, id)
                .set(SysPermission::getPermName, dto.getPermName())
                .set(SysPermission::getModule, dto.getModule()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        mustExist(id);
        permissionMapper.deleteById(id);
        rolePermissionMapper.delete(Wrappers.<SysRolePermission>lambdaQuery()
                .eq(SysRolePermission::getPermId, id));
        permCacheService.evictAll();
    }

    private void mustExist(Long id) {
        if (permissionMapper.selectById(id) == null) {
            throw new BizException(ResultCode.PARAM_INVALID.getCode(), "权限点不存在");
        }
    }
}
