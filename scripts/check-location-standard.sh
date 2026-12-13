#!/usr/bin/env bash
# dev-20261213-018：非标库位巡检（只读；不修改数据库、不写文件）。
#
# 口径（016 标准建位）：
#   标准名 ^[A-Z]区-(NN|00)架-(NN|00)层-(NN|00)格$
#   标准码 ^[RFSKDWM][A-Z]-R(NN|00)L(NN|00)B(NN|00)$，NN=两位数字，00=缺段占位
# 临时位（location_type=temp）走独立编码 ^[RFSKDWM]T-\d{4}$，不参与本标准巡检。
# 油墨仓（warehouse_id=3）库位由油墨模块按 INK-* 管理（保留行 INK-A1-01），
#   默认不参与本标准巡检；加 --include-ink 可一并纳入（纳入后 INK-* 会按非标列出）。
#
# 危险等级：🟢 只读（只跑 SELECT）。
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DB_USER="${DB_USER:-root}"
DB_PASS="${DB_PASS:-123456}"
DB_NAME="${DB_NAME:-jjx_erp_db}"

usage() {
  cat <<'EOF'
用法：bash scripts/check-location-standard.sh [--include-ink]
      bash scripts/check-location-standard.sh --help

非标库位巡检（🟢 只读）：列出名称不匹配标准名、或编码不匹配标准码、且库位类型不是 temp 的库位。
输出行数；0 行退出 0，有非标行退出 1。

标准名：^[A-Z]区-(\d{2}|00)架-(\d{2}|00)层-(\d{2}|00)格$
标准码：^[RFSKDWM][A-Z]-R(\d{2}|00)L(\d{2}|00)B(\d{2}|00)$
说明：00 表示缺段占位；临时位（type=temp）不在本巡检内；油墨仓(warehouse_id=3)
      默认排除（油墨模块按 INK-* 命名），--include-ink 可一并纳入。

前置：mysql 客户端可连 jjx_erp_db；可用 DB_HOST/DB_PORT/DB_USER/DB_PASS/DB_NAME 覆盖连接。
退出码：0=无非标库位；1=存在非标库位；2=参数或连接/查询失败。
EOF
}

INCLUDE_INK=0
for arg in "$@"; do
  case "$arg" in
    --help|-h) usage; exit 0 ;;
    --include-ink) INCLUDE_INK=1 ;;
    *) echo "未知参数：$arg" >&2; usage >&2; exit 2 ;;
  esac
done

command -v mysql >/dev/null 2>&1 || { echo "缺少 mysql 客户端" >&2; exit 2; }

export MYSQL_PWD="$DB_PASS"
MYSQL=(mysql -h"$DB_HOST" -P"$DB_PORT" -u"$DB_USER" --default-character-set=utf8mb4 -N -B "$DB_NAME")

NAME_RE='^[A-Z]区-([0-9]{2}|00)架-([0-9]{2}|00)层-([0-9]{2}|00)格$'
CODE_RE='^[RFSKDWM][A-Z]-R([0-9]{2}|00)L([0-9]{2}|00)B([0-9]{2}|00)$'

INK_FILTER=""
INK_NOTE=""
if [[ "$INCLUDE_INK" -eq 0 ]]; then
  INK_FILTER="AND l.warehouse_id <> 3"
  ink_rows="$("${MYSQL[@]}" -e "SELECT COUNT(*) FROM inventory_storage_location WHERE warehouse_id=3 AND COALESCE(location_type,'normal') <> 'temp'")"
  INK_NOTE="（已排除油墨仓(3) ${ink_rows} 行；--include-ink 可纳入）"
fi

rows="$("${MYSQL[@]}" -e "
SELECT l.location_id, w.warehouse_code, l.location_code, l.location_name,
       TRIM(BOTH ',' FROM CONCAT(
         IF(l.location_name COLLATE utf8mb4_bin NOT REGEXP '$NAME_RE','名称非标,',''),
         IF(l.location_code COLLATE utf8mb4_bin NOT REGEXP '$CODE_RE','编码非标','')
       )) AS issues
FROM inventory_storage_location l
JOIN inventory_warehouse w ON w.warehouse_id = l.warehouse_id
WHERE COALESCE(l.location_type,'normal') <> 'temp'
  $INK_FILTER
  AND (
    l.location_name COLLATE utf8mb4_bin NOT REGEXP '$NAME_RE'
    OR l.location_code COLLATE utf8mb4_bin NOT REGEXP '$CODE_RE'
  )
ORDER BY l.warehouse_id, l.location_code;")"

echo "== 非标库位巡检：标准名/标准码，排除临时位 =="
if [[ -n "$rows" ]]; then
  printf 'location_id\twarehouse_code\tlocation_code\tlocation_name\tissues\n'
  printf '%s\n' "$rows"
  count="$(printf '%s\n' "$rows" | wc -l)"
else
  count=0
fi
echo "非标库位：${count} 行${INK_NOTE}"

if [[ "$count" -eq 0 ]]; then
  echo "巡检通过：没有非标库位。"
  exit 0
fi
echo "巡检未通过：请按标准重建或修正以上库位（临时位请改用 temp 类型）。" >&2
exit 1
