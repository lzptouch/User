package com.user.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 只扫描必要包：common 里的 GlobalExceptionHandler 依赖 servlet 栈，WebFlux 下不可加载。
 */
@SpringBootApplication(scanBasePackages = {
        "com.user.gateway",
        "com.user.common.util",
        "com.user.common.constant",
        "com.user.common.result"
})
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
