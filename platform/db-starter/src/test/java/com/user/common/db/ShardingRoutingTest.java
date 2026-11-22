package com.user.common.db;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 分库分表路由验证（真实跑：建库建表 → 走路由数据源写读 → 断言物理落点）。
 *
 * <p>需要本地 MySQL（默认 localhost:3308，root/root123）；未启动时自动跳过。</p>
 */
class ShardingRoutingTest {

    private static final String HOST = System.getProperty("sharding.mysql.host", "localhost");
    private static final String PORT = System.getProperty("sharding.mysql.port", "3308");
    private static final String USER = System.getProperty("sharding.mysql.user", "root");
    private static final String PWD = System.getProperty("sharding.mysql.password", "root123");

    @Test
    @DisplayName("路由计算：org_id 决定库与表，同 org_id 恒定落同一分片")
    void 路由计算规则() {
        assertEquals(0, ShardingRouter.dbIndex(12));
        assertEquals(1, ShardingRouter.dbIndex(13));
        assertEquals("ds0", ShardingRouter.dataSourceName(12));
        assertEquals("ds1", ShardingRouter.dataSourceName(13));
        assertEquals("biz_order_0", ShardingRouter.physicalTable("biz_order", 12));
        assertEquals("biz_order_1", ShardingRouter.physicalTable("biz_order", 13));
        // 同一 org_id 恒定 → 可用单库单表事务，无需分布式事务
        assertEquals(ShardingRouter.dataSourceName(12), ShardingRouter.dataSourceName(12));
        assertNotEquals(ShardingRouter.dataSourceName(12), ShardingRouter.dataSourceName(13));
        // 未分片的表原样返回
        assertEquals("opt_log", ShardingRouter.physicalTable("opt_log", 12));
    }

    @Test
    @DisplayName("真实写入：数据落到 org_id 对应的物理库与物理表")
    void 真实写入落到预期分片() throws Exception {
        if (!mysqlAvailable()) {
            System.out.println("[跳过] 本地 MySQL 未启动（" + HOST + ":" + PORT + "）");
            return;
        }
        prepareShards();
        Map<Object, Object> targets = new HashMap<>();
        targets.put("ds0", rawDataSource("user_biz_0"));
        targets.put("ds1", rawDataSource("user_biz_1"));
        ShardingRoutingDataSource routing = new ShardingRoutingDataSource(targets);
        routing.afterPropertiesSet();   // AbstractRoutingDataSource 需要初始化目标数据源

        // org_id=12 → ds0 + biz_order_0；org_id=13 → ds1 + biz_order_1
        write(routing, 12, "SHARD-12");
        write(routing, 13, "SHARD-13");

        assertEquals(1, countRaw("user_biz_0", "biz_order_0", "order_no = 'SHARD-12'"),
                "org_id=12 应落在 user_biz_0.biz_order_0");
        assertEquals(1, countRaw("user_biz_1", "biz_order_1", "order_no = 'SHARD-13'"),
                "org_id=13 应落在 user_biz_1.biz_order_1");
        assertEquals(0, countRaw("user_biz_1", "biz_order_1", "order_no = 'SHARD-12'"),
                "org_id=12 不应出现在 ds1");
        assertEquals(0, countRaw("user_biz_0", "biz_order_0", "order_no = 'SHARD-13'"),
                "org_id=13 不应出现在 ds0");
        System.out.println("[PASS] 分库分表路由验证通过（数据只落预期分片）");
    }

    private void write(DataSource routing, int orgId, String orderNo) throws Exception {
        ShardingContext.setOrgId(orgId);
        try (Connection c = routing.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO biz_order_" + ShardingRouter.tableIndex(orgId)
                             + " (order_no, user_id, org_id, status, type, title, detail, created_at, updated_at) "
                             + "VALUES (?, 1, ?, 0, 'A', '分片测试', 'detail', NOW(), NOW())")) {
            ps.setString(1, orderNo);
            ps.setInt(2, orgId);
            ps.executeUpdate();
        } finally {
            ShardingContext.clear();
        }
    }

    /** 建两个分片库 + 每库 4 张分表 */
    private void prepareShards() throws Exception {
        execRoot("CREATE DATABASE IF NOT EXISTS user_biz_0 DEFAULT CHARSET utf8mb4");
        execRoot("CREATE DATABASE IF NOT EXISTS user_biz_1 DEFAULT CHARSET utf8mb4");
        for (int db = 0; db < 2; db++) {
            String dbName = db == 0 ? "user_biz_0" : "user_biz_1";
            for (int t = 0; t < 4; t++) {
                execRoot("DROP TABLE IF EXISTS " + dbName + ".biz_order_" + t);
                execRoot("CREATE TABLE " + dbName + ".biz_order_" + t + " ("
                        + "id BIGINT PRIMARY KEY AUTO_INCREMENT, order_no VARCHAR(32), user_id BIGINT, org_id INT, "
                        + "status TINYINT, type VARCHAR(16), title VARCHAR(255), detail TEXT, "
                        + "created_at DATETIME, updated_at DATETIME, KEY idx_org (org_id)) ENGINE=InnoDB");
            }
        }
    }

    private DataSource rawDataSource(String database) {
        com.zaxxer.hikari.HikariDataSource ds = new com.zaxxer.hikari.HikariDataSource();
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        ds.setJdbcUrl("jdbc:mysql://" + HOST + ":" + PORT + "/" + database
                + "?useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true");
        ds.setUsername(USER);
        ds.setPassword(PWD);
        ds.setMaximumPoolSize(3);
        return ds;
    }

    private boolean mysqlAvailable() {
        try (Connection c = java.sql.DriverManager.getConnection(
                "jdbc:mysql://" + HOST + ":" + PORT + "/?useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true",
                USER, PWD)) {
            return c.isValid(3);
        } catch (Exception e) {
            return false;
        }
    }

    private void execRoot(String sql) throws Exception {
        try (Connection c = java.sql.DriverManager.getConnection(
                "jdbc:mysql://" + HOST + ":" + PORT + "/?useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true",
                USER, PWD);
             Statement st = c.createStatement()) {
            st.execute(sql);
        }
    }

    private int countRaw(String db, String table, String where) throws Exception {
        try (Connection c = java.sql.DriverManager.getConnection(
                "jdbc:mysql://" + HOST + ":" + PORT + "/" + db
                        + "?useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true", USER, PWD);
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table + " WHERE " + where)) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }
}
