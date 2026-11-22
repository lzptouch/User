#!/usr/bin/env bash
# 重启三服务（本地开发用）
set -u
export PATH="/Applications/Docker.app/Contents/Resources/bin:/usr/local/bin:/usr/bin:/bin:/opt/homebrew/bin:$PATH"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

echo "==> 停止旧进程"
for name in user-iam user-biz user-gateway; do
  pid=$(jps -l 2>/dev/null | awk -v n="$name" '$2 ~ n {print $1}')
  [ -n "$pid" ] && kill "$pid" 2>/dev/null && echo "  stopped $name ($pid)"
done
sleep 2

[ -f .env ] && { set -a; . ./.env; set +a; }

export NACOS_ENABLED=false
export REDIS_HOST=${REDIS_HOST:-localhost}
export REDIS_PORT=${REDIS_PORT:-6380}
export MYSQL_PASSWORD=${MYSQL_PASSWORD:-root123}
export AUTH_URI=${AUTH_URI:-http://localhost:8081}
export USER_URI=${USER_URI:-http://localhost:8081}
export BIZ_URI=${BIZ_URI:-http://localhost:8090}

echo "==> 启动 user-iam (8081, 库 :3307)"
MYSQL_HOST=localhost MYSQL_PORT=3307 nohup java -jar user-iam/target/user-iam.jar > logs/iam.log 2>&1 &
echo "==> 启动 user-biz (8090, 库 :3308)"
MYSQL_HOST=localhost MYSQL_PORT=3308 nohup java -jar user-biz/target/user-biz.jar > logs/biz.log 2>&1 &
echo "==> 启动 user-gateway (8080)"
nohup java -jar user-gateway/target/user-gateway.jar > logs/gateway.log 2>&1 &

for i in $(seq 1 40); do
  c1=$(curl -s -o /dev/null -w '%{http_code}' http://localhost:8081/actuator/health 2>/dev/null)
  c2=$(curl -s -o /dev/null -w '%{http_code}' http://localhost:8090/after/health 2>/dev/null)
  c3=$(curl -s -o /dev/null -w '%{http_code}' http://localhost:8080/actuator/health 2>/dev/null)
  if [ "$c1$c2$c3" = "200200200" ]; then
    echo "==> 全部就绪 (iam=$c1 biz=$c2 gw=$c3)"
    exit 0
  fi
  sleep 3
done
echo "==> 未全部就绪 iam=$c1 biz=$c2 gw=$c3"
for f in logs/iam.log logs/biz.log logs/gateway.log; do
  echo "--- $f"; grep -m1 -A3 "Description:\|Caused by" "$f" 2>/dev/null | cut -c1-160
done
exit 1
