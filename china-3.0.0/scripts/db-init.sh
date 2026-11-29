#!/usr/bin/env bash
# =============================================================================
#  db-init.sh — 执瓷唯一数据库初始化入口
#
#  做什么：
#    1. 从工程根目录 .env 读连接参数（不在代码里写死口令）；
#    2. 目标库不存在则创建（utf8mb4 / utf8mb4_unicode_ci）；
#    3. 对已有数据的库先备份到仓库外目录；
#    4. 执行唯一的 db/init.sql（完整结构 + 必要基础数据），随后打印自检计数。
#
#  用法：
#    scripts/db-init.sh                    # 初始化 .env 里 DB_URL 指向的库
#    scripts/db-init.sh china_init_check   # 初始化/补齐指定库（隔离验证用）
#    scripts/db-init.sh --verify-only      # 只打印自检计数，不执行初始化
#    scripts/db-init.sh --no-backup        # 跳过备份（仅限确认过的空库）
#
#  备份目录：${ZHICHI_BACKUP_DIR:-<仓库父目录>/zhichi-db-backup}，不在 Git 仓库内。
#  依赖：mysql / mysqldump 客户端（本机在 "D:/MySQL Server 8.0/bin"）。
# =============================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

TARGET_DB=""
DO_BACKUP=1
VERIFY_ONLY=0
for arg in "$@"; do
  case "$arg" in
    --no-backup)   DO_BACKUP=0 ;;
    --verify-only) VERIFY_ONLY=1 ;;
    -h|--help)     sed -n '2,22p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*)            echo "未知参数：$arg" >&2; exit 2 ;;
    *)             TARGET_DB="$arg" ;;
  esac
done

ENV_FILE="$ROOT/.env"
if [[ ! -f "$ENV_FILE" ]]; then
  echo "[FAIL] 缺少 $ENV_FILE（数据库口令只放这里，不入库）" >&2
  exit 1
fi
env_get() {
  local key="$1" default="${2:-}" val
  val="$(grep -E "^[[:space:]]*${key}[[:space:]]*=" "$ENV_FILE" | tail -1 | sed -E "s/^[[:space:]]*${key}[[:space:]]*=[[:space:]]*//" || true)"
  val="$(printf '%s' "$val" | sed -E 's/[[:space:]]+$//; s/^"(.*)"$/\1/; s/^'\''(.*)'\''$/\1/')"
  if [[ -z "$val" ]]; then printf '%s' "$default"; else printf '%s' "$val"; fi
}

DB_URL="$(env_get DB_URL 'jdbc:mysql://127.0.0.1:3306/china')"
DB_USERNAME="$(env_get DB_USERNAME root)"
DB_PASSWORD="$(env_get DB_PASSWORD '')"
URL_BODY="${DB_URL#jdbc:mysql://}"
HOSTPORT="${URL_BODY%%/*}"
DBNPART="${URL_BODY#*/}"
URL_DB="${DBNPART%%\?*}"
DB_HOST="${HOSTPORT%%:*}"
DB_PORT="${HOSTPORT##*:}"
[[ "$DB_PORT" == "$DB_HOST" ]] && DB_PORT="3306"
DB_NAME="${TARGET_DB:-$URL_DB}"

MYSQL_BIN="${MYSQL_BIN:-}"
DUMP_BIN="${DUMP_BIN:-}"
if [[ -z "$MYSQL_BIN" ]]; then
  if command -v mysql >/dev/null 2>&1; then MYSQL_BIN="mysql"
  elif [[ -x "/d/MySQL Server 8.0/bin/mysql.exe" ]]; then MYSQL_BIN="/d/MySQL Server 8.0/bin/mysql.exe"
  elif [[ -x "D:/MySQL Server 8.0/bin/mysql.exe" ]]; then MYSQL_BIN="D:/MySQL Server 8.0/bin/mysql.exe"
  else echo "[FAIL] 找不到 mysql 客户端，请用 MYSQL_BIN=/path/to/mysql 指定" >&2; exit 1; fi
fi
if [[ -z "$DUMP_BIN" ]]; then
  if command -v mysqldump >/dev/null 2>&1; then DUMP_BIN="mysqldump"
  elif [[ -x "/d/MySQL Server 8.0/bin/mysqldump.exe" ]]; then DUMP_BIN="/d/MySQL Server 8.0/bin/mysqldump.exe"
  elif [[ -x "D:/MySQL Server 8.0/bin/mysqldump.exe" ]]; then DUMP_BIN="D:/MySQL Server 8.0/bin/mysqldump.exe"
  else DUMP_BIN=""; fi
fi
export MYSQL_PWD="$DB_PASSWORD"

admin_sql() { "$MYSQL_BIN" --protocol=TCP -h"$DB_HOST" -P"$DB_PORT" -u"$DB_USERNAME" --default-character-set=utf8mb4 "$@"; }
run_sql() { admin_sql "$DB_NAME" < "$1"; }

verify() {
  echo "[..] 自检：表/账号/店铺/作品/订单/评价/售后/券/会话"
  admin_sql "$DB_NAME" -t <<'SQL'
SELECT
  (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()) AS tables_cnt,
  (SELECT COUNT(*) FROM user_account) AS users,
  (SELECT COUNT(*) FROM shop) AS shops,
  (SELECT COUNT(*) FROM product) AS products,
  (SELECT COUNT(*) FROM orders) AS orders,
  (SELECT COUNT(*) FROM product_review) AS reviews,
  (SELECT COUNT(*) FROM aftersale_request) AS aftersales,
  (SELECT COUNT(*) FROM user_coupon) AS coupons,
  (SELECT COUNT(*) FROM conversation) AS conversations;
SQL
}

echo "=============================================================="
echo " 执瓷数据库初始化（单一入口）"
echo "   目标：$DB_NAME @ $DB_HOST:$DB_PORT   账号：$DB_USERNAME"
echo "=============================================================="

if [[ "$VERIFY_ONLY" -eq 1 ]]; then
  verify
  exit 0
fi

if [[ ! -f "$ROOT/db/init.sql" ]]; then
  echo "[FAIL] 缺少 db/init.sql" >&2; exit 1
fi

admin_sql -e "CREATE DATABASE IF NOT EXISTS \`$DB_NAME\` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"

TABLE_COUNT="$(admin_sql -N -B -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$DB_NAME';")"
if [[ "$DO_BACKUP" -eq 1 && "$TABLE_COUNT" -gt 0 && -n "$DUMP_BIN" ]]; then
  BACKUP_DIR="${ZHICHI_BACKUP_DIR:-$(cd "$ROOT/.." && pwd)/zhichi-db-backup}"
  mkdir -p "$BACKUP_DIR"
  STAMP="$(date +%Y%m%d_%H%M%S)"
  BACKUP_FILE="$BACKUP_DIR/${DB_NAME}_${STAMP}.sql"
  echo "[..] 目标库已有 $TABLE_COUNT 张表，先备份到仓库外 → $BACKUP_FILE"
  "$DUMP_BIN" --protocol=TCP -h"$DB_HOST" -P"$DB_PORT" -u"$DB_USERNAME" \
    --single-transaction --set-gtid-purged=OFF --default-character-set=utf8mb4 \
    --routines --triggers --events "$DB_NAME" > "$BACKUP_FILE"
  echo "[ok] 备份完成：$(wc -c < "$BACKUP_FILE") 字节"
fi

echo "[..] 执行 db/init.sql"
run_sql "$ROOT/db/init.sql"
echo "[ok] 初始化完成"
verify
