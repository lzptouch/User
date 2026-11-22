-- 分库分表：建两个分片库 + 每库 4 张分表（biz_order / biz_order_stat）
-- 分片键：org_id（与数据权限过滤维度一致）
--   库：user_biz_${org_id % 2}
--   表：biz_order_${org_id % 4} / biz_order_stat_${org_id % 4}
SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS user_biz_0 DEFAULT CHARSET utf8mb4;
CREATE DATABASE IF NOT EXISTS user_biz_1 DEFAULT CHARSET utf8mb4;

-- 16 张分表（2 库 × 4 表 × 2 张逻辑表）
DROP TABLE IF EXISTS user_biz_0.biz_order_0, user_biz_0.biz_order_1, user_biz_0.biz_order_2, user_biz_0.biz_order_3;
DROP TABLE IF EXISTS user_biz_1.biz_order_0, user_biz_1.biz_order_1, user_biz_1.biz_order_2, user_biz_1.biz_order_3;
DROP TABLE IF EXISTS user_biz_0.biz_order_stat_0, user_biz_0.biz_order_stat_1, user_biz_0.biz_order_stat_2, user_biz_0.biz_order_stat_3;
DROP TABLE IF EXISTS user_biz_1.biz_order_stat_0, user_biz_1.biz_order_stat_1, user_biz_1.biz_order_stat_2, user_biz_1.biz_order_stat_3;

-- 用存储过程批量建表（结构与单库表一致，仅表名不同）
DROP PROCEDURE IF EXISTS build_shard_tables;
DELIMITER $$
CREATE PROCEDURE build_shard_tables()
BEGIN
  DECLARE db_i INT DEFAULT 0;
  DECLARE t_i INT DEFAULT 0;
  DECLARE db_name VARCHAR(64);
  DECLARE tbl VARCHAR(64);
  WHILE db_i < 2 DO
    SET db_name = IF(db_i = 0, 'user_biz_0', 'user_biz_1');
    SET t_i = 0;
    WHILE t_i < 4 DO
      SET tbl = CONCAT('biz_order_', t_i);
      SET @ddl = CONCAT(
        'CREATE TABLE ', db_name, '.', tbl, ' LIKE user_opt.biz_order');
      PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

      SET tbl = CONCAT('biz_order_stat_', t_i);
      SET @ddl = CONCAT(
        'CREATE TABLE ', db_name, '.', tbl, ' LIKE user_opt.biz_order_stat');
      PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

      SET t_i = t_i + 1;
    END WHILE;
    SET db_i = db_i + 1;
  END WHILE;
END$$
DELIMITER ;
CALL build_shard_tables();
DROP PROCEDURE build_shard_tables;

-- 未分片的表固定落 ds0（user_biz_0）
CREATE TABLE IF NOT EXISTS user_biz_0.opt_log LIKE user_opt.opt_log;
CREATE TABLE IF NOT EXISTS user_biz_0.biz_order_detail LIKE user_opt.biz_order_detail;
CREATE TABLE IF NOT EXISTS user_biz_0.sys_user LIKE user_opt.sys_user;
CREATE TABLE IF NOT EXISTS user_biz_0.biz_audit_log LIKE user_opt.biz_audit_log;

SELECT TABLE_SCHEMA, TABLE_NAME FROM information_schema.TABLES
 WHERE TABLE_SCHEMA IN ('user_biz_0','user_biz_1') ORDER BY TABLE_SCHEMA, TABLE_NAME;
