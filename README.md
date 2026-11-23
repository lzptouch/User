# 个人实习项目（user）

> 还原 2023.03–2023.06 研发实习期的两块核心工作，现整合为**单仓三微服务**：
> **user-gateway**（网关）/ **user-iam**（用户中心：认证 + RBAC + **数据权限**）/ **user-biz**（业务工单：MySQL 优化实战）。
> 配套：Docker Compose 一键起全栈 + K8s 清单（多副本/探针/HPA/PDB/NetworkPolicy）。

## 目录结构

```text
user/
├── platform/                 # 工程基座
│   ├── common/               # 结果/异常/安全/数据权限(行级+字段级脱敏)/分布式ID
│   ├── web-starter/          # Web 自动装配（数据权限过滤器、审计、缓存）
│   └── db-starter/           # 数据源装配（org_id 分库分表路由）
├── user-gateway/             # 网关：JWT 鉴权、限流熔断、注入 X-Scope-* 数据权限上下文
│   └── scripts/              # 网关专项验证（熔断降级）
├── user-iam/                 # 用户中心（auth-service + user-service 合并）
│   └── sql/                  # 建表/种子/数据权限
├── user-biz/                 # 业务工单（before/after 双实现 + 优化演示页）
│   ├── sql/                  # DDL/优化索引/造数/分库分表/EXPLAIN 断言
│   └── scripts/              # biz 接口冒烟
├── frontend/                 # Vue 3 管理端（含数据权限配置 UI）
├── tests/                    # 整体测试：集成冒烟、审计/ K8s 验收、JMeter 压测
├── deploy/docker, deploy/k8s # 镜像与 K8s 清单
├── scripts/                  # 整体运维脚本（三服务重启）
└── docs/                     # 计划文档、实测报告、E2E 报告
```

## 快速启动（本地开发）

```bash
docker compose up -d mysql mysql-biz redis   # 只起中间件
mvn clean package -DskipTests                # 构建三个服务
bash scripts/restart-services.sh             # 启动 iam:8081 / biz:8090 / gateway:8080
cd frontend && npm install && npm run dev     # 前端 :5173
```

或用 Docker 全栈：`cp .env.example .env && docker compose up -d --build`（前端 :80，网关 :8080）。

## 访问地址与账号

| 服务 | 地址 | 说明 |
| --- | --- | --- |
| 前端（管理端） | http://localhost:5174（dev）/ http://localhost（Docker 全栈） | `admin / Admin@123`；`operator / Admin@123`（只读，用于演示字段级脱敏） |
| 网关 | http://localhost:8080 | 统一入口，`/api/**` |
| 用户中心 | http://localhost:8081 | iam（auth + user 合并） |
| 业务工单 | http://localhost:8090 | 优化前后对比演示页 `/` |
| MySQL | :3307（iam 库）/ :3308（biz 库） | 慢日志见 `logs/slow.log` |

## 功能截图

以下截图来自 K8s 部署（`deploy/k8s/local` overlay）上的真实运行环境，由 `tests/screenshot-k8s.py` 自动登录后截取。

| 登录页 | 首页（个人信息 + 我的权限） |
| --- | --- |
| ![登录页](docs/screenshots/01-login.png) | ![首页](docs/screenshots/02-dashboard.png) |

| 用户管理（RBAC + 按钮级权限） | 角色权限（数据范围配置） |
| --- | --- |
| ![用户管理](docs/screenshots/03-users.png) | ![角色权限](docs/screenshots/04-roles.png) |

## 核心能力

1. **认证与鉴权**：JWT 双 Token（access 2h / refresh 7d 旋转）、验证码一次性、失败 5 次锁 15 分钟、踢下线（kickAt + jti 黑名单）。
2. **RBAC 功能权限**：角色/权限三级模型 + `@RequiresPerm` 接口级注解 + 前端动态路由与按钮级权限。
3. **数据权限（行级 + 字段级）**：`sys_role.data_scope`（全部/本机构/本机构及下级/仅本人/自定义）+ `sys_role_data_scope` + `sys_field_permission`；
   登录解析 scope 写入 Redis → 网关注入 `X-Scope-Code/Orgs/Hash` → biz 侧 `DataScopeInterceptor` 用 **JSqlParser** 在 SQL 层追加过滤条件（**fail-closed**：无上下文按「仅本人」处理）；
   字段级：`@MaskField` 标注 + `MaskModule`（Jackson 序列化阶段按角色策略脱敏，缓存 miss 自动回源）。
4. **数据访问审计**：受控表被数据权限改写时**异步落库**（`biz_audit_log` + 独立有界线程池），可追溯「谁在何时看了哪个机构的哪些表」。
5. **高并发**：两级缓存（Caffeine + Redis + Pub/Sub 失效）+ 网关集群限流 + **网关熔断降级**（连续失败达阈值→快速失败 503/code 10503）+ 优雅停机与滚动更新零中断。
6. **分布式存储**：**自研轻量分片路由**（分片键 `org_id`：%2 定库、%4 定表，与数据权限过滤维度一致避免笛卡尔路由）；建库/迁移脚本 `user-biz/sql/sharding/`；开关式接入（`user.sharding.enabled`，默认关闭）。
7. **MySQL 优化实战**：8 个案例 before/after 双实现并存、EXPLAIN 断言、结果一致性回归、演示页实测 **8 案例平均提升 62.6%**。

## 验证

```bash
bash tests/smoke.sh                   # IAM 集成冒烟 18/18（含 6 项数据权限断言）
bash user-biz/scripts/smoke-biz.sh    # biz 接口冒烟 18/18
bash user-biz/sql/verify/check_plans.sh  # EXPLAIN 断言 9/9
bash tests/verify-audit.sh            # 数据访问审计：受控表访问是否异步留痕
bash user-gateway/scripts/verify-circuit-breaker.sh  # 熔断降级：连续失败 → 503
mvn -pl user-biz -am test             # 一致性回归 5/5 + 分片路由 2/2
bash tests/verify-k8s.sh --dry-run    # K8s 清单语法校验（装了 kubectl 再跑集群侧）

# K8s 全栈（Docker Desktop 等本地集群实测通过）
bash scripts/deploy-k8s-local.sh      # 构建镜像 + 部署到 namespace user（--skip-build / --delete）
kubectl -n user port-forward svc/user-frontend 8088:80   # 前端 http://localhost:8088
kubectl -n user port-forward svc/user-gateway 8080:8080  # 网关 http://localhost:8080
kubectl -n user port-forward svc/user-biz     8090:8090  # biz 演示页
bash tests/smoke-k8s.sh               # IAM 冒烟 18/18（K8s 版，经网关）
bash tests/smoke-biz-k8s.sh           # biz 冒烟 18/18（K8s 版）
python3 tests/e2e-browser-k8s.py      # 浏览器 E2E 13/13（Playwright，验证码经 kubectl exec 取码）
python3 tests/screenshot-k8s.py       # 重新生成 docs/screenshots/ 下的功能截图
```
