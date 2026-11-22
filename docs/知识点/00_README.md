# 个人实习项目 · 技术深度分析系列

> 本文档集对 `user` 单仓三微服务工程做逐技术点的深度剖析。
> 每篇文档聚焦一个技术点，既讲「执行链路」（请求从浏览器到数据库的完整路径），
> 也讲「设计原理」（为什么这么做、踩过什么坑、取舍是什么），并配 mermaid 流程图。
> 所有代码事实均来自仓库源码实测阅读，引用格式为 `路径:行号`。

## 项目一句话概括

还原 2023.03–2023.06 研发实习期的两块核心工作，整合为**单仓三微服务**：

- **user-gateway**（8080）：Spring Cloud Gateway，统一鉴权、限流、熔断降级、数据权限上下文注入；
- **user-iam**（8081）：用户中心（auth + user 合并），JWT 双 Token、RBAC、数据权限范围解析；
- **user-biz**（8090）：业务工单，MySQL 优化实战 8 案例 before/after 双实现并存。

配套：`platform/` 工程基座（common / web-starter / db-starter）、Vue 3 管理端、
Docker Compose 一键起全栈、K8s 清单（多副本/探针/HPA/PDB/NetworkPolicy）。

技术栈基线（`pom.xml:22-35`）：

| 维度 | 版本 |
| --- | --- |
| JDK | 1.8（`maven.compiler.release=8`） |
| Spring Boot | 2.7.18 |
| Spring Cloud | 2021.0.8 |
| Spring Cloud Alibaba | 2021.0.6.0（Nacos 发现，默认关闭） |
| MyBatis-Plus | 3.5.3.1 |
| JJWT | 0.11.5 |
| Hutool | 5.8.22 |
| 前端 | Vue 3 + Vite + Pinia + Vue Router + Element Plus + axios |

## 总体架构

```mermaid
flowchart TB
    subgraph 客户端
        B[浏览器<br/>Vue3 管理端 :5174/:80]
    end
    subgraph 接入层
        GW[user-gateway :8080<br/>限流 → 鉴权 → 熔断<br/>注入 X-Scope-* 头]
    end
    subgraph 服务层
        IAM[user-iam :8081<br/>认证 / RBAC / 数据权限解析]
        BIZ[user-biz :8090<br/>工单 / MySQL 优化演示]
    end
    subgraph 中间件
        R[(Redis :6380<br/>token / scope / 限流桶 / 权限缓存)]
        M1[(MySQL :3307<br/>user_iam 库)]
        M2[(MySQL :3308<br/>user_opt 库)]
    end
    B -->|/api/**| GW
    GW -->|/api/auth/**, /api/users/** ...| IAM
    GW -->|/api/biz/** StripPrefix=2| BIZ
    IAM --> R
    IAM --> M1
    GW -->|读 scope/kickAt/黑名单/限流桶| R
    BIZ --> M1
    BIZ -->|分片开启时| M2
```

## 一次登录后请求的全链路鸟瞰

```mermaid
sequenceDiagram
    autonumber
    participant FE as 前端(axios)
    participant GW as 网关
    participant RD as Redis
    participant IAM as user-iam
    participant BIZ as user-biz
    participant DB as MySQL

    FE->>GW: POST /api/auth/login (验证码+口令)
    GW->>RD: 令牌桶限流 (rate:ip:path)
    GW->>IAM: 转发
    IAM->>RD: 验证码一次性消费 (GETDEL)
    IAM->>DB: 查用户 / 角色 / 权限 / 数据范围
    IAM->>RD: 写 scope 明细 + 签发 refresh jti
    IAM-->>FE: access(2h) + refresh(7d)

    FE->>GW: GET /api/biz/after/order/page (Bearer)
    GW->>RD: kickAt + jti 黑名单 + scope JSON (并行 zip)
    GW->>BIZ: 注入 X-User-Id / X-Scope-Code / X-Scope-Orgs / X-Scope-Hash
    BIZ->>BIZ: DataScopeFilter 解析头 → ThreadLocal
    BIZ->>DB: DataScopeInterceptor 改写 SQL (追加 org_id/user_id 条件)
    BIZ->>BIZ: AuditLogService 异步落审计
    BIZ-->>FE: Result{code:0,data}
```

## 文档索引

| 序号 | 文档 | 技术点 | 核心类/文件 |
| --- | --- | --- | --- |
| 01 | [JWT 双 Token 认证与会话安全](01_JWT双Token认证与会话安全.md) | 登录链路、验证码一次性、失败锁定、refresh 旋转、kickAt/jti 踢下线 | `AuthServiceImpl` / `TokenStore` / `JwtUtils` |
| 02 | [RBAC 功能权限体系](02_RBAC功能权限体系.md) | 三级模型、@RequiresPerm 切面、ph 权限摘要失效 | `PermAspect` / `PermCacheService` |
| 03 | [数据权限：行级 SQL 改写全链路](03_数据权限_行级SQL改写全链路.md) | scope 解析 → Redis → 网关注入 → JSqlParser 改写、fail-closed | `DataScopeServiceImpl` / `AuthGlobalFilter` / `DataScopeInterceptor` / `ScopeSqlRewriter` |
| 04 | [字段级脱敏：Jackson 序列化期策略](04_字段级脱敏_Jackson序列化期策略.md) | @MaskField + MaskModule + sys_field_permission、缓存回源 | `MaskModule` / `MaskUtil` / `ScopeCacheService` |
| 05 | [网关：鉴权、限流与熔断降级](05_网关_鉴权限流与熔断降级.md) | Lua 令牌桶、自研熔断器状态机、Reactor 陷阱 | `RateLimitFilter` / `SimpleCircuitBreaker` / `CircuitBreakerFilter` |
| 06 | [数据访问审计：异步旁路落库](06_数据访问审计_异步旁路落库.md) | 拦截器钩子、有界线程池 + DiscardPolicy、循环依赖解法 | `DataScopeAuditSink` / `AuditLogService` / `BizAsyncConfig` |
| 07 | [分库分表：自研轻量分片路由](07_分库分表_自研轻量分片路由.md) | org_id %2 定库 %4 定表、fail-fast、与数据权限同维度 | `ShardingRouter` / `ShardingTableInterceptor` / `ShardingRoutingDataSource` |
| 08 | [MySQL 优化实战：8 案例全解](08_MySQL优化实战_8案例全解.md) | 联合索引/覆盖索引/深分页/隐式转换/OR 拆分/N+1/汇总表/垂直拆分 | `OrderMapperBefore` / `OrderMapperAfter` / `check_plans.sh` |
| 09 | [前端权限体系：Vue 3 工程](09_前端权限体系_Vue3工程.md) | 动态路由、v-perm 按钮级、axios 401 并发刷新去重 | `router/index.js` / `directives/perm.js` / `utils/request.js` |
| 10 | [部署与运维：Docker 与 K8s](10_部署运维_Docker与K8s.md) | Compose 编排、滚动更新、探针、HPA、NetworkPolicy、优雅停机 | `docker-compose.yml` / `deploy/k8s/base/*.yaml` |

## 贯穿全项目的六条设计纪律

读代码时会发现一些注释反复出现，它们是这个项目的「宪法」，各篇文档会反复引用：

### 纪律一：默认安全（fail-closed）

凡是「拿不到上下文」的场景，一律按最严格口径处理，而不是放行：

- 数据范围未知 → 按「仅本人」处理（`DataScopeInterceptor.rewrite()`，holder=null 时构造 SELF）；
- `DataScope.of(null)` → 返回 SELF（`DataScope.java:44-55`）；
- 网关解析 scope JSON 失败 → scopeCode 保持 4（仅本人）（`AuthGlobalFilter.java:84`）；
- 下游服务缺失 X-User-Id 头 → 直接 401，即使绕过网关直连也拿不到身份（`UserContextFilter.java:43-50`）。

### 纪律二：越权宁可报错，不可放行

- 分片查询缺 org_id 条件 → 直接抛异常拒绝执行，而不是广播查所有分片（`ShardingTableInterceptor.java:74-78`）；
- 权限被收回 → 旧 token 通过 ph/dsh 摘要比对立即失效（02、03 篇详述）。

### 纪律三：旁路绝不影响主路

- 审计写失败一律吞异常并计数（`AuditLogService.java:53-56`）；
- 审计线程池队列满时 DiscardPolicy 丢弃，不阻塞业务线程（`BizAsyncConfig.java:30`）；
- 缓存读写失败降级为回源/放行，只打 warn 日志（`ScopeCacheService.java:56-58`）。

### 纪律四：变更要能即时生效

- 权限缓存：Redis 30min TTL + 变更主动 DEL + Pub/Sub 广播清各副本本地缓存；
- token 内嵌 ph（权限摘要）/dsh（数据范围摘要），服务端重算比对，不一致即要求换新 token；
- 本地 Caffeine 缓存只放 30s——这是最终一致性的下限。

### 纪律五：并发正确性靠原子操作，不靠锁

- 验证码一次性：Redis `GETDEL` 原子消费（`CaptchaServiceImpl.java:42`）；
- refresh 旋转：`GETDEL` 保证并发只有一个请求能换到新令牌（`TokenStore.java:39-47`）；
- 登录失败计数：`INCR` + 仅首次失败设 TTL（`LoginFailLock.java:35-40`）；
- 注册防重：不靠「先查后插」，靠 uk_username 唯一索引兜底转 10001（`AuthServiceImpl.java:64-85`）；
- 状态流转：CAS UPDATE（`updateStatusCas`），防并发重复流转。

### 纪律六：技术细节不出现在响应里

- 全局异常出口只回业务码，SQL、堆栈、类名只进日志（`GlobalExceptionHandler.java`）；
- 用户不存在与密码错误返回同一文案「用户名或密码错误」，防账号枚举（`AuthServiceImpl.java:96-103`）。

## 错误码总表（`ResultCode.java`）

| 码 | 含义 | HTTP |
| --- | --- | --- |
| 0 | ok | 200 |
| 10001 | 用户名已存在 | 409 |
| 10002 | 用户名或密码错误 | 401 |
| 10003 | 验证码错误或已过期 | 401 |
| 10004 | 账号已被禁用 | 403 |
| 10005 | 登录失败次数过多，15 分钟后再试 | 429 |
| 10006 | 刷新令牌无效或已过期 | 401 |
| 10007 | 无访问权限 | 403 |
| 10008 | 未登录或登录已过期 | 401 |
| 10009 | 参数校验失败 | 400 |
| 10010 | 该会话已被踢下线 | 401 |
| 10011 | 权限已变更，请重新登录 | 401 |
| 10503 | 服务繁忙（熔断） | 503 |
| 20001 | 分页参数非法 | 400 |
| 90001 | 系统内部错误 | 500 |

## Redis Key 全景（`CacheKeys.java`，命名规范 `<域>:<对象>:<标识>`）

| Key 模式 | 内容 | TTL | 谁写 | 谁读 |
| --- | --- | --- | --- | --- |
| `token:refresh:{jti}` | jti → userId | 7d | iam 签发 | iam 刷新 |
| `token:user:{userId}` | 用户全部 refresh jti 集合 | 7d | iam 签发 | iam 踢下线 |
| `token:kick:{userId}` | 踢下线时间戳(ms) | ≥2h | iam | 网关 |
| `token:blacklist:{jti}` | 单设备登出黑名单 | access 剩余期 | iam 登出 | 网关 |
| `captcha:{uuid}` | 图形验证码答案 | 5min | iam | iam 校验 |
| `login:fail:{username}` | 失败计数 | 15min | iam | iam |
| `perm:user:{userId}` | Set 权限码 | 30min | iam 回源回填 | iam 切面 |
| `perm:scope:{userId}` | scope 明细 JSON | 30min | iam 登录/刷新 | 网关每请求 |
| `mask:field:{userId}` | 表.列 → 脱敏类型 | 30min | iam 回源回填 | iam 过滤器 |
| `org:children:{orgId}` | 子机构 id 列表 | - | iam | iam scope 解析 |
| `rate:{ip}:{path}` | 令牌桶 hash | 60s | 网关 Lua | 网关 Lua |
| `perm:evict` | Pub/Sub 失效频道 | - | iam 变更 | 各副本订阅 |

## 模块间依赖关系

```mermaid
flowchart LR
    subgraph platform 基座
        C[common<br/>Result/异常/JWT/数据权限/脱敏/TokenStore]
        W[web-starter<br/>DataScopeFilter/两级缓存/PubSub]
        D[db-starter<br/>分片路由]
    end
    GW[user-gateway] --> C
    IAM[user-iam] --> C
    IAM --> W
    BIZ[user-biz] --> C
    BIZ --> W
    BIZ --> D
    W --> C
    D --> C
```

注意网关只依赖 common（需要 `JwtUtils` 验签和 `CacheKeys`），不依赖 web-starter/db-starter——
它是 WebFlux 应用，不能用 Servlet 体系的过滤器。

## 验证体系一览

```bash
bash tests/smoke.sh                # IAM 集成冒烟 18/18（含 6 项数据权限断言）
bash user-biz/scripts/smoke-biz.sh            # biz 接口冒烟 18/18
bash user-biz/sql/verify/check_plans.sh   # EXPLAIN 断言 9/9（正向+反向）
bash tests/verify-audit.sh         # 审计异步留痕
bash user-gateway/scripts/verify-circuit-breaker.sh  # 连续失败 → 503
mvn -pl user-biz -am test            # 一致性回归 5/5 + 分片路由 2/2
bash tests/verify-k8s.sh --dry-run # K8s 清单语法校验
```

这套验证体系的设计思想值得单独强调：**优化效果不靠嘴说，靠 EXPLAIN 断言脚本**；
**before/after 并存双跑**，一致性回归保证「优化不改结果」；详见第 08 篇。

## 关键配置项总表

| 配置 | 位置 | 默认值 | 作用 |
| --- | --- | --- | --- |
| `jwt.secret` | 各服务 yml / env | 无（强制注入） | HS256 密钥，<32 字节拒绝启动 |
| `jwt.access-ttl` | 同上 | 7200 | access token 有效期（秒） |
| `user.login.max-fail` | iam | 5 | 登录失败锁定阈值 |
| `user.login.lock-seconds` | iam | 900 | 锁定时长（秒） |
| `user.captcha.ttl` | iam | 300 | 验证码有效期（秒） |
| `user.datascope.enabled` | biz | true | 行级数据权限总开关 |
| `user.datascope.fail-closed` | biz | true | 无上下文按仅本人处理 |
| `user.datascope.controlled-tables` | biz | biz_order,opt_log | 受控表清单 |
| `user.sharding.enabled` | biz | false | 分库分表开关（默认关） |
| `user.circuit-breaker.enabled` | gateway | true | 熔断总开关 |
| `user.circuit-breaker.default-failure-threshold` | gateway | 10 | 连续失败开闸阈值 |
| `user.circuit-breaker.default-open-window-millis` | gateway | 10000 | OPEN 冷却（毫秒） |
| `user.cache.local-ttl-seconds` | iam | 30 | Caffeine 本地缓存 TTL |
| `NACOS_ENABLED` | env | false | 服务发现开关 |
| `CIRCUIT_BREAKER_ENABLED` | env | true | 熔断环境级开关 |

## 端口与数据存储布局

| 组件 | 宿主机端口 | 库/用途 |
| --- | --- | --- |
| frontend (nginx) | 80 | 静态资源 + /api 反代 |
| user-gateway | 8080 | 统一入口 |
| user-iam | 8081 | 用户中心 |
| user-biz | 8090 | 工单 + 优化演示 |
| mysql | 3307 | user_iam（用户/角色/权限/机构/数据权限） |
| mysql-biz | 3308 | user_opt（工单/日志/汇总/审计）+ 分片库 user_biz_0/1 |
| redis | 6380 | token/scope/限流桶/权限缓存/PubSub |
| nacos | 8848 | 可选，默认关闭 |

演示账号：`admin / Admin@123`（ALL 数据范围）、`operator / Admin@123`（只读 + 字段脱敏演示）。

## 仓库目录全景

```text
user/
├── pom.xml                     # 父 POM：JDK8 / SB2.7.18 / SC2021.0.8 / MP3.5.3.1
├── docker-compose.yml          # 一键全栈（中间件 + 三服务 + 前端）
├── platform/
│   ├── common/                 # Result/异常/JWT/TokenStore/数据权限/脱敏/CacheKeys
│   ├── web-starter/            # DataScopeFilter + Caffeine + Pub/Sub 失效订阅
│   └── db-starter/             # 分片路由三件套 + 路由测试
├── user-gateway/               # 3 个全局过滤器 + 熔断器 + 异常出口
├── user-iam/                   # auth(认证) + user(管理) + datascope(范围解析)
├── user-biz/                   # opt(before/after 8案例) + audit(审计) + config(分片)
├── frontend/                   # Vue3 + Pinia + Router + ElementPlus
├── user-iam/sql/               # V1 建表 / V2 种子 / V3 数据权限
├── user-biz/sql/
│   ├── ddl/                    # V1 基线 / V2 案例索引 / V3 造数 / V4 审计
│   ├── sharding/               # 00 建分片 / 01 迁移 + 校验
│   └── verify/                 # check_plans.sh EXPLAIN 断言
├── user-biz/scripts/           # biz 接口冒烟
├── user-gateway/scripts/       # 熔断降级验证
├── deploy/
│   ├── docker/                 # 三个服务 Dockerfile
│   └── k8s/base/               # Deployment/Service/Ingress/HPA/NetworkPolicy
├── tests/                      # 整体测试：smoke / verify-audit / verify-k8s / jmeter / 压测汇总工具
├── scripts/                    # restart-services 三服务重启
└── docs/                       # 知识点/（本系列）+ analysis/（现状分析）+ interview/（面试题库）
```

## 三服务的依赖矩阵

| 依赖方 → 被依赖方 | common | web-starter | db-starter | Redis | MySQL |
| --- | --- | --- | --- | --- | --- |
| user-gateway | ✔（JwtUtils/CacheKeys/Result） | ✘（WebFlux 不兼容 Servlet） | ✘ | ✔（Reactive） | ✘ |
| user-iam | ✔ | ✔ | ✘ | ✔ | ✔ iam 库 |
| user-biz | ✔ | ✔ | ✔（开关式） | ✔（缓存/PubSub） | ✔ biz 库 |

网关不连 MySQL——这是有意的：网关的每一跳都是 Redis（ms 级），
不引入 JDBC 连接池这个故障面。iam 不依赖 db-starter：iam 库不分片。

## 一次完整读请求的技术点热力图

```text
GET /api/biz/after/order/page?orgId=12&status=0  (Bearer access)
│
├─ 网关 RateLimitFilter      ← 限流（仅登录类接口，本请求直通）      [05]
├─ 网关 AuthGlobalFilter     ← JWT 验签/kickAt/黑名单/scope 注入     [01][03][05]
├─ 网关 CircuitBreakerFilter ← 熔断状态检查 + 结果记账               [05]
├─ biz DataScopeFilter       ← 解析 X-Scope-* → ThreadLocal          [03]
├─ biz DataScopeInterceptor  ← JSqlParser 改写 SQL + 触发审计        [03][06]
├─ biz ShardingTableInterceptor ← （开关开启时）改写物理表名          [07]
├─ biz ShardingRoutingDataSource ← （开关开启时）选物理库             [07]
├─ MySQL                     ← idx_org_status_time 命中              [08]
└─ Jackson MaskModule        ← @MaskField 字段按策略脱敏             [04]
```

一个请求穿过 9 个技术点——这是本项目「系统集成密度」的直观体现。

## 常见面试问题的文档导航

| 问题 | 看哪篇 |
| --- | --- |
| 怎么做登录安全/防爆破？ | 01、05 |
| JWT 怎么踢人下线？ | 01 §4.6 |
| 权限变更怎么即时生效？ | 02 §4.4、03 §4.3 |
| 数据权限怎么落地？ | 03 全篇 |
| 行级和字段级权限区别？ | 03 vs 04 |
| 脱敏为什么不能在前端做？ | 04 §5.4 |
| 熔断器原理？ | 05 §5 |
| 令牌桶和漏桶区别？ | 05 §3.2 |
| 异步任务怎么不拖垮业务？ | 06 §3.5 |
| 分库分表怎么选分片键？ | 07 §6.1 |
| 深分页怎么优化？ | 08 §3 |
| 索引失效有哪些情况？ | 08 §4 |
| N+1 怎么解决？ | 08 §6 |
| 前后端 token 刷新怎么无感？ | 09 §5.3 |
| K8s 滚动更新怎么零中断？ | 10 §5 |

## 阅读建议

- 想了解「认证安全怎么做」→ 01、05；
- 想了解「数据权限怎么落到 SQL」→ 03、04、06；
- 想准备「MySQL 优化」面试素材 → 08；
- 想了解「分布式存储设计取舍」→ 07；
- 想了解「高并发保障」→ 05、06、10；
- 想了解「前后端权限闭环」→ 02、09。

每篇文档结构统一：**技术点定位 → 核心概念 → 执行链路（含 mermaid）→ 源码逐段解析 → 设计原理与取舍 → 踩坑记录 → 验证方式 → 小结**。

## 演进史（从实习项目到本仓库）

```mermaid
timeline
    title 项目演进
    2023.03-06 实习期 : auth-service + user-service 两个服务 : 业务工单 CRUD : MySQL 优化实战
    整合 v1 : 合并为单仓 : 补齐测试与文档
    整合 v2 当前 : auth+user 合并为 user-iam : 新增数据权限(行级+字段级) : 网关熔断/限流 : 审计 : 分库分表 : K8s
```

三个关键的合并/新增决策：

1. **auth-service 与 user-service 合并为 user-iam**：实习期拆成两个服务是按
   「一个服务一个库」的教科书做法；实际运行中两者共享同一张 sys_user 表、
   互相 RPC 调用频繁，合并后少了跨服务调用、少了分布式一致性问题。
   教训：**微服务拆分的粒度应该按「变更频率与团队边界」，不是按「名词」**。
2. **数据权限从零到一**：实习期只有功能权限；政务场景的真实诉求（省/市/区县
   分级可见）驱动了行级 + 字段级两套机制，成为本仓库技术密度最高的部分。
3. **MySQL 优化从「报告」变「可运行对照实验」**：8 个案例的 before 代码原样保留，
   任何人 clone 下来都能复现「优化前多慢、优化后多快」。

## 术语表

| 术语 | 含义 |
| --- | --- |
| scope / 数据范围 | 用户可见数据的行级边界（ALL/ORG/ORG_AND_CHILD/SELF/CUSTOM） |
| ph / permHash | 权限集摘要，token 内嵌，变更即失效 |
| dsh / scopeHash | 数据范围摘要，同上 |
| kickAt | 踢下线时间戳，iat 早于它即作废 |
| jti | JWT 唯一 id，用于单设备黑名单 |
| fail-closed | 拿不到上下文按最严格口径处理 |
| fail-fast | 发现危险操作（跨分片扫描）直接报错 |
| 受控表 | 被数据权限拦截器管控的表（biz_order/opt_log） |
| 旋转（rotation） | refresh token 用一次即作废换新 |
| 两级缓存 | Caffeine 本地（30s）+ Redis 集群（30min）+ Pub/Sub 失效广播 |
| 旁路 | 审计/日志等不阻塞主流程的子系统 |
| 覆盖索引 | 查询列 ⊆ 索引列，EXPLAIN 出现 Using index |
| 延迟关联 | 子查询覆盖索引取主键，外层按主键回表 |
| 游标分页 | 用上一页末行 id 代替 offset |
| CAS | 带前置条件的 UPDATE，影响行数 0 即冲突 |

## 文档维护约定

- 本系列文档描述的是**写作时点的代码事实**；代码演进后应同步更新对应篇章；
- 每篇的「验证方式」一节给出可执行命令，文档与验证脚本同等维护；
- 引用代码格式 `文件名:行号`，行号漂移时应以内容搜索修正；
- 实测数字（如 62.6% 平均提升）以 08 篇的实测记录与 `user-biz/sql/verify/check_plans.sh`
  断言为准，本系列只引用不另测。

## 如何亲手验证本系列的所有结论

```bash
# 1. 起中间件 + 三服务（约 2 分钟）
docker compose up -d mysql mysql-biz redis
mvn clean package -DskipTests
bash scripts/restart-services.sh

# 2. 跑全部验证脚本（对应各篇的「验证方式」节）
bash tests/smoke.sh && bash user-biz/scripts/smoke-biz.sh
bash user-biz/sql/verify/check_plans.sh
bash tests/verify-audit.sh
bash user-gateway/scripts/verify-circuit-breaker.sh

# 3. 打开演示页看 8 案例实测对比
open http://localhost:8090/
```

所有文档结论都有可执行的证据链。如果某个结论与实测不符——
以实测为准，并修正文档。这是本系列的第一纪律。
