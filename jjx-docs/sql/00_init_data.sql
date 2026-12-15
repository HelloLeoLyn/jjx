-- =====================================================
-- 初始化数据：清理开发/测试/业务数据（任务码 dev-20261213-027）
--
-- 只清数据，不改表结构；清理清单严格按用户确认的范围，不加不减
-- （2026-12-13 22:49 三组基线保留 / 23:00 销售域 / 2026-12-15 15:4x B 组 6 类业务表）。
-- 执行入口：bash scripts/db-init-data.sh（默认只读预览；--execute 才写库，须终端手输库名 + 当天手工全库备份）。
-- 不要直接 mysql < 本文件：文件头 guard 要求会话变量 @jjx_init_db_confirm = DATABASE() 才放行
-- （脚本按已确认的库名注入该变量；直接执行会被 SIGNAL 45000 拒绝，避免绕过备份与手输确认）。
--
-- 清理清单：57 张表整表清空（先子后父）+ 3 张条件清理
--   产品资料  product_work_spec_item / product_work_spec_version / product_config_option /
--            product_config_model / product / product_category
--   库存主数据 inventory_item / inventory_material
--   仓储工装  engineering_die_usage / engineering_die / production_equipment /
--            ink_location / inventory_storage_location
--   人事标签  sys_tag_rel / sys_tag
--   销售域    sales_order_confirmation_document / sales_order_customer_receipt /
--            sales_order_confirmation / sales_order_stock_reserve / sales_order_product /
--            sales_sample_bom / sales_sample_defect_record / sales_sample_process /
--            sales_sample_requisition_sign / sales_sample_round / sales_sample_transfer /
--            sales_sample_order / sales_order / review_flow / sales_quotation_flow /
--            sales_quotation_item / sales_quotation / sales_inquiry / sales_delivery_item /
--            sales_delivery / sales_receipt / sales_invoice / sales_return_item / sales_return
--   工程/工艺 engineering_bom_item / engineering_bom / engineering_routing_item /
--            engineering_routing / engineering_work_item_demand / engineering_work_item /
--            engineering_standard_process_usage
--   油墨需求  ink_demand_reservation / ink_demand_allocation / ink_demand_line / ink_demand
--   缺口预警  order_shortage_ledger / inventory_alert_log
--   事件队列  sys_event_outbox
--   运行时    sys_login_log / sys_oper_log / sys_notification / sys_error_log
--   条件清理  sys_attachment_ref：上述销售单据、订单确认图、产品及作业规范来源的引用随来源清理，
--            在删除产品前执行；其余来源的引用保留（不清整表）。
--            engineering_resource_product_rel：只删 resource_type <> 'DIE' 的行，DIE 机种关联保留。
--            sys_attachment：只删「清理后不再有存活引用」的孤儿记录（无 sys_attachment_ref 行，
--            且不被保留表 quality_template_registry.file_id 引用）；磁盘文件不删、
--            保留来源的记录不删。必须在 sys_attachment_ref 条件清理之后执行。
--
-- 保留原样（用户 2026-12-13 22:49 确认，本文件不出现）：
--   inventory_warehouse；sys_attachment_type / sys_attachment_type_source；
--   inventory_attribute_template / inventory_material_required_field（三组运行基线）；
--   客户档案 sales_customer / sales_customer_address / sales_customer_contact；
--   遗留表 sales_order_review（0 行，按既定口径保留结构）；
--   菜单/角色/权限/字典/配置、供应商、物料分类、质量模板、工程标准工序、刀模机种关联等
--   （见 scripts/db-init-data.sh 保留表对照）。
--   换环境要补三组基线时用 scripts/db-init-data.sh --execute --with-seed（种子文件为幂等 upsert）。
--
-- 外键顺序：RESTRICT / NO ACTION 的引用方先清。
--   sys_attachment_ref.product_id → product（RESTRICT）与 engineering_resource_product_rel.product_id →
--   product（NO ACTION）都在 product 之前清；sys_attachment 被 sys_attachment_ref.attachment_id RESTRICT，
--   孤儿附件删除排在附件引用清理之后。
--   销售域内唯一外键 sales_sample_order.order_id → sales_order（NO ACTION），样品单排在 sales_order 之前；
--   sales_sample_process.film_id → film 只是引用保留的菲林主档（被引用方保留，先清子表即可）。
--   油墨需求链 ink_demand_line → ink_demand、ink_demand_allocation/reservation → ink_demand_line 子在前；
--   engineering_routing_item.routing_id → engineering_routing（CASCADE）先删子行。
--   inventory_stock* / inventory_transaction / 出入库明细对 inventory_item、ink_batch / ink_location_move
--   对库位等保留表引用仍由外键保护；脚本提前检查未安排清理的附件产品关联。
--   若有其他残留引用或并发写入，DELETE 报 1451 并整体回滚，不会静默留脏或留下孤儿。
--   自引用表（engineering_die.predecessor_id）用「反复删当前叶子」两轮 + 收尾删除处理。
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

-- dev-20261215-006：先清已纳入清理的来源引用，再删除产品/规范/销售单据。
-- 同时清软删/草稿引用，避免残留 product_id 仍触发 RESTRICT；不删除物理附件文件。
-- order_confirmation_item 归属 sales_order_product，确认文档来源归属同名清理表。
DELETE FROM `sys_attachment_ref` WHERE source_type IN ('inquiry','quotation','sales_order','sample','sample_order','sales_delivery','sales_order_confirmation_document','order_confirmation_item','product','work_spec');
-- 2026-12-15 追加：资源关联只删非 DIE 行（DIE 机种关联保留）；product_id 对 product 是 NO ACTION，须在 product 之前
DELETE FROM `engineering_resource_product_rel` WHERE resource_type <> 'DIE';
-- 2026-12-15 追加：孤儿附件——引用清理后已无任何 sys_attachment_ref 行（FK RESTRICT 决定必须无引用行才能删），
-- 且不被保留表 quality_template_registry.file_id 引用；磁盘文件不删、保留来源的记录不删。
-- 需 scripts/db-init-data.sh --execute 临时摘除 trg_attachment_v1_no_delete 后才可执行。
DELETE FROM `sys_attachment` WHERE NOT EXISTS (SELECT 1 FROM sys_attachment_ref r WHERE r.attachment_id = sys_attachment.id) AND id NOT IN (SELECT file_id FROM quality_template_registry WHERE file_id IS NOT NULL);

-- ── 1. 产品资料：先清子表，再清主表 ─────────────────────────────────────────
-- 本库没有 product_work_spec 主表，作业规范实际落在 version + item 两表（随 product 清理）。
DELETE FROM `product_work_spec_item`;
DELETE FROM `product_work_spec_version`;
DELETE FROM `product_config_option`;
DELETE FROM `product_config_model`;
-- product 被 engineering_resource_product_rel / film_master / sys_attachment_ref 引用（NO ACTION/RESTRICT），
-- 上述引用当前为空；有值则本条报 1451 并整体回滚。
DELETE FROM `product`;
DELETE FROM `product_category`;

-- ── 2. 库存主数据（先库存身份，再物料主档；模板/分类保留）──────────────────
-- inventory_item 被批次/流水/出入库明细引用（当前均为 0 行），无引用才可整表清。
DELETE FROM `inventory_item`;
-- inventory_material.template_id 对属性模板是 SET NULL、category_id 对物料分类是 SET NULL；
-- 模板与分类都保留，仅删物料自身。
DELETE FROM `inventory_material`;

-- ── 3. 仓储工装（刀模使用记录先于刀模；库位先于仓库，仓库保留）──────────────
DELETE FROM `engineering_die_usage`;
-- engineering_die.predecessor_id 自引用：先删叶子两轮，再收尾
DELETE FROM `engineering_die` WHERE die_id NOT IN (SELECT id FROM (SELECT predecessor_id AS id FROM `engineering_die` WHERE predecessor_id IS NOT NULL) child);
DELETE FROM `engineering_die` WHERE die_id NOT IN (SELECT id FROM (SELECT predecessor_id AS id FROM `engineering_die` WHERE predecessor_id IS NOT NULL) child);
DELETE FROM `engineering_die`;
DELETE FROM `production_equipment`;
-- ink_location.location_id 对库位是 NO ACTION，必须先删油墨位再删库位
DELETE FROM `ink_location`;
DELETE FROM `inventory_storage_location`;

-- ── 4. 人事标签（先关系，后标签）────────────────────────────────────────────
DELETE FROM `sys_tag_rel`;
DELETE FROM `sys_tag`;

-- ── 5. 销售域：订单/评审/报价/发货收款发票退货/样品单（子表在前）────────────
-- 订单
DELETE FROM `sales_order_confirmation_document`;
DELETE FROM `sales_order_customer_receipt`;
DELETE FROM `sales_order_confirmation`;
DELETE FROM `sales_order_stock_reserve`;
DELETE FROM `sales_order_product`;
-- 评审与报价
DELETE FROM `review_flow`;
DELETE FROM `sales_quotation_item`;
DELETE FROM `sales_quotation`;
DELETE FROM `sales_quotation_flow`;
DELETE FROM `sales_inquiry`;
-- 发货/收款/发票/退货
DELETE FROM `sales_delivery_item`;
DELETE FROM `sales_delivery`;
DELETE FROM `sales_receipt`;
DELETE FROM `sales_invoice`;
DELETE FROM `sales_return_item`;
DELETE FROM `sales_return`;
-- 样品单：sales_sample_order.order_id → sales_order（NO ACTION），必须在 sales_order 之前清
DELETE FROM `sales_sample_bom`;
DELETE FROM `sales_sample_defect_record`;
DELETE FROM `sales_sample_process`;
DELETE FROM `sales_sample_requisition_sign`;
DELETE FROM `sales_sample_round`;
DELETE FROM `sales_sample_transfer`;
DELETE FROM `sales_sample_order`;
-- 销售订单放在样品单之后（唯一外键来源已清）
DELETE FROM `sales_order`;

-- ── 6. 附件引用已在产品删除前处理；客户/采购/质量等其他来源及物理文件保留 ────

-- ── 7. 工程/BOM/工艺（子在前）───────────────────────────────────────────────
DELETE FROM `engineering_bom_item`;
DELETE FROM `engineering_bom`;
DELETE FROM `engineering_routing_item`;
DELETE FROM `engineering_routing`;
DELETE FROM `engineering_work_item_demand`;
DELETE FROM `engineering_work_item`;
DELETE FROM `engineering_standard_process_usage`;

-- ── 8. 油墨需求（预留/分配 → 行 → 需求，子在前）────────────────────────────
DELETE FROM `ink_demand_reservation`;
DELETE FROM `ink_demand_allocation`;
DELETE FROM `ink_demand_line`;
DELETE FROM `ink_demand`;

-- ── 9. 缺口/预警 ────────────────────────────────────────────────────────────
DELETE FROM `order_shortage_ledger`;
DELETE FROM `inventory_alert_log`;

-- ── 10. 事件队列（审核后处理异步 outbox）───────────────────────────────────
DELETE FROM `sys_event_outbox`;

-- ── 11. 运行时数据 ──────────────────────────────────────────────────────────
DELETE FROM `sys_login_log`;
DELETE FROM `sys_oper_log`;
DELETE FROM `sys_notification`;
DELETE FROM `sys_error_log`;

COMMIT;
