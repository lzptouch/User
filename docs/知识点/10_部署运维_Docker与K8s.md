# 10 · 部署与运维：Docker Compose 与 K8s

> 技术点：两套部署形态——本地/单机的 Docker Compose 一键全栈，以及生产向的
> K8s 清单（多副本、滚动更新、双探针、HPA、PDB、NetworkPolicy、资源限额、
> 安全上下文、优雅停机）。
> 核心文件：`docker-compose.yml`、`deploy/k8s/base/user-gateway.yaml`（iam/biz 同构）、
> `deploy/docker/*.Dockerfile`、`tests/verify-k8s.sh`。

## 1. 技术点定位

「能跑」和「能上线」之间隔着一整套运维语义：健康检查怎么定义、
更新时怎么不掉流量、资源超用怎么办、谁能访问谁。
本项目用两种形态演示同一套服务：

- **Docker Compose**：开发/演示，一条命令起全栈，含中间件；
- **K8s**：生产语义，多副本 + 自动扩缩 + 网络隔离。

## 2. Docker Compose 形态（`docker-compose.yml`）

### 2.1 服务拓扑

```mermaid
flowchart TB
    subgraph Docker Compose 单机
        FE[frontend<br/>nginx :80]
        GW[user-gateway :8080]
        IAM[user-iam :8081]
        BIZ[user-biz :8090]
        M1[(mysql :3307<br/>user_iam)]
        M2[(mysql-biz :3308<br/>user_opt)]
        RD[(redis :6380)]
    end
    FE -->|/api 反代| GW
    GW -->|AUTH_URI/USER_URI<br/>http://user-iam:8081| IAM
    GW -->|BIZ_URI http://user-biz:8090| BIZ
    IAM --> M1 & RD
    BIZ --> M2 & RD
```

### 2.2 中间件配置的生产级细节

```yaml
mysql:
  command: >
    --character-set-server=utf8mb4 --collation-server=utf8mb4_general_ci
    --slow_query_log=1 --long_query_time=0.5
    --slow_query_log_file=/var/log/mysql/slow.log --log_output=FILE
    --innodb_buffer_pool_size=512M --max_connections=300
```

- **慢日志常驻开启**（阈值 0.5s）：优化实战（08 篇）的证据来源，
  `logs/slow.log` 挂载出来随时复盘；
- `innodb_buffer_pool_size=512M`：演示数据量级下的合理值；
- 初始化挂载：`./user-iam/sql:/docker-entrypoint-initdb.d`——
  **MySQL 官方镜像的初始化约定**：首次启动（数据卷为空）时
  按字母序执行该目录下的 .sql，所以 V1/V2/V3 的版本号前缀兼作执行顺序。

**SQL 初始化的字符集坑**（`V3__datascope.sql:2` 注释）：
docker-entrypoint 的 mysql 客户端默认可能是 latin1，
脚本里必须 `SET NAMES utf8mb4;`，否则中文种子数据双重编码变乱码。

### 2.3 启动顺序与健康检查

```yaml
user-iam:
  depends_on:
    mysql: { condition: service_healthy }
    redis: { condition: service_healthy }
```

`depends_on` 有两种形态：
- 短写法：只等容器**启动**（进程在了，MySQL 还在初始化，连不上 → 应用崩溃重启）；
- `condition: service_healthy`：等**健康检查通过**（mysqladmin ping 成功）。

配合 `restart: unless-stopped`：即使健康检查偶发抖动导致应用起不来，也会自动重试。

```yaml
healthcheck:
  test: ["CMD", "mysqladmin", "ping", "-h", "127.0.0.1", "-uroot", "-p..."]
  interval: 5s
  timeout: 3s
  retries: 30
  start_period: 30s    # 首次初始化（跑 V1-V3 SQL）可能很慢，30s 宽限
```

### 2.4 密钥注入

```yaml
JWT_SECRET: ${JWT_SECRET:?请在 .env 设置 JWT_SECRET}
```

`:?` 语法：环境变量缺失时 compose 直接报错退出，拒绝带默认密钥启动。
与 `JwtUtils` 启动时校验密钥长度（01 篇 4.4）构成「部署期 + 启动期」双重防线。

### 2.5 Nacos 的开关式设计

所有服务都带 `NACOS_ENABLED: "false"` + `NACOS_ADDR` 环境变量。
本地/Compose 用静态 URI（`http://user-iam:8081`），K8s 或注册中心场景
把开关打开即切换到 `lb://user-iam` 服务发现——**同一份代码两种拓扑**。

## 3. K8s 形态（`deploy/k8s/base/user-gateway.yaml` 为例）

### 3.1 Deployment：滚动更新与副本

```yaml
spec:
  replicas: 3
  strategy:
    type: RollingUpdate
    rollingUpdate: { maxSurge: 1, maxUnavailable: 0 }
```

**`maxSurge: 1, maxUnavailable: 0` 的语义**：
更新时先多拉起 1 个新 Pod（总数临时 4），等新 Pod 就绪探针通过后，
再下线 1 个旧 Pod——**任何时刻可用副本 ≥ 3，滚动更新零中断**。
配合前端的 401 重放机制（09 篇），即使单个请求恰好落在被终止的 Pod 上，
用户也无感知。

### 3.2 双探针：readiness 与 liveness 的分工

```yaml
readinessProbe:
  httpGet: { path: /actuator/health/readiness, port: 8080 }
  initialDelaySeconds: 15
  periodSeconds: 5
  failureThreshold: 3
livenessProbe:
  httpGet: { path: /actuator/health/liveness, port: 8080 }
  initialDelaySeconds: 30
  periodSeconds: 10
  failureThreshold: 3
```

| 探针 | 语义 | 失败动作 | 本项目参数解读 |
| --- | --- | --- | --- |
| readiness | 「我能接客吗」 | 从 Service endpoints 摘除（不杀） | 15s 启动宽限，之后每 5s 探，连续 3 次失败摘流 |
| liveness | 「我活着吗」 | **杀死重启** | 30s 启动宽限，每 10s 探，连续 3 次失败重启 |

**为什么要分开？** 经典事故：应用启动慢（JIT 预热、连接池建立），
liveness 探太早 → 反复杀死 → 永远起不来（ CrashLoopBackOff）。
本项目 liveness 的 initialDelay（30s）大于 readiness（15s）正是这个考虑：
先让 readiness 接管流量控制，liveness 只在「彻底没救」时出手。

Spring Boot 2.3+ 原生暴露 `/actuator/health/readiness` 和 `/liveness` 两个端点组，
与 K8s 探针语义一一对应。

### 3.3 HPA：指标驱动扩缩容

```yaml
apiVersion: autoscaling/v2
kind: HorizontalPodAutoscaler
spec:
  scaleTargetRef: { apiVersion: apps/v1, kind: Deployment, name: user-gateway }
  minReplicas: 3
  maxReplicas: 10
  metrics:
    - type: Resource
      resource:
        name: cpu
        target: { type: Utilization, averageUtilization: 70 }
```

**扩缩容公式**（HPA 控制器每 15s 评估一次）：

```
期望副本数 = ceil(当前副本数 × 当前CPU使用率 / 目标利用率)
例：3 副本 × 140% / 70% = 6 副本
```

- 下限 3：保证基础可用性（单点故障不致命）；
- 上限 10：防止指标异常导致无限扩容打垮集群（费用护栏）；
- 70% 利用率目标：留 30% 余量吸收突发，给扩容动作（Pod 调度+启动 ~30s）争取时间。

**HPA 与 PDB（PodDisruptionBudget）的配合**：PDB 保证「主动运维
（节点驱逐、滚动更新）时可用副本不低于 N」，HPA 管「被动扩缩」。
两者一个管下限一个管弹性，README 提到清单含 PDB。

### 3.4 NetworkPolicy：零信任的最后一公里

```yaml
apiVersion: networking.k8s.io/v1
kind: NetworkPolicy
spec:
  podSelector:
    matchLabels: { tier: backend }     # 作用于 iam/biz
  policyTypes: [Ingress]
  ingress:
    - from:
        - podSelector:
            matchLabels: { tier: edge }   # 只有网关能访问
      ports:
        - { protocol: TCP, port: 8081 }
        - { protocol: TCP, port: 8090 }
```

**这条策略是整个安全模型的地基**：02 篇说过「下游服务信任网关注入的
X-User-Id 头」，这个信任成立的前提就是「绕过网关的流量根本到不了后端」。
NetworkPolicy 在网络层（CNI 插件执行）强制了这一点——
即使攻击者在集群内拿到一个 Pod 的 shell，也无法直连 8081/8090 伪造身份头。

```mermaid
flowchart LR
    Inet[Internet] --> Ing[Ingress nginx]
    Ing -->|/api| GW[user-gateway<br/>tier: edge]
    Ing -->|/| FE[frontend]
    GW -->|NetworkPolicy 允许| IAM[user-iam<br/>tier: backend]
    GW -->|NetworkPolicy 允许| BIZ[user-biz<br/>tier: backend]
    Attacker[集群内恶意 Pod] -.->|NetworkPolicy 拒绝| IAM
```

### 3.5 资源与安全的基线

```yaml
resources:
  requests: { cpu: "500m", memory: "1Gi" }
  limits:   { cpu: "2",    memory: "2Gi" }
securityContext:
  runAsNonRoot: true
  allowPrivilegeEscalation: false
```

- **requests vs limits**：requests 参与调度（K8s 按它选节点），
  limits 是运行时上限（CPU 超限被 throttle，内存超限被 OOMKill）；
  4 倍差距（500m→2）允许突发，又不至于挤垮节点；
- **runAsNonRoot + 禁提权**：容器逃逸的最基本缓解，镜像里要以非 root 运行
  （对应 Dockerfile 里的 USER 指令）；
- `terminationGracePeriodSeconds: 30`：Pod 收到 SIGTERM 后有 30s 优雅退出窗口——
  Spring Boot 配合 `server.shutdown=graceful` 在此期间停止接新请求、
  处理完在途请求、关闭连接池。审计线程池的
  `waitForTasksToCompleteOnShutdown`（06 篇 3.5）也是这条链路上的一环：
  关机前把队列里的审计日志写完。

### 3.6 配置与密钥分离

```yaml
envFrom:
  - configMapRef: { name: user-common-config }   # 非敏感：Redis 地址、开关
  - secretRef: { name: user-secret }             # 敏感：JWT_SECRET、DB 密码
```

ConfigMap 与 Secret 分离的意义不只是「加密」（Secret 默认只是 base64），
而是**权限边界**：Secret 可以做更严格的 RBAC、审计、加密存储（KMS 集成），
ConfigMap 人人可读。此外注释里保留了 AUTH_URI 等服务地址的显式覆盖，
与 Compose 形态对齐。

## 3.7 Dockerfile 工艺（`deploy/docker/user-gateway.Dockerfile`）

```dockerfile
FROM maven:3.9-eclipse-temurin-8 AS build
WORKDIR /build
COPY settings.xml /root/.m2/settings.xml
COPY pom.xml .
COPY platform/common/pom.xml platform/common/
COPY user-gateway/pom.xml user-gateway/
RUN mvn -B -pl platform/common,user-gateway -am dependency:go-offline -DskipTests
COPY platform platform
COPY user-gateway user-gateway
RUN mvn -B -pl platform/common,user-gateway -am clean package -DskipTests

FROM eclipse-temurin:8-jre-alpine
RUN addgroup -S app && adduser -S app -G app
ENV TZ=Asia/Shanghai JAVA_OPTS="-Xms256m -Xmx512m -XX:+UseG1GC -XX:MaxRAMPercentage=75"
COPY --from=build /build/user-gateway/target/user-gateway.jar app.jar
USER app
HEALTHCHECK --interval=15s --timeout=3s --retries=5 \
  CMD wget -qO- http://localhost:8080/actuator/health/readiness | grep -q UP || exit 1
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
```

四个工艺点：

**(1) 多阶段构建**：build 阶段用 maven 镜像（~700MB），运行阶段只用
`jre-alpine`（~100MB）——最终镜像不带 Maven、不带源码、不带构建缓存。

**(2) 依赖层缓存**：先只 COPY 各模块 pom.xml 跑 `dependency:go-offline`，
再 COPY 源码。Docker 层缓存机制下，只改代码不改依赖时，
最慢的「下载依赖」层直接命中缓存——构建从几分钟降到几十秒。
这是 Java 多模块项目 Dockerfile 的标准手法。

**(3) 非 root 运行**：`adduser` + `USER app`，与 K8s 的
`runAsNonRoot: true` 安全上下文呼应（3.5 节）——镜像层先做到，
编排层的校验才不会拒绝 Pod 启动。

**(4) 容器内 HEALTHCHECK 与 K8s 探针的关系**：Docker 健康检查在
Compose 形态生效；K8s 形态下 K8s 探针优先（Docker HEALTHCHECK 被忽略）。
两者探测同一端点 `/actuator/health/readiness`——**一处定义，两种形态语义一致**。

**JVM 参数的容器化**：`-XX:MaxRAMPercentage=75` 让 JVM 堆按容器 cgroup
内存限额自适应（而不是按宿主机物理内存），配合 `-Xmx512m` 双保险；
`UseG1GC` 在 512MB-2GB 堆区间平衡吞吐与停顿。
K8s 清单里的 `JAVA_OPTS: "-Xms512m -Xmx1g -XX:+UseG1GC"` 覆盖容器默认值，
说明内存规格在编排层可调，不用重新打镜像。

## 3.8 K8s 清单的服务发现形态

K8s 里 `AUTH_URI: http://user-iam:8081` 用的是 **K8s Service DNS**：
CoreDNS 把 Service 名解析为 ClusterIP，kube-proxy 负载均衡到各 Pod。
此时 `NACOS_ENABLED=false`——K8s 原生服务发现已够用，
Nacos 只在「非 K8s 的多机部署」场景需要。三种形态的服务发现：

| 形态 | 机制 | 配置 |
| --- | --- | --- |
| Compose | Docker 内网容器名解析 | 静态 URI |
| K8s | Service DNS + kube-proxy | 静态 URI（Service 名） |
| 传统多机 | Nacos 注册中心 | `lb://` + NACOS_ENABLED=true |

网关路由配置里 `uri: ${AUTH_URI:lb://user-iam}` 的默认值是 `lb://`，
环境变量优先——**同一份 yml，三种部署形态零修改**。

## 4. 两种形态的对比与选择

| 维度 | Docker Compose | K8s |
| --- | --- | --- |
| 定位 | 开发/演示/面试现场 | 生产语义演示 |
| 服务发现 | 静态 URI（容器名） | Service DNS / Nacos |
| 扩缩容 | 手动 `docker compose up --scale` | HPA 自动 |
| 滚动更新 | 重建容器（有秒级中断） | maxSurge 零中断 |
| 网络隔离 | 同一 bridge 全通 | NetworkPolicy 白名单 |
| 健康治理 | healthcheck + restart | readiness/liveness + PDB |

## 5. 优雅停机全链路

「滚动更新零中断」不是一句口号，是一整条链：

```mermaid
sequenceDiagram
    autonumber
    participant K as K8s
    participant P as Pod(应用)
    participant T as 审计线程池
    K->>K: 更新 Deployment → 新 Pod readiness 通过
    K->>P: 旧 Pod 摘流(endpoints 移除) + SIGTERM
    P->>P: Spring graceful shutdown:<br/>停接新请求
    P->>P: 处理在途 HTTP 请求
    P->>T: 等 auditExecutor 队列排空(≤10s)
    P->>K: 进程退出 / 30s 后 SIGKILL 兜底
```

任何一环缺失都会掉流量或丢数据：
没摘流就 SIGTERM → 新请求打进来被掐断；
没有 graceful shutdown → 在途请求 500；
审计池不等任务完成 → 丢审计。

## 5.1 运维脚本清单（`scripts/`）

| 脚本 | 作用 | 形态 |
| --- | --- | --- |
| `restart-services.sh` | 本地开发重启三服务 | 进程管理 |
| `smoke.sh` | IAM 集成冒烟 18 项（含 6 项数据权限断言） | 黑盒 HTTP |
| `smoke-biz.sh` | biz 接口冒烟 18 项 | 黑盒 HTTP |
| `verify-audit.sh` | 审计异步留痕验证 | 黑盒 + 查库 |
| `verify-circuit-breaker.sh` | 停下游 → 断言 503 → 恢复 | 故障注入 |
| `verify-k8s.sh` | K8s 清单校验（`--dry-run` 免集群） | 静态检查 |

脚本全部是「可重复执行」的幂等设计：smoke 脚本自带造数与清理，
verify 脚本不依赖执行顺序。**运维脚本和代码同仓、同评审、同演进**——
这是「运维即代码」的最低成本实践。

### 5.2 故障演练手册（面试可直接讲）

| 演练 | 操作 | 预期 |
| --- | --- | --- |
| 下游宕机 | `docker stop user-biz` | 5 次失败后熔断，后续 1ms 返回 10503；恢复后自动半开回归 |
| Redis 宕 | `docker stop redis` | 网关鉴权失败（scope/kickAt 读不到）→ 登录不可用；已登录用户按 fail-closed 降级 |
| MySQL 慢 | 注入慢 SQL | biz 熔断打开保护网关线程池 |
| 滚动更新 | `kubectl rollout restart` | maxUnavailable=0，压测无 5xx |

## 6. 验证方式

```bash
bash tests/verify-k8s.sh --dry-run   # 清单语法校验（无需集群）
# 装了 kubectl 后：kubectl apply --dry-run=server -f deploy/k8s/base/
# 集群侧验收：滚动更新期间跑压测，断言 5xx = 0
```

## 7. 小结

部署层的设计同样贯彻了全项目的纪律：

- **fail-closed**：JWT_SECRET 缺失直接拒绝部署（`:?` 语法）；
- **纵深防御**：NetworkPolicy 把「信任网关头」的安全假设变成网络层强制；
- **零中断**：maxUnavailable=0 + 双探针 + 优雅停机 30s + 审计排空；
- **一套代码两种形态**：Nacos 开关、URI 环境变量覆盖，让演示环境与生产语义
  共享同一份二进制。

至此，本系列 11 篇覆盖了从浏览器到数据库、从单机到集群的完整技术栈：
认证（01）、功能权限（02）、行级数据权限（03）、字段级脱敏（04）、
网关三防线（05）、审计旁路（06）、分库分表（07）、SQL 优化（08）、
前端权限（09）、部署运维（10）。

## 8. 延伸思考：从本项目到真实生产还差什么

| 维度 | 本项目 | 生产还需 |
| --- | --- | --- |
| 可观测 | 日志 + 计数器 | Prometheus 指标 + Grafana + 告警规则 |
| 链路追踪 | 无 | SkyWalking / OTel traceId 贯穿 |
| 配置中心 | 环境变量 | Nacos Config / Apollo 热更新 |
| 密钥管理 | env 注入 | KMS / Vault |
| 网关高可用 | 3 副本 + HPA | 多可用区 + LB 健康检查 |
| 数据层 | 单实例 MySQL | 主从 + 读写分离 + 备份演练 |

这些差距不是缺陷，而是边界：**实习项目聚焦「单点技术的深度」，
生产系统要求「体系工程的面」**。把单点做到有实测、有对照、有断言，
是体系工程能站稳的前提。
