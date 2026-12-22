# 菲林规范在新建/未保存色版行上直接设置共版

任务：dev-20261222-022；2026-12-22。触发：新建菲林规范弹窗的共版按钮在色版行未保存（无 styleId）时禁用，提示“保存草稿后再设置共版”；用户要求 A（可选已有色版库色版为目标）+ B（可选本次弹窗内其他新色版行）一起做。

## 口径

1）已保存色版行继续即时保存（沿用 `setCoPlate(styleId, targetStyleId)`）；仅未保存行或目标为未保存行的场景改为“待定共版”，随建档/草稿保存提交，由后端在建出色版行后同一事务写入共版组。
2）共版语义不变：系统不比较图案、颜色、产品、版本或状态，只记录操作员选择。
3）不新增表结构，沿用 `style.co_plate_group_id`。

## 后端

1）`FilmCommands.StyleRow`（新建档案）与 `DraftStyle`（草稿保存）增加 `coPlateStyleId`（已有色版ID）与 `coPlateRowIndex`（本次提交 styles 内的行下标）两个可选字段，旧构造器保留。
2）`FilmStyleCoPlateService.resolvePendingTarget` 校验两字段互斥、行下标范围、不能指向本行，并解析为最终目标色版ID；`applyPending` 逐条调用既有 `set` 写入共版组（目标存在、不能自己、组归并、单成员组清理均复用原逻辑）。
3）`FilmProductArchiveService.create` 在色版行全部建出后调用待定共版；`FilmDraftService.save` 记录每行最终 styleId 后调用；两者共用可选注入的 `FilmStyleCoPlateService`（兼容既有手工构造测试），失败整单回滚。
4）验证：`FilmProductArchiveMysqlTest`（8 通过，含“已有色版 + 本次新行同组”与“自指行拒绝且回滚”）+ `FilmDraftMysqlTest`（15 通过，含“草稿新增行分别指向已有行与已有色版写入同组”）。

## 前端

1）`FilmStyleEditorRow` 增加 `coPlateTargetStyleId/coPlateTargetRowKey/coPlateTargetLabel`；复制行、从色版库挑选、新行均不继承待定目标。
2）`FilmStyleRowsEditor`：共版按钮不再按 `styleId` 禁用，未保存行也可点；待定目标以“共版：目标（保存后生效）”显示。
3）`FilmStylePickerDialog` 新增 `localRows` 候选（本弹窗其他有效色版行）与 `pick-local` 事件；`FilmSpecEditorDialog` 允许未保存行打开选择器，选已有色版记 `coPlateTargetStyleId`，选本弹窗行记 `coPlateTargetRowKey`；清除时未保存行清待定、已保存行仍走即时解除。
4）`filmSpecEditor.filmCoPlatePayload` 在提交建档/草稿保存时把目标行映射为提交行下标或色版ID；校验目标行仍存在且不能自指。
5）测试：`filmSpecEditor.spec.ts` 新增“新建弹窗未保存行可选已有色版或本弹窗其他行共版，随建档提交待定目标”，并修正既有共版用例的按钮定位；`routeStylePicker`/`filmStylePickerProductFilter` 通过。

## 验证与遗留

- 后端：上述 MySQL 定向测试 8+15 全过，`mvn -o -DskipTests compile/test-compile` 过。
- 前端：film-center 目录测试 23 文件 135 通过、5 失败，均为存量（`FilmPrintDescriptionDialog` 备注 textarea 已注释、新建行不预选印刷方式、操作列新增共版后的断言未更新），非本卡引入；`vue-tsc --noEmit` 仅既有 `ProductSpecDrawer.vue` 错误；改动未重启服务、运行态与真实库未验（MySQL 用例为临时 schema）。
- 遗留：已保存行改选“本弹窗未保存行”会作为待定目标随保存生效；若该行被删除会在提交/校验时提示重新选择。存量失败测试需各自任务更新，本卡未改。
