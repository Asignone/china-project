#!/usr/bin/env bash
# ============================================================================
#  本地开发启动脚本（Maven Wrapper + spring-boot:run）
#
#  为什么需要它：
#    1. 本机 JAVA_HOME 已设置，但 PATH 里没有 java，mvnw 之前必须补 PATH；
#    2. .env 里的 REDIS_HOST 指向虚拟机（192.168.141.129），经常不通，
#       可以用 --redis-host 临时覆盖，不改 .env、不改代码；
#    3. 8080 被占用时直接给出提示，而不是抛一堆 BindException。
#
#  用法：
#    ./scripts/start-dev.sh                        # 默认 8080
#    ./scripts/start-dev.sh --port 8081            # 换端口
#    ./scripts/start-dev.sh --redis-host 192.168.141.129
#    SERVER_PORT=8081 ./scripts/start-dev.sh       # 环境变量同样生效
#    ./scripts/start-dev.sh -- --debug             # `--` 之后的参数原样传给 spring-boot:run
#
#  配置来源保持不变：项目根目录 application.properties + .env，
#  本脚本只用环境变量覆盖当前这一次进程。
# ============================================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP_HOME="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${APP_HOME}"

# 本机 JDK 位置（JAVA_HOME 已设置但 PATH 缺失时用它兜底）
DEFAULT_JAVA_HOME="D:/idea 2025/JAVA"

usage() {
  cat <<'EOF'
用法: ./scripts/start-dev.sh [选项] [-- <mvn 参数>]

选项:
  --port <n>         服务端口（默认取 SERVER_PORT，否则 8080）
  --redis-host <h>   覆盖 REDIS_HOST（临时顶掉 .env 里的地址）
  --redis-port <p>   覆盖 REDIS_PORT（默认 6379）
  -h, --help         显示本帮助

示例:
  ./scripts/start-dev.sh
  ./scripts/start-dev.sh --port 8081 --redis-host 127.0.0.1
EOF
}

PORT="${SERVER_PORT:-8080}"
REDIS_HOST_OVERRIDE=""
REDIS_PORT_OVERRIDE=""
MVN_ARGS=()

while [ $# -gt 0 ]; do
  case "$1" in
    --port)
      [ $# -ge 2 ] || { echo "[start-dev] --port 缺少参数" >&2; exit 2; }
      PORT="$2"; shift 2 ;;
    --port=*)       PORT="${1#*=}"; shift ;;
    --redis-host)
      [ $# -ge 2 ] || { echo "[start-dev] --redis-host 缺少参数" >&2; exit 2; }
      REDIS_HOST_OVERRIDE="$2"; shift 2 ;;
    --redis-host=*) REDIS_HOST_OVERRIDE="${1#*=}"; shift ;;
    --redis-port)
      [ $# -ge 2 ] || { echo "[start-dev] --redis-port 缺少参数" >&2; exit 2; }
      REDIS_PORT_OVERRIDE="$2"; shift 2 ;;
    --redis-port=*) REDIS_PORT_OVERRIDE="${1#*=}"; shift ;;
    -h|--help)      usage; exit 0 ;;
    --)             shift; MVN_ARGS=("$@"); break ;;
    *)              echo "[start-dev] 未知参数：$1" >&2; usage >&2; exit 2 ;;
  esac
done

# ---------- 1. 补齐 java 到 PATH ----------
if ! command -v java >/dev/null 2>&1; then
  JH="${JAVA_HOME:-$DEFAULT_JAVA_HOME}"
  JH="${JH//\\//}"                      # Windows 反斜杠路径转成 /，bash 才认
  if [ -x "${JH}/bin/java" ] || [ -x "${JH}/bin/java.exe" ]; then
    export JAVA_HOME="$JH"
    export PATH="${JH}/bin:${PATH}"
  else
    echo "[start-dev] 找不到 java：JAVA_HOME=${JH} 下没有 bin/java" >&2
    echo "           请安装 JDK 17，或 export JAVA_HOME 指向 JDK 目录" >&2
    exit 1
  fi
fi

JAVA_VERSION="$(java -version 2>&1 | head -n 1 | tr -d '\r')"

# ---------- 2. Redis 覆盖与连通性预检 ----------
[ -n "$REDIS_HOST_OVERRIDE" ] && export REDIS_HOST="$REDIS_HOST_OVERRIDE"
[ -n "$REDIS_PORT_OVERRIDE" ] && export REDIS_PORT="$REDIS_PORT_OVERRIDE"

env_get() { # 从 .env 读一个键（文件不存在也不报错）
  [ -f .env ] || return 0
  grep -E "^$1=" .env 2>/dev/null | tail -n 1 | cut -d= -f2- | tr -d '\r'
}
REDIS_H="${REDIS_HOST:-$(env_get REDIS_HOST)}"
REDIS_H="${REDIS_H:-127.0.0.1}"
REDIS_P="${REDIS_PORT:-$(env_get REDIS_PORT)}"
REDIS_P="${REDIS_P:-6379}"

REDIS_STATE="未检测"
if command -v timeout >/dev/null 2>&1; then
  if timeout 2 bash -c "exec 3<>/dev/tcp/${REDIS_H}/${REDIS_P}" 2>/dev/null; then
    REDIS_STATE="可连通"
  else
    REDIS_STATE="连不上（/actuator/health 会是 DOWN）"
  fi
fi

# ---------- 3. 端口占用预检 ----------
if netstat -ano 2>/dev/null | grep -E "[:.]${PORT}[[:space:]]" | grep -q "LISTENING"; then
  echo "[start-dev] 端口 ${PORT} 已被占用：" >&2
  netstat -ano 2>/dev/null | grep -E "[:.]${PORT}[[:space:]]" | grep "LISTENING" | head -n 3 >&2
  echo "           换个端口：./scripts/start-dev.sh --port 8081" >&2
  exit 1
fi

# ---------- 4. 启动 ----------
export SERVER_PORT="$PORT"
echo "============================================================"
echo " zhichi-backend 本地启动"
echo "   目录   ${APP_HOME}"
echo "   端口   ${SERVER_PORT}      接口前缀 /api/v1"
echo "   Java   ${JAVA_VERSION}"
echo "   Redis  ${REDIS_H}:${REDIS_P}  ${REDIS_STATE}"
echo "   健康   http://localhost:${SERVER_PORT}/actuator/health"
echo "============================================================"

exec ./mvnw -DskipTests spring-boot:run ${MVN_ARGS[@]+"${MVN_ARGS[@]}"}
