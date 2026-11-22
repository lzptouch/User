package com.user.iam.user.controller;

import com.user.common.entity.SysPermission;
import com.user.common.result.Result;
import com.user.iam.annotation.RequiresPerm;
import com.user.iam.user.dto.PermissionSaveDTO;
import com.user.iam.user.service.PermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/permissions")
@RequiredArgsConstructor
public class PermissionController {

    private final PermissionService permissionService;

    @RequiresPerm("role:manage")
    @GetMapping
    public Result<List<SysPermission>> list() {
        return Result.ok(permissionService.list());
    }

    @RequiresPerm("role:manage")
    @PostMapping
    public Result<SysPermission> create(@Validated @RequestBody PermissionSaveDTO dto) {
        return Result.ok(permissionService.create(dto));
    }

    @RequiresPerm("role:manage")
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @Validated @RequestBody PermissionSaveDTO dto) {
        permissionService.update(id, dto);
        return Result.ok();
    }

    @RequiresPerm("role:manage")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        permissionService.delete(id);
        return Result.ok();
    }
}
