# 测试库位清理、仓库编码归一与非标巡检（完成记录）

任务码：dev-20261213-018
状态：待审核（执行者 loc-cleanup；2026-12-13）
交付：迁移 510、表级 guard 备份 1 份、巡检脚本 `scripts/check-location-standard.sh`、本文档。

## 背景与范围

按 `jjx-docs/task-docs/dev-20261213-018-plan.md` 执行：删除成品仓/原料仓/半成品仓的 106 条测试库位，7 个仓库改为标准编码/名称/类型，上线只读巡检脚本，之后现场按 016 标准重建库位。油墨仓（3）与其他仓的库位一律不动，保留 019 在制的 `INK-A1-01`。

## 执行结果

### 迁移 510

- 文件：`jjx-docs/sql/migrations/510_warehouse_code_normalize_location_cleanup.sql`（已由 `db-migrate.sh` 记账、回查成功并归档到 `migrations/applied/`）。
- 内容：7 行 `inventory_warehouse` 更新 `warehouse_code/warehouse_name/warehouse_type`；`DELETE FROM inventory_storage_location WHERE warehouse_id IN (1,2,4)`。
- 账本：`ops.schema.version=510`，`ops.schema.applied` 含 510，`ops.schema.file.510` 指纹已写入。
- 幂等：UPDATE 按 `warehouse_id` 定行、DELETE 条件固定，重复执行结果一致（DELETE 第二次为 0 行）。

执行后仓库主数据：

| warehouse_id | warehouse_code | warehouse_name | warehouse_type | code_prefix |
|---|---|---|---|---|
| 1 | WH-FG | 成品仓 | finished | F |
| 2 | WH-RAW | 原料仓 | raw | R |
| 3 | WH-INK | 油墨仓 | raw | K |
| 4 | WH-SEMI | 半成品仓 | semi | S |
| 5 | WH-DIE | 刀模仓 | tool | D |
| 6 | WH-FLM | 菲林仓 | tool | M |
| 7 | WH-SCR | 网版仓 | tool | W |

### 删除前后行数对比（证明油墨仓未变）

| warehouse_id | 仓库 | 删除前 | 删除后 |
|---|---|---|---|
| 1 | 成品仓 | 1 | 0 |
| 2 | 原料仓 | 104 | 0 |
| 3 | 油墨仓 | 1 | 1（INK-A1-01，id=117） |
| 4 | 半成品仓 | 1 | 0 |
| 合计 | — | 107 | 1 |

实删 106 行，与 plan 一致；油墨仓 1 行未变。

### guard 备份

- 文件：`jjx-docs/sql/backups/inventory_location_cleanup_20261213-2151.sql`（只导 `inventory_warehouse` + `inventory_storage_location` 两表，2 个 CREATE TABLE，27,787 B，md5 `eb8cbe3bfc7483b6af49044d5efa8091`）。
- 同类 guard 文件目录内仅此 1 份；未做全库备份（按用户 2026-12-13 任务约束）。
- `db-migrate.sh` 执行时复核备份 SHA256：`f45be0c309b4fe23a1d709ce3506178e220e07c209834992742ca71a3f3822ee`。

### 引用核对（删除前 / 删除后）

删除前对 11 张表的 `location_id` 相关列按「指向待删库位（warehouse_id IN (1,2,4)）」统计，14 个列全为 0；删除后按「指向不存在的库位（孤儿引用）」统计，14 个列全为 0。核对列：`inventory_stock`、`inventory_stock_item`、`inventory_inbound_item`、`inventory_inbound_order`、`inventory_outbound_item`、`inventory_stocktake_item`、`inventory_transaction`、`inventory_transfer_item`（from/to）、`inventory_transfer_order`（from/to）、`ink_location`、`ink_location_move`（from/to）。

说明：`ink_location` 有 1 行 `location_id=117`，指向油墨仓的 `INK-A1-01`，不在删除范围（删除范围是仓库 1/2/4），故不构成阻塞；删除后该引用仍有效。

### 巡检脚本

`scripts/check-location-standard.sh`（🟢 只读）：

- 列出「名称不匹配 `^[A-Z]区-(NN|00)架-(NN|00)层-(NN|00)格$` 或编码不匹配 `^[RFSKDWM][A-Z]-R(NN|00)L(NN|00)B(NN|00)$`，且 `location_type<>'temp'`」的库位，输出行数：0 行退出 0，有行退出 1。
- 大小写按 `utf8mb4_bin` 严格匹配；`00` 视为合法占位；临时位（temp）不参与。
- 油墨仓（3）库位按油墨模块 `INK-*` 命名，默认排除并在输出中提示行数；`--include-ink` 可纳入（纳入后 `INK-A1-01` 会按非标列出）。
- 自检：默认 `非标库位：0 行`、exit 0；`--include-ink` 列出 1 行（INK-A1-01，名称非标/编码非标）、exit 1；`--help` exit 0；未知参数 exit 2。另用样例行验证规则：旧名称 `F区|架一|二层` + 旧编码 `WH02-L000005` 判非标，标准四位名/码与 `00` 占位判合规，temp 行跳过。

## 验证命令

```bash
bash scripts/db-migrate.sh jjx-docs/sql/migrations/510_warehouse_code_normalize_location_cleanup.sql   # 预览
bash scripts/db-migrate.sh jjx-docs/sql/migrations/510_warehouse_code_normalize_location_cleanup.sql --yes --task dev-20261213-018 --backup jjx-docs/sql/backups/inventory_location_cleanup_20261213-2151.sql
bash scripts/check-location-standard.sh
```

## 偏差与说明

1）`ink_location` 的 1 行引用指向油墨仓保留行（117），不是待删行；按「待删行引用为 0」判定通过，未按全表非 0 停手，原因见上。
2）巡检脚本默认排除油墨仓（3），否则保留的 `INK-A1-01` 会永久报非标、无法满足「0 行」验收；需要纳入时用 `--include-ink`。
3）迁移按 `warehouse_id` 定行更新（种子库固定 1–7），不依赖旧编码，避免首次执行后无法幂等。

## 遗留

- 后端需重启后再验证页面（迁移改了仓库主数据与库位数据），重启由用户执行。
- 现场按 016 标准在成品/原料/半成品/刀模/菲林/网版仓重建库位。
- 507（019 菜单修复）仍未执行/未记账，与本任务无关。
