-- =====================================================
-- 初始化数据：清理开发/测试/业务数据（任务码 dev-20261213-027）
--
-- 只清数据，不改表结构；清理清单严格按用户确认的范围，不加不减
-- （2026-12-13 三组基线保留 / 23:00 销售域 / 2026-12-15 15:4x B 组 /
--   2026-12-15 15:5x 其余业务表并入 / 2026-12-15 16:0x sys_task 只留开发任务、其余全清）。
-- 执行入口：bash scripts/db-init-data.sh（默认只读预览；--execute 才写库，须终端手输库名 + 当天手工全库备份）。
-- 不要直接 mysql < 本文件：文件头 guard 要求会话变量 @jjx_init_db_confirm = DATABASE() 才放行
-- （脚本按已确认的库名注入该变量；直接执行会被 SIGNAL 45000 拒绝，避免绕过备份与手输确认）。
--
-- 范围：除「三组运行基线 5 张 + 保留表 26 张」外，库里其余表全部清理（当前库 179 张基础表 =
--   清理 148 张（142 张整表清空 + 6 张条件清理）+ 三组基线 5 张 + 保留表 26 张）。
--   每张表必须落在「清理清单 / 三组基线 / 保留表」之一；脚本预览阶段做覆盖率校验，
--   出现未归类表直接中止并列出（对齐 db-clean-test-data.sh 的覆盖率校验）。
--
-- 三组运行基线（保留原样，不清理；仅 --with-seed 补缺）：
--   inventory_warehouse / sys_attachment_type / sys_attachment_type_source /
--   inventory_attribute_template / inventory_material_required_field
-- 保留表 26（不清理，执行前后行数必须一致）：
--   库位/仓储 inventory_storage_location；
--   权限/配置 sys_user sys_role sys_menu sys_role_menu sys_user_role sys_dept sys_config sys_dict
--            sys_dict_item sys_event_config；
--   客户档案 sales_customer / sales_customer_address / sales_customer_contact；
--   物料档案 inventory_material 及归类规则 inventory_material_classify_rule；
--   供应商 purchase_supplier；物料分类 inventory_material_category；质量模板 quality_template_registry；
--   工程标准工序 engineering_standard_process；图标学习样本 engineering_process_icon_sample；
--   HR hr_employee；遗留表 archive_production_quality_inspection /
--            archive_production_quality_inspection_item / quality_sampling_plan / sales_order_review。
--
-- 六张条件清理（dev-20261223-001：保留用户已导入的物料档案）：
--   inventory_item：保留 item_type='MATERIAL' 库存身份，其余身份随业务清理。
--   sys_number_sequence：保留 sequence_key='material' 编码序列，避免物料计数重置。
--   sys_attachment_ref：source_type 属于销售单据、订单确认图、产品及作业规范来源的引用一并清
--     （inquiry / quotation / sales_order / sample / sample_order / sales_delivery /
--      sales_order_confirmation_document / order_confirmation_item / product / work_spec）；
--     其余来源引用保留。必须在 product 与 sys_attachment 之前。
--   engineering_resource_product_rel：只删 resource_type <> 'DIE' 的行，DIE 机种关联保留。
--     DIE 行可能带 product_id 指向产品；DELETE product 之前先把这些引用置空（保留 machine_model 机种关联），
--     否则 FK fk_resource_product_product 会挡住 DELETE product（dev-20261216-010）。
--   sys_attachment：只删「清理后不再有存活引用」的孤儿（无 sys_attachment_ref 行，且不被
--     保留表 quality_template_registry.file_id 引用）；磁盘文件不删、保留来源的记录不删。
--     必须在 sys_attachment_ref 清理之后。
--   sys_task：只删 kanban_module IS NULL 或 <> 'dev' 的行；kanban_module='dev' 的开发任务保留
--     （用户 2026-12-15 16:0x 确认「sys_task 保留开发任务，其他都清理」）。
--     sys_event_var / sys_event_last_payload 整表清空；物料编号序列保留。
--
-- 外键顺序：本文件 DELETE 顺序由 FK 拓扑排序生成（子表在前，父表在后）。
--   关键约束：sys_attachment_ref.product_id → product（RESTRICT）与
--   engineering_resource_product_rel.product_id → product（NO ACTION）都在 product 之前；
--   sys_attachment 被 sys_attachment_ref.attachment_id RESTRICT，排在引用清理之后；
--   sales_sample_order.order_id → sales_order；油墨需求链 line → demand、allocation/reservation → line；
--   engineering_routing_item.routing_id → engineering_routing；inventory_* 单据/流水对
--   inventory_item 的引用；采购/质量/生产/印刷等各自父子外键。
--   自引用表（engineering_die.predecessor_id、film.parent_film_id、film_copy.parent_copy_id、
--   ink_ledger.reverse_of、inventory_iqc_batch.parent_batch_id、
--   manufacturing_requirement_allocation.parent_allocation_id、production_order.parent_order_id、
--   production_task.parent_task_id）用「反复删当前叶子（5 轮）+ 收尾删除」处理；
--   层级比这更深时收尾删除会报 1451 并整体回滚（安全失败，不静默留脏）。
--   若有残留引用或并发写入，DELETE 报 1451 并整体回滚，不会静默留脏或留下孤儿。
--   保留表 engineering_process_icon_sample.archive_id 对 engineering_archive_import 是 ON DELETE SET NULL：
--   若库里有归档导入行，删除时会把图标样本的 archive_id 置空（行数不变；当前 archive_import 0 行，无影响）。
-- 附件删除守卫：sys_attachment 上有迁移 271 的 BEFORE DELETE 触发器 trg_attachment_v1_no_delete
--   （物理删附件无条件拦截，ERROR 1644）。scripts/db-init-data.sh 在 --execute 前临时摘除该触发器、
--   执行后按原样恢复（与 db-clean-test-data.sh 同一做法）；本文件不含 DROP/CREATE TRIGGER，
--   直接运行会在孤儿附件处被触发器拦下并整体回滚（安全失败）。
-- 事务：整段 DELETE 包在 START TRANSACTION … COMMIT 内；scripts/db-init-data.sh 会把本文件与
--   种子文件（--with-seed 时）合成同一事务执行，任一句失败整体回滚。
-- =====================================================

DELIMITER //
DROP PROCEDURE IF EXISTS assert_init_data_target//
CREATE PROCEDURE assert_init_data_target()
BEGIN
    IF COALESCE(@jjx_init_db_confirm, '') = '' OR @jjx_init_db_confirm <> DATABASE() THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Refused: run via scripts/db-init-data.sh (@jjx_init_db_confirm must equal DATABASE())';
    END IF;
END//
CALL assert_init_data_target()//
DROP PROCEDURE assert_init_data_target//
DELIMITER ;

START TRANSACTION;

-- ── 工程/印刷/需求与BOM变更 ──
DELETE FROM `film_copy_style`;
-- film_copy.parent_copy_id 自引用：反复删当前叶子（5 轮）+ 收尾删除
DELETE FROM `film_copy` WHERE `copy_id` NOT IN (SELECT id FROM (SELECT `parent_copy_id` AS id FROM `film_copy` WHERE `parent_copy_id` IS NOT NULL) leaf);
DELETE FROM `film_copy` WHERE `copy_id` NOT IN (SELECT id FROM (SELECT `parent_copy_id` AS id FROM `film_copy` WHERE `parent_copy_id` IS NOT NULL) leaf);
DELETE FROM `film_copy` WHERE `copy_id` NOT IN (SELECT id FROM (SELECT `parent_copy_id` AS id FROM `film_copy` WHERE `parent_copy_id` IS NOT NULL) leaf);
DELETE FROM `film_copy` WHERE `copy_id` NOT IN (SELECT id FROM (SELECT `parent_copy_id` AS id FROM `film_copy` WHERE `parent_copy_id` IS NOT NULL) leaf);
DELETE FROM `film_copy` WHERE `copy_id` NOT IN (SELECT id FROM (SELECT `parent_copy_id` AS id FROM `film_copy` WHERE `parent_copy_id` IS NOT NULL) leaf);
DELETE FROM `film_copy`;
DELETE FROM `biz_request`;
DELETE FROM `biz_requirement_item`;
DELETE FROM `biz_requirement`;
DELETE FROM `biz_requirement_approval`;
DELETE FROM `bom_change_request`;
DELETE FROM `bom_change_request_item`;
DELETE FROM `engineering_archive_import`;
DELETE FROM `engineering_base`;
DELETE FROM `engineering_bom`;
DELETE FROM `engineering_bom_item`;

-- ── 仓储工装 ──
DELETE FROM `engineering_die_return`;
DELETE FROM `engineering_die_usage`;
-- engineering_die.predecessor_id 自引用：反复删当前叶子（5 轮）+ 收尾删除
DELETE FROM `engineering_die` WHERE `die_id` NOT IN (SELECT id FROM (SELECT `predecessor_id` AS id FROM `engineering_die` WHERE `predecessor_id` IS NOT NULL) leaf);
DELETE FROM `engineering_die` WHERE `die_id` NOT IN (SELECT id FROM (SELECT `predecessor_id` AS id FROM `engineering_die` WHERE `predecessor_id` IS NOT NULL) leaf);
DELETE FROM `engineering_die` WHERE `die_id` NOT IN (SELECT id FROM (SELECT `predecessor_id` AS id FROM `engineering_die` WHERE `predecessor_id` IS NOT NULL) leaf);
DELETE FROM `engineering_die` WHERE `die_id` NOT IN (SELECT id FROM (SELECT `predecessor_id` AS id FROM `engineering_die` WHERE `predecessor_id` IS NOT NULL) leaf);
DELETE FROM `engineering_die` WHERE `die_id` NOT IN (SELECT id FROM (SELECT `predecessor_id` AS id FROM `engineering_die` WHERE `predecessor_id` IS NOT NULL) leaf);
DELETE FROM `engineering_die`;

-- ── 工程/印刷/需求与BOM变更 ──
DELETE FROM `engineering_screen_plate_pattern`;
DELETE FROM `print_use_segment`;
DELETE FROM `engineering_screen_plate`;
DELETE FROM `engineering_film`;
DELETE FROM `engineering_resource_maintenance`;

-- ── 资源关联 ──
DELETE FROM `engineering_resource_product_rel` WHERE resource_type <> 'DIE';

-- ── 工程/印刷/需求与BOM变更 ──
DELETE FROM `engineering_routing_item`;
DELETE FROM `engineering_routing`;
DELETE FROM `print_frame_stretch`;
DELETE FROM `engineering_screen_frame`;
DELETE FROM `engineering_standard_process_usage`;
DELETE FROM `engineering_work_item`;
DELETE FROM `engineering_work_item_demand`;
DELETE FROM `film_style_rel`;

-- ── 产品与库存主数据 ──
DELETE FROM `product_work_spec_item`;

-- ── 销售域 ──
DELETE FROM `sales_sample_process`;

-- ── 工程/印刷/需求与BOM变更 ──
-- film.parent_film_id 自引用：反复删当前叶子（5 轮）+ 收尾删除
DELETE FROM `film` WHERE `film_id` NOT IN (SELECT id FROM (SELECT `parent_film_id` AS id FROM `film` WHERE `parent_film_id` IS NOT NULL) leaf);
DELETE FROM `film` WHERE `film_id` NOT IN (SELECT id FROM (SELECT `parent_film_id` AS id FROM `film` WHERE `parent_film_id` IS NOT NULL) leaf);
DELETE FROM `film` WHERE `film_id` NOT IN (SELECT id FROM (SELECT `parent_film_id` AS id FROM `film` WHERE `parent_film_id` IS NOT NULL) leaf);
DELETE FROM `film` WHERE `film_id` NOT IN (SELECT id FROM (SELECT `parent_film_id` AS id FROM `film` WHERE `parent_film_id` IS NOT NULL) leaf);
DELETE FROM `film` WHERE `film_id` NOT IN (SELECT id FROM (SELECT `parent_film_id` AS id FROM `film` WHERE `parent_film_id` IS NOT NULL) leaf);
DELETE FROM `film`;
DELETE FROM `film_imposition_line`;
DELETE FROM `film_imposition`;
DELETE FROM `film_style_current`;
DELETE FROM `film_version`;
DELETE FROM `film_master`;

-- ── 标签与人事映射 ──
DELETE FROM `hr_dept_mapping`;

-- ── 油墨 ──
DELETE FROM `ink_batch_material`;
DELETE FROM `ink_demand_allocation`;
DELETE FROM `ink_demand_reservation`;
-- ink_ledger.reverse_of 自引用：反复删当前叶子（5 轮）+ 收尾删除
DELETE FROM `ink_ledger` WHERE `ledger_id` NOT IN (SELECT id FROM (SELECT `reverse_of` AS id FROM `ink_ledger` WHERE `reverse_of` IS NOT NULL) leaf);
DELETE FROM `ink_ledger` WHERE `ledger_id` NOT IN (SELECT id FROM (SELECT `reverse_of` AS id FROM `ink_ledger` WHERE `reverse_of` IS NOT NULL) leaf);
DELETE FROM `ink_ledger` WHERE `ledger_id` NOT IN (SELECT id FROM (SELECT `reverse_of` AS id FROM `ink_ledger` WHERE `reverse_of` IS NOT NULL) leaf);
DELETE FROM `ink_ledger` WHERE `ledger_id` NOT IN (SELECT id FROM (SELECT `reverse_of` AS id FROM `ink_ledger` WHERE `reverse_of` IS NOT NULL) leaf);
DELETE FROM `ink_ledger` WHERE `ledger_id` NOT IN (SELECT id FROM (SELECT `reverse_of` AS id FROM `ink_ledger` WHERE `reverse_of` IS NOT NULL) leaf);
DELETE FROM `ink_ledger`;

-- ── 油墨位置与库位 ──
DELETE FROM `ink_location_move`;

-- ── 油墨 ──
DELETE FROM `ink_usage`;
DELETE FROM `ink_batch`;
DELETE FROM `ink_demand_line`;
DELETE FROM `ink_demand`;

-- ── 油墨位置与库位 ──
DELETE FROM `ink_location`;
DELETE FROM `ink_location_legacy`;

-- ── 油墨配方库（行引用 inventory_material，须在物料之前清）──
DELETE FROM `ink_formula_line`;
DELETE FROM `ink_formula`;

-- ── 库存单据/流水/IQC ──
DELETE FROM `inventory_alert_log`;
DELETE FROM `inventory_inbound_item`;
DELETE FROM `inventory_inbound_order`;
-- inventory_iqc_batch.parent_batch_id 自引用：反复删当前叶子（5 轮）+ 收尾删除
DELETE FROM `inventory_iqc_batch` WHERE `batch_id` NOT IN (SELECT id FROM (SELECT `parent_batch_id` AS id FROM `inventory_iqc_batch` WHERE `parent_batch_id` IS NOT NULL) leaf);
DELETE FROM `inventory_iqc_batch` WHERE `batch_id` NOT IN (SELECT id FROM (SELECT `parent_batch_id` AS id FROM `inventory_iqc_batch` WHERE `parent_batch_id` IS NOT NULL) leaf);
DELETE FROM `inventory_iqc_batch` WHERE `batch_id` NOT IN (SELECT id FROM (SELECT `parent_batch_id` AS id FROM `inventory_iqc_batch` WHERE `parent_batch_id` IS NOT NULL) leaf);
DELETE FROM `inventory_iqc_batch` WHERE `batch_id` NOT IN (SELECT id FROM (SELECT `parent_batch_id` AS id FROM `inventory_iqc_batch` WHERE `parent_batch_id` IS NOT NULL) leaf);
DELETE FROM `inventory_iqc_batch` WHERE `batch_id` NOT IN (SELECT id FROM (SELECT `parent_batch_id` AS id FROM `inventory_iqc_batch` WHERE `parent_batch_id` IS NOT NULL) leaf);
DELETE FROM `inventory_iqc_batch`;
DELETE FROM `inventory_iqc_disposition_order`;
DELETE FROM `inventory_iqc_quarantine`;
DELETE FROM `inventory_iqc_return_order`;
DELETE FROM `inventory_iqc_rework_order`;
DELETE FROM `inventory_iqc_scrap_order`;
DELETE FROM `inventory_outbound_item`;
DELETE FROM `inventory_stock`;
DELETE FROM `inventory_stock_item`;
DELETE FROM `inventory_transaction`;

-- ── 产品与库存主数据 ──
-- 物料档案（含名称、规格、属性、默认仓库）及归类规则保留；不按批次ID限范围。
DELETE FROM `inventory_item` WHERE item_type <> 'MATERIAL';

-- ── 库存单据/流水/IQC ──
DELETE FROM `inventory_outbound_order`;
DELETE FROM `inventory_stocktake_item`;
DELETE FROM `inventory_stocktake_order`;

-- ── 仓储工装 ──
-- dev-20261221-013：库位信息 inventory_storage_location 保留，不随初始化清理；仓库/库存/单据仍清理。

-- ── 库存单据/流水/IQC ──
DELETE FROM `inventory_transfer_item`;
DELETE FROM `inventory_transfer_order`;

-- ── 生产/制造/预占 ──
-- manufacturing_requirement_allocation.parent_allocation_id 自引用：反复删当前叶子（5 轮）+ 收尾删除
DELETE FROM `manufacturing_requirement_allocation` WHERE `id` NOT IN (SELECT id FROM (SELECT `parent_allocation_id` AS id FROM `manufacturing_requirement_allocation` WHERE `parent_allocation_id` IS NOT NULL) leaf);
DELETE FROM `manufacturing_requirement_allocation` WHERE `id` NOT IN (SELECT id FROM (SELECT `parent_allocation_id` AS id FROM `manufacturing_requirement_allocation` WHERE `parent_allocation_id` IS NOT NULL) leaf);
DELETE FROM `manufacturing_requirement_allocation` WHERE `id` NOT IN (SELECT id FROM (SELECT `parent_allocation_id` AS id FROM `manufacturing_requirement_allocation` WHERE `parent_allocation_id` IS NOT NULL) leaf);
DELETE FROM `manufacturing_requirement_allocation` WHERE `id` NOT IN (SELECT id FROM (SELECT `parent_allocation_id` AS id FROM `manufacturing_requirement_allocation` WHERE `parent_allocation_id` IS NOT NULL) leaf);
DELETE FROM `manufacturing_requirement_allocation` WHERE `id` NOT IN (SELECT id FROM (SELECT `parent_allocation_id` AS id FROM `manufacturing_requirement_allocation` WHERE `parent_allocation_id` IS NOT NULL) leaf);
DELETE FROM `manufacturing_requirement_allocation`;
DELETE FROM `manufacturing_requirement_execution`;
DELETE FROM `manufacturing_requirement`;
DELETE FROM `order_material_reserve`;

-- ── 缺口/预警 ──
DELETE FROM `order_shortage_ledger`;

-- ── 门户 ──
DELETE FROM `portal_language_config`;
DELETE FROM `portal_page_content`;
DELETE FROM `portal_product_display`;

-- ── 工程/印刷/需求与BOM变更 ──
DELETE FROM `print_kit_shortage`;

-- ── 附件 ──
DELETE FROM `sys_attachment_ref` WHERE source_type IN ('inquiry','quotation','sales_order','sample','sample_order','sales_delivery','sales_order_confirmation_document','order_confirmation_item','product','work_spec');

-- ── 产品与库存主数据 ──
-- dev-20261216-010：DELETE product 前先断开 DIE 机种关联里指向产品的引用（DIE 行与 machine_model 保留）。
UPDATE `engineering_resource_product_rel` SET product_id=NULL, update_by='clean-test-data', update_time=NOW()
WHERE resource_type='DIE' AND product_id IS NOT NULL;
DELETE FROM `product`;
DELETE FROM `product_category`;
DELETE FROM `product_config_model`;
DELETE FROM `product_config_option`;
DELETE FROM `product_instance`;
DELETE FROM `product_work_spec_version`;
DELETE FROM `production_equipment`;
DELETE FROM `production_operation_record`;
DELETE FROM `production_task_event`;
DELETE FROM `production_work_report`;
-- production_task.parent_task_id 自引用：反复删当前叶子（5 轮）+ 收尾删除
DELETE FROM `production_task` WHERE `task_id` NOT IN (SELECT id FROM (SELECT `parent_task_id` AS id FROM `production_task` WHERE `parent_task_id` IS NOT NULL) leaf);
DELETE FROM `production_task` WHERE `task_id` NOT IN (SELECT id FROM (SELECT `parent_task_id` AS id FROM `production_task` WHERE `parent_task_id` IS NOT NULL) leaf);
DELETE FROM `production_task` WHERE `task_id` NOT IN (SELECT id FROM (SELECT `parent_task_id` AS id FROM `production_task` WHERE `parent_task_id` IS NOT NULL) leaf);
DELETE FROM `production_task` WHERE `task_id` NOT IN (SELECT id FROM (SELECT `parent_task_id` AS id FROM `production_task` WHERE `parent_task_id` IS NOT NULL) leaf);
DELETE FROM `production_task` WHERE `task_id` NOT IN (SELECT id FROM (SELECT `parent_task_id` AS id FROM `production_task` WHERE `parent_task_id` IS NOT NULL) leaf);
DELETE FROM `production_task`;
DELETE FROM `production_operation_execution`;
-- 开工跳过审核记录随工单清理
DELETE FROM `production_start_skip`;
-- production_order.parent_order_id 自引用：反复删当前叶子（5 轮）+ 收尾删除
DELETE FROM `production_order` WHERE `order_id` NOT IN (SELECT id FROM (SELECT `parent_order_id` AS id FROM `production_order` WHERE `parent_order_id` IS NOT NULL) leaf);
DELETE FROM `production_order` WHERE `order_id` NOT IN (SELECT id FROM (SELECT `parent_order_id` AS id FROM `production_order` WHERE `parent_order_id` IS NOT NULL) leaf);
DELETE FROM `production_order` WHERE `order_id` NOT IN (SELECT id FROM (SELECT `parent_order_id` AS id FROM `production_order` WHERE `parent_order_id` IS NOT NULL) leaf);
DELETE FROM `production_order` WHERE `order_id` NOT IN (SELECT id FROM (SELECT `parent_order_id` AS id FROM `production_order` WHERE `parent_order_id` IS NOT NULL) leaf);
DELETE FROM `production_order` WHERE `order_id` NOT IN (SELECT id FROM (SELECT `parent_order_id` AS id FROM `production_order` WHERE `parent_order_id` IS NOT NULL) leaf);
DELETE FROM `production_order`;
DELETE FROM `production_trace_log`;

-- ── 采购 ──
DELETE FROM `purchase_document`;
DELETE FROM `purchase_material_inquiry`;
DELETE FROM `purchase_order`;
DELETE FROM `purchase_order_item`;
DELETE FROM `purchase_payment`;
DELETE FROM `purchase_processing_disposition`;

-- ── 质量 ──
DELETE FROM `quality_capa`;
DELETE FROM `quality_lot`;
DELETE FROM `quality_lot_history`;
DELETE FROM `quality_lot_item`;
DELETE FROM `quality_ncr`;
DELETE FROM `quality_ncr_action`;
DELETE FROM `quality_ncr_piece`;
DELETE FROM `quality_ncr_piece_defect`;
DELETE FROM `quality_scrap_order`;
DELETE FROM `quality_template_print_log`;

-- ── 销售域 ──
DELETE FROM `review_flow`;
DELETE FROM `sales_delivery`;
DELETE FROM `sales_delivery_item`;
DELETE FROM `sales_inquiry`;
DELETE FROM `sales_invoice`;
DELETE FROM `sales_sample_order`;
DELETE FROM `sales_order`;
DELETE FROM `sales_order_confirmation`;
DELETE FROM `sales_order_confirmation_document`;
DELETE FROM `sales_order_customer_receipt`;
DELETE FROM `sales_order_product`;
DELETE FROM `sales_order_stock_reserve`;
DELETE FROM `sales_quotation`;
DELETE FROM `sales_quotation_flow`;
DELETE FROM `sales_quotation_item`;
DELETE FROM `sales_receipt`;
DELETE FROM `sales_return`;
DELETE FROM `sales_return_item`;
DELETE FROM `sales_sample_bom`;
DELETE FROM `sales_sample_defect_record`;
DELETE FROM `sales_sample_requisition_sign`;
DELETE FROM `sales_sample_round`;
DELETE FROM `sales_sample_transfer`;

-- ── 工程/印刷/需求与BOM变更 ──
DELETE FROM `style`;

-- ── 附件 ──
DELETE FROM `sys_attachment` WHERE NOT EXISTS (SELECT 1 FROM sys_attachment_ref r WHERE r.attachment_id = sys_attachment.id) AND id NOT IN (SELECT file_id FROM quality_template_registry WHERE file_id IS NOT NULL);

-- ── 事件与运行时 ──
DELETE FROM `sys_error_log`;

-- ── 任务与事件基建 ──
DELETE FROM `sys_event_last_payload`;

-- ── 事件与运行时 ──
DELETE FROM `sys_event_outbox`;

-- ── 任务与事件基建 ──
DELETE FROM `sys_event_var`;

-- ── 事件与运行时 ──
DELETE FROM `sys_login_log`;
DELETE FROM `sys_notification`;

-- ── 任务与事件基建 ──
DELETE FROM `sys_number_sequence` WHERE sequence_key <> 'material';

-- ── 事件与运行时 ──
DELETE FROM `sys_oper_log`;

-- ── 标签与人事映射 ──
DELETE FROM `sys_tag`;
DELETE FROM `sys_tag_rel`;

-- ── 任务与事件基建 ──
DELETE FROM `sys_task` WHERE kanban_module IS NULL OR kanban_module <> 'dev';

-- ── 工程/印刷/需求与BOM变更 ──
DELETE FROM `work_spec_usage`;

COMMIT;
