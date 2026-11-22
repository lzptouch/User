# 04 · 字段级脱敏：Jackson 序列化期策略

> 技术点：字段级数据权限——同一字段按角色返回不同内容（明文/掩码），
> 实现于 Jackson 序列化阶段：`@MaskField` 注解 + `MaskModule` 自定义序列化器 +
> `sys_field_permission` 策略表 + 缓存 miss 回源。
> 核心源码：`platform/common/mask/MaskField.java`、`platform/common/mask/MaskModule.java`、
> `platform/common/mask/MaskUtil.java`、`platform/common/mask/MaskContext.java`、
> `user-iam/service/ScopeCacheService.java`、`user-iam/user/filter/UserContextFilter.java`。

## 1. 技术点定位

行级权限（03 篇）管「哪些行能看」，字段级权限管「行里的哪些列能看明文」。
政务场景的典型案例：

- 窗口人员（ROLE_USER）看工单列表，手机号显示 `138****8000`；
- 运营（ROLE_OPERATOR，只读账号）看用户信息，姓名显示 `张*`；
- 管理员（ROLE_ADMIN）看全部明文。

**关键约束：同一份 VO、同一个接口，不同角色返回不同内容。**
这意味着脱敏不能发生在「写库时」（那是加密，且不可逆），
也不能发生在「Service 组装 VO 时」（那样每个接口都要写角色判断），
最自然的位置是**响应序列化的最后一刻**——Jackson 序列化阶段。

`MaskModule.java:21-22` 注释原文：

> 为什么放在 Jackson 层：脱敏是「输出侧」的策略，不该污染领域对象；
> 且同一 VO 在不同角色下要返回不同内容，靠序列化阶段按上下文决定最自然。

## 2. 四件套总览

| 组件 | 职责 | 位置 |
| --- | --- | --- |
| `@MaskField` | 声明「这个字段按策略脱敏」，绑定逻辑表.列 | VO 字段上 |
| `MaskModule` | Jackson 模块，替换带注解字段的序列化器 | common，全局注册 |
| `MaskContext` | ThreadLocal 持有当前请求的脱敏策略 Map | common |
| `MaskUtil` | 4 种掩码算法的纯函数实现 | common |

策略数据源：`sys_field_permission(role_id, table_code, column_code, mask_type)` 表
（`user-iam/sql/V3__datascope.sql:20-26`）。

## 3. 执行链路

```mermaid
sequenceDiagram
    autonumber
    participant GW as 网关
    participant F as UserContextFilter(iam)
    participant SCS as ScopeCacheService
    participant RD as Redis
    participant DB as MySQL
    participant CTL as Controller
    participant J as Jackson(MaskModule)

    GW->>F: X-User-Id 头
    F->>SCS: maskPolicies(userId)
    SCS->>RD: GET mask:field:{uid}
    alt 缓存 miss
        SCS->>DB: 用户角色 → sys_field_permission 策略
        SCS->>RD: SET 回填 30min
    end
    SCS-->>F: {"sys_user.phone":2, "sys_user.username":3}
    F->>F: MaskContext.set(policies)  (ThreadLocal)
    F->>CTL: 业务处理
    CTL->>J: 返回 VO 列表, Spring 序列化响应
    J->>J: BeanSerializerModifier.changeProperties<br/>发现 @MaskField 字段 → 换 MaskingSerializer
    J->>J: MaskContext.policyOf("sys_user","phone") → 2
    J->>J: MaskUtil.mask(2, "13812348000") → "138****8000"
    J-->>GW: 脱敏后的 JSON
    Note over F: finally: MaskContext.clear()
```

biz 服务侧则由 `DataScopeFilter` 解析网关注入的 `X-Mask-Policies` 头
（Base64 编码的 JSON，`DataScopeFilter.java:99-111`）装载同样的策略 Map——
两条链路殊途同归，都落在 `MaskContext` 上。

## 4. 源码逐段解析

### 4.1 注解定义（`MaskField.java`）

```java
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface MaskField {
    /** 逻辑表名，如 sys_user */
    String table();
    /** 列名，如 phone */
    String column();
    /** 无策略时的兜底掩码类型（1全脱敏 2手机号 3姓名 4金额），0 表示不脱敏 */
    int defaultType() default 0;
}
```

设计解读：

- **`table + column` 而非字段名**：策略表的粒度是「表.列」，
  这样同一个 `sys_user.phone` 策略对 UserVO、UserBrief、OrderVO 里
  所有标注了 `table="sys_user", column="phone"` 的字段统一生效——
  策略与 VO 解耦，VO 可以自由演进；
- **`defaultType` 的语义是「无策略时的兜底」**：策略表没配、缓存也没查到时怎么办？
  `default 0` = 不脱敏（默认信任）；如果字段特别敏感（如身份证号），
  可以写 `defaultType = 1`（无策略就全脱敏）——fail-closed 留给字段自己声明。

### 4.2 MaskModule：序列化器替换（`MaskModule.java`）

```java
public class MaskModule extends SimpleModule {
    public MaskModule() {
        super("user-mask-module");
        setSerializerModifier(new BeanSerializerModifier() {
            @Override
            public List<BeanPropertyWriter> changeProperties(SerializationConfig config,
                    BeanDescription beanDesc, List<BeanPropertyWriter> beanProperties) {
                for (BeanPropertyWriter writer : beanProperties) {
                    Field field = findField(beanDesc.getBeanClass(), writer.getName());
                    if (field == null) continue;
                    MaskField mask = field.getAnnotation(MaskField.class);
                    if (mask == null) continue;
                    writer.assignSerializer(new MaskingSerializer(mask));
                }
                return beanProperties;
            }
        });
    }
}
```

**原理：Jackson 的 BeanSerializerModifier 扩展点。**

Jackson 为一个类构造序列化器时，流程是：
1. 内省 Bean 的所有属性 → 生成 `BeanPropertyWriter` 列表；
2. 交给已注册的 `BeanSerializerModifier.changeProperties()` 修改这个列表；
3. 用修改后的列表构造最终的 `BeanSerializer`（并缓存，**每个类只构造一次**）。

本项目在第 2 步挂钩：发现属性字段带 `@MaskField`，就用
`writer.assignSerializer(new MaskingSerializer(mask))` 替换该属性的序列化器。

**这个设计的性能含义非常重要**：序列化器的替换发生在「序列化器构造期」，
不是每次序列化都反射查注解。注解扫描每类一次，运行时开销为零；
运行时只有 `MaskContext.policyOf()`（一次 ThreadLocal get + 一次 Map get）。

**`findField` 为什么要沿继承链找？**
`beanDesc.getBeanClass().getDeclaredField(name)` 只查当前类声明的字段；
VO 的字段可能声明在父类（如 BaseVO）。`findField` 循环 `getSuperclass()`
直到 Object，覆盖继承场景。

### 4.3 MaskingSerializer：策略决策（`MaskModule.java:62-83`）

```java
public void serialize(Object value, JsonGenerator gen, SerializerProvider provider) {
    Integer type = MaskContext.policyOf(mask.table(), mask.column());
    if (type == null) {
        type = mask.defaultType() > 0 ? mask.defaultType() : null;
    }
    if (type == null || value == null) {
        provider.defaultSerializeValue(value, gen);   // 不脱敏，原样输出
        return;
    }
    gen.writeString(MaskUtil.mask(type, String.valueOf(value)));
}
```

决策优先级：**当前用户策略 > 注解兜底 > 不脱敏**。

注意 `provider.defaultSerializeValue(value, gen)` 而不是 `gen.writeString(...)`：
不脱敏时要保持字段原始类型（数字不能被转成字符串），交给默认序列化器处理。

### 4.4 MaskUtil：四种掩码算法（`MaskUtil.java`）

| type | 名称 | 规则 | 示例 |
| --- | --- | --- | --- |
| 1 | 全脱敏 | 固定 `***` | `13812348000` → `***` |
| 2 | 手机号 | 前 3 后 4 | `13812348000` → `138****8000` |
| 3 | 姓名 | 留姓 | `欧阳修` → `欧**`；单字 → `*` |
| 4 | 金额 | 只保留区间（实现为 `***`） | `12345.67` → `***` |

实现上的防御细节：手机号长度 <7 时退化为 `***`（避免 `substring` 越界）；
姓名长度 ≤1 时返回 `*`（单字名留姓等于没脱敏，干脆全脱）。

### 4.5 策略装载与缓存回源（`ScopeCacheService.maskPolicies`）

```java
public Map<String, Integer> maskPolicies(Long userId) {
    try {
        String json = redis.opsForValue().get(CacheKeys.fieldMask(userId));
        if (json != null) {
            return objectMapper.readValue(json, Map.class);
        }
    } catch (Exception e) {
        log.warn("读取脱敏策略缓存失败，回源 userId={}", userId, e);
    }
    Map<String, Integer> policies = loadMaskPolicies(userId);   // 回源
    putMaskPolicies(userId, policies);                          // 回填 30min
    return policies;
}
```

**这里有一段真实的踩坑史**（注释原文）：

> 缓存 miss 必须回源：之前只读 Redis、miss 直接返回空 map，
> 而登录时并没有把策略写进缓存 → 字段级权限形同虚设
> （实测踩过：手机号一直原样返回）。

这是缓存设计的经典陷阱：**「只读缓存不回源」+「写入路径不完整」= 功能形同虚设**。
第一版实现里，策略只在「管理员修改字段权限」时写缓存；而用户登录时并不写。
于是绝大多数用户的缓存一直是 miss，miss 又返回空 map（不脱敏），
功能看起来接入了、实际从没生效过。这正是 E2E 测试（浏览器实测）抓出来的 bug。

修复后的回源逻辑（`loadMaskPolicies`）：用户 → 角色列表 → 每个角色的
`sys_field_permission` 行 → 合并为 `{表.列: 掩码类型}` Map。
多角色策略合并时**后者覆盖前者**（`result.put(...)`），
即角色列表顺序决定优先级——更严格的做法是「取最大掩码类型」，
当前实现依赖 DataScopeMapper 查询的排序稳定性。

### 4.6 策略变更的失效链路

```mermaid
flowchart TD
    A[管理员保存字段权限<br/>DataScopeController] --> B[upsert sys_field_permission]
    B --> C[scopeCacheService.evict 影响用户]
    C --> D[DEL mask:field:uid]
    C --> E[DEL perm:scope:uid]
    C --> F[Pub/Sub perm:evict 广播]
    F --> G[各副本清本地 Caffeine]
    D[用户下一请求] --> H[缓存 miss → 回源新策略]
```

与权限缓存（02 篇）、scope 缓存（03 篇）共用同一条失效总线，一套机制三处复用。

## 3.1 策略表与种子数据

`sys_field_permission`（`user-iam/sql/V3__datascope.sql:20-26`）：

```sql
CREATE TABLE IF NOT EXISTS sys_field_permission (
  role_id     BIGINT      NOT NULL,
  table_code  VARCHAR(64) NOT NULL COMMENT '如 biz_order',
  column_code VARCHAR(64) NOT NULL COMMENT '如 phone',
  mask_type   TINYINT     NOT NULL COMMENT '1全脱敏 2手机号 3姓名 4金额',
  PRIMARY KEY (role_id, table_code, column_code)
) COMMENT='字段级权限';
```

- 主键 `(role_id, table_code, column_code)`：同一角色对同一字段只有一条策略，
  upsert（`INSERT ... ON DUPLICATE KEY UPDATE`）天然幂等；
- 种子数据（`V3__datascope.sql:73-74`）：

```sql
INSERT INTO sys_field_permission (role_id, table_code, column_code, mask_type)
SELECT id, 'biz_order', 'phone', 2 FROM sys_role WHERE role_code = 'ROLE_USER';
```

——普通角色看工单手机号，一律中间四位打码。

管理接口（`DataScopeController.java:50-56`）：
`PUT /api/roles/{id}/field-policy`，需要 `role:manage` 权限。
另有 `GET /api/my/field-policies` 返回当前用户自己的策略 Map，
前端可用它提示「部分字段已按您的角色脱敏」，避免用户误以为数据错误。

## 3.2 两条装载链路的对比

策略到达 `MaskContext` 有两条路，对应两个服务的不同处境：

| 链路 | 服务 | 装载点 | 数据源 |
| --- | --- | --- | --- |
| A | iam | `UserContextFilter` 主动调 `ScopeCacheService.maskPolicies(uid)` | Redis `mask:field:{uid}`，miss 回源 DB |
| B | biz | `DataScopeFilter` 解析网关注入的 `X-Mask-Policies` 头（Base64 JSON） | 网关（网关从 Redis 读） |

为什么 biz 不自己回源？因为 biz 不连 iam 库（`sys_field_permission` 在 iam 库），
跨服务查库是反模式。网关在鉴权时本来就要读 Redis，顺带把策略注入头——
**身份上下文与策略上下文同源同生命周期**，这是头注入方案的核心价值。

Base64 编码的原因：HTTP 头只允许可见 ASCII，JSON 里的中文/引号/换行必须编码；
且 Base64 后的内容天然防「头注入」（值里不可能有 CRLF）。

`DataScopeFilter.parseMask` 的解析是防御式的：任何异常（坏 Base64、坏 JSON）
都返回空 Map——空策略 = 不脱敏。注意这里与行级权限的 fail-closed 相反，
是 **fail-open**：脱敏是增强保护，策略缺失时降级为明文而不是阻断请求。
取舍理由：「看不了数据」（fail-closed 阻断）比「看到明文」（策略缺失）更影响可用性；
且真正的越权防线在行级（03 篇），字段级是纵深。

## 4.0 MaskUtil 边界用例

| 输入 | type | 输出 | 说明 |
| --- | --- | --- | --- |
| `null` / `""` | 任意 | 原样 | 空值不脱敏 |
| `13812348000` | 2 | `138****8000` | 标准手机号 |
| `12345` | 2 | `***` | 长度 <7 退化全脱敏 |
| `欧阳修` | 3 | `欧**` | 留姓 |
| `王` | 3 | `*` | 单字全脱 |
| `12345.67` | 4 | `***` | 金额只保留区间语义（当前实现为全脱） |
| 任意 | 0/未知 | 原样 | 未知类型不脱敏 |

## 5. 设计原理深挖

### 5.1 为什么不在 SQL 层脱敏（`SELECT MASK(phone)`）？

- SQL 层脱敏把掩码逻辑扩散到每个查询语句，且不同角色要生成不同 SQL——
  破坏了「一份 SQL 多人用」的缓存（prepare statement 缓存、MyBatis 缓存）；
- 序列化层脱敏对 SQL 完全透明，DB 侧只跑一次查询。

### 5.2 为什么不在 Service 层手动脱敏？

Service 层脱敏意味着每个返回敏感字段的方法都要写：
```java
if (!currentUserHasRole("ADMIN")) { vo.setPhone(mask(vo.getPhone())); }
```
——几十处重复，漏一处就是泄露。Jackson 层把这几十处收敛为一个注解。

### 5.3 ThreadLocal 策略上下文的生命周期纪律

`MaskContext` 与 `UserContext`、`DataScopeContext` 同一生命周期：
过滤器入口 set、finally clear。
序列化发生在 Controller 返回之后、响应写出之前，仍处于过滤器栈内，
所以 MaskingSerializer 能读到策略——**这是整个方案能成立的前提**。
如果项目引入 `@Async` 方法直接返回 VO 或消息队列消费后序列化，
ThreadLocal 会丢失，需要显式传递策略（当前项目无此场景）。

### 5.4 脱敏与加密的边界

| 维度 | 脱敏（本篇） | 加密 |
| --- | --- | --- |
| 目的 | 展示时隐藏部分内容 | 存储/传输保密 |
| 可逆性 | 不可逆（原值不出服务端？不，原值仍在 DB，只是不下发） | 可逆（持钥可解） |
| 发生位置 | 输出序列化 | 写入/读取 |
| 典型手段 | `138****8000` | AES/KMS |

脱敏解决的是「最小化下发」：浏览器端拿到 `138****8000`，
即使前端被 XSS 注入，攻击者也拿不到完整手机号。
完整值自始至终不离开服务端——这比「前端打码」安全一个量级
（前端打码 = 完整值已下发，F12 就能看到）。

### 5.5 性能账本

- 每请求策略装载：Redis GET（命中时）≈ 0.3ms；
- 序列化期每字段：ThreadLocal get + Map get ≈ 纳秒级；
- 序列化器构造：每类一次，启动后摊销为零。

整体开销可忽略，这也是为什么敢在「每个响应」上做这件事。

## 6. 踩坑记录

1. **缓存 miss 不回源 → 功能形同虚设**（4.5 节，本项目最重要的一次教训）；
2. **`@InitBinder` 管不了 JSON**： JacksonConfig 同时处理「String trim + 空串转 null」，
   注释记录了「@InitBinder 只对 form/query 生效，@RequestBody 走 Jackson」的坑——
   输入整形与输出脱敏都收敛在 Jackson 层，一脉相承；
3. **继承链上的字段注解找不到** → findField 沿 super 链查找（4.2 节）；
4. **不脱敏时不能 writeString**：数字字段会被字符串化（4.3 节）。

## 7. 验证方式

```bash
bash tests/smoke.sh
# 含字段级断言：operator 登录查用户列表，phone 字段匹配 ^\d{3}\*{4}\d{4}$；
#              admin 查同一接口，phone 为完整明文
```

演示账号：`operator / Admin@123`（只读，专为演示字段级脱敏而设，README.md:40）。

## 7.1 实战指南：给一个新字段加脱敏

以「工单的申请人邮箱 email 对普通角色脱敏」为例，完整步骤：

1. **VO 标注**（biz 侧）：

```java
@MaskField(table = "biz_order", column = "email", defaultType = 0)
private String email;
```

2. **配置策略**（管理员调用）：

```http
PUT /api/roles/3/field-policy
{"tableCode": "biz_order", "columnCode": "email", "maskType": 1}
```

3. **验证**：用普通角色账号查接口，email 应为 `***`；用 admin 查为明文。

全程零 Java 逻辑代码、零 SQL 修改——这是「声明式脱敏」的价值。

## 7.2 与同类方案对比

| 方案 | 代表 | 与本方案的差异 |
| --- | --- | --- |
| SQL 层函数脱敏 | `SELECT CONCAT(LEFT(phone,3),'****')` | 侵入每条 SQL，角色分支难表达 |
| MyBatis 拦截结果集 | 拦截 ResultSetHandler 改值 | 污染领域对象，写回场景危险 |
| Service 手动脱敏 | if/else 角色判断 | 几十处重复，漏一处即泄露 |
| 前端打码 | 表格渲染时处理 | 完整值已下发，F12 可见，形同虚设 |
| **Jackson 序列化期（本项目）** | MaskModule | 注解声明 + 策略驱动 + 零业务侵入 |

## 8. 小结

字段级脱敏的设计可归纳为「**声明在字段上、决策在序列化期、策略存在策略表、
上下文走在 ThreadLocal、缓存必回源**」。

它展示了 Spring 生态扩展点的正确使用方式：不改业务代码、不改 SQL、
不改前端，仅靠一个 Jackson Module + 一个注解，就给全系统加上了
「按角色差异化输出」的能力。同时「缓存 miss 回源」的踩坑也提醒：
**接入了不等于生效了，必须用真实账号的 E2E 去验证安全功能的实际行为。**

遗留扩展方向：掩码类型目前是 4 种硬编码，生产可扩展为
「策略表存正则表达式」的数据驱动模式；金额区间脱敏（4 号类型）
当前简化为全脱敏，可扩展为「1万以下 / 1-10万 / 10万以上」的区间文案。
