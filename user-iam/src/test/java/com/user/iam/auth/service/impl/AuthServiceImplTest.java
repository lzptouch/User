package com.user.iam.auth.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.user.iam.auth.dto.LoginDTO;
import com.user.iam.mapper.PermQueryMapper;
import com.user.iam.mapper.SysRoleMapper;
import com.user.iam.mapper.SysUserMapper;
import com.user.iam.mapper.SysUserRoleMapper;
import com.user.iam.auth.service.CaptchaService;
import com.user.iam.auth.service.LoginLogService;
import com.user.iam.auth.support.LoginFailLock;
import com.user.iam.auth.vo.LoginVO;
import com.user.common.entity.SysUser;
import com.user.common.exception.BizException;
import com.user.common.result.ResultCode;
import com.user.common.security.TokenStore;
import com.user.common.util.JwtUtils;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 登录主流程单测：不依赖真实 Redis/MySQL（Mockito）。
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock SysUserMapper userMapper;
    @Mock SysRoleMapper roleMapper;
    @Mock SysUserRoleMapper userRoleMapper;
    @Mock PermQueryMapper permQueryMapper;
    @Mock CaptchaService captchaService;
    @Mock LoginFailLock loginFailLock;
    @Mock LoginLogService loginLogService;
    @Mock PasswordEncoder passwordEncoder;
    @Mock TokenStore tokenStore;
    @Mock JwtUtils jwtUtils;
    // 数据权限（合并 iam 后新增依赖）：登录时解析 scope 并写入缓存
    @Mock com.user.iam.service.DataScopeService dataScopeService;
    @Mock com.user.iam.service.ScopeCacheService scopeCacheService;
    @InjectMocks AuthServiceImpl authService;

    private LoginDTO dto(String pwd) {
        LoginDTO d = new LoginDTO();
        d.setUsername("admin");
        d.setPassword(pwd);
        d.setCaptchaUuid("u1");
        d.setCaptchaCode("a7k2");
        return d;
    }

    private SysUser enabledAdmin() {
        SysUser u = new SysUser();
        u.setId(1L);
        u.setUsername("admin");
        u.setPassword("$2a$10$hash");
        u.setStatus(1);
        return u;
    }

    @BeforeAll
    static void initLambdaCache() {
        // 纯单测没有 Spring/MyBatis 上下文，手动初始化 MP 的 lambda 缓存（登录里的 lambdaUpdate 需要）
        MybatisConfiguration configuration = new MybatisConfiguration();
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(configuration, ""), SysUser.class);
    }

    @BeforeEach
    void stubCommon() {
        lenient().when(jwtUtils.getAccessTtlSeconds()).thenReturn(7200L);
        lenient().when(permQueryMapper.roleCodes(anyLong())).thenReturn(Collections.singletonList("ROLE_ADMIN"));
        lenient().when(permQueryMapper.permCodes(anyLong())).thenReturn(Collections.singletonList("user:manage"));
        // 数据权限：默认给「全部数据」范围，避免用例与 scope 耦合
        lenient().when(dataScopeService.resolve(any(), any())).thenAnswer(inv -> {
            com.user.common.datascope.DataScopeHolder h = new com.user.common.datascope.DataScopeHolder();
            h.setScope(com.user.common.datascope.DataScope.ALL);
            h.setPermitAll(true);
            h.setHash("test-hash");
            return h;
        });
        lenient().doNothing().when(scopeCacheService).put(any(), any());
    }

    @Test
    void 登录成功_返回双令牌并清空失败计数() {
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(enabledAdmin());
        when(passwordEncoder.matches("Admin@123", "$2a$10$hash")).thenReturn(true);
        when(jwtUtils.createAccessToken(eq(1L), eq("admin"), anyString(), any(), anyString())).thenReturn("at-1");
        when(tokenStore.issueRefresh(1L)).thenReturn("jti-1");

        LoginVO vo = authService.login(dto("Admin@123"), "127.0.0.1");

        assertEquals("at-1", vo.getAccessToken());
        assertEquals("jti-1", vo.getRefreshToken());
        verify(loginFailLock).onSuccess("admin");
        verify(captchaService).verify("u1", "a7k2");
    }

    @Test
    void 密码错误_文案与用户不存在完全一致_防枚举() {
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(null);

        BizException e = assertThrows(BizException.class, () -> authService.login(dto("x"), "1.1.1.1"));

        assertEquals(ResultCode.LOGIN_FAILED.getCode(), e.getCode());
        verify(loginFailLock).onFail("admin");
        verify(tokenStore, never()).issueRefresh(anyLong());
    }

    @Test
    void 密码错误_已存在用户_不计为成功且不发令牌() {
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(enabledAdmin());
        when(passwordEncoder.matches("bad", "$2a$10$hash")).thenReturn(false);

        BizException e = assertThrows(BizException.class, () -> authService.login(dto("bad"), "1.1.1.1"));

        assertEquals(ResultCode.LOGIN_FAILED.getCode(), e.getCode());
        verify(tokenStore, never()).issueRefresh(anyLong());
    }

    @Test
    void 锁定期内_即使密码正确也拒绝且不查库() {
        doThrow(new BizException(ResultCode.LOGIN_LOCKED)).when(loginFailLock).checkLocked("admin");

        BizException e = assertThrows(BizException.class, () -> authService.login(dto("Admin@123"), "1.1.1.1"));

        assertEquals(ResultCode.LOGIN_LOCKED.getCode(), e.getCode());
        verifyNoInteractions(userMapper);
    }

    @Test
    void 禁用用户_返回禁用错误码() {
        SysUser disabled = enabledAdmin();
        disabled.setStatus(0);
        when(userMapper.selectOne(any(Wrapper.class))).thenReturn(disabled);
        when(passwordEncoder.matches("Admin@123", "$2a$10$hash")).thenReturn(true);

        BizException e = assertThrows(BizException.class, () -> authService.login(dto("Admin@123"), "1.1.1.1"));

        assertEquals(ResultCode.USER_DISABLED.getCode(), e.getCode());
        verify(tokenStore, never()).issueRefresh(anyLong());
    }

    @Test
    void 刷新_旧refresh被消费且颁发新对() {
        when(tokenStore.consumeRefresh("old-jti")).thenReturn(1L);
        when(userMapper.selectById(1L)).thenReturn(enabledAdmin());
        when(jwtUtils.createAccessToken(eq(1L), eq("admin"), anyString(), any(), anyString())).thenReturn("at-2");
        when(tokenStore.issueRefresh(1L)).thenReturn("new-jti");

        com.user.iam.auth.dto.RefreshDTO dto = new com.user.iam.auth.dto.RefreshDTO();
        dto.setRefreshToken("old-jti");
        LoginVO vo = authService.refresh(dto);

        assertEquals("at-2", vo.getAccessToken());
        assertEquals("new-jti", vo.getRefreshToken());
    }

    @Test
    void 刷新_用户被禁用_拒绝() {
        when(tokenStore.consumeRefresh("old-jti")).thenReturn(1L);
        SysUser disabled = enabledAdmin();
        disabled.setStatus(0);
        when(userMapper.selectById(1L)).thenReturn(disabled);

        com.user.iam.auth.dto.RefreshDTO dto = new com.user.iam.auth.dto.RefreshDTO();
        dto.setRefreshToken("old-jti");
        BizException e = assertThrows(BizException.class, () -> authService.refresh(dto));

        assertEquals(ResultCode.SESSION_KICKED.getCode(), e.getCode());
    }
}
