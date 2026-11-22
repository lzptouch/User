#!/usr/bin/env bash
# 验证网关熔断降级：
#   临时起一个网关实例，BIZ_URI 指向「死地址」→ 连续失败触发熔断 → 后续请求快速失败（503 + 统一 JSON）
set -u
export PATH="/Applications/Docker.app/Contents/Resources/bin:/usr/local/bin:/usr/bin:/bin:/opt/homebrew/bin:$PATH"
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"
PORT=8099
rc(){ docker exec user-redis-1 redis-cli "$@" 2>/dev/null; }

# ① 取一个可用 token
r=$(curl -s http://localhost:8080/api/auth/captcha)
u=$(printf '%s' "$r" | python3 -c "import sys,json;print(json.load(sys.stdin)['data']['uuid'])" 2>/dev/null)
c=$(rc GET "captcha:$u" | tr -d '\r')
AT=$(curl -s -X POST http://localhost:8080/api/auth/login -H 'Content-Type: application/json' \
     -d "{\"username\":\"admin\",\"password\":\"Admin@123\",\"captchaUuid\":\"$u\",\"captchaCode\":\"$c\"}" \
     | python3 -c "import sys,json;print((json.load(sys.stdin).get('data') or {}).get('accessToken',''))" 2>/dev/null)
[ -z "$AT" ] && { echo "SKIP  拿不到 token"; exit 0; }

# ② 临时网关：BIZ 指向不存在的端口
set -a; . ./.env 2>/dev/null; set +a
export SERVER_PORT=$PORT AUTH_URI=http://localhost:8081 USER_URI=http://localhost:8081 BIZ_URI=http://127.0.0.1:19999
export NACOS_ENABLED=false REDIS_HOST=localhost REDIS_PORT=6380
nohup java -jar user-gateway/target/user-gateway.jar > logs/gateway-cb-test.log 2>&1 &
GW_PID=$!
for i in $(seq 1 25); do code=$(curl -s -o /dev/null -w '%{http_code}' "http://localhost:$PORT/actuator/health" 2>/dev/null); [ "$code" = "200" ] && break; sleep 2; done

OUT=/tmp/cb-verify.out
echo "== 连续请求（下游不可达，观察熔断打开）=="
for i in $(seq 1 14); do
  resp=$(curl -s -w '|%{http_code}' "http://localhost:$PORT/api/biz/after/order/list?orgId=12&status=0" -H "Authorization: Bearer $AT" 2>/dev/null)
  code=${resp##*|}; body=${resp%|*}
  printf "  第 %d 次 → HTTP %s  %s\n" "$i" "$code" "$(printf '%s' "$body" | head -c 90)"
  printf "第 %d 次 → HTTP %s\n" "$i" "$code" >> "$OUT"
  sleep 0.3
done

kill $GW_PID 2>/dev/null
wait $GW_PID 2>/dev/null

echo ""
echo "== 断言 =="
# 统计：前几次是 500（下游不可达），之后应出现 503（熔断打开）
ok_count=$(grep -c "HTTP 503" "$OUT" 2>/dev/null || true)
echo "熔断后快速失败次数：$ok_count"
if [ "${ok_count:-0}" -ge 3 ]; then
  echo "PASS  熔断降级生效（连续失败达阈值后快速失败 503）"
else
  echo "FAIL  熔断未生效"
fi
