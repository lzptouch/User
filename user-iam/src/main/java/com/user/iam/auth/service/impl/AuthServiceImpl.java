package com.user.iam.auth.service.impl;

import cn.hutool.crypto.digest.DigestUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.user.iam.auth.dto.LoginDTO;
import com.user.iam.auth.dto.RefreshDTO;
import com.user.iam.auth.dto.RegisterDTO;
import com.user.iam.mapper.PermQueryMapper;
import com.user.iam.service.DataScopeService;
import com.user.iam.service.ScopeCacheService;
import com.user.common.datascope.DataScopeHolder;
import com.user.iam.mapper.SysRoleMapper;
import com.user.iam.mapper.SysUserMapper;
import com.user.iam.mapper.SysUserRoleMapper;
import com.user.iam.auth.service.AuthService;
import com.user.iam.auth.service.CaptchaService;
import com.user.iam.auth.service.LoginLogService;
import com.user.iam.auth.support.LoginFailLock;
import com.user.iam.auth.vo.CaptchaVO;
import com.user.iam.auth.vo.LoginVO;
import com.user.common.entity.SysRole;
import com.user.common.entity.SysUser;
import com.user.common.entity.SysUserRole;
import com.user.common.exception.BizException;
import com.user.common.result.ResultCode;
import com.user.common.security.TokenStore;
import com.user.common.util.JwtUtils;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final PermQueryMapper permQueryMapper;
    private final DataScopeService dataScopeService;
    private final ScopeCacheService scopeCacheService;
    private final CaptchaService captchaService;
    private final LoginFailLock loginFailLock;
    private final LoginLogService loginLogService;
    private final PasswordEncoder passwordEncoder;
    private final TokenStore tokenStore;
    private final JwtUtils jwtUtils;

    @Override
    public CaptchaVO captcha() {
        return captchaService.generate();
    }

    /**
     * 注册：不靠「先查后插」防重，靠 uk_username 唯一索引兜底（DuplicateKeyException 转 10001）。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void register(RegisterDTO dto) {
        captchaService.verify(dto.getCaptchaUuid(), dto.getCaptchaCode());
        if (!dto.getPassword().equals(dto.getConfirmPassword())) {
            throw new BizException(ResultCode.PARAM_INVALID.getCode(), "两次输入的密码不一致");
        }
        SysUser user = new SysUser();
        user.setUsername(dto.getUsername());
        user.setPassword(passwordEncoder.encode(dto.getPassword()));
        user.setNickname(dto.getNickname());
        user.setStatus(1);
        userMapper.insert(user);

        SysRole defaultRole = roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery()
                .eq(SysRole::getRoleCode, "ROLE_USER"));
        if (defaultRole != null) {
            userRoleMapper.insert(new SysUserRole(user.getId(), defaultRole.getId()));
        }
    }

    /**
     * 登录：读为主 + Redis 操作，不加 @Transactional（套事务只会白占连接）。
     * 用户不存在与密码错误返回同一文案，防枚举。
     */
    @Override
    public LoginVO login(LoginDTO dto, String ip) {
        captchaService.verify(dto.getCaptchaUuid(), dto.getCaptchaCode());
        loginFailLock.checkLocked(dto.getUsername());

        SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, dto.getUsername()));
        if (user == null || !passwordEncoder.matches(dto.getPassword(), user.getPassword())) {
            loginFailLock.onFail(dto.getUsername());
            loginLogService.recordAsync(user == null ? null : user.getId(),
                    dto.getUsername(), ip, false, "用户名或密码错误");
            throw new BizException(ResultCode.LOGIN_FAILED);
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(ResultCode.USER_DISABLED);
        }

        loginFailLock.onSuccess(dto.getUsername());
        userMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, user.getId())
                .set(SysUser::getLastLoginAt, LocalDateTime.now()));
        loginLogService.recordAsync(user.getId(), dto.getUsername(), ip, true, "ok");

        List<String> roles = permQueryMapper.roleCodes(user.getId());
        List<String> perms = permQueryMapper.permCodes(user.getId());
        // 数据权限：登录即解析并缓存范围（网关据此注入 X-Scope-* 头，下游做 SQL 行级过滤）
        DataScopeHolder scope = dataScopeService.resolve(user.getId(), user.getOrgId());
        scopeCacheService.put(user.getId(), scope);
        String accessToken = jwtUtils.createAccessToken(user.getId(), user.getUsername(),
                permHashOf(perms), scope.getScope().getCode(), scope.getHash());
        String refreshToken = tokenStore.issueRefresh(user.getId());
        return buildLoginVO(user, roles, perms, accessToken, refreshToken);
    }

    /** 刷新：旧 refresh 原子消费（旋转），颁发新对；用户被禁用则直接拒绝 */
    @Override
    public LoginVO refresh(RefreshDTO dto) {
        Long userId = tokenStore.consumeRefresh(dto.getRefreshToken());
        SysUser user = userMapper.selectById(userId);
        if (user == null || (user.getStatus() != null && user.getStatus() == 0)) {
            throw new BizException(ResultCode.SESSION_KICKED);
        }
        List<String> roles = permQueryMapper.roleCodes(userId);
        List<String> perms = permQueryMapper.permCodes(userId);
        DataScopeHolder scope = dataScopeService.resolve(userId, user.getOrgId());
        scopeCacheService.put(userId, scope);
        String accessToken = jwtUtils.createAccessToken(userId, user.getUsername(),
                permHashOf(perms), scope.getScope().getCode(), scope.getHash());
        String refreshToken = tokenStore.issueRefresh(userId);
        return buildLoginVO(user, roles, perms, accessToken, refreshToken);
    }

    @Override
    public void logout(String accessToken, String refreshToken) {
        if (accessToken != null && !accessToken.isEmpty()) {
            try {
                Jws<Claims> jws = jwtUtils.parse(accessToken);
                long remainMillis = jws.getBody().getExpiration().getTime() - System.currentTimeMillis();
                if (remainMillis > 0) {
                    tokenStore.blacklistJti(jws.getBody().getId(), remainMillis / 1000);
                }
            } catch (JwtException | IllegalArgumentException ignored) {
                // 已过期/非法 token 无需处理，登出幂等
            }
        }
        if (refreshToken != null && !refreshToken.isEmpty()) {
            try {
                tokenStore.consumeRefresh(refreshToken);
            } catch (BizException ignored) {
                // 已失效同样视为登出成功
            }
        }
    }

    private LoginVO buildLoginVO(SysUser user, List<String> roles, List<String> perms,
                                 String accessToken, String refreshToken) {
        LoginVO vo = new LoginVO();
        vo.setAccessToken(accessToken);
        vo.setRefreshToken(refreshToken);
        vo.setExpiresIn(jwtUtils.getAccessTtlSeconds());
        LoginVO.UserBrief brief = new LoginVO.UserBrief();
        brief.setId(user.getId());
        brief.setUsername(user.getUsername());
        brief.setNickname(user.getNickname());
        brief.setRoles(roles == null ? Collections.emptyList() : roles);
        brief.setPerms(perms == null ? Collections.emptyList() : perms);
        vo.setUser(brief);
        return vo;
    }

    /** 权限集摘要：md5(排序后权限码拼接)，权限变更即变化，用于识别旧 token 的权限快照过期 */
    public static String permHashOf(List<String> perms) {
        List<String> sorted = perms == null ? Collections.emptyList() : new ArrayList<>(perms);
        Collections.sort(sorted);
        return DigestUtil.md5Hex(String.join(",", sorted));
    }
}
