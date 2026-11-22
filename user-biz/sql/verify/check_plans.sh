#!/usr/bin/env bash
# 执行计划断言：优化前后 EXPLAIN 关键字段自动校验（CI 可跑）
# 用法：bash user-biz/sql/verify/check_plans.sh
set -euo pipefail

MYSQL="docker exec user-mysql-biz-1 mysql -uroot -proot123 user_opt -N -e"
PASS=0; FAIL=0

assert_contains() { # $1=SQL  $2=期望包含  $3=描述
  local plan
  plan=$($MYSQL "EXPLAIN $1" 2>/dev/null || true)
  if echo "$plan" | grep -q "$2"; then
    PASS=$((PASS+1)); echo "PASS  $3"
  else
    FAIL=$((FAIL+1)); echo "FAIL  $3"; echo "  EXPLAIN: $plan"
  fi
}

echo "== 优化后：命中预期计划 =="
assert_contains "SELECT * FROM biz_order WHERE org_id=12 AND status=0 ORDER BY created_at DESC LIMIT 20" \
                "idx_org_status_time" "案例1 after：命中联合索引"
assert_contains "SELECT id,order_no,status,created_at FROM biz_order WHERE org_id=12 AND status=0 ORDER BY created_at DESC LIMIT 20" \
                "Using index" "案例2 after：覆盖索引"
assert_contains "SELECT * FROM opt_log WHERE id < 4000000 ORDER BY id DESC LIMIT 20" \
                "range" "案例3 after：游标走 range"
assert_contains "SELECT id,username,phone FROM sys_user WHERE phone='13100000000'" \
                "idx_phone" "案例4 after：手机号索引可用"
# 函数包裹索引列失效的对照：带索引前缀的范围查询可以走 range，DATE() 包裹则只能 ALL
assert_contains "SELECT * FROM biz_order WHERE org_id=12 AND status=2 AND created_at >= '2023-05-01' AND created_at < '2023-06-01'" \
                "range" "案例4b：带前缀的时间范围走 range"
assert_contains "SELECT * FROM biz_order WHERE org_id=12 AND status=2 AND DATE(created_at) = '2023-05-15'" \
                "Using where" "案例4c：DATE() 包裹后只能过滤（对照）"

echo "== 优化前：必须能复现旧问题（反例断言） =="
assert_contains "SELECT * FROM biz_order IGNORE INDEX (idx_org_status_time, idx_cover) WHERE org_id=12 AND status=0 ORDER BY created_at DESC LIMIT 20" \
                "Using filesort" "案例1 before：复现 filesort"
assert_contains "SELECT * FROM sys_user WHERE phone=13100000000" \
                "ALL" "案例4 before：隐式转换全表扫"
assert_contains "SELECT * FROM opt_log ORDER BY id DESC LIMIT 400000, 20" \
                "Backward index scan" "案例3 before：深分页全索引反向扫描（扫40万行取20）"

echo ""
echo "结果：PASS=$PASS FAIL=$FAIL"
[ "$FAIL" -eq 0 ]
