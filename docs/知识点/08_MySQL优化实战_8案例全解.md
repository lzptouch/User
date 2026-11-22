# 08 · MySQL 优化实战：8 案例全解

> 技术点：8 个真实慢查询场景的 before/after 双实现——联合索引、覆盖索引、深分页、
> 隐式类型转换、OR 拆分、N+1、汇总表预聚合、大字段垂直拆分。
> 核心源码：`user-biz/opt/mapper/before/*` 与 `mapper/after/*`、
> `user-biz/opt/service/impl/OrderQueryServiceImpl.java`、
> `user-biz/sql/ddl/V1__schema.sql`、`user-biz/sql/ddl/V2__case_indexes.sql`、
> `user-biz/sql/verify/check_plans.sh`。
> 实测结论：演示页 8 案例平均提升 62.6%（docs/biz/优化对比报告.md）。

## 0. 方法论：为什么 before/after 双实现并存？

优化不能靠嘴说。本项目的工程化做法：

1. **before 代码原样保留「当时的烂写法」**（`OrderMapperBefore.java:9-10` 注释：
   「SQL 原样保留，不再美化——优化的证据基线」）；
2. **同一个库同时存在好索引**，before 侧 SQL 用 `IGNORE INDEX` 强制复现
   「索引不存在」的旧执行计划——对照组公平（`OrderMapperBefore.xml:4-5` 注释）；
3. **EXPLAIN 断言脚本** `check_plans.sh`：优化后必须命中预期计划，
   优化前必须能复现旧问题（反向断言），CI 可跑；
4. **结果一致性回归测试**（`OrderConsistencyTest.java`）：
   before/after 返回的数据必须一致——优化不能改业务结果；
5. **演示页** `/` 双跑计时，产出实测数字。

```mermaid
flowchart TD
    A[同一个 MySQL 库<br/>好索引已建] --> B[before: IGNORE INDEX<br/>复现旧计划]
    A --> C[after: 自然命中新索引]
    B --> D{check_plans.sh<br/>EXPLAIN 断言}
    C --> D
    B --> E{OrderConsistencyTest<br/>结果一致性}
    C --> E
    B --> F[演示页计时对比]
    C --> F
```

数据底座（`V1__schema.sql`）：`biz_order`（工单，60 个机构、status 0/1/2/9）、
`sys_user`（uk_phone）、`opt_log`（操作日志，造数到百万级）、
`biz_order_stat`（日汇总）、`biz_order_detail`（垂直拆分目标表）。

## 1. 案例 1：联合索引消灭 filesort

### before

```sql
-- 当时只有 idx_org_id 单列索引
SELECT * FROM biz_order IGNORE INDEX (idx_org_status_time, idx_cover)
WHERE org_id = 12 AND status = 0
ORDER BY created_at DESC LIMIT 0, 20;
```

执行计划：`ref` 走 idx_org_id 圈出 org_id=12 的所有行（一个机构几千行），
回表后按 status 过滤，再 **Using filesort** 排序。

### after

```sql
-- SQL 文本一字不改！优化全在索引
ALTER TABLE biz_order ADD INDEX idx_org_status_time (org_id, status, created_at);
```

### 原理

联合索引的 B+ 树按 `(org_id, status, created_at)` 字典序排列：

```
(12, 0, 2023-03-01) → (12, 0, 2023-03-02) → ... → (12, 1, ...) → ...
```

最左前缀 `org_id=12 AND status=0` 圈出一段**物理连续**的区间，
该段内部天然按 created_at 有序——`ORDER BY created_at DESC` 只需反向扫这段叶子，
**零排序、零回表外的多余过滤**。

**列序设计原则：等值列在前，范围/排序列在后。**
org_id、status 是等值（`=`），created_at 是排序列。
若把 created_at 放前面，等值列就断了前缀，索引失效。

`check_plans.sh` 断言：
- after 必含 `idx_org_status_time`（正向）；
- before（IGNORE INDEX）必含 `Using filesort`（反向，证明对照组真的复现了旧病）。

## 2. 案例 2：覆盖索引消灭回表

### before

```sql
SELECT * FROM biz_order ...   -- 列表页其实只要 4 列，却把 detail 大字段也带出
```

即使命中 idx_org_status_time，二级索引叶子里没有 `title/detail` 等列，
每行都要按主键**回表**（二次 B+ 树查找）取完整行。

### after

```sql
ALTER TABLE biz_order ADD INDEX idx_cover (org_id, status, created_at, order_no);
```

```java
// OrderMapperAfter.xml afterList
SELECT id, order_no, status, created_at
FROM biz_order WHERE org_id = #{orgId} AND status = #{status}
ORDER BY created_at DESC LIMIT 20
```

### 原理

查询列 `{id, order_no, status, created_at}` ⊆ 索引列
`{org_id, status, created_at, order_no}` + 主键 id
（**InnoDB 二级索引叶子隐式携带主键值**，所以 id 不用写进索引——
`V2__case_indexes.sql:7` 注释专门讲了这一点）。

执行计划出现 **Using index**：整棵查询在索引内完成，零回表。
随机 IO 变顺序 IO，且索引行远小于数据行（无 TEXT），buffer pool 命中率飙升。

**配套动作**：详情大字段改为按需按主键单查（`/after/order/{id}`，聚簇索引 1ms）。
「列表不带大字段、详情单独查」是列表页的标准姿势。

## 3. 案例 3：深分页——游标与延迟关联

### before

```sql
SELECT * FROM opt_log ORDER BY id DESC LIMIT 400000, 20;
```

`LIMIT offset, size` 的语义是「**扫 offset+size 行，丢掉前 offset 行**」。
第 2 万页 = 扫 40 万行取 20。EXPLAIN 显示 `Backward index scan`——
索引倒着扫了 40 万行（check_plans.sh 反向断言）。

### after 方案 A：主键游标

```sql
SELECT * FROM opt_log WHERE id < #{lastId} ORDER BY id DESC LIMIT #{size}
```

利用「id 自增即时间序」的性质，把「第几页」换成「上一页最后一行的 id」。
EXPLAIN 走 `range`，**耗时与页深无关**（O(size) 而非 O(offset)）。

代价：不能跳页（不能直接跳第 500 页）。适用：无限滚动加载的 feed 流。

### after 方案 B：延迟关联（Deferred Join）

```sql
SELECT l.* FROM opt_log l
JOIN (SELECT id FROM opt_log ORDER BY id DESC LIMIT #{offset}, #{size}) t ON l.id = t.id
ORDER BY l.id DESC
```

原理：子查询只取主键——`SELECT id ... ORDER BY id` 完全在聚簇索引内完成，
扫 40 万个**纯 id**（每行 8 字节，全在内存/索引页）；
外层按 20 个 id 回表取完整行。**回表次数从 400,020 降到 20**。

### 路由策略（`AfterController.java:51-60`）

```java
if (lastId != null || pageNum > 500) {
    return ResultBean.ok(service.afterLogCursor(lastId, pageSize));  // 游标优先
}
return ResultBean.ok(service.afterLogDelayJoin(pageNum, pageSize));  // 浅页延迟关联
```

**超阈值强制降级为游标**：pageNum > 500 时即使没带 lastId 也走游标分支——
防止深分页拖垮 DB，把「第 1 万页」这种异常流量就地消化。

## 4. 案例 4：隐式类型转换让索引失效

### before

```java
// BeforeController: byPhone(@RequestParam Long phone)   ← 手机号用 Long 接
```
```sql
SELECT * FROM sys_user WHERE phone = 13100000000
```

phone 列是 `VARCHAR(20)`，传入数字 → MySQL 把**列**转成数字再比
（`CAST(phone AS DOUBLE)`）——对列施加了函数，索引失效，全表扫描（type=ALL）。
更隐蔽的是：`'13100000000abc'` 会被截断比较成功，**数据正确性都成问题**。

`check_plans.sh` 反向断言：before 必含 `ALL`。

### after

```java
// AfterController: byPhone(@RequestParam String phone)
public ResultBean<?> byPhone(@RequestParam String phone) {
    String normalized = service.normalizePhone(phone);
    if (normalized == null) {
        return ResultBean.fail(20001, "手机号格式不正确");
    }
    return ResultBean.ok(service.afterByPhone(normalized));
}
```

```java
// 入口规范化：去空格/横线/+86 前缀，不合法直接拒绝（脏输入不进 SQL）
public String normalizePhone(String raw) {
    String p = raw.replaceAll("[\\s-]", "");
    if (p.startsWith("+86")) p = p.substring(3);
    return p.matches("^1[3-9]\\d{9}$") ? p : null;
}
```

三层修复：**类型对齐**（String 对 VARCHAR）→ **入口规范化**（统一格式）→
**校验前置**（脏输入不进 SQL）。断言：after 必含 `idx_phone`。

### 4b/4c：函数包裹索引列的同族问题

`check_plans.sh` 还有一组对照：

```sql
-- 4b：带前缀的范围查询走 range（好）
SELECT * FROM biz_order WHERE org_id=12 AND status=2
  AND created_at >= '2023-05-01' AND created_at < '2023-06-01'
-- 4c：DATE() 包裹后只能 Using where 过滤（坏）
SELECT * FROM biz_order WHERE org_id=12 AND status=2 AND DATE(created_at) = '2023-05-15'
```

**原理**：索引存的是列的原始值的有序结构。`DATE(created_at)` 是对列施加函数，
索引里的有序性对函数结果毫无意义（`f(x)` 不保序），优化器只能放弃索引。
正确写法永远是「列保持裸奔，范围条件用区间」。

## 5. 案例 5：OR 跨列拆分为 UNION 语义的双分支

### before

```sql
SELECT * FROM biz_order WHERE org_id = 12 OR status = 1 LIMIT 500
```

`OR` 连接两个不同列的条件：走 idx_org_id 则 status 要全量过滤，
走 idx_status 同理。MySQL 的 index_merge 优化在低区分度列（status 只有 4 个值）
上代价高于收益，优化器常常干脆全表扫。

### after（`OrderQueryServiceImpl.java:124-134`）

```java
/** 两次独立查询 + 内存按 id 去重（LinkedHashMap 保持顺序） */
public List<OrderListVO> afterSearch(int orgId, int status, int limit) {
    int n = Math.min(Math.max(limit, 1), 500);
    List<OrderListVO> byOrg = orderAfter.listByOrg(orgId, n);
    List<OrderListVO> byStatus = orderAfter.listByStatusExcludeOrg(status, orgId, n);
    return Stream.concat(byOrg.stream(), byStatus.stream())
            .collect(Collectors.collectingAndThen(
                    Collectors.toMap(OrderListVO::getId, v -> v, (a, b) -> a, LinkedHashMap::new),
                    m -> new ArrayList<>(m.values())));
}
```

两个分支各自命中索引（`listByOrg` 走 idx_org_status_time 前缀，
`listByStatusExcludeOrg` 走 idx_status），Java 层合并去重。

注意细节：`listByStatusExcludeOrg` 带 `org_id != #{orgId}` 条件——
**在 SQL 层就排除重叠**，而不是查回来再去重，减少数据传输。
`LinkedHashMap` 保持「先按机构、再按状态」的结果顺序（toMap 的合并函数
`(a,b) -> a` 保留先到的）。

**等价改写原理**：`A OR B` ≡ `A ∪ (B ∧ ¬A)`。这个恒等式让两个分支都可以用索引。

## 6. 案例 6：N+1 查询

### before（`OrderQueryServiceImpl.java:137-148`）

```java
List<BizOrder> orders = orderBefore.pageTodo(...);      // 1 次查 20 条工单
for (BizOrder o : orders) {
    vo.setUsername(userBefore.selectNameById(o.getUserId()));  // 循环里 20 次单查
}
```

一页 20 条 → 21 次 SQL 往返。RTT 按 0.5ms 计就是 10ms 纯网络开销，
且连接池被占 21 次。

### after 方案 A：两次查询 + Map 装配

```java
List<BizOrder> orders = orderAfter.page(...);
if (orders.isEmpty()) return Collections.emptyList();   // 空集合短路
Set<Long> userIds = orders.stream().map(BizOrder::getUserId).collect(Collectors.toSet());
Map<Long, String> nameMap = userAfter.selectNamesByIds(userIds).stream()
        .collect(Collectors.toMap(BizUser::getId, BizUser::getUsername));
return orders.stream().map(o -> {
    OrderVO vo = toVO(o);
    vo.setUsername(nameMap.getOrDefault(o.getUserId(), "-"));
    return vo;
}).collect(Collectors.toList());
```

21 次 → 2 次。注释里的坑：**空集合必须短路，否则 `IN ()` 语法错**。

### after 方案 B：JOIN 一次查回

```sql
SELECT o.id, ..., u.username
FROM biz_order o LEFT JOIN sys_user u ON u.id = o.user_id
WHERE o.org_id = #{orgId} AND o.status = #{status}
ORDER BY o.created_at DESC LIMIT #{offset}, #{size}
```

注释（`OrderMapperAfter.java:45`）：「小页可用；大宽表不如两次查询」——
JOIN 的嵌套循环在大结果集上放大，且宽行网络传输更贵。
方案 A/B 并存供演示对比，体现「没有银弹，只有场景」。

## 7. 案例 7：实时全表聚合 → 汇总表预聚合 + CAS 写路径

### before

```sql
SELECT status, COUNT(*) AS cnt FROM biz_order WHERE org_id = #{orgId} GROUP BY status
```

每次看板刷新都全量扫一个机构的工单做 GROUP BY。

### after：三个配套设计

**(1) 汇总表**（`V1__schema.sql:38-45`）：

```sql
CREATE TABLE biz_order_stat (
  stat_date DATE, org_id INT, status TINYINT, cnt INT,
  PRIMARY KEY (stat_date, org_id, status)
)
```

查询变 `SELECT status, cnt FROM biz_order_stat WHERE org_id=? AND stat_date=?`——
几行的事。

**(2) 写路径同事务累加**（`StatServiceImpl.java:19-29`）：

```java
@Transactional(rollbackFor = Exception.class)
public void changeStatus(Long orderId, Long orgId, int fromStatus, int toStatus) {
    int n = orderMapperAfter.updateStatusCas(orderId, fromStatus, toStatus);
    if (n == 0) throw new IllegalStateException("工单状态已变更，请刷新后重试");
    statMapper.incr(today, orgId, fromStatus, -1);
    statMapper.incr(today, orgId, toStatus, 1);
}
```

**(3) CAS 状态流转**（`OrderMapperAfter.xml:55-58`）：

```sql
UPDATE biz_order SET status = #{toStatus}, updated_at = NOW()
WHERE id = #{id} AND status = #{fromStatus}
```

`WHERE status = fromStatus` 是关键：两个并发请求同时把工单从 0 改到 1，
只有一个的 UPDATE 能命中（另一个影响行数=0 → 抛异常 → 409）。
**乐观锁思想，零额外版本列**，且汇总表的 -1/+1 与主表更新在同一事务，
要么都成功要么都回滚——汇总不会失真。

累加用 `INSERT ... ON DUPLICATE KEY UPDATE cnt = cnt + delta`
（`StatMapper.xml:7-11`），upsert 原子化，免去「先查后插」的竞态。

**代价（注释自己承认了）**：热点行 `(org_id, status)` 会被串行化——
同一机构高频状态流转时，对该行的 UPDATE 排队。
这是预聚合方案的固有取舍，量级可控（一个机构的并发流转有限）。

**(4) 对账机制**：`countByStatusOn(date)` 按日全量重算真值，
与汇总表比对可发现漂移（`StatMapper.overwrite` 提供修复入口）。
「实时累加 + 定期对账」是所有预聚合方案的标准安全网。

## 8. 案例 8：大字段垂直拆分

### before

`biz_order.detail` 是 TEXT 列，列表 `SELECT *` 把 KB 级大字段全部带出——
网络传输、内存、buffer pool 三重浪费（TEXT 还会让行溢出到溢出页，
聚簇索引扫描变慢）。

### after

```sql
-- V1__schema.sql:47-51
CREATE TABLE biz_order_detail (
  order_id BIGINT PRIMARY KEY,
  detail   TEXT
)
```

主表瘦身（`pageThin` 只查 4 个轻列），detail 一对一拆出、共用主键，
详情页按 `order_id` 主键单查。

**原理**：InnoDB 的 buffer pool 以页为单位缓存。行越窄，每页行数越多，
同样的内存缓存的有效行数越多；TEXT 大字段还会触发溢出页（off-page storage），
一次行读取可能变成多次 IO。垂直拆分后，主表扫描密度和缓存效率同步提升。

## 9. 番外：批量插入三要素（`BatchInsertServiceImpl.java`）

```java
// ① URL: rewriteBatchedStatements=true（ShardingDataSourceConfig.java:53）
// ② addBatch / executeBatch 分批
// ③ 手动事务分批 commit
conn.setAutoCommit(false);
for (BizOrder o : list) {
    ps.setXxx(...); ps.addBatch();
    if (++i % batchSize == 0) { ps.executeBatch(); ps.clearBatch(); }
}
ps.executeBatch();
conn.commit();   // 失败整体回滚，不留半截数据
```

注释点破最容易被忽略的一点：**没有 `rewriteBatchedStatements=true`，
MySQL 驱动仍然逐条发送**——`addBatch` 只是个假动作。开启后驱动把多条
INSERT 重写成单条多 VALUES 语句，网络往返从 N 次降到 N/batchSize 次。

## 10. EXPLAIN 断言体系（`check_plans.sh`）

```mermaid
flowchart LR
    subgraph 正向断言[优化后必须命中预期计划]
        P1[案例1: idx_org_status_time]
        P2[案例2: Using index]
        P3[案例3: range 游标]
        P4[案例4: idx_phone]
        P5[案例4b: 时间范围 range]
    end
    subgraph 反向断言[优化前必须复现旧问题]
        N1[案例1: Using filesort]
        N2[案例4: ALL 全表扫]
        N3[案例3: Backward index scan<br/>扫40万取20]
        N4[案例4c: DATE包裹只过滤]
    end
```

**反向断言是这个体系的灵魂**：没有它，before 侧可能「悄悄变快」
（比如优化器升级后自己选了别的计划），对照实验就失效了。
优化报告的说服力 = 正向证明 after 好 + 反向证明 before 真的病。

## 11. 八案例速查表

| # | 病症 | 病根 | 处方 | 关键 EXPLAIN 信号 |
| --- | --- | --- | --- | --- |
| 1 | 排序慢 | 单列索引不覆盖排序列 | 联合索引（等值前排序后） | filesort → 消失 |
| 2 | 列表慢 | SELECT * 回表 | 覆盖索引 + 详情单查 | → Using index |
| 3 | 深分页 | LIMIT offset 扫 N+M 行 | 游标 / 延迟关联 | 扫40万 → range |
| 4 | 点查全表扫 | Long 对 VARCHAR 隐式转换 | 类型对齐 + 入口规范化 | ALL → idx_phone |
| 5 | OR 检索慢 | 两列 OR 索引互斥 | 双分支 + 内存去重 | 各走各的索引 |
| 6 | 列表 N+1 | 循环单查 | IN 批量 + Map 装配 | 21次→2次 SQL |
| 7 | 看板实时聚合 | 每次 GROUP BY 全量 | 汇总表 + CAS 同事务累加 + 对账 | 毫秒级点查 |
| 8 | 行太宽 | TEXT 混在主表 | 垂直拆分 1:1 子表 | 扫描密度提升 |

## 12. 小结

8 个案例覆盖的其实是**四个层次的优化观**：

1. **索引层**（案例 1/2/4）：理解 B+ 树的字典序、最左前缀、覆盖索引、隐式转换；
2. **访问模式层**（案例 3/5/6）：换问法——深分页换游标、OR 换并集、循环换批量；
3. **数据结构层**（案例 7/8）：空间换时间（汇总表）、宽窄分离（垂直拆分）；
4. **工程方法层**：before/after 并存 + IGNORE INDEX 公平对照 + EXPLAIN 双向断言 +
   结果一致性回归——让「优化」从玄学变成可验证的工程。
