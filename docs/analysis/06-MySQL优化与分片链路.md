# 06 · MySQL 优化与分片链路

> ## 文档口径
> - **关键数字**：见 `README.md` §一 关键数字表（数据规模：工单 20 万 / 操作日志 50 万 / 用户 1 万）。
> - **覆盖范围**：8 个优化案例的 before/after 现状、EXPLAIN 断言体系、自研分库分表。
> - **深度细节**：`docs/知识点/08_MySQL优化实战_8案例全解.md`、`07_分库分表_自研轻量分片路由.md`。
> - **实测口径**：8 案例平均提升 **62.6%**（知识点 08 实测记录），执行计划以 `check_plans.sh` 9/9 断言为准。

---

## 一、为什么 before/after 双实现并存

优化效果不靠嘴说。8 个案例的 **before 代码原样保留**（`/before/**`），after 在 `/after/**` 同参数对照；`OrderConsistencyTest` 断言两边**结果集完全一致**（防"优化改错语义"），`check_plans.sh` 断言执行计划（正向命中索引 + 反向复现旧问题）。任何人 clone 下来都能复现"优化前多慢、优化后多快"。

## 二、8 案例清单

| # | 案例 | before 问题 | after 手段 | 对照端点 |
|---|---|---|---|---|
| 1 | 联合索引 | 多列条件 + 排序走 filesort | `idx_org_status_time(org_id,status,created_at)` | `/order/page` |
| 2 | 覆盖索引 | 回表取整行 | 查询列 ⊆ 索引列，EXPLAIN `Using index` | `/order/list` |
| 3 | 深分页 | `LIMIT 400000,20` 扫 40 万行取 20 | 游标分页（上一页末行 id 代 offset）走 `range` | `/log/page` |
| 4 | 隐式转换 | `phone=13100000000`（字符串列传数字）→ 全表扫 | 参数类型对齐 + `idx_phone` | `/user/by-phone` |
| 4b/4c | 索引列函数包裹 | `DATE(created_at)=...` 只能 `Using where` | 改写为开区间范围查询（保留对照反例断言） | `/order/search` |
| 5 | OR 拆分 | `OR` 跨列条件索引失效 | `UNION ALL` 拆分后各自走索引 | `/order/search` |
| 6 | N+1 | 列表循环查用户 | 一次 IN 批量取 + 内存装配 | `/order/page-with-user` |
| 7 | 汇总表 | 实时 `COUNT/GROUP BY` 大表 | `biz_order_stat` 预聚合 | `/stat` |
| 8 | 垂直拆分 | 宽表大字段拖慢分页 | 主表/详情表（`biz_order_detail`）拆分 + 瘦表分页 `/order/page-thin` | `/order/page-with-detail` |

> 编号 4b/4c 是案例 4 的正反对照扩展（`check_plans.sh` 中各有断言）。

## 三、验证体系（三件套）

| 件 | 命令 | 断言 |
|---|---|---|
| EXPLAIN 断言 | `bash user-biz/sql/verify/check_plans.sh` | 9/9：正向（命中预期索引/`range`/`Using index`）+ 反向（复现 filesort/ALL/深分页扫描） |
| 结果一致性回归 | `mvn -pl user-biz -am test` | `OrderConsistencyTest` 5/5：before/after 同参数结果集一致 |
| 接口冒烟 | `bash user-biz/scripts/smoke-biz.sh` | 18 项：健康、双实现各端点、演示页 |

设计思想：**反例断言是精华**——不仅证明"优化后快"，还证明"优化前的问题确实能复现"（`IGNORE INDEX` 强制复现 filesort、隐式转换全表扫）。没有反例，优化数字没有对照系。

## 四、SQL 资产

| 文件 | 内容 |
|---|---|
| `user-biz/sql/ddl/V1__schema.sql` | 基线表（biz_order / sys_user / opt_log） |
| `user-biz/sql/ddl/V2__case_indexes.sql` | 8 案例索引 |
| `user-biz/sql/ddl/V3__data.sql` | 造数（20 万工单 / 50 万日志 / 1 万用户，可调大） |
| `user-biz/sql/ddl/V4__audit.sql` | 审计表 `biz_audit_log` |
| `user-biz/sql/sharding/00_create_shards.sql` | 建分片库 `user_biz_0/1` |
| `user-biz/sql/sharding/01_migrate.sql` | 迁移 + 校验 |

## 五、自研分库分表（⚠️ 默认关闭）

| 事实 | 取值 |
|---|---|
| 开关 | `user.sharding.enabled=false`（默认单库 `user_opt`） |
| 分片键 | `org_id`（**与数据权限过滤维度一致**，避免笛卡尔路由） |
| 路由规则 | `%2` 定库（`user_biz_0/1`）、`%4` 定表 |
| 三件套 | `ShardingRouter`（算库表）/ `ShardingTableInterceptor`（改写物理表名）/ `ShardingRoutingDataSource`（选物理库），在 `platform/db-starter` |
| fail-fast | 分片查询**缺 `org_id` 条件直接抛异常**（`ShardingTableInterceptor.java:74-78`），绝不广播查所有分片 |
| 迁移 | `sharding/01_migrate.sql`（含校验），开关式接入（`ShardingDataSourceConfig`） |

**已知边界（诚实登记）**：只在单测（`ShardingRoutingTest` 2/2）层面验证路由正确性；未在多副本/真实迁移窗口下实测；分片开启后与数据权限改写的叠加顺序（先权限改写、后表名改写）只有代码顺序保证，无专项测试。这是 ⚠️ 而非 ✅ 的原因。

## 维护触发

- `user-biz/src/main/java/com/user/biz/opt/**`、`user-biz/sql/**`、`platform/db-starter/**`、`user-biz/src/test/**`、`user-biz/scripts/smoke-biz.sh`。
