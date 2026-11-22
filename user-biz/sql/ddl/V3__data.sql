-- V3__data.sql 造数（存储过程分批提交）
-- 规模：用户 1 万 / 工单 20 万 / 日志 50 万（演示与压测均可用；需要更大量级时调大 CALL 参数重跑）
-- 注意：created_at 用 i*17 秒偏移保证全局唯一——优化前后对照测试要求排序确定性。
-- 同样必须显式声明连接字符集，防 latin1 客户端造成中文双重编码（detail 列中过招）。
SET NAMES utf8mb4;

DELIMITER $$

CREATE PROCEDURE gen_users(IN total INT)
BEGIN
  DECLARE i INT DEFAULT 0;
  SET autocommit = 0;
  WHILE i < total DO
    INSERT INTO sys_user (username, phone, org_id, created_at)
    VALUES (CONCAT('user', LPAD(i, 6, '0')),
            CONCAT('13', LPAD(100000000 + i, 9, '0')),
            FLOOR(1 + RAND() * 60),
            NOW() - INTERVAL (i * 30) SECOND);
    SET i = i + 1;
    IF i % 5000 = 0 THEN COMMIT; END IF;
  END WHILE;
  COMMIT;
  SET autocommit = 1;
END$$

CREATE PROCEDURE gen_orders(IN total INT)
BEGIN
  DECLARE i INT DEFAULT 0;
  SET autocommit = 0;
  WHILE i < total DO
    INSERT INTO biz_order (order_no, user_id, org_id, status, type, title, detail, created_at, updated_at)
    VALUES (CONCAT('GD', LPAD(i, 10, '0')),
            FLOOR(1 + RAND() * 10000),
            FLOOR(1 + RAND() * 60),
            CASE WHEN RAND() < 0.08 THEN 0
                 WHEN RAND() < 0.20 THEN 1
                 WHEN RAND() < 0.98 THEN 2 ELSE 9 END,
            ELT(FLOOR(1 + RAND() * 5), 'A', 'B', 'C', 'D', 'E'),
            CONCAT('工单-', i),
            REPEAT('办理详情', 40 + FLOOR(RAND() * 80)),
            NOW() - INTERVAL (i * 17) SECOND,
            NOW());
    SET i = i + 1;
    IF i % 5000 = 0 THEN COMMIT; END IF;
  END WHILE;
  COMMIT;
  SET autocommit = 1;
END$$

CREATE PROCEDURE gen_logs(IN total INT)
BEGIN
  DECLARE i INT DEFAULT 0;
  SET autocommit = 0;
  WHILE i < total DO
    INSERT INTO opt_log (user_id, module, action, created_at)
    VALUES (FLOOR(1 + RAND() * 10000),
            ELT(FLOOR(1 + RAND() * 4), 'user', 'order', 'role', 'login'),
            ELT(FLOOR(1 + RAND() * 4), 'create', 'update', 'query', 'delete'),
            NOW() - INTERVAL (i * 7) SECOND);
    SET i = i + 1;
    IF i % 10000 = 0 THEN COMMIT; END IF;
  END WHILE;
  COMMIT;
  SET autocommit = 1;
END$$

DELIMITER ;

CALL gen_users(10000);
CALL gen_orders(200000);
CALL gen_logs(500000);

-- 案例8：详情垂直拆分数据（主表保留 detail 供 before 对照）
INSERT INTO biz_order_detail (order_id, detail)
SELECT id, detail FROM biz_order;
