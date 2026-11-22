package com.user.biz.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 异步线程池配置。
 *
 * <p>为什么单独一个线程池：审计/日志属于<b>旁路</b>，不能占用业务线程；
 * 有界队列 + {@link ThreadPoolExecutor.DiscardPolicy} 保证高并发下宁可丢日志也不阻塞业务。</p>
 */
@Configuration
public class BizAsyncConfig {

    /**
     * 审计线程池：核心 2 / 最大 4 / 队列 512。
     * 队列满时丢弃（DiscardPolicy）——审计日志可丢，业务不可阻塞。
     */
    @Bean("auditExecutor")
    public ThreadPoolTaskExecutor auditExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(512);
        executor.setKeepAliveSeconds(60);
        executor.setThreadNamePrefix("audit-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        return executor;
    }
}
