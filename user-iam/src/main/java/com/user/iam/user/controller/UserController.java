package com.user.iam.user.controller;

import com.user.common.result.Result;
import com.user.iam.annotation.RequiresPerm;
import com.user.iam.user.dto.*;
import com.user.iam.user.service.UserService;
import com.user.common.result.PageResult;
import com.user.iam.user.vo.ResetPasswordVO;
import com.user.iam.user.vo.UserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @RequiresPerm("user:read")
    @GetMapping("/page")
    public Result<PageResult<UserVO>> page(UserQueryDTO query) {
        return Result.ok(userService.page(query));
    }

    @RequiresPerm("user:read")
    @GetMapping("/{id}")
    public Result<UserVO> getById(@PathVariable Long id) {
        return Result.ok(userService.getById(id));
    }

    @RequiresPerm("user:manage")
    @PostMapping
    public Result<UserVO> create(@Validated @RequestBody UserCreateDTO dto) {
        return Result.ok(userService.create(dto));
    }

    @RequiresPerm("user:manage")
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @Validated @RequestBody UserUpdateDTO dto) {
        userService.update(id, dto);
        return Result.ok();
    }

    @RequiresPerm("user:manage")
    @PutMapping("/{id}/status")
    public Result<Void> updateStatus(@PathVariable Long id, @Validated @RequestBody StatusDTO dto) {
        userService.updateStatus(id, dto.getStatus());
        return Result.ok();
    }

    @RequiresPerm("user:manage")
    @PutMapping("/{id}/password/reset")
    public Result<ResetPasswordVO> resetPassword(@PathVariable Long id) {
        return Result.ok(userService.resetPassword(id));
    }

    @RequiresPerm("user:manage")
    @PutMapping("/{id}/roles")
    public Result<Void> assignRoles(@PathVariable Long id, @Validated @RequestBody AssignRolesDTO dto) {
        userService.assignRoles(id, dto);
        return Result.ok();
    }
}
