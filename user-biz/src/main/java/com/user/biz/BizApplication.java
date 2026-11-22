package com.user.biz;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * user-biz：业务工单服务（由原 mysql-optimization/web 的 SSM 工程 Boot 化而来）。
 *
 * 保留原语义：
 *   · mapper/before 与 mapper/after 双实现并存（优化前 / 优化后对照），URL 前缀分流
 *   · 演示页 static/index.html（8 案例同屏对比）
 *   · 一致性回归 OrderConsistencyTest（优化前后结果集必须完全一致）
 */
@EnableDiscoveryClient
@EnableTransactionManagement
@EnableAsync
@SpringBootApplication(scanBasePackages = {"com.user.biz", "com.user.common"})
@MapperScan({"com.user.biz.opt.mapper", "com.user.biz.audit"})
public class BizApplication {

    public static void main(String[] args) {
        SpringApplication.run(BizApplication.class, args);
    }
}
