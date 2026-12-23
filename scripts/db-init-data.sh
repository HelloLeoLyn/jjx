#!/usr/bin/env bash
# ============================================================================
# JJX 初始化数据唯一入口（jjx-docs/sql/00_init_data.sql，可选种子 jjx-docs/sql/seed/00_init_seed.sql）
#
#   bash scripts/db-init-data.sh                        # 只读预览（默认，不写库）
#   bash scripts/db-init-data.sh --execute              # 真执行清理：须终端手输库名 + 当天手工全库备份
#   bash scripts/db-init-data.sh --execute --backup <file>          # 指定本次校验的手工全库备份
#   bash scripts/db-init-data.sh --execute --with-seed              # 清理后再按种子幂等补三组基线
#   DB_NAME=jjx_init_test bash scripts/db-init-data.sh --execute --backup <file>   # 临时库验证用（DB_NAME 可覆盖）
#
# 固定顺序（不可跳过）：只读预览 → 校验手工备份 → 人工确认 → 清理（+可选种子）同一事务 → 核验。
# 备份由用户手工做（CONVENTIONS §2，2026-09-28 口径）：脚本不自动备份，只校验「今天的全库备份」存在
# 且大小/表数合理才放行；导出必须排除人事档案表 hr_employee（仓库为公开，入库即永久留在 git 历史）。
# 人工确认 = 手工输入库名；非终端（agent/管道）一律拒绝 --execute——本脚本整表 DELETE 业务数据，
# 且会清掉 sys_oper_log，库里留不下痕迹。
# 清理范围：除三组运行基线（5 张）与保留表（26 张）外的全部表：共 142 张整表 + 6 张条件清理
#   （sys_attachment_ref 来源必清、engineering_resource_product_rel 仅非 DIE、sys_attachment 仅无引用孤儿、
#    sys_task 仅非 dev/NULL 行；inventory_item 保留 MATERIAL；sys_number_sequence 保留 material 序列）；预览做覆盖率校验（每张表须落在 清理清单/三组基线/保留表 之一）。
# 附件守卫：sys_attachment 有迁移 271 的 BEFORE DELETE 触发器；--execute 先临时摘除、执行后按原样恢复。
# 事务：清理 SQL 的 START TRANSACTION 保留、COMMIT 由脚本在末尾补，--with-seed 时种子也并入同一事务；
#       任一句失败整轮回滚（含外键 1451），不会停在「清了数据没种回基线」的半成品状态。
# 默认不跑种子：三组运行基线（7 仓 / 附件类型 / 属性模板+必填矩阵）按用户 2026-12-13 确认保留原样，
#       种子只在显式 --with-seed（换环境/重装补基线）时执行，且是幂等 upsert，不删除现有行。
# 规范出处：jjx-docs/standards/CONVENTIONS.md §1（脚本登记）/ §2（先备份再动库）/ §5；
#           任务口径：jjx-docs/task-docs/dev-20261213-027-plan.md（2026-12-13 三组基线保留/销售域、2026-12-15 B 组追加）。
# 危险等级：🟢 无参数＝只读预览（不写库）／🔴 --execute＝真清理（固定顺序：预览 → 校验手工备份 → 人工确认 → 执行 → 核验）
# 前置：--execute 必须在终端手工执行（agent/管道一律拒绝）；确认方式＝手输目标库名；
#       BACKUP_DIR（默认仓内 jjx-docs/sql/backups/）里要有当天的全库备份，或用 --backup 指定。
# 手册：jjx-docs/guides/scripts-commands-20260914.md
# ============================================================================
set -euo pipefail

REPO_ROOT="$(git rev-parse --show-toplevel 2>/dev/null)" || {
  printf '✘ 无法定位 Git 仓库根目录\n' >&2
  exit 1
}
cd "$REPO_ROOT"

DB_HOST="${DB_HOST:-${JJX_DB_HOST:-127.0.0.1}}"
DB_PORT="${DB_PORT:-${JJX_DB_PORT:-3306}}"
DB_USER="${DB_USER:-${JJX_DB_USER:-root}}"
DB_PASS="${DB_PASS:-${JJX_DB_PASSWORD:-123456}}"
DB_NAME="${DB_NAME:-${JJX_DB_NAME:-jjx_erp_db}}"
MYSQL_BIN_DIR="${MYSQL_BIN_DIR:-}"
BACKUP_DIR="${JJX_BACKUP_DIR:-$REPO_ROOT/jjx-docs/sql/backups}"
CLEAN_SQL="$REPO_ROOT/jjx-docs/sql/00_init_data.sql"
SEED_SQL="$REPO_ROOT/jjx-docs/sql/seed/00_init_seed.sql"
EXECUTE=0
WITH_SEED=0
BACKUP_ARG="${JJX_INIT_BACKUP:-}"
# 手工备份合理性下限：真实库约 130 张表 / 数 MB；结构快照也有几百 KB，低于下限视为不是全库备份。
MIN_BACKUP_BYTES="${JJX_INIT_MIN_BACKUP_BYTES:-102400}"
MIN_BACKUP_TABLES="${JJX_INIT_MIN_BACKUP_TABLES:-50}"
PLAN_SQL=""
ERR_FILE=""
cleanup_plan() { [ -z "$PLAN_SQL" ] || rm -f "$PLAN_SQL"; }
# 附件删除守卫触发器（迁移 271）：--execute 段赋值，退出时兜底恢复。
restore_attach_guard() { :; }
cleanup_temps() { cleanup_plan; [ -z "${ERR_FILE:-}" ] || rm -f "$ERR_FILE"; restore_attach_guard; }
trap cleanup_temps EXIT

# 三组运行基线：按用户 2026-12-13 22:49 口径保留原样，不清理、不重种（仅换环境时 --with-seed 补）。
BASELINE_TABLES=(inventory_warehouse sys_attachment_type sys_attachment_type_source inventory_attribute_template inventory_material_required_field)
# 计划保留、执行前后行数必须一致（plan §3 保留清单）。
RETAINED_TABLES=(
  sys_user sys_role sys_menu sys_role_menu sys_user_role sys_dept
  sys_config sys_dict sys_dict_item sys_event_config
  quality_template_registry
  engineering_standard_process engineering_process_icon_sample
  inventory_material inventory_material_classify_rule
  inventory_material_category inventory_storage_location purchase_supplier
  sales_customer sales_customer_address sales_customer_contact hr_employee
  archive_production_quality_inspection archive_production_quality_inspection_item
  quality_sampling_plan sales_order_review
)
MATERIAL_TABLES=(inventory_item sys_number_sequence)
MATERIAL_PREDICATES=("item_type='MATERIAL'" "sequence_key='material'")
MATERIAL_BEFORE=()
BASELINE_BEFORE=()
RETAINED_BEFORE=()

c_red=$'\033[31m'; c_grn=$'\033[32m'; c_yel=$'\033[33m'; c_off=$'\033[0m'
say()  { printf '%s\n' "$*"; }
die()  { printf '%s✘ %s%s\n' "$c_red" "$*" "$c_off" >&2; exit 1; }
ok()   { printf '%s✓%s %s\n' "$c_grn" "$c_off" "$*"; }
warn() { printf '%s⚠%s %s\n' "$c_yel" "$c_off" "$*"; }

usage() {
  cat <<'EOF'
用途: 初始化数据（jjx-docs/sql/00_init_data.sql 的唯一入口；按外键顺序整段 DELETE，单个事务）
危险等级: 🟢 无参数＝只读预览（不写库）／🔴 --execute＝真清理（预览 → 校验手工备份 → 人工确认 → 执行 → 核验）
前置: --execute 必须在终端手工执行（agent/管道一律拒绝）；确认方式＝手工输入目标库名；
      BACKUP_DIR（默认仓库内 jjx-docs/sql/backups/）里要有当天的全库备份（或用 --backup 指定），
      备份须 ≥ 下限字节/表数（默认 100KB / 50 张表），且必须排除 hr_employee
清理范围: 除三组运行基线与 26 张保留表外的全部表（142 张整表清空 + 6 张条件清理）：
          产品/非物料库存身份/仓储工装/标签与人事映射/销售域/工程印刷BOM需求/油墨/库存单据流水IQC/
          生产制造预占/采购/质量/门户/缺口预警/事件队列/运行时日志/事件基建；
          条件清理：sys_attachment_ref 按来源、engineering_resource_product_rel 仅非 DIE、
          sys_attachment 仅无引用孤儿（磁盘文件与保留来源不删）、sys_task 仅非 dev/NULL 行；
          inventory_item 保留 MATERIAL 身份、sys_number_sequence 保留 material 编码序列；
          --execute 先临时摘除 trg_attachment_v1_no_delete 守卫、执行后按原样恢复；
          预览做覆盖率校验：库表须落在 清理清单/三组基线/保留表 之一，否则报错列出
保留原样: 三组运行基线（7 仓、附件类型及其来源、属性模板与品类必填矩阵）；
          26 张保留表：库位 inventory_storage_location、权限/角色/菜单/部门/字典/配置、客户档案 sales_customer/address/contact、
          供应商、物料档案及归类规则、物料分类、质量模板、工程标准工序与图标样本、hr_employee、遗留表
          （预览逐表列出对照值；kanban_module='dev' 的 sys_task 开发任务也保留）
种子: 默认不执行；--with-seed 时在清理之后按 seed/00_init_seed.sql 幂等 upsert 补三组基线
用法:
  bash scripts/db-init-data.sh                     只读预览：打印各表将清行数、三组基线当前行数、保留表对照值
  bash scripts/db-init-data.sh --execute           真执行（终端手输库名确认；用当天的全库备份）
  bash scripts/db-init-data.sh --execute --backup <file>   指定本次校验的手工全库备份
  bash scripts/db-init-data.sh --execute --with-seed       清理后补种三组基线（换环境/重装用）
环境变量: DB_HOST/DB_PORT/DB_USER/DB_PASS/DB_NAME（默认 127.0.0.1:3306 root/jjx_erp_db）、
          JJX_BACKUP_DIR、JJX_INIT_BACKUP、MYSQL_BIN_DIR
退出码: 0=预览通过或执行+核验通过  1=拒绝执行/中止/执行失败（失败即整体回滚）/核验不通过
手册: jjx-docs/guides/scripts-commands-20260914.md
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --execute) EXECUTE=1; shift ;;
    --with-seed) WITH_SEED=1; shift ;;
    --backup)
      [ $# -ge 2 ] || die "--backup 缺少参数（手工全库备份文件路径）"
      BACKUP_ARG="$2"; shift 2 ;;
    *) die "未知参数: $1（用法见 $0 --help）" ;;
  esac
done

# ── 0. 前置守卫 ────────────────────────────────────────────────────────────
[ -f "$CLEAN_SQL" ] || die "清理脚本不存在: $CLEAN_SQL"
if [ "$WITH_SEED" -eq 1 ] && [ ! -f "$SEED_SQL" ]; then
  die "--with-seed 需要种子文件，但不存在: $SEED_SQL"
fi
case "$DB_NAME" in
  *[!A-Za-z0-9_]*) die "库名只允许字母/数字/下划线（当前: $DB_NAME）——防注入/防误连" ;;
esac
if [ "$EXECUTE" -eq 1 ] && [ ! -t 0 ]; then
  die "真执行需要人工确认：请在终端里手工运行本脚本（agent/管道调用一律拒绝）"
fi

# MySQL 只认 '-- '（连字符后必须跟空格）；'---- 说明' 这类 3 个以上连字符开头的行会被当 SQL 执行并报 1064。
for f in "$CLEAN_SQL"; do
  BAD_COMMENT="$(grep -n '^-\{3,\}' "$f" || true)"
  if [ -n "$BAD_COMMENT" ]; then
    printf '%s\n' "$BAD_COMMENT" >&2
    die "$(basename "$f") 存在非法注释行（见上，3 个以上连字符开头，MySQL 会报 1064）：修正后再执行（本次未写库）"
  fi
done

if [ -n "$MYSQL_BIN_DIR" ] && [ -d "$MYSQL_BIN_DIR" ]; then
  PATH="$MYSQL_BIN_DIR:$PATH"
fi
MYSQL_BIN="$(command -v mysql 2>/dev/null || true)"
[ -n "$MYSQL_BIN" ] || die "找不到 mysql 客户端；请安装 MySQL Client 并加入 PATH，或设置 MYSQL_BIN_DIR"

export MYSQL_PWD="$DB_PASS"
MYSQL=("$MYSQL_BIN" -h"$DB_HOST" -P"$DB_PORT" -u"$DB_USER" --default-character-set=utf8mb4 -N -B)
CONNECTION_ERROR="$("${MYSQL[@]}" --connect-timeout=5 -e "SELECT 1" "$DB_NAME" 2>&1)" || \
  die "数据库连接失败 ${DB_USER}@${DB_HOST}:${DB_PORT}/${DB_NAME}：$CONNECTION_ERROR"

db_count() {
  local count
  count="$("${MYSQL[@]}" "$DB_NAME" -e "$1")" || die "数据库计数失败，流程已中止"
  [[ "$count" =~ ^[0-9]+$ ]] || die "数据库计数返回异常，流程已中止：$count"
  printf '%s' "$count"
}

# ── 1. 解析清理目标与种子预期（清单单一真源 = SQL 文件）─────────────────────
# 解析：带 WHERE 的 DELETE 记为「条件清理」；同一张表只要出现过一次无 WHERE 的整表删，就按整表清理处理。
CLEAN_TABLES=()
CLEAN_PARTIAL_TABLES=()
declare -A SEEN_FULL=()
declare -A PARTIAL_PRED=()
while IFS=$'\t' read -r t p; do
  if [ -z "$t" ]; then continue; fi
  if [ -z "$p" ]; then
    if [ -z "${SEEN_FULL[$t]:-}" ]; then SEEN_FULL[$t]=1; CLEAN_TABLES+=("$t"); fi
  else
    if [ -z "${PARTIAL_PRED[$t]:-}" ]; then
      PARTIAL_PRED[$t]="$p"
    else
      PARTIAL_PRED[$t]="${PARTIAL_PRED[$t]} OR $p"
    fi
  fi
done < <(awk '
  /^DELETE FROM / {
    line=$0
    sub(/;[[:space:]]*$/, "", line)
    p=index(line, "`"); if (p==0) next
    rest=substr(line, p+1)
    q=index(rest, "`"); if (q==0) next
    t=substr(rest, 1, q-1)
    tail=substr(rest, q+1)
    if (tail ~ /^[[:space:]]*$/) { print t "\t"; next }
    sub(/^[[:space:]]+/, "", tail)
    sub(/^WHERE[[:space:]]+/, "", tail)
    print t "\t" tail
  }
' "$CLEAN_SQL")
for t in "${!PARTIAL_PRED[@]}"; do
  if [ -z "${SEEN_FULL[$t]:-}" ]; then CLEAN_PARTIAL_TABLES+=("$t"); fi
done
[ "${#CLEAN_TABLES[@]}" -gt 0 ] || die "未能从 $(basename "$CLEAN_SQL") 解析出 DELETE 目标，请核对脚本格式"
for t in "${CLEAN_PARTIAL_TABLES[@]}"; do
  [ -n "${PARTIAL_PRED[$t]:-}" ] || die "条件清理表 $t 未解析出 WHERE 条件，请核对 SQL 格式"
done

SEED_TABLES=()
SEED_COUNTS=()
while IFS=$'\t' read -r t n; do
  [ -n "$t" ] || continue
  SEED_TABLES+=("$t")
  SEED_COUNTS+=("$n")
done < <(sed -n 's/^INSERT INTO `\([A-Za-z0-9_]*\)` .*/\1/p' "$SEED_SQL" 2>/dev/null | sort | uniq -c | awk '{print $2"\t"$1}')
if [ "$WITH_SEED" -eq 1 ] && [ "${#SEED_TABLES[@]}" -eq 0 ]; then
  die "未能从 $(basename "$SEED_SQL") 解析出 INSERT 目标，请核对种子文件格式"
fi

# 结构前置：库已跑完全部迁移（清理目标与基线表必须存在；保留清单缺表只提示）
MISSING_TABLES=()
for t in "${CLEAN_TABLES[@]}" "${CLEAN_PARTIAL_TABLES[@]}" "${BASELINE_TABLES[@]}"; do
  exists="$("${MYSQL[@]}" "$DB_NAME" -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='$t';")" || die "读取表清单失败，流程已中止"
  if [ "$exists" != "1" ]; then MISSING_TABLES+=("$t"); fi
done
if [ "${#MISSING_TABLES[@]}" -gt 0 ]; then
  die "目标库缺少表：${MISSING_TABLES[*]}（前置：库已跑完全部迁移；本脚本不动表结构）"
fi
RETAINED_EXISTS=()
for t in "${RETAINED_TABLES[@]}"; do
  exists="$("${MYSQL[@]}" "$DB_NAME" -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='$t';")" || die "读取表清单失败，流程已中止"
  if [ "$exists" = "1" ]; then
    RETAINED_EXISTS+=("$t")
  else
    warn "保留清单中的 $t 不在本库，跳过对照"
  fi
done

# ── 2. 只读预览 ────────────────────────────────────────────────────────────
SQL_BYTES="$(stat -c%s "$CLEAN_SQL")"
say "══ 初始化数据体检（只读，未写库） ══"
say "目标库: $DB_NAME@$DB_HOST:$DB_PORT"
say "清理  : jjx-docs/sql/00_init_data.sql（$SQL_BYTES 字节）"
if [ "$WITH_SEED" -eq 1 ]; then
  say "种子  : jjx-docs/sql/seed/00_init_seed.sql（--with-seed：清理后执行，幂等 upsert）"
else
  say "种子  : 不执行（默认；三组运行基线保留原样）"
fi
say ""

say "① 清理清单：${#CLEAN_TABLES[@]} 张表整表清空（按外键顺序，先子后父）+ ${#CLEAN_PARTIAL_TABLES[@]} 张条件清理"
CLEAN_TOTAL=0
CLEAN_NONZERO=0
for t in "${CLEAN_TABLES[@]}"; do
  n="$(db_count "SELECT COUNT(*) FROM \`$t\`;")" || exit 1
  CLEAN_TOTAL=$((CLEAN_TOTAL + n))
  if [ "$n" -gt 0 ]; then CLEAN_NONZERO=$((CLEAN_NONZERO + 1)); fi
  say "   $t: $n 行"
done
for t in "${CLEAN_PARTIAL_TABLES[@]}"; do
  n="$(db_count "SELECT COUNT(*) FROM \`$t\` WHERE ${PARTIAL_PRED[$t]};")" || exit 1
  all="$(db_count "SELECT COUNT(*) FROM \`$t\`;")" || exit 1
  CLEAN_TOTAL=$((CLEAN_TOTAL + n))
  if [ "$n" -gt 0 ]; then CLEAN_NONZERO=$((CLEAN_NONZERO + 1)); fi
  say "   $t: 将删 $n 条（保留 $((all - n)) 条）—— 条件: WHERE ${PARTIAL_PRED[$t]}"
done
say "   —— 有数据的 $CLEAN_NONZERO 张，合计将清 $CLEAN_TOTAL 行"
say ""

say "② 三组运行基线（保留，不清理；行数须与执行前一致）"
for t in "${BASELINE_TABLES[@]}"; do
  n="$(db_count "SELECT COUNT(*) FROM \`$t\`;")" || exit 1
  BASELINE_BEFORE+=("$n")
  if [ "$WITH_SEED" -eq 1 ]; then
    say "   $t: $n 行（保留；--with-seed 只补缺，不删现有行）"
  else
    say "   $t: $n 行（保留，不清理）"
  fi
done
if [ "$WITH_SEED" -eq 1 ] && [ "${#SEED_TABLES[@]}" -gt 0 ]; then
  say "   种子文件将 upsert："
  for i in "${!SEED_TABLES[@]}"; do
    say "     ${SEED_TABLES[$i]}: ${SEED_COUNTS[$i]} 行"
  done
fi
say ""

say "③ 保留表对照：${#RETAINED_EXISTS[@]} 张表（执行后行数必须不变）"
RETAINED_TOTAL=0
for t in "${RETAINED_EXISTS[@]}"; do
  n="$(db_count "SELECT COUNT(*) FROM \`$t\`;")" || exit 1
  RETAINED_BEFORE+=("$n")
  RETAINED_TOTAL=$((RETAINED_TOTAL + n))
  say "   $t: $n 行"
done
say "   —— 保留表合计 $RETAINED_TOTAL 行"
say ""

# 物料库存身份与编码序列随档案保留；不保留产品等其他库存身份。
for i in "${!MATERIAL_TABLES[@]}"; do
  n="$(db_count "SELECT COUNT(*) FROM \`${MATERIAL_TABLES[$i]}\` WHERE ${MATERIAL_PREDICATES[$i]};")" || exit 1
  MATERIAL_BEFORE+=("$n")
  say "物料保留 ${MATERIAL_TABLES[$i]}: $n 行（${MATERIAL_PREDICATES[$i]}）"
done
MATERIAL_PRODUCT_REFS="$(db_count "SELECT COUNT(*) FROM inventory_material WHERE product_id IS NOT NULL AND product_id <> 0;")" || exit 1
[ "$MATERIAL_PRODUCT_REFS" = "0" ] || die "保留物料中有 $MATERIAL_PRODUCT_REFS 条产品关联，不能清空产品；请先核对关联（未写库）"

DIE_REL_BEFORE="$(db_count "SELECT COUNT(*) FROM \`engineering_resource_product_rel\` WHERE resource_type='DIE';")" || exit 1
say "④ 刀模机种关联：engineering_resource_product_rel 的 DIE 行 $DIE_REL_BEFORE 条（保留，不清理；只删非 DIE 行）"
TASK_DEV_BEFORE="$(db_count "SELECT COUNT(*) FROM \`sys_task\` WHERE kanban_module='dev';")" || exit 1
say "⑤ sys_task 开发任务（kanban_module='dev'）：$TASK_DEV_BEFORE 条（保留，不清理；NULL 或非 dev 行随条件清理）"
say ""

# 覆盖率校验：库里每张表必须落在 清理清单 / 三组基线 / 保留表 之一（对齐 db-clean-test-data.sh）。
DB_TABLES="$("${MYSQL[@]}" "$DB_NAME" -e "SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE' ORDER BY table_name;")" || die "读取表清单失败，流程已中止"
DB_TABLE_COUNT="$(printf '%s\n' "$DB_TABLES" | grep -c . || true)"
declare -A COVERED_TABLES=()
for t in "${CLEAN_TABLES[@]}" "${CLEAN_PARTIAL_TABLES[@]}" "${BASELINE_TABLES[@]}" "${RETAINED_EXISTS[@]}"; do COVERED_TABLES["$t"]=1; done
UNCOVERED=()
while IFS= read -r t; do
  if [ -z "$t" ]; then continue; fi
  if [ -z "${COVERED_TABLES[$t]:-}" ]; then UNCOVERED+=("$t"); fi
done <<< "$DB_TABLES"
if [ "${#UNCOVERED[@]}" -gt 0 ]; then
  warn "覆盖率校验：${#UNCOVERED[@]} 张表既不在清理清单、也不在三组基线或保留表（清理后会残留脏数据）"
  for t in "${UNCOVERED[@]}"; do say "   - $t"; done
  die "覆盖率校验未通过，已中止（未写库）。处理：业务表→加到 00_init_data.sql 对应段；基础档案/配置→补进 RETAINED_TABLES 与 SQL 保留清单"
fi
say "⑥ 覆盖率校验：库 ${DB_TABLE_COUNT} 张表均有归宿（清理 ${#CLEAN_TABLES[@]} 整表 + ${#CLEAN_PARTIAL_TABLES[@]} 条件 ∪ 三组基线 ${#BASELINE_TABLES[@]} ∪ 保留表 ${#RETAINED_EXISTS[@]}）"
say ""

check_retained_attachment_product_refs() {
  # 清理来源以实际 SQL 解析出的条件为唯一真源，预览和执行使用同一口径。
  local planned="${PARTIAL_PRED[sys_attachment_ref]:-}" rows source n
  [ -n "$planned" ] || die "未解析到附件引用清理条件，已中止，未执行清理"
  rows="$("${MYSQL[@]}" "$DB_NAME" -e "SELECT source_type,COUNT(*) FROM sys_attachment_ref WHERE (product_id IS NOT NULL OR (product_code IS NOT NULL AND TRIM(product_code)<>'')) AND NOT ($planned) GROUP BY source_type ORDER BY source_type;")" || die "读取保留来源的产品附件关联失败，已中止，未执行清理"
  if [ -n "$rows" ]; then
    while IFS=$'\t' read -r source n; do
      warn "   保留附件来源 $source：$n 条产品关联"
    done <<< "$rows"
    die "保留来源的附件仍关联产品（ID/编码），不能清空产品；请先核对关联，未执行清理"
  fi
  ok "附件产品关联预检通过：待清理来源已覆盖，其余来源无产品ID/编码关联（仅查询）"
}
check_retained_attachment_product_refs

if [ "$EXECUTE" -eq 0 ]; then
  ok "体检完成，未写库"
  say "   要真执行: bash scripts/db-init-data.sh --execute（在终端手工输入库名确认）"
  [ "$WITH_SEED" -eq 1 ] || say "   换环境补三组基线: 追加 --with-seed（幂等 upsert，不删现有行）"
  exit 0
fi

# ── 3. 校验手工备份（CONVENTIONS §2：脚本不自动备份；不满足绝不执行）────────
mkdir -p "$BACKUP_DIR" || die "无法创建备份目录 $BACKUP_DIR"
say "── 校验手工备份 ──"
BK_FILE=""
if [ -n "$BACKUP_ARG" ]; then
  [ -f "$BACKUP_ARG" ] || die "指定的备份文件不存在: $BACKUP_ARG"
  BK_FILE="$BACKUP_ARG"
else
  BK_FILE="$(ls -1t "$BACKUP_DIR"/"$DB_NAME"_backup_"$(date +%Y%m%d)"-*.sql 2>/dev/null | head -1 || true)"
fi
[ -n "$BK_FILE" ] || die "未找到今天的全库备份。请先手工备份（只留最新一份；导出必须排除 hr_employee）：
  mysqldump -h127.0.0.1 -P3306 -uroot --single-transaction --set-gtid-purged=OFF --no-tablespaces --ignore-table=$DB_NAME.hr_employee $DB_NAME > jjx-docs/sql/backups/${DB_NAME}_backup_$(date +%Y%m%d-%H%M)_before-init-data.sql"
BK_SIZE="$(stat -c%s "$BK_FILE" 2>/dev/null || echo 0)"
BK_TABLES="$(grep -c '^CREATE TABLE' "$BK_FILE" 2>/dev/null || true)"
if [ "$BK_SIZE" -lt "$MIN_BACKUP_BYTES" ] || [ "$BK_TABLES" -lt "$MIN_BACKUP_TABLES" ]; then
  die "手工备份文件不像全库备份（${BK_SIZE}B / ${BK_TABLES} 张表；下限 ${MIN_BACKUP_BYTES}B / ${MIN_BACKUP_TABLES} 张表）——已中止，未写库"
fi
BK_MD5="$(md5sum "$BK_FILE" | awk '{print $1}')"
ok "手工全库备份 $BK_FILE"
say "    $BK_SIZE 字节 / $BK_TABLES 张表 / md5 $BK_MD5"
if grep -q '^CREATE TABLE `hr_employee`' "$BK_FILE"; then
  warn "备份含人事档案表 hr_employee（身份证密文/住址/电话）——仓库为公开，入库即永久留在 git 历史，请勿提交该文件（CONVENTIONS §2）"
fi

# ── 4. 人工确认（手输库名）─────────────────────────────────────────────────
say ""
printf '人工确认：请手工输入库名以执行初始化清理 [%s]（其他任何输入=中止）: ' "$DB_NAME"
read -r ANSWER || ANSWER=""
if [ "$ANSWER" != "$DB_NAME" ]; then
  die "确认失败（输入与库名不一致）——已中止，未写库。备份在 $BK_FILE（md5 $BK_MD5）"
fi

# ── 5. 执行：清理（+可选种子）合成同一事务 ─────────────────────────────────
# 做法：清理文件保留自己的 START TRANSACTION（在 guard DDL 之后），去掉其 COMMIT；
#       --with-seed 时把种子文件的 START TRANSACTION/COMMIT 一并去掉，末尾只补一个 COMMIT。
#       这样 DDL 在事务前执行，清理+种子在同一事务里，失败整体回滚。
START_CLEAN="$(grep -cx 'START TRANSACTION;' "$CLEAN_SQL" || true)"
COMMIT_CLEAN="$(grep -cx 'COMMIT;' "$CLEAN_SQL" || true)"
[ "$START_CLEAN" = "1" ] && [ "$COMMIT_CLEAN" = "1" ] || \
  die "清理 SQL 事务结构异常（START TRANSACTION ${START_CLEAN} 处 / COMMIT ${COMMIT_CLEAN} 处，期望各 1 处）——已中止，未写库"
if [ "$WITH_SEED" -eq 1 ]; then
  START_SEED="$(grep -cx 'START TRANSACTION;' "$SEED_SQL" || true)"
  COMMIT_SEED="$(grep -cx 'COMMIT;' "$SEED_SQL" || true)"
  [ "$START_SEED" = "1" ] && [ "$COMMIT_SEED" = "1" ] || \
    die "种子 SQL 事务结构异常（START TRANSACTION ${START_SEED} 处 / COMMIT ${COMMIT_SEED} 处，期望各 1 处）——已中止，未写库"
fi

# ── 4b. 附件删除守卫触发器（迁移 271）：清孤儿附件期间临时摘除，结束立即按原样恢复 ──
ATTACH_GUARD_NAME="trg_attachment_v1_no_delete"
ATTACH_GUARD_BEFORE=0
ATTACH_GUARD_RESTORED=0
attach_guard_exists() {
  local c
  c="$("${MYSQL[@]}" "$DB_NAME" -e "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name='$ATTACH_GUARD_NAME';" 2>/dev/null)" || { printf '1'; return 0; }
  printf '%s' "$c"
}
create_attach_guard() {
  "${MYSQL[@]}" "$DB_NAME" <<'SQL'
CREATE TRIGGER trg_attachment_v1_no_delete BEFORE DELETE ON sys_attachment
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V1-A: physical attachment deletion disabled; preview only';
SQL
}
restore_attach_guard() {
  if [ "$ATTACH_GUARD_BEFORE" = "1" ] && [ "$ATTACH_GUARD_RESTORED" = "0" ]; then
    ATTACH_GUARD_RESTORED=1
    if [ "$(attach_guard_exists)" = "0" ]; then
      if create_attach_guard 2>/dev/null; then
        printf '%s✓%s 附件删除守卫触发器 %s 已恢复\n' "$c_grn" "$c_off" "$ATTACH_GUARD_NAME"
      else
        printf '%s⚠%s 附件删除守卫触发器 %s 恢复失败：请手工按迁移 271 重建\n' "$c_yel" "$c_off" "$ATTACH_GUARD_NAME"
      fi
    fi
  fi
}
say ""
say "── 附件删除守卫触发器（迁移 271）──"
ATTACH_GUARD_BEFORE="$(attach_guard_exists)"
if [ "$ATTACH_GUARD_BEFORE" = "1" ]; then
  "${MYSQL[@]}" "$DB_NAME" -e "DROP TRIGGER IF EXISTS $ATTACH_GUARD_NAME;" || die "摘除附件删除守卫触发器失败——已中止，未写库"
  say "   已临时摘除 $ATTACH_GUARD_NAME（仅清 sys_attachment 孤儿期间；执行后按原样恢复）"
else
  say "   触发器 $ATTACH_GUARD_NAME 当前不存在，跳过摘除"
fi

PLAN_SQL="$(mktemp)"
ERR_FILE="$(mktemp)"
{
  printf "SET @jjx_init_db_confirm='%s';\n" "$DB_NAME"
  grep -vx 'COMMIT;' "$CLEAN_SQL"
  if [ "$WITH_SEED" -eq 1 ]; then
    printf '\n-- ── 种子（--with-seed）：幂等 upsert 三组运行基线 ──\n'
    grep -vx -e 'START TRANSACTION;' -e 'COMMIT;' "$SEED_SQL"
  fi
  printf 'COMMIT;\n'
} > "$PLAN_SQL"

say ""
say "── 执行清理$([ "$WITH_SEED" -eq 1 ] && printf ' + 种子') ──"
START_TS="$(date +%s)"
if ! "${MYSQL[@]}" "$DB_NAME" < "$PLAN_SQL" 2> "$ERR_FILE"; then
  sed 's/^/    /' "$ERR_FILE" >&2
  die "执行失败：清理$([ "$WITH_SEED" -eq 1 ] && printf '/种子')在同一事务内，已整体回滚（本次未留下半成品）。
    回滚参考（如需手工恢复）: mysql -h$DB_HOST -P$DB_PORT -u$DB_USER $DB_NAME < $BK_FILE
    （备份 md5 $BK_MD5）"
fi
rm -f "$ERR_FILE"
ok "执行完成（$(($(date +%s) - START_TS))s，单事务已提交）"
restore_attach_guard
if [ "$ATTACH_GUARD_BEFORE" = "1" ] && [ "$(attach_guard_exists)" != "1" ]; then
  die "执行已提交，但附件删除守卫触发器 $ATTACH_GUARD_NAME 未恢复——请立即手工按迁移 271 重建"
fi

# ── 6. 核验：清单表=0 / 三组基线不变 / 保留表不变 ──────────────────────────
say ""
say "── 核验 ──"
VERIFY_FAIL=0

# 附件类型树父子完整性（基线保留表也必须自洽；断链说明数据有问题，不是本脚本造成）
ORPHANS="$(db_count "SELECT COUNT(*) FROM sys_attachment_type c LEFT JOIN sys_attachment_type p ON p.type_id=c.parent_id WHERE c.parent_id IS NOT NULL AND p.type_id IS NULL;")" || exit 1

REMAIN_TOTAL=0
for t in "${CLEAN_TABLES[@]}"; do
  n="$(db_count "SELECT COUNT(*) FROM \`$t\`;")" || exit 1
  say "清理核验 $t: $n 行（期望 0）"
  REMAIN_TOTAL=$((REMAIN_TOTAL + n))
done
for t in "${CLEAN_PARTIAL_TABLES[@]}"; do
  n="$(db_count "SELECT COUNT(*) FROM \`$t\` WHERE ${PARTIAL_PRED[$t]};")" || exit 1
  say "条件清理核验 $t: 命中 $n 条（期望 0）—— WHERE ${PARTIAL_PRED[$t]}"
  REMAIN_TOTAL=$((REMAIN_TOTAL + n))
done
if [ "$REMAIN_TOTAL" -ne 0 ]; then
  warn "清理核验失败：清单内仍有 $REMAIN_TOTAL 行残留"
  VERIFY_FAIL=1
else
  PARTIAL_NOTE=""
  if [ "${#CLEAN_PARTIAL_TABLES[@]}" -gt 0 ]; then
    PARTIAL_NOTE="，${#CLEAN_PARTIAL_TABLES[@]} 张条件清理命中 0 条"
  fi
  ok "清理核验通过：${#CLEAN_TABLES[@]} 张清单表均为 0 行$PARTIAL_NOTE"
fi

for i in "${!MATERIAL_TABLES[@]}"; do
  n="$(db_count "SELECT COUNT(*) FROM \`${MATERIAL_TABLES[$i]}\` WHERE ${MATERIAL_PREDICATES[$i]};")" || exit 1
  say "物料保留核验 ${MATERIAL_TABLES[$i]}: ${MATERIAL_BEFORE[$i]} → $n 行（期望不变）"
  [ "$n" = "${MATERIAL_BEFORE[$i]}" ] || VERIFY_FAIL=1
done

DIE_REL_AFTER="$(db_count "SELECT COUNT(*) FROM \`engineering_resource_product_rel\` WHERE resource_type='DIE';")" || exit 1
say "刀模机种关联核验：$DIE_REL_BEFORE → $DIE_REL_AFTER 条（期望不变）"
if [ "$DIE_REL_AFTER" = "$DIE_REL_BEFORE" ]; then
  ok "刀模机种关联核验通过：DIE 行数未变"
else
  warn "刀模机种关联核验失败：DIE 行数发生变化"
  VERIFY_FAIL=1
fi

TASK_DEV_AFTER="$(db_count "SELECT COUNT(*) FROM \`sys_task\` WHERE kanban_module='dev';")" || exit 1
say "sys_task 开发任务核验（kanban_module='dev'）：$TASK_DEV_BEFORE → $TASK_DEV_AFTER 条（期望不变）"
if [ "$TASK_DEV_AFTER" = "$TASK_DEV_BEFORE" ]; then
  ok "sys_task 开发任务核验通过：dev 行数未变（非 dev/NULL 行已清，见条件清理核验）"
else
  warn "sys_task 开发任务核验失败：dev 行数发生变化"
  VERIFY_FAIL=1
fi

BASE_FAIL=0
for i in "${!BASELINE_TABLES[@]}"; do
  t="${BASELINE_TABLES[$i]}"
  n="$(db_count "SELECT COUNT(*) FROM \`$t\`;")" || exit 1
  before="${BASELINE_BEFORE[$i]}"
  seed_expect=""
  for j in "${!SEED_TABLES[@]}"; do
    [ "${SEED_TABLES[$j]}" = "$t" ] && seed_expect="${SEED_COUNTS[$j]}"
  done
  if [ "$WITH_SEED" -eq 1 ] && [ -n "$seed_expect" ]; then
    say "基线核验 $t: $before → $n 行（--with-seed 只补缺，期望 ≥ 种子 $seed_expect 行）"
    [ "$n" -ge "$seed_expect" ] || BASE_FAIL=1
  else
    say "基线核验 $t: $before → $n 行（期望不变）"
    [ "$n" = "$before" ] || BASE_FAIL=1
  fi
done
if [ "$ORPHANS" -ne 0 ]; then
  warn "附件类型树有 $ORPHANS 行 parent_id 指向不存在的类型（基线数据断链，需人工核对）"
  BASE_FAIL=1
fi
if [ "$BASE_FAIL" -ne 0 ]; then
  warn "三组运行基线核验失败"
  VERIFY_FAIL=1
else
  BASE_NOTE="保留原样"
  if [ "$WITH_SEED" -eq 1 ]; then BASE_NOTE="保留原样（--with-seed 已补缺）"; fi
  ok "三组运行基线核验通过：$BASE_NOTE"
fi

RETAINED_FAIL=0
for i in "${!RETAINED_EXISTS[@]}"; do
  t="${RETAINED_EXISTS[$i]}"
  n="$(db_count "SELECT COUNT(*) FROM \`$t\`;")" || exit 1
  before="${RETAINED_BEFORE[$i]}"
  say "保留核验 $t: $before → $n 行（期望不变）"
  [ "$n" = "$before" ] || RETAINED_FAIL=1
done
if [ "$RETAINED_FAIL" -ne 0 ]; then
  warn "保留表核验失败：有保留表行数变化，请核查并发写入或清理范围"
  VERIFY_FAIL=1
else
  ok "保留表核验通过：${#RETAINED_EXISTS[@]} 张保留表行数均未变化"
fi

say ""
if [ "$VERIFY_FAIL" -ne 0 ]; then
  die "执行已提交，但核验未全绿（见上）；如需回退用备份 $BK_FILE（md5 $BK_MD5）"
fi
SEED_NOTE=""
if [ "$WITH_SEED" -eq 1 ]; then SEED_NOTE="，并已补种三组基线"; fi
ok "初始化完成：清理 ${#CLEAN_TABLES[@]} 张表 + ${#CLEAN_PARTIAL_TABLES[@]} 张条件清理（原 $CLEAN_TOTAL 行）$SEED_NOTE"
