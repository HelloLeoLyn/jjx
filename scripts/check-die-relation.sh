#!/usr/bin/env bash
# check-die-relation.sh —— 刀模↔机种号关联体检（只读）
#
# 背景（dev-20261205-005）：机种号不在 engineering_die，只存在 engineering_resource_product_rel.machine_model。
#   2026-12-04 一次「清理测试数据」把 7815 条关联整表 TRUNCATE 掉，刀模 6407 条全在、机种号全没，
#   页面只看到一堆 DM 编号，按机种反查/搜索全部失效。本检查用来在清理后或日常巡检时立刻暴露这种状态。
#
# 危险等级：🟢 只读（仅 COUNT 与 SELECT）。
# 用法：bash scripts/check-die-relation.sh [--help]
# 退出码：0=通过（可含警告）；1=关联缺失/悬空/空机种号，或数据库不可达。
set -uo pipefail

DB_NAME="${JJX_DB_NAME:-jjx_erp_db}"
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DB_USER="${DB_USER:-root}"
export MYSQL_PWD="${DB_PASS:-123456}"
MYSQL=(mysql -h"$DB_HOST" -P"$DB_PORT" -u"$DB_USER" --connect-timeout=5 --default-character-set=utf8mb4 -N -B "$DB_NAME")
REL_TABLE="engineering_resource_product_rel"

usage() {
  cat <<'EOF'
用途：只读体检「刀模↔机种号」关联是否还在。
      ① 刀模数（engineering_die, del_flag='0'）
      ② DIE 有效关联数（resource_type='DIE'、is_active=1、machine_model 非空）
      ③ 悬空关联：resource_id 找不到刀模 → 失败
      ④ 空机种号关联行：machine_model 为空 → 失败
      ⑤ 没有有效机种号的刀模 → 警告（新刀模可能尚未登记机种）
      判定：有刀模但 DIE 关联为 0 即失败（典型症状：清理脚本把机种联系清空）。
危险等级：🟢 只读。
用法：check-die-relation.sh [--help]
退出码：0=通过；1=失败或数据库不可达。
EOF
}

case "${1:-}" in
  --help|-h) usage; exit 0 ;;
  '') ;;
  *) echo "✘ 未知参数：$1" >&2; usage >&2; exit 1 ;;
esac

q() { "${MYSQL[@]}" -e "$1"; }
fatal=0
warn=0

if ! probe="$(q "SELECT 1" 2>&1)"; then
  echo "✘ 无法连接数据库 ${DB_USER}@${DB_HOST}:${DB_PORT}/${DB_NAME}：${probe}"
  exit 1
fi

die_cnt="$(q "SELECT COUNT(*) FROM engineering_die WHERE del_flag='0';")" || { echo "✘ 读取刀模数失败"; exit 1; }
rel_cnt="$(q "SELECT COUNT(*) FROM ${REL_TABLE} WHERE resource_type='DIE' AND is_active=1 AND machine_model IS NOT NULL AND machine_model<>'';")" || { echo "✘ 读取机种关联数失败"; exit 1; }
dangling="$(q "SELECT COUNT(*) FROM ${REL_TABLE} r LEFT JOIN engineering_die d ON d.die_id=r.resource_id WHERE r.resource_type='DIE' AND d.die_id IS NULL;")" || { echo "✘ 读取悬空关联失败"; exit 1; }
empty_model="$(q "SELECT COUNT(*) FROM ${REL_TABLE} WHERE resource_type='DIE' AND (machine_model IS NULL OR machine_model='');")" || { echo "✘ 读取空机种号关联失败"; exit 1; }
orphan_dies="$(q "SELECT COUNT(*) FROM engineering_die d WHERE d.del_flag='0' AND NOT EXISTS (SELECT 1 FROM ${REL_TABLE} r WHERE r.resource_type='DIE' AND r.resource_id=d.die_id AND r.is_active=1 AND r.machine_model IS NOT NULL AND r.machine_model<>'');")" || { echo "✘ 读取无关联刀模失败"; exit 1; }

echo "刀模（未删除）        : ${die_cnt}"
echo "DIE 有效机种关联      : ${rel_cnt}"
echo "悬空关联              : ${dangling}"
echo "空机种号关联行        : ${empty_model}"
echo "无有效机种号的刀模    : ${orphan_dies}"

if [ "$die_cnt" -gt 0 ] && [ "$rel_cnt" -eq 0 ]; then
  echo "✘ 有 ${die_cnt} 条刀模，但机种关联为 0：机种号已丢失（检查清理脚本是否又整表清了 ${REL_TABLE}）"
  fatal=1
fi
if [ "$dangling" -gt 0 ]; then
  echo "✘ 有 ${dangling} 条关联指向不存在的刀模（刀模被重建过？需按 DM 编号重新回填）"
  fatal=1
fi
if [ "$empty_model" -gt 0 ]; then
  echo "✘ 有 ${empty_model} 条 DIE 关联机种号为空"
  fatal=1
fi
if [ "$orphan_dies" -gt 0 ]; then
  echo "⚠ 有 ${orphan_dies} 条刀模没有有效机种号（新登记刀模可后补机种；若大量出现请查数据来源）："
  q "SELECT d.die_no FROM engineering_die d WHERE d.del_flag='0' AND NOT EXISTS (SELECT 1 FROM ${REL_TABLE} r WHERE r.resource_type='DIE' AND r.resource_id=d.die_id AND r.is_active=1 AND r.machine_model IS NOT NULL AND r.machine_model<>'') ORDER BY d.die_no LIMIT 10;" | sed 's/^/    /'
  warn=1
fi

if [ "$fatal" -ne 0 ]; then
  echo "结论：不通过"
  exit 1
fi
if [ "$warn" -ne 0 ]; then
  echo "结论：通过（有警告）"
  exit 0
fi
echo "结论：通过"
