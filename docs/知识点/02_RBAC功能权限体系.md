# 02 · RBAC 功能权限体系

> 技术点：角色/权限三级模型 + `@RequiresPerm` 接口级注解切面 + 权限缓存与「权限变更即时失效」机制。
> 核心源码：`user-iam/annotation/RequiresPerm.java`、`user-iam/aspect/PermAspect.java`、
> `user-iam/user/service/PermCacheService.java`、`user-iam/user/filter/UserContextFilter.java`、
> `platform/common/context/UserContext.java`。

## 1. 技术点定位

权限分两个正交维度（`DataScope.java:9-11` 的注释说得很清楚）：

- **功能权限（本篇）**：回答「能不能调这个接口」——RBAC 模型 + 注解切面；
- **数据权限（03、04 篇）**：回答「能看到哪些行、哪些字段」——SQL 改写 + 脱敏。

两者必须同时通过：接口层由 `@RequiresPerm` 把关，数据层由 SQL 改写把关。
一个有「工单查看」权限但数据范围是「仅本人」的用户，只能看自己的工单。

## 2. RBAC 数据模型

经典的五表三级模型（`user-iam/sql/V1__init.sql` + 实体类）：

```mermaid
erDiagram
    sys_user ||--o{ sys_user_role : "拥有"
    sys_role ||--o{ sys_user_role : "被赋予"
    sys_role ||--o{ sys_role_permission : "绑定"
    sys_permission ||--o{ sys_role_permission : "被绑定"
    sys_user {
        bigint id PK
        varchar username UK
        varchar password "BCrypt散列"
        int org_id "所属机构(数据权限用)"
        tinyint status "0禁用 1正常"
    }
    sys_role {
        bigint id PK
        varchar role_code UK "如 ROLE_ADMIN"
        tinyint data_scope "1全部 2本机构 3及下级 4仅本人 5自定义"
    }
    sys_permission {
        bigint id PK
        varchar perm_code UK "如 user:manage"
        varchar perm_name
    }
    sys_user_role {
        bigint user_id FK
        bigint role_id FK
    }
    sys_role_permission {
        bigint role_id FK
        bigint perm_id FK
    }
```

权限码约定：`资源:动作` 格式，如 `user:read`、`user:manage`、`role:manage`。
权限码是**稳定的接口契约**，权限的 id、名字可以改，码不变——
代码里 `@RequiresPerm("user:manage")` 引用的是码。

## 3. 权限判定执行链路

```mermaid
sequenceDiagram
    autonumber
    participant GW as 网关
    participant F as UserContextFilter
    participant A as PermAspect
    participant C as PermCacheService
    participant RD as Redis
    participant DB as MySQL
    participant CTL as Controller

    GW->>F: X-User-Id + X-Perm-Hash (token 内 ph)
    F->>F: 无 X-User-Id → 401 (绕过网关也拿不到身份)
    F->>F: UserContext.set(userId, permHash)
    F->>CTL: 进入 MVC 链路
    CTL->>A: @RequiresPerm("user:manage") 拦截
    A->>A: UserContext.get() == null → 10008
    A->>C: permHashOf(userId)
    C->>RD: SMEMBERS perm:user:{uid}
    alt 缓存 miss
        C->>DB: 三表关联查权限码
        C->>RD: SADD 回填, EX 30min
    end
    C-->>A: md5(排序后权限码)
    A->>A: token.ph != 当前ph → 10011 权限已变更
    A->>C: permsOf(userId).contains("user:manage")
    alt 无权限
        A-->>FE: 10007 无访问权限
    else 有权限
        A->>CTL: proceed()
    end
```

## 4. 源码逐段解析

### 4.1 注解定义（`RequiresPerm.java`）

```java
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequiresPerm {
    String value();   // 权限码，如 "user:manage"
}
```

极简设计：一个注解一个权限码。用法示例（`UserController.java`）：

```java
@RequiresPerm("user:manage")
@PostMapping
public Result<Long> create(@RequestBody @Valid UserCreateDTO dto) { ... }
```

### 4.2 切面实现（`PermAspect.java`）

```java
@Around("@annotation(perm)")
public Object check(ProceedingJoinPoint pjp, RequiresPerm perm) throws Throwable {
    Long userId = UserContext.get();
    if (userId == null) {
        throw new BizException(ResultCode.UNAUTHORIZED);
    }
    String tokenPh = UserContext.getPermHash();
    if (tokenPh != null && !tokenPh.isEmpty()
            && !permCacheService.permHashOf(userId).equals(tokenPh)) {
        throw new BizException(ResultCode.PERM_CHANGED);
    }
    if (!permCacheService.permsOf(userId).contains(perm.value())) {
        throw new BizException(ResultCode.FORBIDDEN);
    }
    return pjp.proceed();
}
```

三层判定，顺序有讲究：

1. **身份判定**（O(1)，ThreadLocal 读）：没身份直接 10008；
2. **权限快照有效性**（Redis 读）：token 里的 `ph` 与当前权限集摘要不一致 → 10011；
3. **权限点判定**（Redis Set 成员判断）：`SISMEMBER` 语义的内存判断。

为什么 2 在 3 之前？如果管理员刚收回了一个权限，用户的权限集已经变了，
但旧 token 里还带着旧权限快照——先比 ph，发现快照过期就直接要求换 token，
不会进入第三步用「新权限集」去判「旧请求」，语义更清晰，报错也更能指导用户（10011 提示重新登录，而不是 10007 让人误以为永远没权限）。

### 4.3 权限缓存（`PermCacheService.java`）

```java
public Set<String> permsOf(Long userId) {
    Set<String> cached = redis.opsForSet().members(CacheKeys.permUser(userId));
    if (cached != null && !cached.isEmpty()) {
        return cached;
    }
    List<String> db = permQueryMapper.permCodes(userId);
    Set<String> perms = new HashSet<>(db == null ? Collections.emptyList() : db);
    if (!perms.isEmpty()) {
        redis.opsForSet().add(CacheKeys.permUser(userId), perms.toArray(new String[0]));
        redis.expire(CacheKeys.permUser(userId), PERM_TTL);   // 30min
    }
    return perms;
}
```

标准的 Cache-Aside（旁路缓存）模式：读穿透回源 + 写回填 + TTL 兜底。

**注意一个细节：空权限集不回填。**
`if (!perms.isEmpty())` 才写缓存。如果用户没有任何权限（新注册用户还没分配角色），
缓存保持 miss，每次都回源。这是有意的：空集缓存会让「刚分配权限」的生效
依赖 evict 是否及时；不缓存空集，新用户一分配权限立刻可见。
代价是「无权限用户每次请求都查库」——但这类用户本来也调不了几个接口，可接受。

**失效策略的双分支：**

```java
/** 权限/角色变更后调用：强制下次请求回源 */
public void evict(Long userId) {
    redis.delete(CacheKeys.permUser(userId));
}

/** 角色-权限关系变更影响面未知（可能多个用户）：清全部权限缓存 */
public void evictAll() {
    Set<String> keys = redis.keys("perm:user:*");
    if (keys != null && !keys.isEmpty()) {
        redis.delete(keys);
    }
}
```

- 改「用户的角色」（`sys_user_role`）→ 影响单个用户 → `evict(userId)` 精确删除；
- 改「角色的权限」（`sys_role_permission`）→ 影响持有该角色的所有用户，
  反查代价大 → `evictAll()` 全清。

`KEYS` 在生产是大忌（O(N) 阻塞），这里使用的前提：key 数量级是「在线用户数」，
万级以内；且 evictAll 是低频管理操作。注释里明确写了取舍。
生产更稳的做法是 SCAN 游标遍历或维护「角色→用户」反向索引。

### 4.4 ph 摘要：权限变更即时失效的机关

`AuthServiceImpl.permHashOf()`（`AuthServiceImpl.java:181-186`）：

```java
public static String permHashOf(List<String> perms) {
    List<String> sorted = perms == null ? Collections.emptyList() : new ArrayList<>(perms);
    Collections.sort(sorted);
    return DigestUtil.md5Hex(String.join(",", sorted));
}
```

登录时把 `md5(排序后的权限码列表)` 写进 token 的 `ph` claim。
之后每次 `@RequiresPerm` 校验时，用**当前**权限集重算摘要与 token 里的比对：

- 管理员给用户加/减权限 → 权限集变化 → 摘要变化 → 旧 token 的 ph 对不上 → 10011；
- 前端收到 10011 → 自动调 refresh 换新 token 重放原请求（`request.js:27-33`，09 篇详述）。

**为什么用摘要而不是版本号？**
版本号（每次变更 +1）需要集中维护计数器，多实例下有竞态；
摘要是权限集的**纯函数**，无需额外状态，天然一致。
md5 在这里不是安全用途（不防碰撞攻击），只要求「不同集合几乎必然不同摘要」，
md5 足够且快。

**为什么先排序再拼接？**
`Set` 的遍历顺序不稳定（HashSet 依赖 hash 分布），同一权限集两次计算
可能产生不同拼接顺序 → 摘要不同 → 误判「权限变更」。排序把集合规范化。

### 4.5 身份上下文（`UserContext.java` + `UserContextFilter.java`）

`UserContext` 是 ThreadLocal 持有者（userId + permHash）。
`UserContextFilter`（`UserContextFilter.java:32-60`）在每个请求入口：

```java
String userId = request.getHeader("X-User-Id");
String permHash = request.getHeader("X-Perm-Hash");
if (StrUtil.isBlank(userId)) {
    response.setStatus(401);   // 缺失即 401——绕过网关直连也拿不到身份
    ...
}
try {
    UserContext.set(Long.valueOf(userId), permHash == null ? "" : permHash);
    MaskContext.set(scopeCacheService.maskPolicies(Long.valueOf(userId)));
    chain.doFilter(request, response);
} finally {
    UserContext.clear();     // 必须清理：线程池复用
    MaskContext.clear();
}
```

**安全模型：下游服务信任网关注入的头。**
前提是「服务端口不对外暴露」——K8s 里用 NetworkPolicy 保证只有网关 Pod
能访问后端 8081/8090（`deploy/k8s/base/user-gateway.yaml:104-121`），
docker-compose 里后端端口虽然也映射到宿主机（开发方便），生产应去掉。
这就是「零信任内网太贵，物理隔离内网 + 边界鉴权」的经典取舍。

**finally 清理 ThreadLocal 是铁律。**
Tomcat 线程池复用线程，不清理的话下一个请求会读到上一个请求的用户 id——
这是最隐蔽的越权 bug。所有 ThreadLocal（UserContext / DataScopeContext /
MaskContext / ShardingContext）都在过滤器 finally 里清理。

## 4.6 IAM 权限管理接口清单

RBAC 不只是校验侧，还有管理侧。`user-iam` 的 Controller 层：

| 接口 | 方法 | 所需权限 | 说明 |
| --- | --- | --- | --- |
| `/api/auth/captcha` | GET | 白名单 | 图形验证码 |
| `/api/auth/login` | POST | 白名单 | 登录 |
| `/api/auth/register` | POST | 白名单 | 注册（默认绑 ROLE_USER） |
| `/api/auth/refresh` | POST | 白名单 | 刷新（旋转） |
| `/api/auth/logout` | POST | 登录态 | 登出（幂等） |
| `/api/users` | GET | `user:read` | 用户分页 |
| `/api/users` | POST | `user:manage` | 创建用户 |
| `/api/users/{id}` | PUT | `user:manage` | 更新用户 |
| `/api/users/{id}/status` | PUT | `user:manage` | 启用/禁用（触发踢下线） |
| `/api/users/{id}/roles` | PUT | `user:manage` | 分配角色 |
| `/api/roles` | GET/POST/PUT | `role:manage` | 角色 CRUD |
| `/api/roles/{id}/perms` | PUT | `role:manage` | 角色绑权限码 |
| `/api/roles/{id}/data-scope` | PUT | `role:manage` | 数据范围（03 篇） |
| `/api/roles/{id}/field-policy` | PUT | `role:manage` | 字段脱敏策略（04 篇） |
| `/api/permissions` | GET | `role:manage` | 权限码全量 |
| `/api/profile` | GET | 登录态 | 当前用户 + 权限码（前端动态路由数据源） |
| `/api/orgs` | GET | 登录态 | 机构树 |
| `/api/my/field-policies` | GET | 登录态 | 当前用户脱敏策略 |

**管理侧接口也用同一套 `@RequiresPerm` 保护**——「能管理权限的权限」
本身也是权限码（`role:manage`），没有后门。

### 4.7 权限数据流全景

```mermaid
flowchart TB
    subgraph 管理面[管理员操作]
        M1[改用户角色] --> E1[evict userId]
        M2[改角色权限] --> E2[evictAll 全清]
        M3[禁用用户] --> E3[kickOff 踢下线]
    end
    subgraph 缓存面
        RD[(Redis perm:user:*)]
        CF[Caffeine 本地 30s]
        PS[[Pub/Sub perm:evict]]
    end
    subgraph 校验面
        TK[access token 内 ph]
        PA[PermAspect 比对]
    end
    E1 --> RD
    E2 --> RD
    E2 --> PS --> CF
    E3 --> RD
    RD -->|重算| PA
    TK -->|不一致| PA --> R[10011 → 前端自动刷新]
```

三条变更路径的生效时延：

| 变更 | 生效机制 | 最坏时延 |
| --- | --- | --- |
| 改用户角色 | evict + ph 比对 | 下一请求 |
| 改角色权限 | evictAll + ph 比对 | 下一请求 |
| 禁用用户 | kickAt + 网关比对 | 下一请求 |

全部「下一请求级」生效——没有一个依赖 token 自然过期。

## 5. 设计原理深挖

### 5.1 为什么用注解 + AOP 而不是拦截器统一配置？

两种方案对比：

| 维度 | 拦截器 + 路径配置 | 注解 + AOP（本项目） |
| --- | --- | --- |
| 权限与接口的绑定 | 配置在远处（容易漏配） | 贴在方法上（改接口必见注解） |
| 新增接口 | 要去配置文件加一行，忘了就是漏洞 | 不加注解默认无保护（见下） |
| 可读性 | 要看两处 | 看一处 |
| 灵活性 | 路径模式匹配，粗 | 方法级，精确 |

注解方案的弱点是「忘了加注解 = 裸奔」。本项目用两处兜底：
一是 code review 纪律，二是冒烟测试（`smoke.sh` 18 项断言覆盖关键接口的权限拒绝路径）。

### 5.2 权限码为什么用 `资源:动作` 字符串？

对比「菜单 id」「URL 路径」两种替代：
- 菜单 id 绑定前端结构，后端接口与前端菜单不是一一对应；
- URL 绑定太死，重构路径就要改权限；
- `user:manage` 这种语义码与实现解耦，前后端共用同一份权限码表
  （后端 `@RequiresPerm("user:manage")`，前端 `v-perm="'user:manage'"`、
  路由 `meta: { perm: 'user:read' }`）。

### 5.3 三级模型为什么是「用户-角色-权限」而不是「用户-权限」直连？

直连模型下，给 100 个运营人员加同一个权限要点 100 次；
角色作为「权限的命名集合」，把「组织职能」与「技术权限」解耦：
管理员配置角色一次，人员变动只改用户-角色关系。
代价是多一层间接查询（三表关联），用 Redis 缓存摊平。

### 5.4 前端按钮级权限不是安全边界

`v-perm` 指令（`directives/perm.js`）只是不渲染按钮——懂行的用户可以
直接调 API。真正的边界永远是后端的 `@RequiresPerm`。
前端权限控制的价值是 UX（不给人看他不能用的功能），不是安全。
这是权限设计最常见的认知误区，本项目在两端都做了，职责清晰。

### 5.5 权限查询的 SQL 形态（`PermQueryMapper`）

`permsOf` 回源时执行的是三表关联：

```sql
SELECT DISTINCT p.perm_code
FROM sys_user_role ur
JOIN sys_role_permission rp ON rp.role_id = ur.role_id
JOIN sys_permission p ON p.id = rp.perm_id
WHERE ur.user_id = #{userId}
```

- `DISTINCT`：多角色可能绑定同一权限码，去重；
- 这个查询走 `sys_user_role(user_id)`、`sys_role_permission(role_id)` 的索引，
  单行结果集很小——但**每请求都查**仍然不可接受，这正是 Redis 缓存存在的理由；
- 权限码总量小（几十到几百个），Set 结构内存占用可忽略，
  所以敢用「全量缓存 + 成员判断」而不是「单点查询缓存」。

### 5.6 为什么权限校验放服务内而不是网关？

网关只做「身份级」判定（token 有效吗、被踢了吗），不做「权限点级」判定。原因：

1. 权限点与接口的绑定关系在服务内（注解），网关要知道就得同步一份路由-权限表，
   双写不一致风险；
2. 权限校验依赖 Redis 缓存 + 回源 MySQL，网关不连 MySQL（00 篇依赖矩阵）；
3. 网关保持「薄」，业务语义留「厚」服务——网关挂了所有服务都进不去，
   越薄越稳。

## 6. 踩坑记录

1. **空权限集不缓存**：否则新用户分配权限后受 TTL 影响延迟生效（4.3 节）。
2. **摘要前必须排序**：HashSet 遍历序不稳定会误判权限变更（4.4 节）。
3. **ThreadLocal 必须 finally 清理**：线程复用导致身份串号（4.5 节）。
4. **`@RequiresPerm` 在同类自调用时失效**：AOP 代理的经典陷阱——
   本项目中注解都加在 Controller 方法上，Controller 不会自调用，规避了此问题；
   若加到 Service 上需注意必须通过代理调用。
5. **ph 比对要容忍空**：老 token 没有 ph claim（`createAccessToken` 的兼容重载），
   `tokenPh != null && !tokenPh.isEmpty()` 才比对，否则老 token 全部误杀。

## 7. 验证方式

```bash
bash tests/smoke.sh
# 含：无 token 调 /api/users → 401；
#     operator(只读)调用户创建 → 10007；
#     管理员改角色权限后，旧 token → 10011，refresh 后恢复
```

## 8. 小结

RBAC 子系统的设计可以概括为「**注解绑定 + 缓存提速 + 摘要失效**」十二字：

- 注解把权限声明贴在接口上，最小化遗漏；
- Redis Set 缓存把三表关联的 O(join) 摊平为 O(1) 成员判断；
- ph 摘要让「权限变更即时生效」不依赖任何主动推送，
  而是借每次请求顺带校验——这是「无状态 token + 有状态校验」混合模式的精髓。

与数据权限（03 篇）组合后，形成「接口能不能调 × 数据能看哪些」的完整二维权限矩阵。
