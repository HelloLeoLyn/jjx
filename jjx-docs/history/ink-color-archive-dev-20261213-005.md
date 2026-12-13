# 色号档案与参考查色页

任务dev-20261213-005；2026-12-13，执行Codex。

## 实现与边界

油墨管理新增views/ink/color/index.vue，两页签「色号档案」「参考查色」。档案新增、编辑名称/分组/屏幕HEX、启停，历史不删除；标识不能改名，以免历史油墨记录中的色号失去含义。需换色号时新增并停用旧档案。

复用engineering_color字典，屏幕色值保存在sys_dict_item.ext_data.hex。ColorArchiveService调用现有SysDictService维护与失效缓存；不建色号表，不改ink_batch结构，不批量改正式业务字典。ColorCode统一trim、连续空白、大写、数字后C/U后缀空格；PANTONE 032c、PANTONE 032 C视为同号，新建时包括停用项一起查重，更新保留其它ext_data键。

ColorReferencePanel从原Dialog提取，原Dialog继续作为调墨查色弹窗；参考数据仍动态加载静态JSON，不整套入库。页签中只把用户当前选中的一条参考色显式加入档案。

ColorCodePicker移除allow-create；接口失败或不匹配的文本不发出更新。InkBatchRepository的新建/修改统一调用ColorSampleQuery.requireActive，以字典当前启用行加共享锁核查，禁止直接API手输未建档或停用色号；停用操作由字典写锁与调墨保存互斥。历史未建档色号仍可读取，若要再次保存须建档或选择可用档案。本卡没有修改ink-batch页面或ProductInkBatchPanel。

新增维护接口/engineering/printing/color-archive：GET分页及关键词/启用过滤，POST新增，PUT/{id}编辑，PUT/{id}/status启停。权限沿用004的ink:view/ink:edit。ColorSampleController原004权限改动未由本卡重复修改。查询无JOIN，字典编码索引限定engineering_color；87条现有色号，EXPLAIN为ref/uk_dict_item/rows87。

## 菜单迁移

004已提交11d00a1d，499_ink_menu_permission.sql已落文件；本卡取500。500只新增色号子菜单，按根path去首尾斜线后等于ink定位父级，缺父级SIGNAL停止，不建第二套父目录；子菜单component=views/ink/color/index.vue，继承父级查看授权，写权限沿用004的ink:edit。

迁移只写文件，没有执行499或500；需要Owner另行授权、手工备份后按499→500执行，再重新登录刷新权限。未启停服务，未push。

## 验证

定向Vitest：ColorCodePicker 2项、ColorReferenceDialog 6项、colorArchive页面4项，共12项通过；覆盖原弹窗查色/复制、只选已建档、未建档拒绝、档案新增、参考入档、停用及查询。状态枚举、迁移字符集、git diff检查通过。

后端：ColorArchiveMysqlTest 5项、InkBatchMysqlTest 10项，共15项MySQL连接内同名临时表测试通过，正式业务表不变。公共SysDictService本身由mock写入同一临时字典表，验证本卡正常化/查重/保留ext_data/启停及真实调墨Repository保存门禁，不宣称验证Redis缓存运行态。原InkBatchMysqlTest补C1档案夹具，并补现有查询所需的machine_model列，未改业务实现来迎合夹具。

原Maven定向测试的全测试编译被本卡外EngineeringWorkItemServiceTest:108的Record歧义阻断，未修改该文件；使用原pom的隔离副本，仅限定testIncludes到本卡两测试类，源码、依赖、资源不替换，Java21、Maven768MiB/测试512MiB，构建串行锁、timeout180。

必要类型检查限定本卡Vue与API：真实request.ts和Axios类型参与，路由与权限启动模块使用其公开Router/resetPermissionSystem签名作边界，避免拖入无关页面。定向vue-tsc退出0；全量类型/测试未跑。浏览器运行态和菜单实际授权未验，因为迁移待Owner执行。
