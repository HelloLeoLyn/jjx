-- =====================================================
-- 初始化数据：清理开发/测试/业务数据（任务码 dev-20261213-027）
--
-- 只清数据，不改表结构；清理清单严格按用户 2026-12-13 确认的范围（23:00 追加销售域），不加不减。
-- 执行入口：bash scripts/db-init-data.sh（默认只读预览；--execute 才写库，须终端手输库名 + 当天手工全库备份）。
-- 不要直接 mysql < 本文件：文件头 guard 要求会话变量 @jjx_init_db_confirm = DATABASE() 才放行
-- （脚本按已确认的库名注入该变量；直接执行会被 SIGNAL 45000 拒绝，避免绕过备份与手输确认）。
--
-- 清理清单：43 张表整表清空（先子后父）+ 1 张有条件清理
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
--   运行时    sys_login_log / sys_oper_log / sys_notification / sys_error_log
--   条件清理  sys_attachment_ref：source_type 属于上述销售单据（inquiry / quotation / sales_order /
--            sample / sample_order / sales_delivery）的引用一并清；其余来源的引用保留（不清整表）。
--
-- 保留原样（用户 2026-12-13 22:49 确认，本文件不出现）：
--   inventory_warehouse；sys_attachment_type / sys_attachment_type_source；
--   inventory_attribute_template / inventory_material_required_field（三组运行基线）；
--   客户档案 sales_customer / sales_customer_address / sales_customer_contact；
--   遗留表 sales_order_review（0 行，按既定口径保留结构）；
--   菜单/角色/权限/字典/配置、供应商、物料分类等（见 scripts/db-init-data.sh 保留表对照）。
--   换环境要补三组基线时用 scripts/db-init-data.sh --execute --with-seed（种子文件为幂等 upsert）。
--
-- 外键顺序：RESTRICT / NO ACTION 的引用方先清。销售域内唯一外键是
--   sales_sample_order.order_id → sales_order.order_id（NO ACTION），故样品单排在 sales_order 之前；
--   sales_sample_process.film_id → film 只是引用保留的菲林主档（被引用方保留，先清子表即可）。
--   其余清理目标当前库实测引用为零（inventory_stock* / inventory_transaction / 出入库明细对
--   inventory_item，ink_batch / ink_location_move 对库位，sys_attachment_ref / engineering_resource_product_rel
--   的 product_id 全为空）。若有残留引用，DELETE 会报 1451 并整体回滚，不会静默留脏或留下孤儿。
--   自引用表（engineering_die.predecessor_id）用「反复删当前叶子」两轮 + 收尾删除处理。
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

-- ── 6. 附件引用：只清指向已删销售单据的来源（不清整表，其他来源的引用保留）──
-- 来源名取自 AttachmentSourcePolicy / SysAttachmentServiceImpl：inquiry / quotation / sales_order /
-- sample / sample_order / sales_delivery；这些单据本次全部删除，引用随之清理。
-- 客户档案、采购、质量、工程等其他来源的引用不在本清单，保持不动。
DELETE FROM `sys_attachment_ref` WHERE source_type IN ('inquiry','quotation','sales_order','sample','sample_order','sales_delivery');

-- ── 7. 运行时数据 ───────────────────────────────────────────────────────────
DELETE FROM `sys_login_log`;
DELETE FROM `sys_oper_log`;
DELETE FROM `sys_notification`;
DELETE FROM `sys_error_log`;

COMMIT;
