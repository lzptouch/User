package com.user.iam.user.controller;

import com.user.common.entity.SysRole;
import com.user.common.result.Result;
import com.user.iam.annotation.RequiresPerm;
import com.user.iam.user.dto.BindPermsDTO;
import com.user.iam.user.dto.RoleSaveDTO;
import com.user.iam.user.service.RoleService;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/roles")
@RequiredArgsConstructor
public class RoleController {

    private final RoleService roleService;

    /** 完整列表（含 permIds）：角色权限管理页 */
    @RequiresPerm("role:manage")
    @GetMapping
    public Result<List<Map<String, Object>>> list() {
        return Result.ok(roleService.list());
    }

    /** 下拉选项：新建用户弹窗用（有用户管理权限即可） */
    @RequiresPerm("user:manage")
    @GetMapping("/options")
    public Result<List<Map<String, Object>>> options() {
        return Result.ok(roleService.list());
    }

    @RequiresPerm("role:manage")
    @PostMapping
    public Result<SysRole> create(@Validated @RequestBody RoleSaveDTO dto) {
        return Result.ok(roleService.create(dto));
    }

    @RequiresPerm("role:manage")
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @Validated @RequestBody RoleSaveDTO dto) {
        roleService.update(id, dto);
        return Result.ok();
    }

    @RequiresPerm("role:manage")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        roleService.delete(id);
        return Result.ok();
    }

    @RequiresPerm("role:manage")
    @PutMapping("/{id}/perms")
    public Result<Void> bindPermissions(@PathVariable Long id, @RequestBody BindPermsDTO dto) {
        roleService.bindPermissions(id, dto);
        return Result.ok();
    }
}
