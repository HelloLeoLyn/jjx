# 工艺路线保存不再比较网版版位（dev-20261205-001）

2026-12-05。Owner 反馈保存工艺路线时提示「建议网版版位「MAIN」与工序结构「面板」不一致」；核对网版登记字段的语义后决定「版位先不比较」。

## 背景与证据

1）提示来自 `FilmPlateService.requireEngineeringCompatible`：dev-20261203-029 保存/提交时拿网版 `position` 与工序结构标签（面板/上线/下线）比较。
2）`engineering_screen_plate.position` 实际是「印刷位置」自由文本：制版弹窗字段名为「印刷位置」、默认「居中」（`views/engineering/print-resources/index.vue`），后端原样存入（`ScreenService.createPlate`），齐套也用它和印刷要求 `position` 精确比较。
3）库里唯一一块版 A001-261205-01 的 position=MAIN（RELEASED），与「面板」页签必然不一致；正常登记为「居中」同样会被拦。
4）样式表没有面板/上线/下线字段；该分类只存在于工序行的 `process_category`（标准工序、打样工序行各自也有）。

## 口径

1）保存/提交不再比较位置：既不拿网版位置比工序结构，也不比行内印刷要求的位置。
2）样式覆盖、目数、张力照旧核对；物理可用性仍由齐套与开工复核，位置由齐套/开工按印刷要求核对。
3）不改表、不迁移数据、不改前端；029 历史文档保持历史快照不变。

## 实现

1）`FilmPlateService.requireEngineeringCompatible`：去掉 `structurePosition` 入参与位置比较分支（连同 `samePosition`）。
2）`EngineeringRoutingServiceImpl.validateArtworkVersion`：去掉结构位置入参，删除 `expectedPlatePosition` 映射方法。
3）`FilmPlateCompatibilityTest`：位置不一致改为不拦，目数/张力用例保留。

## 验证

1）`mvn -o -q -DskipTests compile` 退出 0。
2）`mvn -o test -Dtest=FilmPlateCompatibilityTest` 5 项全过（需 JDK 21；本机默认 JDK 25 下 Mockito 无法 mock，与本改动无关）。
3）`npm run check:docs` 通过（见任务记录）。
4）未验证：浏览器实点保存、运行态服务（未启停）。

## 遗留

1）网版没有「版位」属性；若确需按面板/上线/下线管控，需给制版登记增加独立版位字段并订正历史数据（另开卡）。
2）印刷要求里的 `position` 现在只在齐套/开工与实际用版核对，保存阶段不再拦截。
