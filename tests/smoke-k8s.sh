#!/usr/bin/env bash
# user-iam 集成冒烟（K8s 版）：与 tests/smoke.sh 同口径，
# 区别仅在于 Redis/MySQL 通过 kubectl exec 访问（需先 port-forward 网关到 :8080）
# 用法：bash tests/smoke-k8s.sh   （BASE 环境变量可覆盖网关地址）
set -u
BASE="${BASE:-http://localhost:8080}"
NS="${NS:-user}"
PASS=0; FAIL=0
ok(){ PASS=$((PASS+1)); echo "PASS  $1"; }
bad(){ FAIL=$((FAIL+1)); echo "FAIL  $1 (expect=$2 got=$3)"; }
chk(){ if [ "$2" = "$3" ]; then ok "$1"; else bad "$1" "$2" "$3"; fi; }
rc(){ kubectl exec -n "$NS" deploy/redis -- redis-cli "$@" 2>/dev/null; }
sql(){ kubectl exec -n "$NS" deploy/mysql -- mysql -uroot -proot123 user_iam -N -s -e "$1" 2>/dev/null; }
jget(){ python3 -c "import sys,json;d=json.load(sys.stdin);print(d.get('code'))" 2>/dev/null; }
jlen(){ python3 -c "import sys,json;d=json.load(sys.stdin);v=d.get('data');print(len(v) if isinstance(v,list) else 0)" 2>/dev/null; }

cap(){ r=$(curl -s "$BASE/api/auth/captcha"); u=$(printf '%s' "$r"|python3 -c "import sys,json;print(json.load(sys.stdin)['data']['uuid'])" 2>/dev/null); c=$(rc GET "captcha:$u"|tr -d '\r'); echo "$u|$c"; }
login(){ cc=$(cap); u=${cc%%|*}; c=${cc##*|}; curl -s -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' -d "{\"username\":\"$1\",\"password\":\"$2\",\"captchaUuid\":\"$u\",\"captchaCode\":\"$c\"}" | python3 -c "import sys,json;print((json.load(sys.stdin).get('data') or {}).get('accessToken',''))" 2>/dev/null; }

echo "== 前置清理（保证可重复执行 + 夹具自愈）=="
sql "DELETE FROM sys_user WHERE username IN ('smoke_u1','smoke_u2');" >/dev/null
if [ -z "$(sql "SELECT id FROM sys_user WHERE username='e2e_user01';")" ]; then
  cc=$(cap); u=${cc%%|*}; c=${cc##*|}
  curl -s -o /dev/null -X POST "$BASE/api/auth/register" -H 'Content-Type: application/json' \
    -d "{\"username\":\"e2e_user01\",\"password\":\"Test@1234\",\"confirmPassword\":\"Test@1234\",\"nickname\":\"端到端用户\",\"captchaUuid\":\"$u\",\"captchaCode\":\"$c\"}"
fi
sql "UPDATE sys_user SET org_id=12,status=1 WHERE username='e2e_user01';" >/dev/null
sql "UPDATE sys_role SET data_scope=1 WHERE role_code='ROLE_ADMIN';" >/dev/null
sql "UPDATE sys_role SET data_scope=2 WHERE role_code='ROLE_USER';" >/dev/null
UID_U=$(sql "SELECT id FROM sys_user WHERE username='e2e_user01';")
rc FLUSHDB >/dev/null; echo "  cleaned（e2e_user01 id=${UID_U}）"

echo "== 认证链路 =="
cc=$(cap); u=${cc%%|*}; c=${cc##*|}
chk "T1 验证码返回" "ok" "$([ -n "$u" ] && [ -n "$c" ] && echo ok || echo empty)"
R=$(curl -s -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' -d "{\"username\":\"admin\",\"password\":\"wrong\",\"captchaUuid\":\"$u\",\"captchaCode\":\"$c\"}")
chk "T2 错误密码→10002" "10002" "$(printf '%s' "$R"|jget)"
cc=$(cap); u=${cc%%|*}; c=${cc##*|}
curl -s -o /dev/null -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' -d "{\"username\":\"admin\",\"password\":\"wrong\",\"captchaUuid\":\"$u\",\"captchaCode\":\"$c\"}"
R=$(curl -s -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' -d "{\"username\":\"admin\",\"password\":\"Admin@123\",\"captchaUuid\":\"$u\",\"captchaCode\":\"$c\"}")
chk "T3 验证码一次性→10003" "10003" "$(printf '%s' "$R"|jget)"
cc=$(cap); u=${cc%%|*}; c=${cc##*|}
R=$(curl -s -X POST "$BASE/api/auth/register" -H 'Content-Type: application/json' -d "{\"username\":\"smoke_u1\",\"password\":\"Test@1234\",\"confirmPassword\":\"Test@1234\",\"nickname\":\"冒烟用户\",\"captchaUuid\":\"$u\",\"captchaCode\":\"$c\"}")
chk "T4 注册→0" "0" "$(printf '%s' "$R"|jget)"
cc=$(cap); u=${cc%%|*}; c=${cc##*|}
R=$(curl -s -X POST "$BASE/api/auth/register" -H 'Content-Type: application/json' -d "{\"username\":\"smoke_u1\",\"password\":\"Test@1234\",\"confirmPassword\":\"Test@1234\",\"nickname\":\"冒烟用户\",\"captchaUuid\":\"$u\",\"captchaCode\":\"$c\"}")
chk "T5 重复注册→10001" "10001" "$(printf '%s' "$R"|jget)"

echo "== 登录与鉴权 =="
AT=$(login admin 'Admin@123')
chk "T6 admin 登录" "ok" "$([ -n "$AT" ] && echo ok || echo empty)"
AT_U=$(login e2e_user01 'Test@1234')
chk "T7 普通用户登录" "ok" "$([ -n "$AT_U" ] && echo ok || echo empty)"
chk "T8 无 token→401" "401" "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/users/page")"
 R=$(curl -s -X POST "$BASE/api/users" -H "Authorization: Bearer $AT_U" -H 'Content-Type: application/json' -d '{"username":"xtest01","password":"Test@1234","confirmPassword":"Test@1234","nickname":"测试","roleIds":[1]}')
chk "T9 普通用户建用户→10007" "10007" "$(printf '%s' "$R"|jget)"
R=$(curl -s "$BASE/api/profile" -H "Authorization: Bearer $AT")
chk "T10 /api/profile" "0" "$(printf '%s' "$R"|jget)"

echo "== 数据权限（核心）=="
S=$(rc GET 'perm:scope:1'); echo "$S" | grep -q '"scope":1' && ok "T11 admin scope=ALL" || bad "T11 admin scope" "scope=1" "$S"
S=$(rc GET "perm:scope:$UID_U"); echo "$S" | grep -q '"scope":2' && ok "T12 普通用户 scope=ORG" || bad "T12 普通用户 scope" "scope=2" "$S"
A=$(curl -s "$BASE/api/biz/after/order/list?orgId=12&status=0" -H "Authorization: Bearer $AT" | jlen)
chk "T13 admin(ALL) 查 org12" "20" "$A"
U=$(curl -s "$BASE/api/biz/after/order/list?orgId=12&status=0" -H "Authorization: Bearer $AT_U" | jlen)
chk "T14 ORG 用户查本机构" "20" "$U"
V=$(curl -s "$BASE/api/biz/after/order/list?orgId=99&status=0" -H "Authorization: Bearer $AT_U" | jlen)
chk "T15 ORG 用户越权查 org99→0" "0" "$V"
W=$(curl -s "$BASE/api/biz/after/order/list?orgId=30&status=0" -H "Authorization: Bearer $AT" | jlen)
chk "T16 admin 查 org30 有数据" "20" "$W"

echo "== 令牌生命周期 =="
R=$(curl -s -X POST "$BASE/api/auth/logout" -H "Authorization: Bearer $AT_U")
chk "T17 登出→0" "0" "$(printf '%s' "$R"|jget)"
chk "T18 登出后旧 token→401" "401" "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/profile" -H "Authorization: Bearer $AT_U")"

echo ""
echo "结果：PASS=$PASS FAIL=$FAIL"
[ "$FAIL" -eq 0 ]
