package com.user.biz.config;

import com.user.common.db.ShardingRoutingDataSource;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.util.HashMap;
import java.util.Map;

/**
 * 分片数据源装配（开关式，默认关闭）。
 *
 * <p>开启：{@code user.sharding.enabled=true}（需先执行 {@code user-biz/sql/sharding/01_migrate.sql} 迁移数据）。</p>
 *
 * <p>关闭时（默认）走单库 {@code user_opt}，行为与改造前完全一致——保证回归不受影响。</p>
 *
 * <p>生产化建议：把 ds0/ds1 换成两个独立 MySQL 实例（改 jdbcUrl 即可），路由逻辑不变。</p>
 */
@Configuration
@ConditionalOnProperty(prefix = "user.sharding", name = "enabled", havingValue = "true")
public class ShardingDataSourceConfig {

    @Value("${MYSQL_HOST:localhost}")
    private String host;
    @Value("${MYSQL_PORT:3308}")
    private String port;
    @Value("${MYSQL_USER:root}")
    private String user;
    @Value("${MYSQL_PASSWORD:root123}")
    private String password;

    @Bean
    @Primary
    public DataSource shardingDataSource() {
        Map<Object, Object> targets = new HashMap<>();
        targets.put("ds0", hikari("user_biz_0", "sharding-biz_0"));
        targets.put("ds1", hikari("user_biz_1", "sharding-biz_1"));
        ShardingRoutingDataSource ds = new ShardingRoutingDataSource(targets);
        ds.afterPropertiesSet();
        return ds;
    }

    private DataSource hikari(String database, String poolName) {
        HikariDataSource ds = new HikariDataSource();
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        ds.setJdbcUrl("jdbc:mysql://" + host + ":" + port + "/" + database
                + "?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=Asia/Shanghai"
                + "&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true");
        ds.setUsername(user);
        ds.setPassword(password);
        ds.setMaximumPoolSize(10);
        ds.setConnectionTimeout(3000);
        ds.setPoolName(poolName);
        return ds;
    }
}
