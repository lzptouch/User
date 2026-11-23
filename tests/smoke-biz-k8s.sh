#!/usr/bin/env bash
# user-biz 接口冒烟（K8s 版）：与 user-biz/scripts/smoke-biz.sh 同口径，
# 区别仅在于 MySQL 通过 kubectl exec 访问（需先 port-forward biz 到 :8090）
# 用法：bash tests/smoke-biz-k8s.sh   （BASE 环境变量可覆盖）
set -u
BASE="${BASE:-http://localhost:8090}"
NS="${NS:-user}"
PASS=0; FAIL=0
ok(){ PASS=$((PASS+1)); echo "PASS  $1"; }
bad(){ FAIL=$((FAIL+1)); echo "FAIL  $1 (expect=$2 got=$3)"; }
chk(){ if [ "$2" = "$3" ]; then ok "$1"; else bad "$1" "$2" "$3"; fi; }
code(){ curl -s -o /dev/null -w '%{http_code}' "$1"; }
len(){ python3 -c "import sys,json;d=json.load(sys.stdin);v=d.get('data');print(len(v) if isinstance(v,list) else 0)" 2>/dev/null; }
sql(){ kubectl exec -n "$NS" deploy/mysql-biz -- mysql -uroot -proot123 user_opt -N -s -e "$1" 2>/dev/null; }

echo "== 基础 =="
chk "健康检查" "200" "$(code "$BASE/after/health")"
chk "演示页 index.html" "200" "$(code "$BASE/index.html")"
chk "before 列表" "200" "$(code "$BASE/before/order/list?orgId=12&status=0")"
chk "after 列表" "200" "$(code "$BASE/after/order/list?orgId=12&status=0")"

echo "== 8 个优化案例端点 =="
chk "案例1/2 列表" "200" "$(code "$BASE/after/order/list?orgId=12&status=0")"
chk "案例3 深分页(延迟关联)" "200" "$(code "$BASE/after/log/page?pageNum=20001&pageSize=20")"
chk "案例3 游标分页" "200" "$(code "$BASE/after/log/page?lastId=400000&pageSize=20")"
PHONE=$(sql "SELECT phone FROM sys_user LIMIT 1")
chk "案例4 手机号(String)" "200" "$(code "$BASE/after/user/by-phone?phone=$PHONE")"
chk "案例4 手机号(Long,对照)" "200" "$(code "$BASE/before/user/by-phone?phone=$PHONE")"
chk "案例5 OR 拆分检索" "200" "$(code "$BASE/after/order/search?orgId=12&status=0")"
chk "案例6 列表带姓名" "200" "$(code "$BASE/after/order/page-with-user?orgId=12&status=0&pageSize=50")"
chk "案例7 汇总表统计" "200" "$(code "$BASE/after/stat?orgId=12")"
chk "案例8 瘦身列表" "200" "$(code "$BASE/after/order/page-thin?orgId=12")"
chk "案例8 详情单查" "200" "$(code "$BASE/after/order/1")"

echo "== 优化语义（before/after 结果一致）=="
B=$(curl -s "$BASE/before/order/list?orgId=12&status=0" | len)
A=$(curl -s "$BASE/after/order/list?orgId=12&status=0" | len)
chk "列表条数一致" "$B" "$A"
BB=$(curl -s "$BASE/before/order/page-with-user?orgId=12&status=0&pageSize=50" | len)
AB=$(curl -s "$BASE/after/order/page-with-user?orgId=12&status=0&pageSize=50" | len)
chk "带姓名列表条数一致" "$BB" "$AB"

echo "== 状态流转（CAS）=="
OID=$(sql "SELECT id FROM biz_order WHERE org_id=12 AND status=0 LIMIT 1")
R1=$(curl -s -X POST "$BASE/after/order/$OID/status?orgId=12&from=0&to=1" | python3 -c "import sys,json;print(json.load(sys.stdin)['code'])" 2>/dev/null)
chk "0→1 流转" "0" "$R1"
R2=$(curl -s -X POST "$BASE/after/order/$OID/status?orgId=12&from=0&to=1" | python3 -c "import sys,json;print(json.load(sys.stdin)['code'])" 2>/dev/null)
chk "重复流转被 CAS 拦截" "409" "$R2"

echo ""
echo "结果：PASS=$PASS FAIL=$FAIL"
[ "$FAIL" -eq 0 ]
