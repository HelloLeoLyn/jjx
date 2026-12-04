# 刀模登记表图片补导记录

任务码：dev-20261204-003（同卡补做）；2026-12-04；执行者Codex。

## 原因与更正

此前文字导入只用DataFormatter读取单元格，没有读取DrawingML图片。因此此前详情原文完整核对只证明文字字段，不能代表图片已导入；用户发现后明确要求补导，本次补齐。

原表861份媒体（858份EMF、3份PNG），2621个图片对象，其中详情列2492个、机种号列129个；详情列涉及2453行。EMF原件不转换，另生成PNG；3份原始PNG可直接预览，不重复生成同格式附件。

## 结果

原表2621对象 = 已匹配2487 + 未挂载134。按刀模ID+原图SHA256去重后2479组图片，覆盖2422刀模；2479原图（2476 EMF、3 PNG）+2476派生PNG = 4955附件及4955正式引用。

未挂载134对象：133对象属于未导入机种/无有效刀模关联；1对象是LT-001重复旧行（原表5100行，按原规则保留5435行）。134对象均保留原件与PNG，不猜归属、不恢复错误组。刀模6407条、机种关联7815条保持不变。

## 文件及附件契约

物理根目录为 /home/administrator/jjx/upload，路径位于 engineering_die/register-images/dev-20261204-003/<刀模号>/，按原图SHA256和original/print用途固定命名。

复用sys_attachment：biz_type=engineering_die、biz_id=刀模ID、category=DIE_DRAWING、upload_state=BOUND、file_role=ORIGINAL/PRINT；drawing_no按刀模和原图SHA256分组，version=V1。复用sys_attachment_ref：source_type=engineering_die、source_id=刀模ID、source_no=刀模号、document_type=DIE_DRAWING、ref_state=active。

使用现有刀模“图纸”入口及下载链路。PNG的image/png可内联预览，EMF保留下载原件。固定upload_key由刀模+原图内容+用途生成，迁移只新增缺失附件/引用，不覆盖文件、不恢复已删除附件。同一路径不同内容会拒绝覆盖。

只读定位查询为关联表+刀模两表，die_id类型一致、有索引；迁移最多临时载荷+附件+引用三表，upload_key两侧CHAR(64)/ascii_bin，附件ID走索引。不修改刀模文字、数量、日期、状态，不新建表。

## 桌面交付

目录：/mnt/c/Users/Administrator/Desktop/刀模图片补导-dev-20261204-003/

- 刀模图片补导清单.xlsx：汇总、已挂载原表对象、未挂载原表对象；134行未挂载记录均含可点击原图/预览链接，解压ZIP后可用。
- 未挂载机种图片.zip：134对象的原件、PNG和同一份Excel清单。
- 全部原图目录保留861份原始媒体；全部预览目录保留858份EMF的PNG。
- 补导清单.json保存每个对象行列、机种、媒体、哈希、附件路径。原表与先前未导入文字Excel均未覆盖。

原表SHA256：6874578c1f527ece2b1632781ef231e1d3bba6987799bef28ba5c2eea1c33c7f。

## 工具与迁移

新增scripts/die-register-images-import.py：默认只读预演，extract/prepare只写文件及SQL，不执行SQL；新增scripts/java/DieEmfPreview.java：POI5.4.0配套poi-scratchpad，headless、堆512MB、最大边4096像素。原图不改绘、不用OCR替换，PNG只是预览。命令已登记scripts-commands指南并提供--help。

渲染依赖的Maven下载超时后，从Maven Central固定版本取得临时JAR；没有修改项目POM或把JAR提交仓库。858份EMF实际渲染全部成功，858 PNG逐一检查均非空白，最大2416640像素。

原拟迁移444，执行前遇并行任务占号；依据用户此前允许修正本任务未执行迁移编号的授权，调整到445。迁移445经db-migrate.sh执行、记账、归档，复用已核验用户手工备份jjx_erp_db_backup_20261204-1125.sql（排除hr_employee）；未生成新备份、未执行清库/DELETE。

## 验证

JJX_DIE_IMAGE_MYSQL_TEST=1 python3 -m unittest discover -s scripts/tests -p test_die_register_images.py -v：6例通过。覆盖锚点、重复保留最后行、同刀模内容去重、歧义/未导入机种保留、原件哈希及拒绝覆盖；随机独立MySQL schema验证附件/引用写入幂等、缺少刀模无孤儿、删除附件不复活，测试schema结束删除，不用正式业务行测试。

Java辅助javac通过、实际858份EMF渲染通过。迁移前后4955份物理文件逐项核验大小和SHA256；全量4955附件/4955引用的upload_key、刀模ID、路径、大小、哈希、MIME、用途、BOUND/active、source_no和document_type均与清单一致。原图字节直接取自XLSX媒体，未重编码。

6407刀模/7815关联未变；刀模附件孤儿0、附件引用孤儿0；134行清单的原件和预览链接均能在ZIP中定位。collation严格检查漂移0；迁移字符集和表数基线通过；文档门禁、git diff --check在提交前执行。

本次未改前后端应用代码，未跑应用全量mvn/vue-tsc，不把一次性工具测试当作应用全量编译。未启停/重启服务；登录态浏览器的图纸列表/下载未实测，文件、数据库契约与现有读取路径已核查。

后续登记表网页文字导入仍保持原实现；新的表内图片需运行本离线补导工具，未把网页导入宣称为自动支持图片。134个未挂载对象保留，待机种/重复旧行归属确认后处理。
