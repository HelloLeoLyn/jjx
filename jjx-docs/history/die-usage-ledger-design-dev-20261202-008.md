# 刀模使用记录（领用/归还）设计

- 日期：2026-12-02
- 任务：dev-20261202-008（用户在本轮讨论中选定「1A：领用/归还 + 使用记录」）
- 表：`engineering_die_usage`（迁移 417）
- 前置：dev-20261202-007 的核查结论（刀模只有台账，无借用实体；老台账 447 行借还流水未导入）

## 为什么建表、为什么不复用

1）`engineering_die` 是刀模资产档案，一次领用/归还是一个独立事件，与刀模 1:N；把借还塞进刀模主表会让「当前状态」和「历史」互相覆盖。
2）`engineering_resource_maintenance` 是单次动作履历（before/after 状态），没有借还配对、预计归还、在借标志；用它承载需要解析文本才能判断「谁还没还」，违反查询规范。
3）`production_*` 下没有现成工装借还表；`production_tooling` 方案未实施（见 007）。

## 表结构（迁移 417）

| 列 | 类型 | 说明 |
|---|---|---|
| usage_id | bigint PK | 记录 ID |
| die_id | bigint FK → engineering_die | 刀模 |
| borrower | varchar(64) | 领用人（必填） |
| borrow_time | datetime | 领用时间（默认当前） |
| due_date | date | 预计归还日期（可空） |
| return_time / returner | datetime / varchar(64) | 实际归还时间与登记人 |
| quantity | int | 领用把数，默认 1，≥1 |
| order_no | varchar(50) | 关联工单/机台（可空） |
| remark | varchar(500) | 备注 |
| status | varchar(20) | BORROWED 在借 / RETURNED 已归还 |

索引：`(die_id,status)` 支撑「该刀模是否仍在借」与列表；`status` 支撑全局在借查询；外键指向 `engineering_die.die_id`。

## 规则

1）只有 `AVAILABLE` 的刀模可领用；`MAINTENANCE/STOPPED/REPLACED/SCRAPPED` 一律拒绝并提示当前状态。
2）同一刀模同时只允许一条在借记录；重复领用先归还。
3）归还只改本行（status→RETURNED、return_time、returner），不改刀模主表状态；在借是派生事实，不落第二真源。
4）并发：领用事务内对 `engineering_die` 行 `FOR UPDATE`，再判在借数量，避免两人同时领同一把。
5）不提供删除接口；历史记录只增不改（纠错走备注说明）。

## 接口

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/engineering/resources/dies/{id}/usages` | engineering:die-resource:view | 某刀模的全部使用记录（倒序） |
| POST | `/engineering/resources/dies/{id}/usages` | engineering:resource:maintain | 领用：borrower 必填，quantity/dueDate/orderNo/remark 可选 |
| POST | `/engineering/resources/die-usages/{usageId}/return` | engineering:resource:maintain | 归还 |

## 页面

刀模管理列表行操作新增「领用」「使用记录」；使用记录抽屉显示在借/已归还、领用人、领用时间、预计归还、归还时间、把数、工单/机台、备注，并对在借行提供「归还」。

## 兼容与回滚

- 新表，不改 `engineering_die` 结构与既有接口；旧数据零影响。
- 回滚：`DROP TABLE engineering_die_usage`（无其他表引用）；代码回退到 dev-20261202-008 之前即可。
- 备份：迁移属表结构变更，执行前须由用户手工全库备份（排除 hr_employee），再走 `db-migrate.sh`。

## 验收

1）可用刀模领用成功 → 记录为在借；再次领用被拒。
2）非可用刀模领用被拒，提示当前状态。
3）归还在借记录 → 状态变已归还，归还时间/人生成；重复归还报「不存在或已归还」。
4）使用记录抽屉按时间倒序，历史归还记录仍可见。
5）`mvn clean compile`、`vue-tsc --noEmit`、相关 vitest 退出 0。

## 遗留

- 迁移 417 尚未在目标库执行（需用户手工备份后运行 `bash scripts/db-migrate.sh 417_engineering_die_usage.sql --yes --task dev-20261202-008 --backup <备份文件>`）。
- 老台账 447 行借还流水未导入（源 xlsx 不在仓库）。
- 未做运行态页面验收。
