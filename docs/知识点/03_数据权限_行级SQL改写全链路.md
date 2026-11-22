# 03 · 数据权限：行级 SQL 改写全链路

> 技术点：行级数据权限的完整实现——登录时解析 scope 写 Redis → 网关每请求注入
> X-Scope-* 头 → 下游过滤器装 ThreadLocal → MyBatis 拦截器用 JSqlParser 改写 SQL
> 追加行级过滤条件 → 全程 fail-closed。
> 核心源码：`user-iam/service/impl/DataScopeServiceImpl.java`、
> `user-gateway/filter/AuthGlobalFilter.java`、
> `platform/web-starter/web/DataScopeFilter.java`、
> `platform/common/datascope/DataScopeInterceptor.java`、
> `platform/common/datascope/ScopeSqlRewriter.java`。

## 1. 技术点定位

政务系统的典型诉求：省厅看全省、市局看本市、区县看本区、窗口人员只看自己办的件。
这是「同一接口、不同人返回不同行」的**行级数据权限**。

业界的常见实现路径：

| 方案 | 做法 | 致命伤 |
| --- | --- | --- |
| 每个接口手写 WHERE | Service 里拼 `org_id IN (...)` | 漏写一个接口就是一次越权 |
| MyBatis XML 里写死 | `<if test="scope != null">` | 每个 SQL 都要改，几百处 |
| **SQL 层统一改写（本项目）** | 拦截器在 SQL 执行前追加条件 | 需要可靠的 SQL 解析能力 |

本项目选第三条路，注释原文（`DataScopeInterceptor.java:21-22`）：

> 为什么放在 SQL 层而不是每个接口手写 WHERE：漏写一个接口就是一次越权。
> 拦截器保证「默认安全」——新增接口零成本获得数据权限。

## 2. 五种数据范围

`DataScope` 枚举（`DataScope.java:13-55`）：

| code | 枚举 | 语义 | SQL 条件形态 |
| --- | --- | --- | --- |
| 1 | ALL | 全部数据（省厅/超管） | 不改写 |
| 2 | ORG | 本机构 | `org_id = 本人机构` 或 `org_id IN (网关下发集合)` |
| 3 | ORG_AND_CHILD | 本机构及下级 | `org_id IN (子机构集合)` |
| 4 | SELF | 仅本人（默认/兜底） | `user_id = 本人` |
| 5 | CUSTOM | 自定义机构 | `org_id IN (角色配置集合)` |

注意 `@JsonCreator of()` 的兜底：**未知 code 一律按 SELF（最严格）处理**。
fail-closed 不是一句口号，而是每个解析点都落实的代码。

存储侧（`user-iam/sql/V3__datascope.sql`）：
- `sys_role.data_scope`：角色上的范围类型（默认 4 仅本人）；
- `sys_role_data_scope(role_id, org_id)`：自定义范围（code=5）时的机构集合；
- `sys_org(id, parent_id, level)`：机构树（1 省级 + 6 市级 + 53 区县 = 60 个），
  「本机构及下级」靠它展开。

## 3. 全链路执行图

```mermaid
sequenceDiagram
    autonumber
    participant DB as MySQL(iam)
    participant IAM as DataScopeServiceImpl
    participant RD as Redis
    participant GW as 网关 AuthGlobalFilter
    participant F as DataScopeFilter(biz)
    participant TI as DataScopeInterceptor(biz)
    participant BDB as MySQL(biz)

    Note over IAM: 登录/刷新时
    IAM->>DB: 查用户全部角色的 data_scope<br/>+ 自定义机构 + 机构子树
    IAM->>IAM: 多角色合并(并集取最大)<br/>计算 hash 摘要
    IAM->>RD: SET perm:scope:{uid} {scope,orgs,orgId,hash} EX 1800

    Note over GW: 每个业务请求
    GW->>RD: GET perm:scope:{uid}
    GW->>GW: token.dsh != scope.hash → 权限已收回
    GW->>F: 注入 X-Scope-Code/Orgs/Hash + X-User-Id/Org
    F->>F: 解析头 → DataScopeContext(ThreadLocal)<br/>finally 必清理
    F->>TI: 进入 MyBatis 链路
    TI->>TI: SELECT 且命中受控表?
    TI->>TI: holder.toCondition("user_id","org_id")
    TI->>TI: JSqlParser 解析 → WHERE AND 追加条件
    TI->>BDB: 改写后的 SQL
    TI->>RD: (旁路)异步审计落库
```

## 4. 第一段：登录时解析（`DataScopeServiceImpl.java`）

### 4.1 多角色合并规则

一个用户可能有多个角色，每个角色各有一个 data_scope。合并规则（`DataScopeServiceImpl.java:26-31` 注释）：

```
1. 任一角色 ALL         → ALL（放行全部）
2. 存在 ORG_AND_CHILD   → ORG_AND_CHILD，可见机构 = 各角色机构并集
3. 存在 CUSTOM          → CUSTOM，可见机构 = 各角色自定义并集
4. 存在 ORG             → ORG
5. 其余                 → SELF
```

即「**可见范围取并集（最大）**」。这是政务场景的惯例：角色是能力的叠加，
人随岗走，权限跟着最大的那个角色走。
（另一种语义是「取交集（最小）」，金融场景更常见；选哪种是业务决策，
关键是代码里写死并文档化，不要含糊。）

### 4.2 解析实现（`DataScopeServiceImpl.java:42-115`）

```java
for (Map<String, Object> row : roleScopes) {
    Long roleId = toLong(row.get("roleId"));
    int scopeCode = toInt(row.get("dataScope"), DataScope.SELF.getCode());  // 默认最严
    DataScope scope = DataScope.of(scopeCode);
    switch (scope) {
        case ALL: all = true; break;
        case ORG_AND_CHILD:
            child = true;
            if (userOrgId != null) {
                List<Integer> kids = sysOrgMapper.selectChildren(userOrgId);
                if (kids != null) orgs.addAll(kids);
            }
            break;
        case CUSTOM:
            custom = true;
            orgs.addAll(dataScopeMapper.customOrgsOf(roleId));
            break;
        case ORG:
            org = true;
            if (userOrgId != null) orgs.add(userOrgId);
            break;
        default: break;   // SELF 不需要机构集合
    }
}
```

「本机构及下级」的机构子树展开（`SysOrgMapper.selectChildren`）是递归查询，
60 个机构的树规模下直接 SQL 递归（MySQL 8 支持 CTE）或应用层循环均可；
结果本可缓存到 `org:children:{orgId}`（`CacheKeys.java:62-65` 预留了 key）。

### 4.3 范围摘要 hash（`DataScopeServiceImpl.java:152-165`）

```java
private String hash(DataScope scope, Integer orgId, List<Integer> orgs) {
    String raw = scope.getCode() + "|" + orgId + "|" + (orgs == null ? "" : orgs.toString());
    // SHA-256 取前 8 字节 hex
}
```

摘要是「范围类型 + 本人机构 + 可见机构集合」的指纹。
登录时写进 token 的 `dsh` claim；网关在每请求时与 Redis 里最新的 scope hash 比对：
**管理员改了角色的数据范围（比如把某角色从「全市」收回为「本机构」），
Redis 里的 hash 立即变化，所有旧 token 下一请求即被发现**。
这解决了「数据权限收回要等 token 过期」的经典痛点。

### 4.4 缓存写读（`ScopeCacheService.java`）

登录/刷新时 `put()`：本地 Caffeine（30s）+ Redis（30min）两级。
变更时 `evict()`：删 Redis + 清本地 + `convertAndSend("perm:evict", userId)` 广播，
其它副本的 `WebStarterAutoConfiguration.permEvictListener` 收到后清各自本地缓存。

两级缓存的完整分析见 05 篇附录与 06 篇；这里只需记住：
**网关每个请求都要拿 scope 明细，每次查 IAM 库会把 IAM 打成瓶颈**（注释原文），
所以必须缓存；而「权限收回要尽快生效」决定了本地缓存只能放 30s + 主动失效广播。

## 5. 第二段：网关注入（`AuthGlobalFilter.java:74-127`）

```java
Mono<String> scopeJsonMono = redis.opsForValue().get(CacheKeys.dataScope(userId)).defaultIfEmpty("");
// ...
int scopeCode = 4;                 // 默认仅本人（fail-closed）
String scopeOrgs = "";
if (!scopeJson.isEmpty()) {
    try {
        Map<String, Object> scope = objectMapper.readValue(scopeJson, Map.class);
        scopeCode = ...; scopeOrgs = ...; scopeHash = ...;
    } catch (Exception ignore) {
        // 解析失败 → 保持 fail-closed（仅本人）
    }
}
// 范围摘要与 token 中的 dsh 一致才放行
boolean scopeChanged = tokenScopeHash != null && !tokenScopeHash.isEmpty()
        && scopeHash != null && !scopeHash.isEmpty() && !tokenScopeHash.equals(scopeHash);

ServerHttpRequest mutated = exchange.getRequest().mutate()
        .header("X-User-Id", claims.getSubject())
        .header("X-User-Name", claims.get("un", String.class))
        .header("X-Scope-Code", String.valueOf(scopeCode))
        .header("X-Scope-Orgs", scopeOrgs)
        .header("X-Scope-Hash", scopeHash == null ? "" : scopeHash)
        .header("X-User-Org", scopeOrgId == null ? "" : scopeOrgId)
        .header("X-Perm-Hash", claims.get("ph", String.class))
        .build();
```

三个关键设计：

**(1) 为什么由网关读 Redis 而不是下游服务？**
biz 服务不依赖 IAM 库，避免跨服务查库的耦合；Redis 是所有服务共享的，
网关在鉴权时本来就要读 Redis（kickAt/黑名单），scope 顺带一起读，
一次 `Mono.zip` 并行三个读，几乎零额外延迟。

**(2) 头即契约。**
`X-Scope-Code` / `X-Scope-Orgs` / `X-Scope-Hash` / `X-User-Id` / `X-User-Org` /
`X-Perm-Hash` 这组头是网关与下游的内部协议（`DataScopeFilter.java:25-30` 有完整文档注释）。
**这组头只在隔离内网有效**——客户端直接发给后端服务的同名头没有意义，
因为后端不信任未经网关的流量（NetworkPolicy 保证，见 10 篇）。

**(3) 解析失败的每一步都 fail-closed。**
scopeJson 为空 → scopeCode=4；JSON 解析异常 → scopeCode=4；
下游 `DataScope.of(null)` → SELF。四层兜底，任何一环出问题都退化为「仅本人」。

## 6. 第三段：下游装上下文（`DataScopeFilter.java`）

```java
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class DataScopeFilter extends OncePerRequestFilter {
    protected void doFilterInternal(...) {
        try {
            DataScopeHolder holder = new DataScopeHolder();
            // 逐个解析 X-User-Id / X-Scope-Code / X-User-Org / X-Scope-Hash / X-Scope-Orgs
            holder.setScope(DataScope.of(code));          // null → SELF
            holder.setPermitAll(holder.getScope() == DataScope.ALL);
            DataScopeContext.set(holder);
            MaskContext.set(policies);                    // 字段级策略,见 04 篇
            chain.doFilter(request, response);
        } finally {
            DataScopeContext.clear();                     // 线程池复用，必须清理
            MaskContext.clear();
        }
    }
}
```

`Order(HIGHEST_PRECEDENCE + 20)`：比业务过滤器早，比真正的基础设施（编码、日志）晚。
`OncePerRequestFilter` 保证同一请求（含 forward/include）只执行一次。

## 7. 第四段：SQL 改写（核心）

### 7.1 拦截点选择（`DataScopeInterceptor.java:29`）

```java
@Intercepts(@Signature(type = StatementHandler.class, method = "prepare",
        args = {Connection.class, Integer.class}))
```

MyBatis 插件可拦截四个对象：Executor / StatementHandler / ParameterHandler / ResultSetHandler。
选 `StatementHandler.prepare` 的原因：
- 此时 SQL 已完成参数占位（`#{}` → `?`），得到的是纯 SQL 文本，改写安全；
- 此时还没创建 JDBC Statement，改写后照常 prepare，参数映射不受影响；
- Executor 层拦截要处理缓存/嵌套查询等更多分支，StatementHandler 更聚焦。

改写手段是 MyBatis 官方推荐的 `MetaObject` 反射：
`SystemMetaObject.forObject(handler)` → 取 `boundSql` → `setValue("sql", rewritten)`。

### 7.2 受控表判定：词边界正则（`DataScopeInterceptor.java:162-188`）

```java
StringBuilder sb = new StringBuilder("(?<![\\w])(");
// ... 把受控表名 Pattern.quote 后 OR 起来
sb.append(")(?![\\w])");
controlledPattern = Pattern.compile(sb.toString());
```

**为什么不用 `contains`？** 注释里记录了实测踩坑：
受控表 `biz_order` 会误命中 `biz_order_stat` / `biz_order_detail`——
这两张表没有 `user_id`/`org_id` 列（detail 表只有 order_id+detail），
给它们追加 `org_id = ?` 条件直接 500。
词边界正则 `(?<!\w)biz_order(?!\w)` 精确匹配表名单词。

受控表可配置：`user.datascope.controlled-tables:biz_order,opt_log`。

### 7.3 条件生成（`DataScopeHolder.toCondition`，`DataScopeHolder.java:38-56`）

```java
public String toCondition(String userColumn, String orgColumn) {
    if (permitAll || scope == DataScope.ALL) return null;      // 不改写
    switch (scope) {
        case ORG:
            if (orgs != null && !orgs.isEmpty()) return orgColumn + " IN (" + join(orgs) + ")";
            return orgColumn + " = " + (orgId == null ? "-1" : orgId);
        case ORG_AND_CHILD:
        case CUSTOM:
            return orgColumn + " IN (" + join(orgs) + ")";
        case SELF:
        default:
            return userColumn + " = " + userId;
    }
}
```

两个防御细节：
- `join()` 对空集合返回 `"-1"`——`org_id IN (-1)` 永不命中，而不是拼出 `IN ()` 语法错误；
- `orgId == null` 时用 `"-1"`——同样永不命中。
**空集合的语义是「什么都看不到」，不是「看到全部」**——又是 fail-closed。

列名参数化（`userColumn`/`orgColumn`）意味着同一套逻辑可用于
用户维度的表（user_id 过滤）和机构维度的表（org_id 过滤）。

### 7.4 JSqlParser 改写（`ScopeSqlRewriter.java`）

```java
public static String appendCondition(String sql, String condition) {
    // ...
    Statement stmt = CCJSqlParserUtil.parse(sql);
    if (body instanceof SetOperationList) {
        // UNION / UNION ALL：逐个 SELECT 处理（数据权限不能只管一半）
        for (...) { if (!appendToPlain((PlainSelect) part, condition)) return sql; }
        return select.toString();
    }
    // PlainSelect：已有 WHERE → AND 追加（括号包裹），无 WHERE → 新建
}

private static boolean appendToPlain(PlainSelect plain, String condition) throws Exception {
    Expression cond = CCJSqlParserUtil.parseCondExpression(condition);
    Expression existing = plain.getWhere();
    if (existing == null) {
        plain.setWhere(cond);
    } else {
        plain.setWhere(new AndExpression(new Parenthesis(existing), cond));
    }
    return true;
}
```

**为什么用 JSqlParser 而不是字符串拼接？**（注释记录的实测踩坑）

```sql
-- 原 SQL
SELECT l.* FROM opt_log l JOIN (...) t ON l.id = t.id
-- 字符串找 "WHERE" 或拼在末尾 → 插到 JOIN 之前或 ON 之后 → 语法错误
```

SQL 的词法结构远比「找 WHERE 关键字」复杂：JOIN 派生表、子查询、UNION、
别名、注释、字符串字面量里的 "where"……只有真正的解析器能正确处理。

**`Parenthesis` 包裹已有条件的必要性：**
原条件是 `a = 1 OR b = 2` 时，直接 `AND` 追加得到 `a = 1 OR b = 2 AND org_id = 3`，
AND 优先级高于 OR，语义变成 `a=1 OR (b=2 AND org_id=3)`——越权！
包括号后 `(a = 1 OR b = 2) AND org_id = 3`，语义正确。

**UNION 必须逐支处理：**
`SELECT ... UNION ALL SELECT ...` 只给外层加条件管不住每一支；
逐支改写，任何一支不是 PlainSelect 就整体放弃（返回原 SQL）。

**解析失败 → 不改写：**
「宁可不过滤，也不要生成非法 SQL 把接口打成 500」（注释原文）。
注意这里与 fail-closed 看似矛盾，实际是分层：解析失败意味着 SQL 形态超出预期，
此时放行但打 warn 日志；而「无上下文」是常态场景（内部任务），按 SELF 处理。
一个是「能力边界」，一个是「安全默认值」，不冲突。

### 7.5 改写效果实例

```sql
-- 原 SQL（案例1 待办列表）
SELECT * FROM biz_order WHERE org_id = 12 AND status = 0 ORDER BY created_at DESC LIMIT 0, 20

-- 用户是「本机构及下级」(orgs=[2,8,9,10]) → 改写后
SELECT * FROM biz_order WHERE (org_id = 12 AND status = 0) AND org_id IN (2, 8, 9, 10)
ORDER BY created_at DESC LIMIT 0, 20

-- 用户是「仅本人」(userId=33) → 改写后
SELECT * FROM biz_order WHERE (org_id = 12 AND status = 0) AND user_id = 33
ORDER BY created_at DESC LIMIT 0, 20

-- 无上下文（内部任务）→ SELF + user_id=null →
... AND user_id = null   -- 永不命中，什么都查不到
```

## 8. 设计原理深挖

### 8.1 「拦截器改写」与「功能权限」的纵深关系

```mermaid
flowchart LR
    R[请求] --> P1{@RequiresPerm<br/>能不能调?}
    P1 -->|否| E1[10007]
    P1 -->|是| P2{DataScopeInterceptor<br/>能看哪些行?}
    P2 -->|SQL 改写| DB[(MySQL)]
    P2 --> M{MaskModule<br/>能看哪些字段?}
    M -->|序列化脱敏| Resp[响应]
    DB --> M
```

功能权限是「门」，数据权限是「房间里的抽屉」。
即使功能权限判定有漏洞（某个接口忘了加注解），行级改写仍然限制数据暴露面——纵深防御。

### 8.2 性能影响评估

改写追加的条件全部是**等值/IN 查询且命中索引前缀**（`org_id`/`user_id` 是
受控表的索引首列，见 08 篇案例 1 的联合索引 `idx_org_status_time`）。
JSqlParser 解析的开销在毫秒级（小 SQL），且只在命中受控表时发生。
审计埋点（`costMs`）持续观测改写耗时。

### 8.3 变更生效时延分析

```
管理员改角色 data_scope
  → iam 更新 DB + scopeCacheService.evict(userId)
  → 删 Redis perm:scope + mask:field
  → Pub/Sub 广播 perm:evict → 各副本清本地 Caffeine
  → 该用户下一请求：网关读 Redis miss → 回源重算 → 新 scope 生效
  → 且 token.dsh != 新 hash → 前端被引导刷新 token
```

最坏时延 = 本地缓存 TTL（30s），通常时延 = 一次广播（毫秒级）。

## 9. 踩坑记录

1. **contains 误判受控表** → 词边界正则（7.2）；
2. **字符串拼 WHERE 在 JOIN 派生表上生成非法 SQL** → JSqlParser（7.4）；
3. **`a OR b AND c` 优先级越权** → Parenthesis 包裹（7.4）；
4. **`IN ()` 空集合语法错** → 空集合归一为 `-1`（7.3）；
5. **ThreadLocal 不清理 → 请求间数据范围串号** → finally clear（第 6 节）；
6. **审计注入的循环依赖** → ObjectProvider 运行时解析（见 06 篇）。

## 10. 验证方式

```bash
bash tests/smoke.sh     # 6 项数据权限断言：
                          # admin(ALL) 看到全部工单；
                          # operator(SELF) 只能看自己；
                          # 自定义范围角色只能看到配置的机构；
                          # scope 收回后旧 token 立即受限 …
```

## 11. 小结

行级数据权限的本质是「**把权限语义翻译成 SQL 谓词**」。
本项目的实现路径——登录时解析（贵操作一次做）→ Redis 共享（服务间解耦）→
网关注入头（请求级携带）→ ThreadLocal 传递（框架内透明）→
JSqlParser 改写（SQL 层统一收口）——每一步都有明确的职责边界和 fail-closed 兜底，
新增的受控表查询接口**零成本**获得数据权限保护。
