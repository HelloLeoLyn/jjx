# 印刷三对象模型设计（样式 / 菲林档案 / 实体底片）

任务 dev-20261202-002，2026-12-02。状态：方案已由 Owner 逐条确认，待实施。本文只记录**已定口径**与实施边界；未定项单列在末节，未定之前不得据本文动代码。

## 结论概览

印刷域收敛成三个对象、一套数据：**样式**（业务数据）、**菲林档案**（含单图案与组合）、**实体底片**（物理片）。不再保留"图案 / 拼版"两套概念，也不再保留图案版本层。

## 对象与术语

1）样式：色号、油墨、印法、目数、表面效果等业务事实的载体；独立对象，可先建后用。
2）菲林档案：一行一张菲林。叶子（只含样式）与组合（由别的档案组成）是同一种对象，用 `parent_film_id` 表达层级；叶子可以直接出片。
3）实体底片：出片产出的物理片；可拆，拆出的子片带自己的档案。
4）出片：对一张档案发起，按**图案**勾选（叶子即自身），样式随图案整组带上。

## 表结构（草案）

```sql
film(film_id, film_no UNIQUE, name, design_file_id, design_source_json,
     parent_film_id, status, lock_version, create_by/create_time, update_by/update_time)
style(style_id, style_no UNIQUE, name, color_no, ink_no, print_side, finish, mesh,
      status, lock_version, create_by/create_time, update_by/update_time)
film_style_rel(film_id, style_id, PRIMARY KEY(film_id, style_id))
film_copy(copy_id, copy_no UNIQUE, film_id, design_file_id, design_source_json,
          parent_copy_id, status, location, size, material, thickness_mm,
          lock_version, create_by/create_time, update_by/update_time)
film_copy_style(copy_id, style_id, PRIMARY KEY(copy_id, style_id))
-- 系统级申请单（不分模块）：biz_type 区分业务，biz_id 指向被申请对象
biz_request(request_id, request_no UNIQUE, biz_type, biz_id, quantity, unit, due_date,
            status, remark, lock_version, create_by/create_time)
```

说明：申请单不建印刷专用表，统一用 `biz_request` + `biz_type`（印刷出片 = `PRINT_FILM`，`biz_id` = 档案 ID），供其它模块复用同一套待办/超期口径；业务专属字段放 `remark` 或后续明细表，不往通用表塞列。

约束：组合固定，成员只能在拆片时减少，不能新增/替换；`parent_film_id` 单父；层级不限，树用 CTE 递归查；一个样式在同一母片内只能分配给一张子片（数据完整性校验，非业务限制）。

## 页面与入口

1）样式：维护 `style` 独立对象；显示引用情况（被几张档案引用、被几张片覆盖、被几张网版使用）。
2）菲林档案：全部档案（叶子与组合同一列表，不分页签）；新建、出片、拆片；出片对象是本行档案。
3）实体底片：全部片；状态、位置、覆盖样式、来自哪张母片。
三个页面共用：档案选择器、样式选择器、设计图上传与在线裁剪、出片弹窗、拆片弹窗，只实现一份。

## 流程

1）建档案：填编号/名称，上传完整菲林设计图（设计软件导出的整张图），选已有样式或现场新建样式（多对多）。
   补充（53，2026-12-02 定）：图案没有样式时**不允许**加入菲林；加入时必须至少有一个样式。
2）组合：选若干档案组成新档案；组合不可再编辑成员，只能整体出片或拆片。
3）出片：在档案页选本行（组合则勾选其中的图案），填张数等；多选档案时后台按档案拆成多个申请（一单一档案），统一写 `biz_request`（`biz_type='PRINT_FILM'`）。
4）回片：生成 `film_copy`，覆盖样式写入 `film_copy_style`（= 选中图案的全部样式）。
5）拆片：对实体片发起，弹窗内先裁剪/上传子档案设计图，再建若干子档案，逐个勾选原档案样式；一个样式只能分配一次；允许拆空，不设业务限制，只留痕。
6）制版：网版按样式制，沿用现有 `print_artwork` 之外的 `engineering_screen_plate` 机制；建版取片改为"片覆盖的样式集合"。
7）齐套：双向按样式校验——要求样式有已放行网版（缺版）；网版样式有可用片（缺片），详见 dev-20261202-001。

## 追溯

1）设计图不覆盖：换图新增附件，记旧/新附件 ID、操作者、时间。
2）样式改动留前后值：写 `engineering_resource_maintenance` 的 `result_snapshot`。
3）出片/拆片时给覆盖样式拍内容快照（色号/油墨/印法/目数），保证历史片说得清当时是什么。
（第 3 条与另两条的取舍见末节未定项）

## 编号

1）档案与子档案统一 `FL-` 序列，层级靠 `parent_film_id`，不靠号码区分。
2）实体片 `FC-` 序列。
3）样式 `ST-` 序列（沿用现有号段规则的话需另定）。

## 迁移与回退（两阶段）

阶段一：新建上述表与新页面；旧表、旧页面冻结（菜单隐藏，不删不写）；新页面只写新表，禁止双写。
阶段二：工程侧解绑版本——路线行、规范快照、打样行从 `artwork_version_id` 改为绑定档案 + 样式快照；旧的 `print_artwork / print_artwork_version / print_style / print_film*` 转为只读后下线。
回退：阶段一失败退回旧页面，旧表未动即可；阶段二涉及工程侧绑定，须先备份并按迁移规则走 `db-migrate.sh`。

## 与现有实现的差异（下线清单）

1）`print_artwork`、`print_artwork_version`、`print_style`、`print_film`、`print_film_pattern`、`print_film_copy`、`print_film_pattern`、`print_film_copy_pattern` 由新表替代。申请单由 `print_film_request` 换成系统级 `biz_request`。
2）012 做的版本审批/发布/停用流程整体下线（69B）。
3）018 的"出片按菲林号"保留语义，但对象换成新 `film`，多选按 77C 拆单。
4）022 的"制版按图案集合"改为"按样式集合"。

## 未定项

1）三条追溯是否全做（编号 67）。
2）开工校验口径与开工闸判断单位（编号 80/81）：本文按"建档只要样式、开工校验网版"记录，待确认。
3）旧口径卡 `dev-20261201-023`（齐套未回片）是否并入 `dev-20261202-001`。
