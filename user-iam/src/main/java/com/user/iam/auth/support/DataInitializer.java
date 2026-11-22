package com.user.iam.auth.support;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.user.iam.mapper.SysRoleMapper;
import com.user.iam.mapper.SysUserMapper;
import com.user.iam.mapper.SysUserRoleMapper;
import com.user.common.entity.SysRole;
import com.user.common.entity.SysUser;
import com.user.common.entity.SysUserRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 首次启动确保 admin 存在（密码不入 SQL 种子，由 BCrypt 现场编码，杜绝明文进 git）。
 * 幂等：admin 已存在则跳过。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SysUserRoleMapper userRoleMapper;
    private final PasswordEncoder passwordEncoder;

    @Value("${user.admin.init-enabled:true}")
    private boolean enabled;

    @Value("${user.admin.init-password:Admin@123}")
    private String initPassword;

    @Override
    public void run(String... args) {
        if (!enabled) {
            return;
        }
        initAdmin();
        initOperator();
    }

    /** 超级管理员：有全部功能权限，数据范围 = 全部 */
    private void initAdmin() {
        Long exists = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, "admin"));
        if (exists != null && exists > 0) {
            return;
        }
        SysUser admin = new SysUser();
        admin.setUsername("admin");
        admin.setPassword(passwordEncoder.encode(initPassword));
        admin.setNickname("系统管理员");
        admin.setPhone("13800000001");
        admin.setStatus(1);
        userMapper.insert(admin);

        SysRole adminRole = roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery()
                .eq(SysRole::getRoleCode, "ROLE_ADMIN"));
        if (adminRole != null) {
            userRoleMapper.insert(new SysUserRole(admin.getId(), adminRole.getId()));
        }
        log.info("admin user initialized (id={})", admin.getId());
    }

    /**
     * 只读演示账号：运营人员（user:read + profile:read）。
     * 用途：演示「功能权限能看列表」与「字段级权限决定手机号是否脱敏」的组合效果。
     */
    private void initOperator() {
        Long exists = userMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, "operator"));
        if (exists != null && exists > 0) {
            return;
        }
        SysUser op = new SysUser();
        op.setUsername("operator");
        op.setPassword(passwordEncoder.encode(initPassword));
        op.setNickname("运营人员账号");
        op.setPhone("13800000002");
        op.setStatus(1);
        userMapper.insert(op);

        SysRole opRole = roleMapper.selectOne(Wrappers.<SysRole>lambdaQuery()
                .eq(SysRole::getRoleCode, "ROLE_OPERATOR"));
        if (opRole != null) {
            userRoleMapper.insert(new SysUserRole(op.getId(), opRole.getId()));
        }
        log.info("operator user initialized (id={})", op.getId());
    }
}
