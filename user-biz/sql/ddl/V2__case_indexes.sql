-- V2__case_indexes.sql 各优化案例的索引变更（与 docs 中案例报告一一对应，可单独回滚）
-- before 侧 SQL 用 IGNORE INDEX 强制复现"索引不存在"的旧计划，保证对照公平。

-- 案例1：联合索引（最左前缀：等值列 org_id/status 在前，排序列 created_at 在后）
ALTER TABLE biz_order ADD INDEX idx_org_status_time (org_id, status, created_at);

-- 案例2：覆盖索引（查询列 order_no 一并纳入；id 隐式存在于二级索引叶子，不用写）
ALTER TABLE biz_order ADD INDEX idx_cover (org_id, status, created_at, order_no);

-- 案例5：status 分支可用（低区分度列单独建索引意义有限，仅为 OR 拆分演示补齐）
ALTER TABLE biz_order ADD INDEX idx_status (status);
