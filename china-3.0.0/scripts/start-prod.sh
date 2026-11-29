#!/usr/bin/env sh
# ============================================================================
#  生产启动入口（单一环境配置体系 W8）
#
#  本地开发即唯一标准运行环境，部署到客户服务器只改配置值、不切换 Profile。
#  本脚本做进程启动前的关键配置预检，防止带着缺失/占位的配置直接上线：
#    - 数据库地址（不能依赖 127.0.0.1 的开发默认值）
#    - JWT / PII 密钥
#    - CORS 来源
#
#  用法：
#    DB_URL=... DB_USERNAME=... DB_PASSWORD=... \
#    JWT_SECRET=... PII_PEPPER=... PHONE_ENCRYPTION_KEY_V1=... \
#    CORS_ALLOWED_ORIGINS=https://admin.example.com \
#    ./scripts/start-prod.sh                # 真正启动
#
#    ... ./scripts/start-prod.sh --check    # 只校验参数，不启动
#
#  注意：直接 `java -jar` 仍可绕过本脚本。绕过时应用内 StartupGuard 仍会校验
#  密钥与配置合法性，但"数据库指向本机 / CORS 留默认值"这类部署级问题
#  只能由本脚本在进程启动前拦下——这是保留本脚本的意义。
# ============================================================================
set -eu

JAR="${JAR:-target/zhichi-backend-0.0.1-SNAPSHOT.jar}"

CHECK_ONLY=0
if [ "${1:-}" = "--check" ]; then
  CHECK_ONLY=1
  shift
fi

fail() {
  echo "[start-prod] 拒绝启动：$1" >&2
  exit 2
}

# ---------- 1. 数据库必须显式指向客户实例（不能依赖开发默认值 127.0.0.1） ----------
[ -n "${DB_URL:-}" ] || fail "未设置 DB_URL（部署必须指向客户数据库，不能依赖开发默认值）"
case "${DB_URL}" in
  *127.0.0.1*|*localhost*|*0.0.0.0*) fail "DB_URL 指向本机（127.0.0.1 / localhost）：部署必须使用客户数据库地址" ;;
esac
[ -n "${DB_USERNAME:-}" ] || fail "未设置 DB_USERNAME（数据库账号必须显式提供）"

# ---------- 2. 密钥存在性（不打印值，只检查是否为空） ----------
for v in JWT_SECRET PII_PEPPER PHONE_ENCRYPTION_KEY_V1; do
  eval "val=\${$v:-}"
  [ -n "$val" ] || fail "未设置 $v（密钥必须由环境变量注入）"
done

# ---------- 3. CORS 来源必须显式、且不含通配符 ----------
[ -n "${CORS_ALLOWED_ORIGINS:-}" ] || fail "未设置 CORS_ALLOWED_ORIGINS（部署必须显式列出管理后台来源）"
case "${CORS_ALLOWED_ORIGINS}" in
  *"*"*) fail "CORS_ALLOWED_ORIGINS 含通配符（*），部署禁止" ;;
esac

# ---------- 4. 产物检查 ----------
[ -f "$JAR" ] || fail "找不到 jar：${JAR}（先执行 ./mvnw -DskipTests package）"

if [ "$CHECK_ONLY" = "1" ]; then
  echo "[start-prod] 校验通过：db=${DB_USERNAME}@... cors=${CORS_ALLOWED_ORIGINS}（未启动）"
  exit 0
fi

echo "[start-prod] 启动：jar=${JAR}"
# exec 让 java 接管本进程，信号（SIGTERM）能直接送达应用，便于优雅停机
exec java ${JAVA_OPTS:-} -jar "$JAR" "$@"
