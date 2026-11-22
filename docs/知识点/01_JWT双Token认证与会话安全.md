# 01 · JWT 双 Token 认证与会话安全

> 技术点：登录认证完整链路——图形验证码、失败锁定、BCrypt 密码校验、JWT 双 Token
> （access 2h / refresh 7d 旋转）、踢下线（kickAt + jti 黑名单）、登出。
> 核心源码：`user-iam/auth/service/impl/AuthServiceImpl.java`、
> `platform/common/security/TokenStore.java`、`platform/common/util/JwtUtils.java`、
> `user-iam/auth/support/LoginFailLock.java`、`user-iam/auth/service/impl/CaptchaServiceImpl.java`。

## 1. 技术点定位

认证是所有请求的入口，也是攻击面最集中的地方。本项目的认证设计要同时回答六个问题：

1. 如何防机器人爆破？—— 图形验证码 + IP 令牌桶限流 + 账号级失败锁定三层；
2. 密码怎么存？—— BCrypt 单向散列；
3. 会话怎么维持？—— JWT 双 Token：短期 access（2h）+ 长期 refresh（7d）；
4. access 过期了怎么无感续期？—— refresh 旋转（rotation）；
5. 怎么把人踢下线？—— kickAt 时间戳（全设备）+ jti 黑名单（单设备）；
6. 权限变了旧 token 怎么办？—— ph/dsh 摘要比对（详见 02、03 篇）。

## 2. 核心概念速览

| 概念 | 形态 | 存储 | 生命周期 |
| --- | --- | --- | --- |
| 图形验证码 | 4 位字符 PNG（Base64） | Redis `captcha:{uuid}` | 5min，一次性 |
| 登录失败计数 | INCR 整数 | Redis `login:fail:{username}` | 15min（首次失败设定） |
| access token | JWT HS256 | 客户端 localStorage | 2h |
| refresh token | 随机 jti 串 | Redis `token:refresh:{jti}` → userId | 7d，旋转消费 |
| kickAt | 毫秒时间戳 | Redis `token:kick:{userId}` | ≥2h |
| jti 黑名单 | 标记 "1" | Redis `token:blacklist:{jti}` | access 剩余有效期 |

## 3. 登录全链路时序

```mermaid
sequenceDiagram
    autonumber
    participant FE as 前端
    participant GW as 网关
    participant RD as Redis
    participant IAM as AuthServiceImpl
    participant DB as MySQL(iam)

    FE->>GW: GET /api/auth/captcha
    GW->>RD: 令牌桶限流(5次/秒)
    GW->>IAM: 转发
    IAM->>RD: SET captcha:{uuid} code EX 300
    IAM-->>FE: {uuid, base64图片}

    FE->>GW: POST /api/auth/login {username,password,captchaUuid,captchaCode}
    GW->>RD: 令牌桶限流(2次/秒)
    GW->>IAM: 转发
    IAM->>RD: GETDEL captcha:{uuid}  (一次性消费)
    IAM->>RD: GET login:fail:{username}  (≥5 → 10005 锁定)
    IAM->>DB: SELECT * FROM sys_user WHERE username=?
    IAM->>IAM: BCrypt.matches(明文, 散列)
    Note over IAM: 用户不存在与密码错误<br/>返回同一文案，防枚举
    IAM->>RD: DEL login:fail:{username}  (成功清零)
    IAM->>DB: 查角色码/权限码/数据范围
    IAM->>RD: SET perm:scope:{uid} (scope JSON)
    IAM->>IAM: 签发 access JWT (含 ph/dsh 摘要)
    IAM->>RD: SET token:refresh:{jti}=uid EX 7d<br/>SADD token:user:{uid} jti
    IAM-->>FE: {accessToken, refreshToken, user{roles,perms}}
```

## 4. 源码逐段解析

### 4.1 登录主流程（`AuthServiceImpl.java:91-123`）

```java
public LoginVO login(LoginDTO dto, String ip) {
    captchaService.verify(dto.getCaptchaUuid(), dto.getCaptchaCode());
    loginFailLock.checkLocked(dto.getUsername());

    SysUser user = userMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
            .eq(SysUser::getUsername, dto.getUsername()));
    if (user == null || !passwordEncoder.matches(dto.getPassword(), user.getPassword())) {
        loginFailLock.onFail(dto.getUsername());
        loginLogService.recordAsync(user == null ? null : user.getId(),
                dto.getUsername(), ip, false, "用户名或密码错误");
        throw new BizException(ResultCode.LOGIN_FAILED);
    }
    if (user.getStatus() != null && user.getStatus() == 0) {
        throw new BizException(ResultCode.USER_DISABLED);
    }
    loginFailLock.onSuccess(dto.getUsername());
    // ... 签发 token 见下
}
```

设计要点逐条拆解：

**(1) 校验顺序有讲究：验证码 → 锁定 → 密码。**
验证码放最前，把机器人挡在密码校验之前——BCrypt 故意很慢（~100ms），
如果先验密码再验验证码，攻击者可以用错误验证码无限消耗 CPU。
锁定检查在密码校验之前，锁定期间连 BCrypt 都不用算。

**(2) 防账号枚举。**
`user == null || !passwordEncoder.matches(...)` 用短路或合并两种失败，
返回同一个 `LOGIN_FAILED(10002, "用户名或密码错误")`。
如果分开返回「用户不存在」和「密码错误」，攻击者就能枚举出注册过的用户名。

**(3) 登录方法不套 @Transactional。**
注释原文：「登录：读为主 + Redis 操作，不加 @Transactional（套事务只会白占连接）」。
登录链路里唯一的写操作是更新 `last_login_at`，单条 UPDATE 天然原子，
套事务只会白白占用一个数据库连接并放大 RTT。

**(4) 登录日志异步。**
`loginLogService.recordAsync(...)` 异步落库，成败都不阻塞登录主链路——
与审计日志同一套「旁路不影响主路」纪律（详见 06 篇）。

### 4.2 验证码一次性（`CaptchaServiceImpl.java`）

```java
public CaptchaVO generate() {
    LineCaptcha captcha = CaptchaUtil.createLineCaptcha(120, 40, 4, 20);
    String uuid = IdUtil.fastSimpleUUID();
    redis.opsForValue().set(CacheKeys.captcha(uuid), captcha.getCode(),
            Duration.ofSeconds(ttlSeconds));   // 默认 300s
    return new CaptchaVO(uuid, "data:image/png;base64," + captcha.getImageBase64());
}

public void verify(String uuid, String input) {
    String expect = redis.opsForValue().getAndDelete(CacheKeys.captcha(uuid));
    if (expect == null || !expect.equalsIgnoreCase(input.trim())) {
        throw new BizException(ResultCode.CAPTCHA_ERROR);
    }
}
```

**原理：为什么用 `getAndDelete` 而不是 `get` 后再 `del`？**
`GETDEL` 是 Redis 6.2 的原子命令：读出的同时删除。如果用「GET → 比对 → DEL」两步，
攻击者可以并发提交 N 个相同 uuid 的登录请求，在 DEL 之前全部通过校验——
验证码就变成了可重放的。`GETDEL` 保证**全局只有一个请求能消费这张验证码**，
这就是「一次性」的真正含义。这也是全项目「并发正确性靠原子操作不靠锁」纪律的体现。

**为什么不把验证码存 session？**
微服务多副本下 session 不共享；存 Redis 天然支持水平扩展，且 TTL 自动过期免清理。

### 4.3 失败锁定（`LoginFailLock.java`）

```java
public void onFail(String username) {
    Long n = redis.opsForValue().increment(CacheKeys.loginFail(username));
    if (n != null && n == 1L) {
        redis.expire(CacheKeys.loginFail(username), Duration.ofSeconds(lockSeconds));
    }
}
```

**原理：为什么只在第一次失败时设 TTL？**
注释原文：「INCR 计数，仅在第一次失败时设 TTL（避免 TTL 被反复重置导致永不解锁）」。
如果每次失败都 `EXPIRE 900`，那么攻击者只要保持每 15 分钟内至少失败一次，
账号就永远锁着——锁定反而成了**拒绝服务武器**（受害者永远登不上）。
「首次失败设 TTL」意味着 15 分钟窗口从第一次失败起算，窗口过后自动解锁。

参数：`user.login.max-fail:5`、`user.login.lock-seconds:900`。

### 4.4 JWT 签发（`JwtUtils.java:57-77`）

```java
public String createAccessToken(Long userId, String username, String permHash,
                                Integer dsScope, String dsHash) {
    long now = System.currentTimeMillis();
    return Jwts.builder()
            .setId(IdUtil.fastSimpleUUID())          // jti：单设备登出/黑名单用
            .setSubject(String.valueOf(userId))       // sub：用户 id
            .setIssuer(issuer)                        // iss：user-center
            .claim("un", username)                    // 自定义：用户名
            .claim("ph", permHash)                    // 自定义：权限集摘要
            .claim("ds", dsScope == null ? null : String.valueOf(dsScope))  // 数据范围 code
            .claim("dsh", dsHash)                     // 自定义：数据范围摘要
            .setIssuedAt(new Date(now))               // iat：踢下线比对用
            .setNotBefore(new Date(now))              // nbf
            .setExpiration(new Date(now + accessTtlSeconds * 1000))
            .signWith(key, SignatureAlgorithm.HS256)
            .compact();
}
```

**claims 设计解读：**

| Claim | 作用 | 消费方 |
| --- | --- | --- |
| `sub` | 用户 id | 网关注入 X-User-Id |
| `jti` | 令牌唯一 id | 单设备登出黑名单 |
| `iat` | 签发时间 | kickAt 比对（iat < kickAt → 作废） |
| `un` | 用户名 | 网关注入 X-User-Name，免查库 |
| `ph` | 权限集 md5 摘要 | iam 切面比对，权限变更即失效（02 篇） |
| `ds`/`dsh` | 数据范围 code + 摘要 | 网关注入 X-Scope-*（03 篇） |

**算法选择 HS256 的取舍：**
HS256 是对称密钥，签发方（iam）与验签方（gateway）共享同一 secret。
本项目服务数量少、互相信任，对称密钥最简单；若未来开放给第三方验签，
应换 RS256（私钥签、公钥验），密钥分发更安全。

**密钥纪律：**
`jwt.secret` 通过环境变量注入（`application.yml` 里 `${JWT_SECRET:...}`），
启动时校验长度 ≥32 字节（HS256 下限），不足直接拒绝启动——
宁可起不来，也不带弱密钥运行。docker-compose 里用 `${JWT_SECRET:?请在 .env 设置 JWT_SECRET}`
语法强制要求配置。

### 4.5 refresh 旋转（`TokenStore.java:29-47`）

```java
/** 签发：jti 为随机串，value 存 userId；同时登记到用户 jti 集合，便于按用户踢下线 */
public String issueRefresh(Long userId) {
    String jti = IdUtil.fastSimpleUUID();
    redis.opsForValue().set(CacheKeys.refresh(jti), String.valueOf(userId),
            Duration.ofSeconds(REFRESH_TTL_SECONDS));
    redis.opsForSet().add(CacheKeys.userRefresh(userId), jti);
    redis.expire(CacheKeys.userRefresh(userId), Duration.ofSeconds(REFRESH_TTL_SECONDS));
    return jti;
}

/** 旋转：GETDEL 原子消费，旧 refresh 立即失效 */
public Long consumeRefresh(String jti) {
    String uid = redis.opsForValue().getAndDelete(CacheKeys.refresh(jti));
    if (uid == null) {
        throw new BizException(ResultCode.REFRESH_INVALID);
    }
    Long userId = Long.valueOf(uid);
    redis.opsForSet().remove(CacheKeys.userRefresh(userId), jti);
    return userId;
}
```

**旋转（rotation）原理：**
refresh token 每用一次就作废、换发新的。这样做有两个安全收益：

1. **缩短暴露窗口**：旧 refresh 被盗后无法重复使用；
2. **盗用检测**：如果攻击者和受害者前后脚用同一个 refresh 来换新 token，
   后到的那个会拿到 `REFRESH_INVALID`——说明这个 refresh 已被消费过，
   存在泄露嫌疑（本项目只做到拒绝，生产可进一步把整个 `token:user:{uid}`
   集合全部吊销，即「旋转检测 → 全家踢下线」）。

**为什么 refresh 是无格式随机串而不是 JWT？**
refresh 的唯一职责是「去 Redis 换一个新 token」，它需要服务端可撤销。
随机串 + Redis 存储 = 天然可撤销（删 key 即可）；JWT 是无状态的，撤销要靠黑名单，
反而更复杂。access 用 JWT（无状态、验签快、含 claims），refresh 用随机串（可撤销），
各取所长——这就是「双 Token 异构」的设计。

**`token:user:{uid}` 集合的意义：**
一个用户可能同时登录多台设备（多个 jti）。要「踢下线所有设备」时，
靠这个反向索引一次拿出全部 jti 批量删除（见 4.6）。

### 4.6 踢下线双机制（`TokenStore.java:50-74`）

```java
/** 登出 / 禁用 / 改密 / 重置密码：refresh 全删 + 记录踢下线时间戳 */
public void kickOff(Long userId, long accessRemainSeconds) {
    Set<String> jtis = redis.opsForSet().members(CacheKeys.userRefresh(userId));
    if (jtis != null && !jtis.isEmpty()) {
        redis.delete(jtis.stream().map(CacheKeys::refresh).collect(Collectors.toList()));
    }
    redis.delete(CacheKeys.userRefresh(userId));
    redis.opsForValue().set(CacheKeys.kickAt(userId), String.valueOf(System.currentTimeMillis()),
            Duration.ofSeconds(Math.max(accessRemainSeconds, 60)));
}

/** 仅登出当前设备：把该 access 的 jti 加入黑名单 */
public void blacklistJti(String jti, long remainSeconds) {
    redis.opsForValue().set(CacheKeys.blacklistJti(jti), "1",
            Duration.ofSeconds(Math.max(remainSeconds, 1)));
}
```

两种粒度，解决两类问题：

| 机制 | 粒度 | 原理 | 场景 |
| --- | --- | --- | --- |
| kickAt 时间戳 | 全设备 | access 的 `iat < kickAt` 即作废 | 禁用账号、改密、重置密码 |
| jti 黑名单 | 单设备 | 该 access 的 jti 进黑名单 | 「仅退出当前设备」、登出 |

**kickAt 的巧妙之处：**
JWT 无状态，没法「删掉」一个已签发的 token。但 `iat`（签发时间）是 token 自带的，
服务端只需记录「这个用户在 T 时刻被踢了」，网关在验签后比对 `iat < T` 即可判定作废。
一个 key 覆盖该用户所有历史 token，O(1) 存储、O(1) 判定。

TTL 取 `max(accessRemainSeconds, 60)`：kickAt 只需活到「最后一个已签发 access 自然过期」，
之后即使删掉也无影响——不浪费内存。

**网关侧判定（`AuthGlobalFilter.java:70-81`）：**

```java
Mono<String> kickAtMono = redis.opsForValue().get(CacheKeys.kickAt(userId)).defaultIfEmpty("");
Mono<Boolean> blacklistMono = redis.hasKey(CacheKeys.blacklistJti(jti));
// ...
boolean kicked = !kickAt.isEmpty() && iat < Long.parseLong(kickAt);
if (kicked || Boolean.TRUE.equals(tuple.getT2())) {
    return writeBack(exchange, HttpStatus.UNAUTHORIZED, ResultCode.SESSION_KICKED);
}
```

前端收到 10010 直接跳登录页并带 `kick=1` 提示（`request.js:22-26`）。

### 4.7 登出幂等（`AuthServiceImpl.java:143-163`）

```java
public void logout(String accessToken, String refreshToken) {
    if (accessToken != null && !accessToken.isEmpty()) {
        try {
            Jws<Claims> jws = jwtUtils.parse(accessToken);
            long remainMillis = jws.getBody().getExpiration().getTime() - System.currentTimeMillis();
            if (remainMillis > 0) {
                tokenStore.blacklistJti(jws.getBody().getId(), remainMillis / 1000);
            }
        } catch (JwtException | IllegalArgumentException ignored) {
            // 已过期/非法 token 无需处理，登出幂等
        }
    }
    if (refreshToken != null && !refreshToken.isEmpty()) {
        try {
            tokenStore.consumeRefresh(refreshToken);
        } catch (BizException ignored) {
            // 已失效同样视为登出成功
        }
    }
}
```

设计要点：**登出必须是幂等操作**。用户可能双击退出按钮、网络重试、
token 已过期——任何情况下登出都应该「成功」。所以两处异常都吞掉，
对已失效的 token 视为「已经登出成功」。

access 黑名单的 TTL 就是 token 剩余有效期：过期后的 token 本来就不能用，
黑名单 key 同步过期，零垃圾。

## 5. 设计原理深挖

### 5.1 为什么是「2h + 7d」这个组合？

- access 太长：被盗后攻击者可用时间窗口大，且权限变更要等 token 自然过期才彻底生效；
- access 太短：刷新频繁，refresh 接口成为热点，且用户体验差（前端频繁续期）；
- 2h 是一个平衡点：即使 access 泄露且未被发现，窗口也只有 2h；
- refresh 7d：覆盖一周工作周期，周末不登录的用户周一回来也不用重新输密码。

### 5.2 双 Token 相对单 Token 的本质优势

单 Token（如 JWT 7 天）的死结：**安全性和可用性不可兼得**——
token 短了用户体验差，长了泄露风险大且无法撤销。
双 Token 把两个职责拆开：access 追求无状态高性能（网关验签不查库也能工作），
refresh 追求可撤销（Redis 一删就灵）。吊销能力、权限即时生效（ph/dsh）
都挂在 refresh 链路上，access 链路保持轻量。

### 5.3 三层防爆破的纵深

```mermaid
flowchart TD
    A[登录请求] --> B{网关 IP 令牌桶<br/>2次/秒, 容量4}
    B -->|超限| X1[429 请求过于频繁]
    B -->|放行| C{验证码 GETDEL 一次性}
    C -->|错| D[10003 验证码错误]
    C -->|对| E{失败计数 ≥5?}
    E -->|是| F[10005 锁定15分钟]
    E -->|否| G{BCrypt 密码校验}
    G -->|错| H[INCR 计数 + 10002]
    G -->|对| I[清零计数, 签发 token]
```

三层各有分工：IP 限流挡「分布式慢速爆破之外的暴力尝试」；
验证码挡自动化脚本（每次都要 OCR/人工）；账号锁定挡「定向撞库」。
注意账号锁定的 key 是用户名而非 IP——防止攻击者换 IP 绕过；
而 IP 限流挡的是「对一个 IP 打所有账号」的扫射。两者正交。

### 5.4 密码存储：BCrypt 的自适应成本

`passwordEncoder` 由 `IamConfig` 注入 `BCryptPasswordEncoder`。
BCrypt 的特性：内置 salt（每次散列结果不同，彩虹表失效）、
cost factor 可调（硬件变快就调大，保持单次 ~100ms）。
100ms 对正常登录无感，对爆破则是灾难——1 秒只能试 10 个密码。

### 5.5 会话安全全景

| 威胁 | 对策 | 代码位置 |
| --- | --- | --- |
| 暴力破解 | IP 令牌桶 + 验证码 + 账号锁定 | `RateLimitFilter` / `CaptchaServiceImpl` / `LoginFailLock` |
| 彩虹表 | BCrypt 内置 salt | `IamConfig` |
| token 篡改 | HS256 签名验签 | `JwtUtils.parse` |
| token 泄露 | access 2h 短窗口 + refresh 旋转检测 | `JwtUtils` / `TokenStore` |
| 账号被禁用后旧 token 仍可用 | kickAt 时间戳 | `TokenStore.kickOff` |
| 单设备登出 | jti 黑名单 | `TokenStore.blacklistJti` |
| 权限变更后旧 token 越权 | ph/dsh 摘要比对 | `PermAspect` / `AuthGlobalFilter` |
| 账号枚举 | 统一失败文案 | `AuthServiceImpl.login` |

## 6. 踩坑记录

1. **`GETDEL` 需要 Redis 6.2+。** 项目用 redis:7-alpine，无碍；若降到老版本要退化为 Lua 脚本保证原子性。
2. **登录接口不能套事务。** 读操作为主的方法套 @Transactional 会白占连接池连接，高并发下连接耗尽。
3. **登出必须幂等。** 否则前端重试会报「refresh 无效」，用户困惑。
4. **kickAt 的 TTL 不能短于 access 有效期。** 否则「踢了但 kickAt 先过期」，旧 access 复活。
   实现上取 `max(accessRemainSeconds, 60)` 兜住。
5. **前端不能把 10002（密码错误）当 401 触发续签**，否则登录页无限刷新——
   见 `request.js:40-41` 的显式排除，09 篇详述。

## 7. 验证方式

```bash
bash tests/smoke.sh    # 18 项断言中含：错误密码 → 10002；连错 5 次 → 10005；
                         # 验证码复用 → 10003；refresh 旋转后旧 refresh → 10006；
                         # 禁用后访问 → 10010
```

单元测试 `AuthServiceImplTest.java`（7.5KB）覆盖登录/刷新/登出的分支逻辑。

## 8. 小结

认证子系统的核心思想是**「无状态的快 + 有状态的稳」分工**：
access JWT 无状态、验签快、含摘要 claims 支撑权限即时失效；
refresh 随机串有状态、可撤销、旋转防重放。
配合验证码一次性（GETDEL）、失败锁定（INCR+首次TTL）、kickAt 时间戳，
在不用任何重型安全框架的前提下，覆盖了登录场景的主要攻击面。
