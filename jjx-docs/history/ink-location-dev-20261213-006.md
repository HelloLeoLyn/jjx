# 油墨受控位置实施与验证

任务：dev-20261213-006；执行者：Codex；2026-12-13。执行者自查通过后待独立验收。

## 交付及文件边界

位置主数据复用`inventory_storage_location`，由`WH-INK`查油墨仓，不硬编码仓库ID。`ink_location`只存油墨区域与容量（1个可用批次）；当前位置仍为`ink_batch.tank_no`引用主数据编码。当前占用视图从AVAILABLE批次派生，未维护第二份占用余额，未使用库存`used_capacity`计算油墨容量。

批次创建/编辑校验已建档、油墨仓、末级位置和启用的祖先链。位置扩展行锁与活动位置唯一索引保护排他；历史耗尽/作废批次可并存。移库锁批次版本、固定位置锁顺序，只改当前位置/版本/修改人时间并追加历史，不改色号/重量/配方，不调用出入库流水。占用位置需先移库再停用。

`views/ink/stock/index.vue`仅页面骨架与位置页签，`components/InkLocationPanel.vue`是006的位置功能；007应将库存功能写在自己的独立组件中，再接入一个页签，不覆盖位置组件。007开工前核对006提交与待审核状态。本次检查007为待开始，未有共享页在制改动。

批次页仅替换位置字段和相关自由文本候选加载；`InkBatchQuery.java`、printing-kit、取色组件未修改。通用`StorageLocationSelect`允许自由文本，不满足受控资源要求，因此新建专用`InkLocationPicker`，批次表单及移库表单共用，禁止allow-create，并拒绝非接口选项。原已建档色号校验保留，色号005回归测试通过。

## 迁移与清理归属

501只写文件，未执行。挂在path=ink的既有一级菜单下，新增stock子菜单/perms=ink:view，不建立第二个父菜单。按现有字典/角色权限继承父级访问；写操作仍校验ink:edit。

旧文本按现有collation分组，生成稳定历史位置编码，保留旧文本映射及归类历史，更新当前编码和版本，不改重量/色号。历史同一文本有多个AVAILABLE批次时主动中止，须先人工拆分。新增批次位置FK、活动位置生成列唯一键；同位置先后使用不同批次合法。别名及主位置扩展随主数据保留；移库历史随批次清理。表基线、清理SQL、清理脚本白名单和脚本指南已同步；未运行清库。

Owner需明确授权、手工备份后通过db-migrate执行501；执行后才可联调菜单/接口。DDL/FK/旧数据归类及整份迁移幂等尚未在目标库执行验证，不能将下面临时表测试当作迁移验收。

## 定向自查证据

运行前load低于阈值、available约3GiB；构建通过`flock /tmp/jjx-build.lock`串行，未clean、未启停服务、未push。

```text
cd jjx-web
npx vitest run src/views/ink/stock/__tests__/inkLocation.spec.ts src/views/engineering/ink-batch/__tests__/inkColorPrefill.spec.ts --maxWorkers=1
=> 2 files / 41 passed
npm run check:status-enums
=> 新增0，存量基线99
```

Maven离线隔离构建（JAVA_HOME=Java21、MAVEN_OPTS=-Xmx768m、测试堆512m、无clean）通过。临时POM沿用原依赖/处理器，只编译6个改动生产类；其余依赖使用当前target/classes打包的只读class路径。testIncludes仅4个本卡测试/夹具，避免引入其他在制任务和既有EngineeringWorkItemServiceTest的Record歧义；临时POM/classes/jar同日清理，不修改正式pom。

```text
JJX_INK_MYSQL_TEST=1 JJX_COLOR_ARCHIVE_MYSQL=1
mvn -o -f <临时定向pom> test -Dtest=InkLocationMysqlTest,InkBatchMysqlTest,ColorArchiveMysqlTest -DargLine=-Xmx512m
=> 编译6生产类；23 tests / 0 failures / 0 errors / 0 skipped
```

真实MySQL连接内TEMPORARY TABLE隔离正式业务表。验证任意位置字符串/停用/错误仓库/停用祖先拒绝；目标占用拒绝；移库前后批次ID/单号/色号/重量/配方/状态不变，原位置和目标、操作人、时间可查；失败事务整体回滚、过期版本/空原因拒绝；旧文本归类不新建批次；原位可放后续新批次，唯一键拒绝第二个活动批次；原库存容量字段保持17；编辑保留原主档容量配置。

读模型2表JOIN仅主档PK与油墨扩展PK，批次按tank_no索引批量IN，未跨聚合JOIN；临时表EXPLAIN：l=ALL/rows6（小夹具未建仓库索引），p=eq_ref/PRIMARY/rows1；批次=ALL/rows1、possible_keys=idx_ink_batch_tank（小数据优化器选择）。正式位置表已有warehouse_id索引；迁移未执行，正式扩展表计划待执行后核查。

定向vue-tsc覆盖新页面/组件/API和批次页，通过；临时tsconfig继承原配置，router/permission边界替为声明，保留真实request/Axios及其余依赖类型，未跑全项目类型检查。`check-model-baseline.sh`、迁移collation静态门禁、`bash -n scripts/db-clean-test-data.sh`、`git diff --check`通过。表基线提示4个新对象未迁移，符合本卡只写不执行约束。

## 遗留

待Owner授权备份并执行501后进行实际页面、权限、FK和迁移幂等复核；未做全量测试或服务运行态验证。007库存页签由007实施。其他销售订单/工程在制改动及备份日志未纳入本卡提交。
