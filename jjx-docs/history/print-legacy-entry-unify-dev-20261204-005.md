# 旧印刷模型前端入口统一收口（菲林档案 / 样式 / 实体底片）

任务码：dev-20261204-005（执行者 lead）；日期 2026-12-04

## 背景

旧印刷模型（图案+版本、菲林号拼版、网版多图案、开工找版）已由迁移 430/436 下线后端表，4 个旧控制器整体返回 410「旧印刷模型已退役，请使用菲林档案、样式与实体底片入口」。前端仍有多处入口调用这些已退役接口，打开页面或点按钮就会弹这句提示：

1）工程管理 → 网版作业：覆盖图案读取、挂图案、开工找版都调用 `/engineering/printing/artworks`、`/screen-plates/{id}/patterns`、`/screen-plates/usable`。
2）旧菲林三页（菲林片/菲林图案/菲林档案（旧），菜单已由迁移 428 隐藏）整页依赖 `/artworks`、`/versions`、`/film-layouts`、`/film-requests`，打开即 410。
3）`views/product/film` 下的旧组件（FilmManagement、FilmVersionPanel/Editor/Fields、FilmDerivedVersion、FilmBasicFields、PrintResourceSearch、ResourceHistory）与 `components/printing/PrintFilmMultiSelector.vue` 只服务上述旧页，属于死代码。

## 本次处理

1）网版作业页（`views/engineering/print-resources/index.vue`）删除旧模型能力：覆盖图案区块、挂图案对话框、开工找版对话框、`artworkId/versionId` 来源上下文；保留网框、绷网、制版（实体底片多选+样式）、检验放行、洗版、报废、维护全链路。页面提示补“按样式找可用网版在工艺路线印刷工序选择”。
2）`CurrentPlateInfo.vue` 移除旧覆盖图案区块与 `screen-plate-pattern` 调用，只显示菲林/样式与作业履历。
3）旧菲林三页改为跳转页：菲林片 → 实体底片，菲林图案/菲林拼版 → 菲林档案；`/product/film-*` 三条静态路由改成同目标 redirect，旧书签不 404。
4）删除只服务旧页的 9 个组件/composable、1 个打印死组件与 4 个对应 spec；`api/product/film.ts` 删除 `printingArtworkApi`、`filmLayoutApi`、`screenPlatePatternApi` 三组导出；`components.d.ts` 同步去掉 PrintFilmMultiSelector。
5）`printResources.spec.ts` 删除两条旧来源上下文用例与 artwork mock；vue-router mock 改为保留原模块导出（路由表被间接引入后需要 createRouter）。
6）生产 → 印刷齐套「去制版」跳转：新模型缺口仍带 `filmNo` 打开制版；旧图案版本缺口不再带 `versionId` 跳转（该参数已无接收方），改为提示到工艺路线按样式重绑。

## 菜单物理删除（迁移 440）

用户 2026-12-04 确认“物理删除”。迁移 440 删除 443 菲林片（旧）/444 菲林图案（旧）/445 菲林档案（旧）三条隐藏菜单及 12 条角色授权（角色 1/16/17/18 各 3 条）。前置：三菜单已由迁移 428 置为隐藏、对应页面已改为跳转；同一 `engineering:film:view` 已由 446 样式 / 447 菲林档案 / 448 实体底片 对四个角色授权。执行走 `scripts/db-migrate.sh`，前置备份 `jjx_erp_db_backup_20261204-1125.sql`；执行后核对：旧菜单 0 条、旧授权 0 条、新菜单 3 条、新授权 12 条。

## 产品详情 410 复盘（2026-12-04 12:05）

现象：收口后点产品详情仍弹 410。定位证据：应用日志 `logs/jjx-server.log` 12:05:31 记录 `业务异常: 410`，紧接 12:05:26 登录；该页唯一后端请求是 `GET /product/{id}/full`，其中 `EngineeringFilmServiceImpl.getFilmsByProductId` 仍调用 `ArtworkRepository.productVersions`，该方法第一行就是 `LegacyPrintingRetirement.reject()`，所以整个详情接口 410。

修复：`getFilmsByProductId` / `getCurrentFilmsByProductId` 不再读取退役图案版本，直接返回空列表（旧表已下线，无数据可丢）；产品详情“菲林”页签改为提示“旧印刷模型已退役，产品菲林在工程管理 → 菲林档案/样式/实体底片查看维护”。同模块的其他旧接口（`/engineering/films` 列表、菲林联想）走 `engineering_film` 映射表，未受影响。

验证：`mvn -o -q -DskipTests compile` 退出 0、`vue-tsc --noEmit` 退出 0；运行态需重建 jar 并重启后端后复验（本次未启停服务）。

## 验证

1）`grep -rn 'engineering/printing/artworks\|/versions\|film-layouts\|film-requests\|screen-plates' jjx-web/src` 只剩路由 redirect 与旧 `/engineering/resources` 历史接口，无已退役印刷接口调用。
2）`npx vue-tsc --noEmit` 退出 0。
3）`npx vitest run src/views/engineering/print-resources/__tests__/printResources.spec.ts` 16 项通过。
4）未做浏览器运行态验证；页面实际表现由 Owner 验收。

## 遗留

1）迁移 428 隐藏的旧菜单 443/444/445 仍在库里（指向跳转页），是否物理删除待 Owner 决定。
2）`filmApi`（`/engineering/films`，产品级旧菲林档案）与 `usePrintFieldSuggest` 的菲林联想未动，不属于本次退役面。
3）`api/engineering/resource.ts` 的旧 `/engineering/resources/screen-plates` 未被任何页面调用，未处理。
