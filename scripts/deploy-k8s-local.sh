#!/usr/bin/env bash
# 一键部署 user 全栈到本地 K8s（Docker Desktop / Apple Silicon）
# 用法：
#   bash scripts/deploy-k8s-local.sh              # 构建镜像 + 部署 + 等待就绪
#   bash scripts/deploy-k8s-local.sh --skip-build # 仅部署（镜像已存在时）
#   bash scripts/deploy-k8s-local.sh --delete     # 删除整个 user 命名空间
set -euo pipefail
cd "$(dirname "$0")/.."
NS=user
CTX=$(kubectl config current-context)
echo "当前 kubectl context: $CTX"
read -r -p "确认要部署到该集群？[y/N] " ans </dev/tty || ans=""
[ "$ans" = "y" ] || { echo "已取消"; exit 1; }

if [ "${1:-}" = "--delete" ]; then
  kubectl delete namespace "$NS" --ignore-not-found
  echo "已删除 namespace/$NS"; exit 0
fi

if [ "${1:-}" != "--skip-build" ]; then
  echo "== ① 构建镜像（基础镜像若拉不动，请先走镜像源 retag）=="
  docker build -f deploy/docker/user-iam.Dockerfile     -t user/iam:local .
  docker build -f deploy/docker/user-biz.Dockerfile     -t user/biz:local .
  docker build -f deploy/docker/user-gateway.Dockerfile -t user/gateway:local .
  docker build -f frontend/Dockerfile                   -t user/frontend:local frontend
fi

echo "== ② 创建命名空间与 SQL 初始化 ConfigMap =="
kubectl apply -f deploy/k8s/local/namespace.yaml
kubectl -n "$NS" create configmap iam-sql-init --from-file=user-iam/sql \
  --dry-run=client -o yaml | kubectl apply -f -
kubectl -n "$NS" create configmap biz-sql-init --from-file=user-biz/sql/ddl \
  --dry-run=client -o yaml | kubectl apply -f -

echo "== ③ 应用清单（infra + 三服务 + 前端）=="
kubectl apply -k deploy/k8s/local

echo "== ④ 等待中间件就绪 =="
kubectl -n "$NS" rollout status deploy/mysql     --timeout=180s
kubectl -n "$NS" rollout status deploy/mysql-biz --timeout=180s
kubectl -n "$NS" rollout status deploy/redis     --timeout=60s

echo "== ⑤ 等待应用就绪（首次启动较慢，Java 服务 CrashLoop 会自动恢复）=="
kubectl -n "$NS" rollout status deploy/user-iam      --timeout=300s
kubectl -n "$NS" rollout status deploy/user-biz      --timeout=300s
kubectl -n "$NS" rollout status deploy/user-gateway  --timeout=300s
kubectl -n "$NS" rollout status deploy/user-frontend --timeout=120s

echo ""
echo "部署完成。访问方式（另开终端保持 port-forward）："
echo "  kubectl -n user port-forward svc/user-frontend 8088:80   # 前端 http://localhost:8088"
echo "  kubectl -n user port-forward svc/user-gateway 8080:8080  # 网关 http://localhost:8080"
echo "  kubectl -n user port-forward svc/user-biz     8090:8090  # biz 演示页 http://localhost:8090"
echo "账号：admin / Admin@123（operator / Admin@123 演示字段级脱敏）"
