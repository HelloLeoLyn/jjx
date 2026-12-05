# 刀模机种关联被清空后的恢复与防复发

任务码：dev-20261205-005；2026-12-05；执行者 lead；用户授权「按你的建议来实施」。

## 现象与证据

用户反馈「机种号都有数据，数据库刀模表里却没有」。只读核查：`engineering_die` 6407 行完好（DM-000001～DM-006407），`engineering_resource_product_rel` 0 行，刀模图片附件 4955 条仍在。机种号不是刀模主表字段，只存在关联表 `machine_model`，所以刀模列表、按机种搜索、按产品反查全部失效。

历史证据链：

1）12-04 11:52:43 导入写入 7815 条关联（binlog.000197 Table_map/Write_rows，jjx_erp_db）。
2）12-04 20:29 全库备份（提交 6ca141a5 内 `jjx_erp_db_backup_20261204-2029_before-commit-20261204.sql`）该表是一条 762 KB 的 INSERT，7815 个元组，rel_id 1..7815；die_id 集合与当前刀模表 6407 个 id 排序去重后 md5 一致（fd469ee4…）。
3）12-04 22:17 与 12-05 06:38 两份备份里该表已无数据；12-05 10:09 导库按 06:38 快照重建表结构，10:33「清理测试数据」再次命中该表。

## 根因

`jjx-docs/sql/00_clean_test_data.sql` 原第 307 行 `TRUNCATE engineering_resource_product_rel;`（注释为「产品关联随既有产品清理策略清空，避免产品ID重用后错挂旧资源」），而同一脚本第 93/560 行明确保留 `engineering_die`。刀模保留、关联整表清空，形成「刀模在、机种号全没」。该理由对 FILM/SCREEN 成立（靠 product_id 绑定），对 DIE 不成立：7815 条中 7814 条没有 product_id、靠 machine_model 业务键，本来不受产品 ID 复用影响。

## 处置

1）迁移 451 `die_machine_model_relation_restore`：从 6ca141a5 的 2026-12-04 20:29 备份精确回填 7815 条，保留原 rel_id 与 create_by/create_time；守卫为「刀模=6407 且 DIE 关联=0」，插入后校验 7815 条且无悬空 resource_id，否则回滚；只写关联表，不动刀模与图片附件，可重复执行被拒（幂等：否）。回滚语句写在文件头。
2）迁移 452 `die_machine_model_view`：只读视图 `v_die_machine_model`（die_no + machine_model + status 等），给 DBA/排查一条直读通道，避免再出现「看刀模表看不到机种号」的误判；不落数据、不是第二真源。
3）清理脚本改为按资源类型分段：`DELETE FROM engineering_resource_product_rel WHERE resource_type <> 'DIE'`；DIE 行保留机种号，全量含产品时只把 DIE 行 product_id 置空（`-- INCLUDE_PRODUCTS: UPDATE …`），产品 ID 归零复用也不会错挂；域模式仍整行丢弃 DELETE（脚本原有行为）。
4）`db-clean-test-data.sh`：产品引用预检放行该表（其 product_id 由计划内 UPDATE 解除），并在清理前后比对 DIE 关联条数，变化即 die；预览阶段打印「刀模机种关联: N 条（保留）」。
5）新增 `scripts/check-die-relation.sh`（`npm run check:die-relation`，已接入 `validate`）：有刀模但关联为 0、悬空关联、空机种号 → 红；无有效机种的刀模 → 黄并列出前 10 个 DM 编号。

## 验证

1）迁移执行：`bash scripts/db-migrate.sh <451> --yes --task dev-20261205-005 --backup jjx_erp_db_backup_20261205-0638.sql` 成功记账并归档；452 同。
2）只读回查：DIE 关联 7815 / 刀模 6407 / 空机种号 0 / 停用 0 / 悬空 0；视图 7815 行；DM-000005 同时挂 AD-005 与 AD-010（共享刀模），DM-006407 挂「一线刀」，与 12-04 结果一致。
3）体检：`bash scripts/check-die-relation.sh` 通过（6407 / 7815 / 0 / 0 / 0）。
4）反例（独立 scratch schema，用完 DROP）：有刀模、关联 0 条 → 退出码 1；关联指向不存在刀模 → 1；刀模 1 + 机种 1 → 0。
5）回归：`python3 scripts/tests/test_clean_die_relations.py` 5 项通过；`python3 -m unittest discover -s scripts/tests` 52 项通过（3 跳过）；`bash -n` 与 `git diff --check` 通过；check:docs、表基线、迁移字符集、状态枚举、notnull 见任务备注。

## 遗留

1）637 个冲突机种（CF-001、DB-006、CFL-009 等共用组多主行）仍不在库内，需先订正源表，另行开卡，不在本次回填范围。
2）回填绑的是当前 DM 编号对应的 die_id；若将来再清空重编刀模编号，关联会整体悬空，届时必须同步重填并重新核对，不能只重建刀模。
3）12-05 06:38 之前的备份已无该表数据，可用的完整关联快照只剩 6ca141a5 内那份 2026-12-04 20:29 备份。
