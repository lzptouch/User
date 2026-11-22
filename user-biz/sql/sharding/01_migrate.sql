-- 数据迁移：单库 user_opt → 分片库 user_biz_0 / user_biz_1
-- 规则：库 = org_id % 2，表 = org_id % 4（与 sharding.yaml 一致）
-- 注意：分片规则依赖 org_id，迁移必须按 org_id 分组插入，不能全量复制
SET NAMES utf8mb4;

-- ① 工单主表 → 按 org_id 分组落到对应分片（一条 INSERT ... SELECT 覆盖全部分片）
INSERT INTO user_biz_0.biz_order_0 (id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at)
SELECT id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at
  FROM user_opt.biz_order WHERE org_id % 2 = 0 AND org_id % 4 = 0;

INSERT INTO user_biz_1.biz_order_1 (id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at)
SELECT id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at
  FROM user_opt.biz_order WHERE org_id % 2 = 1 AND org_id % 4 = 1;

INSERT INTO user_biz_0.biz_order_2 (id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at)
SELECT id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at
  FROM user_opt.biz_order WHERE org_id % 2 = 0 AND org_id % 4 = 2;

INSERT INTO user_biz_1.biz_order_3 (id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at)
SELECT id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at
  FROM user_opt.biz_order WHERE org_id % 2 = 1 AND org_id % 4 = 3;

-- 其余组合（org%2=0 且 org%4=1/3、org%2=1 且 org%4=0/2）同样要迁，避免丢数据
INSERT INTO user_biz_1.biz_order_1 (id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at)
SELECT id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at
  FROM user_opt.biz_order WHERE org_id % 2 = 0 AND org_id % 4 = 1;
INSERT INTO user_biz_0.biz_order_0 (id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at)
SELECT id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at
  FROM user_opt.biz_order WHERE org_id % 2 = 1 AND org_id % 4 = 0;
INSERT INTO user_biz_1.biz_order_3 (id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at)
SELECT id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at
  FROM user_opt.biz_order WHERE org_id % 2 = 1 AND org_id % 4 = 2;
INSERT INTO user_biz_0.biz_order_2 (id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at)
SELECT id, order_no, user_id, org_id, status, type, title, detail, created_at, updated_at
  FROM user_opt.biz_order WHERE org_id % 2 = 0 AND org_id % 4 = 3;

-- ② 汇总表同规则迁移
INSERT INTO user_biz_0.biz_order_stat_0 SELECT * FROM user_opt.biz_order_stat WHERE org_id % 2 = 0 AND org_id % 4 = 0;
INSERT INTO user_biz_1.biz_order_stat_1 SELECT * FROM user_opt.biz_order_stat WHERE org_id % 2 = 1 AND org_id % 4 = 1;
INSERT INTO user_biz_0.biz_order_stat_2 SELECT * FROM user_opt.biz_order_stat WHERE org_id % 2 = 0 AND org_id % 4 = 2;
INSERT INTO user_biz_1.biz_order_stat_3 SELECT * FROM user_opt.biz_order_stat WHERE org_id % 2 = 1 AND org_id % 4 = 3;
INSERT INTO user_biz_1.biz_order_stat_1 SELECT * FROM user_opt.biz_order_stat WHERE org_id % 2 = 0 AND org_id % 4 = 1;
INSERT INTO user_biz_0.biz_order_stat_0 SELECT * FROM user_opt.biz_order_stat WHERE org_id % 2 = 1 AND org_id % 4 = 0;
INSERT INTO user_biz_1.biz_order_stat_3 SELECT * FROM user_opt.biz_order_stat WHERE org_id % 2 = 1 AND org_id % 4 = 2;
INSERT INTO user_biz_0.biz_order_stat_2 SELECT * FROM user_opt.biz_order_stat WHERE org_id % 2 = 0 AND org_id % 4 = 3;

-- ③ 未分片的表复制到 ds0
INSERT IGNORE INTO user_biz_0.opt_log SELECT * FROM user_opt.opt_log;
INSERT IGNORE INTO user_biz_0.biz_order_detail SELECT * FROM user_opt.biz_order_detail;
INSERT IGNORE INTO user_biz_0.sys_user SELECT * FROM user_opt.sys_user;
INSERT IGNORE INTO user_biz_0.biz_audit_log SELECT * FROM user_opt.biz_audit_log;

-- ④ 校验：总数必须与源库一致（4 种组合的行数之和 = 源库总数）
SELECT '源库总数' AS item, COUNT(*) AS cnt FROM user_opt.biz_order
UNION ALL SELECT '分片总数', SUM(c) FROM (
    SELECT COUNT(*) c FROM user_biz_0.biz_order_0 UNION ALL
    SELECT COUNT(*) FROM user_biz_1.biz_order_1 UNION ALL
    SELECT COUNT(*) FROM user_biz_0.biz_order_2 UNION ALL
    SELECT COUNT(*) FROM user_biz_1.biz_order_3 UNION ALL
    SELECT COUNT(*) FROM user_biz_1.biz_order_1 UNION ALL
    SELECT COUNT(*) FROM user_biz_0.biz_order_0 UNION ALL
    SELECT COUNT(*) FROM user_biz_1.biz_order_3 UNION ALL
    SELECT COUNT(*) FROM user_biz_0.biz_order_2) t;
