package com.user.iam.user.controller;

import com.user.common.context.UserContext;
import com.user.common.entity.SysUser;
import com.user.common.exception.BizException;
import com.user.common.result.Result;
import com.user.common.result.ResultCode;
import com.user.iam.mapper.SysUserMapper;
import com.user.iam.user.service.PermCacheService;
import com.user.iam.user.vo.ProfileVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;

/**
 * 当前登录用户信息：登录即可访问（不标 @RequiresPerm）。
 * user 对象序列化前置空 password，双保险。
 */
@RestController
@RequestMapping("/api/profile")
@RequiredArgsConstructor
public class ProfileController {

    private final SysUserMapper userMapper;
    private final PermCacheService permCacheService;

    @GetMapping
    public Result<ProfileVO> profile() {
        Long userId = UserContext.get();
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ResultCode.UNAUTHORIZED);
        }
        user.setPassword(null);
        ProfileVO vo = new ProfileVO();
        vo.setUser(user);
        vo.setRoles(permCacheService.roleCodesOf(userId));
        vo.setPerms(new ArrayList<>(permCacheService.permsOf(userId)));
        return Result.ok(vo);
    }
}
