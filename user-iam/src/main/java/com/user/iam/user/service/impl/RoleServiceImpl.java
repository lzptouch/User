package com.user.iam.user.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.user.common.entity.SysRole;
import com.user.common.entity.SysRolePermission;
import com.user.common.entity.SysUserRole;
import com.user.common.exception.BizException;
import com.user.common.result.ResultCode;
import com.user.iam.user.dto.BindPermsDTO;
import com.user.iam.user.dto.RoleSaveDTO;
import com.user.iam.mapper.SysRoleMapper;
import com.user.iam.mapper.SysRolePermissionMapper;
import com.user.iam.mapper.SysUserRoleMapper;
import com.user.iam.user.service.PermCacheService;
import com.user.iam.user.service.RoleService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RoleServiceImpl implements RoleService {

    private final SysRoleMapper roleMapper;
    private final SysRolePermissionMapper rolePermissionMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final PermCacheService permCacheService;
    private final com.user.iam.service.DataScopeService dataScopeService;

    @Override
    public List<Map<String, Object>> list() {
        List<SysRole> roles = roleMapper.selectList(
                Wrappers.<SysRole>lambdaQuery().orderByAsc(SysRole::getId));
        List<SysRolePermission> links = rolePermissionMapper.selectList(null);
        Map<Long, List<Long>> permIdsByRole = links.stream().collect(Collectors.groupingBy(
                SysRolePermission::getRoleId,
                Collectors.mapping(SysRolePermission::getPermId, Collectors.toList())));
        List<Map<String, Object>> result = new ArrayList<>();
        for (SysRole role : roles) {
            Map<String, Object> row = new HashMap<>();
            row.put("id", role.getId());
            row.put("roleCode", role.getRoleCode());
            row.put("roleName", role.getRoleName());
            row.put("remark", role.getRemark());
            row.put("dataScope", role.getDataScope());          // 数据范围（行级权限）
            row.put("dataScopeOrgIds", dataScopeService.customOrgsOf(role.getId()));
            row.put("createdAt", role.getCreatedAt());
            row.put("permIds", permIdsByRole.getOrDefault(role.getId(), new ArrayList<>()));
            result.add(row);
        }
        return result;
    }

    @Override
    public SysRole create(RoleSaveDTO dto) {
        SysRole role = new SysRole();
        role.setRoleCode(dto.getRoleCode());
        role.setRoleName(dto.getRoleName());
        role.setRemark(dto.getRemark());
        role.setCreatedAt(LocalDateTime.now());
        roleMapper.insert(role);
        return role;
    }

    @Override
    public void update(Long id, RoleSaveDTO dto) {
        mustExist(id);
        roleMapper.update(null, Wrappers.<SysRole>lambdaUpdate()
                .eq(SysRole::getId, id)
                .set(SysRole::getRoleName, dto.getRoleName())
                .set(SysRole::getRemark, dto.getRemark()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        mustExist(id);
        roleMapper.deleteById(id);
        rolePermissionMapper.delete(Wrappers.<SysRolePermission>lambdaQuery()
                .eq(SysRolePermission::getRoleId, id));
        userRoleMapper.delete(Wrappers.<SysUserRole>lambdaQuery()
                .eq(SysUserRole::getRoleId, id));
        permCacheService.evictAll();
    }

    @Override
    public List<Long> permIds(Long roleId) {
        mustExist(roleId);
        return rolePermissionMapper.selectList(Wrappers.<SysRolePermission>lambdaQuery()
                        .eq(SysRolePermission::getRoleId, roleId))
                .stream().map(SysRolePermission::getPermId).collect(Collectors.toList());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void bindPermissions(Long roleId, BindPermsDTO dto) {
        mustExist(roleId);
        rolePermissionMapper.delete(Wrappers.<SysRolePermission>lambdaQuery()
                .eq(SysRolePermission::getRoleId, roleId));
        if (dto.getPermIds() != null) {
            dto.getPermIds().forEach(pid -> rolePermissionMapper.insert(new SysRolePermission(roleId, pid)));
        }
        permCacheService.evictAll(); // 角色-权限变化影响面未知，全量失效最稳
    }

    private void mustExist(Long id) {
        if (roleMapper.selectById(id) == null) {
            throw new BizException(ResultCode.PARAM_INVALID.getCode(), "角色不存在");
        }
    }
}
