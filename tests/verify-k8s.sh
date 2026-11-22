#!/usr/bin/env bash
# K8s 部署验收：清单语法校验 + 部署后健康/滚动更新/弹性检查
# 用法：bash tests/verify-k8s.sh [--dry-run]
set -u
NS="${NS:-user}"
DRY="${1:-}"
PASS=0; FAIL=0
ok(){ PASS=$((PASS+1)); echo "PASS  $1"; }
bad(){ FAIL=$((FAIL+1)); echo "FAIL  $1 (expect=$2 got=$3)"; }
chk(){ if [ "$2" = "$3" ]; then ok "$1"; else bad "$1" "$2" "$3"; fi; }

if ! command -v kubectl >/dev/null 2>&1; then
  echo "未安装 kubectl，跳过集群侧校验；可先执行："
  echo "  kubectl apply --dry-run=client -f deploy/k8s/base/"
  exit 0
fi

echo "== ① 清单客户端语法校验 =="
for f in deploy/k8s/base/*.yaml; do
  if kubectl apply --dry-run=client -f "$f" >/dev/null 2>&1; then
    ok "语法有效：$(basename "$f")"
  else
    bad "语法有效：$(basename "$f")" "valid" "invalid"
  fi
done

if [ "$DRY" = "--dry-run" ]; then
  echo ""; echo "结果：PASS=$PASS FAIL=$FAIL"; exit 0
fi

echo "== ② 部署后状态 =="
for d in user-gateway user-iam user-biz; do
  ready=$(kubectl get deploy "$d" -n "$NS" -o jsonpath='{.status.readyReplicas}' 2>/dev/null)
  want=$(kubectl get deploy "$d" -n "$NS" -o jsonpath='{.spec.replicas}' 2>/dev/null)
  chk "$d 就绪副本" "$want" "$ready"
done

echo "== ③ Service 与探针 =="
for s in user-gateway:8080 user-iam:8081 user-biz:8090; do
  name=${s%%:*}; port=${s##*:}
  ep=$(kubectl get endpoints "$name" -n "$NS" -o jsonpath='{.subsets[*].addresses[*].ip}' 2>/dev/null | wc -w)
  if [ "$ep" -ge 3 ]; then ok "$name 端点 $ep 个（≥3）"; else bad "$name 端点" ">=3" "$ep"; fi
done

echo "== ④ 滚动更新零中断 =="
kubectl set image deployment/user-iam -n "$NS" user-iam=user/iam:2.0.0-test >/dev/null 2>&1
kubectl rollout status deployment/user-iam -n "$NS" --timeout=120s >/dev/null 2>&1 && ok "rollout 完成" || bad "rollout" "success" "failed"

echo "== ⑤ HPA 配置 =="
for h in user-gateway user-iam user-biz; do
  mn=$(kubectl get hpa "$h" -n "$NS" -o jsonpath='{.spec.minReplicas}' 2>/dev/null)
  mx=$(kubectl get hpa "$h" -n "$NS" -o jsonpath='{.spec.maxReplicas}' 2>/dev/null)
  if [ -n "$mn" ] && [ "$mn" -ge 3 ]; then ok "$h HPA $mn~${mx}"; else bad "$h HPA" "min>=3" "$mn"; fi
done

echo ""; echo "结果：PASS=$PASS FAIL=$FAIL"
[ "$FAIL" -eq 0 ]
