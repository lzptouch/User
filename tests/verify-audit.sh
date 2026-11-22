#!/usr/bin/env bash
# 验证数据访问审计：非 ALL 范围用户调用受控表接口 → SQL 被数据权限改写 → 审计异步落库
export PATH="/Applications/Docker.app/Contents/Resources/bin:/usr/local/bin:/usr/bin:/bin:/opt/homebrew/bin:$PATH"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
rc(){ docker exec user-redis-1 redis-cli "$@" 2>/dev/null; }
mysql_biz(){ docker exec user-mysql-biz-1 mysql -uroot -proot123 user_opt -N -s -e "$1" 2>/dev/null; }
mysql_iam(){ docker exec user-mysql-1 mysql -uroot -proot123 user_iam -N -s -e "$1" 2>/dev/null; }

echo "== 清空审计表 =="
mysql_biz "TRUNCATE TABLE biz_audit_log;"

echo "== 准备 ORG 范围用户（data_scope=2 本机构）=="
mysql_iam "SELECT u.username, u.org_id, r.data_scope FROM sys_user u JOIN sys_user_role ur ON ur.user_id=u.id JOIN sys_role r ON r.id=ur.role_id WHERE u.username='e2e_user01';" | head -3

r=$(curl -s http://localhost:8080/api/auth/captcha)
u=$(printf '%s' "$r" | python3 -c "import sys,json;print(json.load(sys.stdin)['data']['uuid'])" 2>/dev/null)
c=$(rc GET "captcha:$u" | tr -d '\r')
at=$(curl -s -X POST http://localhost:8080/api/auth/login -H 'Content-Type: application/json' \
     -d "{\"username\":\"e2e_user01\",\"password\":\"Test@1234\",\"captchaUuid\":\"$u\",\"captchaCode\":\"$c\"}" \
     | python3 -c "import sys,json;d=json.load(sys.stdin);print((d.get('data') or {}).get('accessToken',''))" 2>/dev/null)
echo "普通用户 token 长度：${#at}"

echo "== 调用受控表接口（biz）=="
curl -s -o /dev/null "http://localhost:8080/api/biz/after/order/list?orgId=12&status=0" -H "Authorization: Bearer $at"
curl -s -o /dev/null "http://localhost:8080/api/biz/after/order/page-with-user?orgId=12&status=0&pageSize=50" -H "Authorization: Bearer $at"
sleep 2

echo "== 审计表内容 =="
mysql_biz "SELECT id,user_id,scope_code,table_code,action,cost_ms FROM biz_audit_log ORDER BY id DESC LIMIT 8;"
cnt=$(mysql_biz "SELECT COUNT(*) FROM biz_audit_log;")
echo "审计记录数：$cnt"
[ "${cnt:-0}" -ge 1 ] && echo "PASS  数据访问审计已异步落库" || echo "FAIL  没有审计记录"
