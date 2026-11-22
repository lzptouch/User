package com.user.iam;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * user-iam：用户中心（认证 + RBAC + 数据权限）唯一应用入口。
 *
 * 由原 auth-service 与 user-service 合并而来：两者共享 sys_user/sys_role/sys_permission 三张表，
 * 拆开会导致跨服务查权限（历史上重复的 PermQueryMapper 就是征兆），合并后：
 *   ① 登录链路一次本地事务内完成「查用户 + 查角色权限 + 查数据权限」，省 1~2 次 RPC；
 *   ② 功能权限与数据权限的写入同事务，不会出现「改了角色但数据范围没生效」的中间态。
 */
@EnableAsync
@EnableDiscoveryClient
@SpringBootApplication(scanBasePackages = {"com.user.iam", "com.user.common"})
@MapperScan("com.user.iam.mapper")
public class IamApplication {

    public static void main(String[] args) {
        SpringApplication.run(IamApplication.class, args);
    }
}
