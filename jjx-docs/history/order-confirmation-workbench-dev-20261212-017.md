# 销售订单确认书工作台与冻结版本

任务：dev-20261212-017。订单列表原「打印确认书」入口改为确认书工作台。

工作台按订单逐明细展示系统建议、正式结论、客户版本与变化说明、历史记录、出图任务及确认图；支持发起出图、查看任务、查看历史与图片。多明细在工作台分页。

生成确认书在后端事务内先锁订单，再调用确认子流程的 `requireReady`。每条明细必须有有效的沿用历史、已齐套的新出图或已批准的无需确认结论。订单未审核通过或已取消时拒绝生成。生成时冻结订单及金额字段、明细、规范版本号与 ID、工程指纹、确认事实 ID、图片 ID/哈希/文件版本、公司抬头和生成操作者；按订单行锁串行分配版本号。旧版只读且不可覆盖，打印只读取选中的冻结版本。

新增 `sales_order_confirmation_document`（迁移 495），独立版本生命周期供后续客户回签精确引用。`order_id,version_no` 唯一，`snapshot_json` 与 SHA-256 留存核验；表纳入模型基线和销售业务清理。读模型各表单查，写模型仅在聚合 Repository。权限沿用 `sales:order:view` 查看和 `sales:order:edit` 生成，后端重新校验，前端按钮仅作提示。

015 的变化说明改动后旧结论可能仍有效的问题属于原卡修复，017 依赖 `requireReady`，未将该问题记为已解决。016 的出图任务页面为上传与完成入口；工作台负责发起和跳转。

验证（2026-12-13）：定向 `OrderConfirmationDocumentServiceTest` 2/2（冻结旧版、图片/规范字段、原数据变化后保留、快照哈希篡改拒读、未齐套拒生成）；前端 `orderConfirmation.spec.ts` 5/5、`drawingTask.spec.ts` 6/6；`check:status-enums`、`check:docs`、`check:migration-collation`、`check-model-baseline.sh` 通过。`vue-tsc --noEmit` 仅报原有 `ProductSpecDrawer.vue:513` 错误（本卡文件无新报错）；最终一次类型检查因本机可用内存低于 2G 未启动。未重启服务，未做浏览器实点。

迁移 495 已于 2026-12-13 在 Windows 本地环境通过 `db-migrate.sh` 执行、记账并归档。使用 Owner 手工生成的 10:54 全库备份（162 张表，未包含 `hr_employee`）；本地 root 连接目标库。回查 `ops.schema.applied` 已含 495、`ops.schema.version=495`、文件指纹已记录，目标表及订单版本唯一索引存在。迁移脚本内建表闸因 Windows Python 的 GBK 输出编码报错，随后设置 `PYTHONIOENCODING=utf-8` 单独复跑 `check-model-baseline.sh` 通过。页面运行态和真实生成/打印行为仍未验，不把本卡称为完成。
