DELIMITER //
DROP PROCEDURE IF EXISTS assert_clean_test_target//
CREATE PROCEDURE assert_clean_test_target()
BEGIN
    IF DATABASE() IS NULL OR DATABASE() <> 'jjx_erp_db' THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Wrong database: cleanup is allowed only on jjx_erp_db';
    END IF;
END//
CALL assert_clean_test_target()//
DROP PROCEDURE assert_clean_test_target//
DELIMITER ;

-- v34 变更（2026-12-15，dev-20261215-003）：审核后处理异步事件 outbox 表 sys_event_outbox
--   属运行态业务队列，随业务清理；第 1 节清理与第 13 节核验同步。
-- =====================================================
-- 清理测试数据脚本（v34）
-- 只清理数据，不删除表结构
-- 按业务模块顺序清理，先清子表再清主表
-- v30 变更（2026-12-03，dev-20261203-018）：迁移 430 退役 8 张 print_* 旧表，本脚本 TRUNCATE 与第 13 节计数同步移除。
-- v31 变更（2026-12-03，dev-20261202-023）：迁移 433 新增制造需求确认/分配/执行三表 → 第 7 节按子表在前补 TRUNCATE，第 13 节补 3 项应为 0。
-- v32 变更（2026-12-04，dev-20261204-017）：刀模引用图和刀模引用行继续保留；全量清产品前仅解除刀模附件的旧产品ID/编码。
-- v33 变更（2026-12-05，dev-20261205-005）：engineering_resource_product_rel 不再整表 TRUNCATE；
--   DIE 行（刀模↔机种号，machine_model）随刀模台账保留，只解除旧产品ID；非 DIE 行照旧删除。
--   起因：2026-12-04 一次清理把 7815 条机种关联全清掉，刀模还在却查不出是哪个机种的。
-- v29 变更（2026-12-01，收口 dev-20261201-004/005/006 建表时漏掉的清理归属）：
--   印刷域 5 张新表补入第 4 节清理，保留口径未变：
--     print_style（迁移 404，菲林样式按版本独立存储）、print_film / print_film_pattern /
--     print_film_copy_pattern（迁移 408，菲林拼版与拆片）、engineering_screen_plate_pattern（迁移 409，网版-图案）。
--   起因：上述表只登记了模型基线，未登记清理归属 → db-clean-test-data.sh「③ 覆盖率校验」报 5 张表无归宿并中止清理。
--   配套：第 13 节补 5 项应为 0；scripts/check-model-baseline.sh 新增「清理归属」闸（只读文件，push 前即可拦同类漏登记）。
-- v28 变更（2026-11-28，dev-20261128-009，用户明确要求纳入清理）：
--   菲林/版本/实体片/申请、网框/绷网/网版及其履历改为全量清理，覆盖v27印刷台账保留口径。
--   先清用版和网版，再清实体片/申请/版本/主档、绷网/网框；版本样式和制版来源随所属行清理。
--   删除已清印刷来源的附件引用，业务/产品附件删除时保护仍被保留来源共用的文件。
--   刀模及其他基础资料仍保留，purchase/inventory/quality域不扩大到印刷；本卡仅改脚本，不执行清库。
-- v27 变更（2026-11-27，dev-20261127-002）：印刷主档/版本/实物/绷网/申请随网版保留；
--   用版分段/齐套缺口随业务清理；保护台账维护履历和版本图纸，产品关联仍按既定规则清。
-- v26 变更（2026-11-25，任务 dev-20261125-005，用户确认）：
--   库位 inventory_storage_location、生产设备 production_equipment、门户语言配置 portal_language_config
--   转为保留基础资料；全量与各域清理都保留，基础资料核验展示三表数量。
--   全量清理包含产品及附件的既有规则不变；脚本增加三表清理前后行数一致核验。
-- v22 变更（2026-10-10，任务 dev-20261010-004）：
--   【口径修正】sys_attachment 原为整表 TRUNCATE，会连带清掉「配置/基础档案类上传资产」
--   （工序图标 engineering_jjx_icon、公司 logo system_config、质量模板 quality_template、
--    产品文件 product、物料 inventory_material、供应商 purchase_supplier 等），
--   导致图标/logo/图纸断链（实测：标准工序「防水圈/撕贴保护膜/连接器」图标 404）。
--   改为「默认保留、只清业务单据附件」：仅 DELETE 明确属于会被清空的业务单据的 biz_type；
--   新增 bizType 默认保留，避免误删上传资产。名单见第 11 节 sys_attachment 处注释。
-- v23 变更（2026-10-11，任务 dev-20261011-015）：
--   补齐 5 张「无归宿」表的清理归属（清理覆盖率闸门报无归宿）——均业务表 → TRUNCATE：
--     product_work_spec_version / product_work_spec_item（迁移 262 建，产品作业规范发布版本/条目）
--     work_spec_usage（迁移 266 建，工单换版执行区间）
--     sales_sample_requisition_sign / sales_sample_defect_record（迁移 259 建，样品需求单会签/打样不良记录；同一类缺口一并收口）
-- v24 变更（2026-10-12，任务 dev-20261012-001）：
--   【口径对齐】全量清理包含产品时（原 --include-products），连带删除产品档案附件（sys_attachment.biz_type='product'，
--     含工程上传客供稿、结构图、面板图等）。此前只清业务单据附件、保留 product 类，
--     而 product 主表会被 TRUNCATE（自增归零）→ 遗留附件在新产品复用同一 ID 后被错挂
--     （2026-10-12 实测：10-10 遗留的 7 条附件重挂到新建 YL001MEOO 的「客供资料」）。见下方产品块。
-- v25 变更（2026-10-13，任务 dev-20261013-044；用户口径「恢复 --execute，产品类信息一并清除、不再单独执行」）：
--   1. 脚本侧：全量清理一律包含产品（不再需要 --include-products，该参数保留兼容；域模式不含产品）；
--      解除 db-clean-test-data.sh --execute 的 V1-A 冻结（守卫由 536dead3 于 2026-10-12 加入）。
--   2. 本 SQL 侧：首次执行实测被迁移 271 的触发器 trg_attachment_v1_no_delete 拦在附件删除处（ERROR 1644）。
--      故两处删附件改为「摘触发器 → 清该批附件的 sys_attachment_ref 行 → 删附件 → 按原样恢复触发器」，
--      既不被物理删除守卫拦住，也不残留悬空引用。产品块仍由脚本激活，直接运行本 SQL 不清产品。
-- v21 变更（2026-10-07，任务 dev-20261007-002）：
--   1. 【新增清理】order_shortage_ledger（迁移 239 建，dev-20260930-026 订单缺料「欠交台账」，齐套重算派生，
--      挂在 sales_order 上）——此前既不在 TRUNCATE 也不在保留白名单 → 体检覆盖率闸门报无归宿。
--      属派生业务数据 → 清；清了订单不台账会成孤儿。
--   2. 配套：scripts/db-clean-test-data.sh 解析出的清理清单自动包含本表（无需再改 shell 白名单）。
-- v19 变更（2026-09-24，任务 dev-20260924-021）：
--   quality_sampling_plan 表已下线（迁移 219：8 条方案改由 sys_config(quality_config.quality.sampling_plan) JSON 承载，依据 CONVENTIONS §14）。
--   因此：① 核验段删去该表的 COUNT（表不存在，不删会报 1146）；② 第 12 节保留声明同步删除。
-- v20 变更（2026-09-26）：目标库保护过程移到文件开头，避免 mysql 客户端将前置注释缓冲后把 DELIMITER 当作 SQL；
--   同步声明当前库仍存在的 5 张遗留表为保留，等待单独做结构退役决策。
-- v18 变更（2026-09-24，任务 dev-20260924-018；用户 14:49 问「是不是要更新升级了」→ 14:51「照上面改」）：
--   起因：库 117 张基础表中 4 张无归宿 → scripts/db-clean-test-data.sh「④ 覆盖率校验」直接 die，清理已跑不起来。
--   1. 【新增清理】3 张今天的业务表（此前遗漏，不在 TRUNCATE 也不在保留白名单）：
--      quality_scrap_order（迁移 217，dev-20260924-006 成品报废单，引用 ncr_action.action_id / ncr_id / lot_id / order_id）、
--      quality_ncr_piece_defect（迁移 215，件×项目×分级 子表）、
--      quality_ncr_piece（迁移 215，dev-20260924-004 不良件件级追溯，主表）——按「引用表→子表→主表」前置到质量块最前。
--      不做则残留孤儿（即 v15 inventory_iqc_batch 踩过的坑：批次残留 + 明细 id 复用后错挂新单）。
--   2. 【转保留】sys_event_last_payload（事件最近一次 payload 缓存，事件配置页试渲染用；09-23 建，无对应迁移）
--      —— 与 sys_event_config 同类的基建/缓存状态，非业务数据 → 计入第 12 节保留清单，本脚本不清。
--   3. 核验段（第 13 节）补 3 项应为 0；scripts/db-clean-test-data.sh 的 RETAINED_TABLES 同步加 sys_event_last_payload。
--   4. 本脚本 09-23（commit 038a553a，删 sales_order_review 死表，迁移 208）改过内容但 header 未升版 → 本次一并补上版本号。
--   现状：上述 3 张表当前均为 0 行，清不清都不影响现有数据——本次是「闸门 + 孤儿预防」，非数据事故。
--
-- v17 变更（2026-09-22，任务 dev-20260922-002；用户 10:24 指令「把这三张表都删除了」）：
--   1. 【移除】production_quality_inspection(_item)：已由迁移 182 归档后 DROP，旧表不存在，
--      保留 TRUNCATE 会在执行时报 ERROR 1146 并中断后续清理 → 删除该两项清理与核验项。
--   2. 【新增】quality_capa（迁移 180 新建的 CAPA 纠正预防措施台账，业务表，先于 quality_ncr 清）。
--   3. 【归位调整】迁移 192 已 DROP 三张遗留/归档空表：archive_production_quality_inspection(_item)
--      （迁移 182 建的归档快照）、engineering_bom_backup_20260809（迁移 130 本应删、被 dump 导入带回）。
--      故 v16 第 3 条的“保留声明”作废，本脚本不再引用这三张表。
-- v16 变更（2026-09-22，任务 dev-20260921-047/050/051）：
--   1. 【归位】新入工装台账（老台账导入的真实数据）改为保留，不再当业务测试数据清空：
--      engineering_die（刀模 12,134 条）、engineering_screen_frame（网框 7,291 条）、
--      engineering_screen_plate（网版当前版面 4,503 条，**v15 曾在此清单里 → 09-21 夜清理实测把版面全清了**）
--   2. 新增清理：sales_delivery_item（发货明细，分批发货子表；父表 sales_delivery 本就在清理清单）
--   3. 补保留声明：engineering_bom_backup_20260809（历史备份快照表，v14 误判为“已不存在”，实测仍在且为空；**v17 已由迁移 192 DROP，本条作废**）
--   4. 清理脚本 shell 侧 RETAINED_TABLES 同步
--
-- v15 变更（2026-09-21，任务 dev-20260921-024）：
--   1. 【补漏】新增清理 inventory_iqc_batch（IQC 批次谱系）—— 该表由迁移 136 新建于 v14 定稿之后，
--      此前既不在 TRUNCATE 清单也不在保留清单 → 清理时批次行残留成孤儿；又因入库明细 id 被复用，
--      历史批次被错挂到新单（2026-09-21 不合格品处置页“批次谱系”因此出现 09-18 孤儿批次，
--      数据已由迁移 155/156/157 清理并加 source_inbound_id）。
--   2. 核验段新增 inventory_iqc_batch 应为 0。
--   3. 配套：scripts/db-clean-test-data.sh 体检新增「库表 vs 清理清单」覆盖率校验（漏表即报警）；
--      CONVENTIONS.md 新增「新建业务表必须同步本脚本或加白名单」。
-- v14 变更（2026-09-17，逐表与用户确认后修订）：
--   1. 新增清理（此前遗漏）：quality_lot / quality_lot_item / quality_ncr / quality_ncr_action
--      （质量重构新模型业务表）、engineering_archive_import（档案导入记录）、sys_number_sequence（单号流水，清空重置）
--   2. 补充清理：sales_sample_order（此前漏表，已确认）
--   3. 改为保留（原为清理，属基础档案/配置）：product / product_category / product_config_model /
--      product_config_option；并新增保留声明：quality_sampling_plan（AQL 配置）、
--      engineering_process_icon_sample（图标学习样本）、sys_tag / sys_tag_rel（标签）
--   4. 删除过时条目：engineering_routing_backup_20260809、engineering_bom_backup_20260809（表均已不存在，
--      2026-09-17 首次执行时实测报 ERROR 1146，见 dev-20260917-021 备注；
--      2026-09-22 实测 engineering_bom_backup_20260809 仍存在（0 行），见 v16 第 3 条）
--   5. 核验段同步更新（新增表纳入"应为 0"、基础资料展示段补齐）
-- v13 变更（2026-09-12）：
--   1. 移除已下线的 production_tooling / jjx_screen_master 引用及核验项
-- v12 变更（2026-09-10）：
--   1. 对齐当前库（102 张表）：全量比对脚本覆盖与库表差异，业务表无遗漏（未覆盖的只剩系统/基础档案）
--   2. 补充统一库存物品主数据 inventory_item 保留声明（由 inventory_material 派生，与物料同级基础档案）
--   3. 补充人事模块保留声明：hr_employee（员工档案，基础档案级）/ hr_dept_mapping（导入部门映射）
--   4. 说明 sys_dept 已于 83_rebuild_sys_dept_org.sql 按新组织架构重建（16 部门），本脚本不清
--   5. 核验段补 inventory_item / hr_employee / sys_dept 基数展示
-- v11 变更（2026-09-12）：
--   1. 删除product_stock
--
-- v10 变更（2026-09-08）：
--   1. 补充需求管理：biz_requirement_approval / biz_requirement
--   2. 补充销售退货明细 sales_return_item
--   3. 补充 IQC 隔离及处置链：return/rework/scrap/disposition/quarantine
--   4. 补充通用审核流水 review_flow、质量模板打印流水 quality_template_print_log
--   5. 明确保留质量模板、网版主数据及历史配置备份
--   6. 增加目标库保护和执行后业务表/基础资料核验
--
-- v9 变更（2026-08-25）：
--   1. 适配统一生产任务模型，新增 production_work_report、
--      production_task_event、production_task 清理（先引用表，后任务主表）
--   2. 旧派工表 production_dispatch / production_dispatch_log 已下线并移除
--   3. 补充库存业务表 order_material_reserve / product_stock 清理
--
-- v5 变更（2026-08-10）：
--   1. 标准工序（engineering_standard_process）保留不清——基础档案，供打样/工艺路线复用
--   2. 其余同 v4：基础档案（客户/物料/产品/BOM/路线）全清
--
-- v7 变更（2026-08-13）：
--   1. 基础档案保留范围扩大：sales_customer（客户）、inventory_material（物料）+
--      inventory_material_category（物料分类）、purchase_supplier（供应商）不再清理
--   2. 其余同 v6
--
-- v8 变更（2026-08-18）：
--   1. inventory_warehouse（仓库）改为保留——基础档案（与物料/客户/供应商同级），
--      此前清理后发货/领料创建出库单时查不到默认仓库，warehouse_id NOT NULL 报 SQL 裸错
--   2. 其余同 v7
--
-- v6 变更（2026-08-12）：
--   1. 新增派工模块清理：production_dispatch_log / production_dispatch（先子后主）
--   2. 工装模具档案 production_tooling 保留不清（用户明确要求）
--
-- v4 变更（2026-08-06）：
--   1. 基础档案也全清：sales_customer（客户）、inventory_material（物料）+
--      分类 + inventory_warehouse（仓库）、product（产品）、
--      engineering_bom(_item)/routing(_item)/standard_process（BOM/路线/标准工序）
--   2. 保留范围收窄为三类：
--      a) 系统权限模块：sys_user / sys_role / sys_menu / sys_role_menu /
--         sys_user_role / sys_dept
--      b) 系统配置：sys_config / sys_dict / sys_dict_item / sys_event_config
--      c) 任务模块：sys_task（保留 kanban_module='dev' 开发任务）
--   3. 其他所有业务数据（销售/采购/生产/库存/工程/门户/日志/通知/附件）全清
--
-- v3 变更（2026-08-05）：
--   1. 产品域不再清理：product / product_category / product_instance 等保留
--   2. 工程域不再清理：engineering_bom(_item) / engineering_routing(_item) / engineering_film 保留
--      标准工序（engineering_standard_process）继续保留
--   3. 如需单独清理产品脏数据（产品/BOM/路线/菲林），跑专用脚本：01_clean_product_test_data.sql
--
-- v2 变更（2026-07-31）：
--   1. 保留 sales_customer（客户信息）
--   2. sys_task 改为条件删除：只清 office/emergency 演示任务，
--      保留 kanban_module='dev' 的开发任务（175 条）
--   3. 移除死表 kanban_task 的 TRUNCATE（表已废弃）
-- =====================================================

SET @OLD_FOREIGN_KEY_CHECKS = @@FOREIGN_KEY_CHECKS;
SET FOREIGN_KEY_CHECKS = 0;

-- ==================== 1. 销售模块（v4 起 sales_customer 也清） ====================
TRUNCATE sales_order_product;

-- sales_order_review 已于迁移 208 删除（OrderReview 旧平行审核链死表，任务 dev-20260921-011）

TRUNCATE sales_delivery;

-- 发货明细（分批发货子表，先清明细再清主表；v16 新增）
TRUNCATE sales_delivery_item;

TRUNCATE sales_invoice;

TRUNCATE sales_receipt;

TRUNCATE sales_return_item;

TRUNCATE sales_return;

TRUNCATE sales_quotation_item;

TRUNCATE sales_quotation_flow;

TRUNCATE sales_quotation;

TRUNCATE sales_order_stock_reserve;

-- dev-20261212-014：订单明细确认历史随销售业务清理，避免明细ID复用。
TRUNCATE sales_order_confirmation;
-- dev-20261213-002：工程任务先清明细再清任务头
TRUNCATE engineering_work_item_demand;
TRUNCATE engineering_work_item;
TRUNCATE sales_order_customer_receipt;
TRUNCATE sales_order_confirmation_document;

TRUNCATE sales_order;

TRUNCATE sales_inquiry;

-- v7：客户保留不清（基础档案）
-- TRUNCATE sales_customer;

-- 样品单子表（sales_order 已清，子表独立）
TRUNCATE sales_sample_bom;

TRUNCATE sales_sample_process;

TRUNCATE sales_sample_round;

TRUNCATE sales_sample_transfer;

-- 【v23 新增 2026-10-11，dev-20261011-015】样品需求单会签/打样不良记录（迁移 259 建，业务表）
TRUNCATE sales_sample_requisition_sign;

TRUNCATE sales_sample_defect_record;

-- ==================== 2. 需求管理模块 ====================
-- 审批记录引用需求主表，必须先清审批记录
TRUNCATE biz_requirement_approval;

TRUNCATE biz_requirement;

TRUNCATE biz_requirement_item;

-- ==================== 3. 产品模块（v14 起产品档案转为保留） ====================
-- 产品实例属业务数据：清
TRUNCATE product_instance;

-- 【v23 新增 2026-10-11，dev-20261011-015】产品作业规范发布版本/条目（迁移 262 建，业务数据）
TRUNCATE product_work_spec_item;

TRUNCATE product_work_spec_version;

-- v14（2026-09-17 用户确认）：产品档案 / 分类 / 配置模型 属基础档案与配置，保留不清
-- TRUNCATE product_config_option;
-- TRUNCATE product_config_model;
-- TRUNCATE product_category;
-- TRUNCATE product;


-- 印刷执行/齐套记录引用将清空的工单、规范、路线与产品，不随工装台账保留。
TRUNCATE print_use_segment;

TRUNCATE print_kit_shortage;

-- ==================== 4. 工程模块（v5 起标准工序保留，其余清） ====================
-- 迁移 366 的 BOM 变更单属业务数据，先明细再主表，随后清理其引用的 BOM（dev-20261114-006）。
TRUNCATE bom_change_request_item;

TRUNCATE bom_change_request;

-- dev-20261128-009：清理印刷资源及履历；不清刀模实体。外键循环由本脚本统一FOREIGN_KEY_CHECKS窗口处理。
-- 先去掉指向将清版本的引用，避免版本ID重用后旧附件错挂；共用文件由后面的保留引用保护。
DELETE FROM sys_attachment_ref WHERE source_type = 'print_artwork_version';
-- INCLUDE_PRODUCTS: DELETE FROM sys_attachment_ref WHERE source_type IN ('product','work_spec');
TRUNCATE engineering_resource_maintenance;

-- v29：印刷域 5 张新表（迁移 404/408/409）此前既不在 TRUNCATE 也不在保留清单，体检覆盖率闸门报「无归宿」。
-- v30（2026-12-03）：迁移 430 已退役 print_artwork / print_artwork_version / print_style / print_film /
-- print_film_pattern / print_film_copy / print_film_copy_pattern / print_film_request 八张旧表，本段不再清理。
TRUNCATE engineering_screen_plate_pattern;

TRUNCATE engineering_screen_plate;

-- dev-20261202-003：印刷三对象模型（迁移 413）新表纳入全量清理；关系表先于主档。
TRUNCATE film_copy_style;

-- dev-20261208-160：菲林拼版（迁移 466）先清行与引用拼版的底片，再清拼版主档。
TRUNCATE film_imposition_line;

-- dev-20261207-003：版本先于产品主档清理，冻结版本不遗留复用ID引用。
-- dev-20261208-016：色版行级指针（迁移 460）依赖版本，先于版本清理。
TRUNCATE film_style_current;
TRUNCATE film_version;
TRUNCATE film_master;

TRUNCATE film_style_rel;

TRUNCATE film_copy;

-- dev-20261208-160：拼版主档在引用它的 film_copy 之后清理。
TRUNCATE film_imposition;

TRUNCATE biz_request;

TRUNCATE style;

TRUNCATE film;

-- dev-20261202-022：成品油墨调配业务记录；先子表后主表，不保留孤儿配方。
-- dev-20261213-007：油墨账本引用批次/工单，先于 ink_usage 与 ink_batch 清空（只增不改，清理不删表）。
-- dev-20261213-008：分配引用流水；预占引用需求行和批次，先清子表。
TRUNCATE ink_demand_allocation;
TRUNCATE ink_demand_reservation;
TRUNCATE ink_demand_line;
TRUNCATE ink_demand;
TRUNCATE ink_ledger;

-- dev-20261203-009：工单用墨记录引用油墨罐，须先于 ink_batch 清空。
TRUNCATE ink_usage;

TRUNCATE ink_batch_material;
-- dev-20261216-018：油墨标准配方主档与原料行，先子表后主表（配方只是调配带出模板，不引用批次）。
TRUNCATE ink_formula_line;
TRUNCATE ink_formula;
-- dev-20261213-006：移库审计引用批次，先清；位置扩展与旧文本映射随主数据保留。
TRUNCATE ink_location_move;

TRUNCATE ink_batch;

TRUNCATE print_frame_stretch;

TRUNCATE engineering_screen_frame;

-- 产品关联随既有产品清理策略清空，避免产品ID重用后错挂旧资源。
-- v33：DIE 机种关联是刀模台账的业务键（7815 条，其中 7814 条没有产品ID），不能跟着测试数据一起清。
--   按资源类型分段：DIE 行保留（machine_model 机种号不动），非 DIE 行照旧删除；
--   DIE 行的旧产品ID由第 11 节产品块解除（置空），避免产品ID复用后错挂。
DELETE FROM engineering_resource_product_rel WHERE resource_type <> 'DIE';

TRUNCATE engineering_routing_item;

TRUNCATE engineering_routing;

TRUNCATE engineering_bom_item;

TRUNCATE engineering_bom;

TRUNCATE engineering_standard_process_usage;

-- v5：标准工序保留不清（基础档案）
-- TRUNCATE engineering_standard_process;

-- v14：图标学习样本保留（识别映射的学习成果，清了需重学）
-- TRUNCATE engineering_process_icon_sample;

-- v14 新增：档案导入记录属业务数据 → 清
TRUNCATE engineering_archive_import;

TRUNCATE engineering_film;

TRUNCATE engineering_base;

-- ==================== 5. 采购模块 ====================
TRUNCATE purchase_material_inquiry;

TRUNCATE purchase_payment;

TRUNCATE purchase_document;

TRUNCATE purchase_order_item;

TRUNCATE purchase_order;

TRUNCATE purchase_processing_disposition;
-- v7：供应商保留不清（基础档案）
-- TRUNCATE purchase_supplier;

-- ==================== 6. IQC 隔离及处置模块 ====================
-- 处置结果引用处置单/隔离记录，必须先清结果表，再清处置单和隔离记录；
-- 同时必须早于质量检验、采购入库数据清理。
TRUNCATE inventory_iqc_return_order;

TRUNCATE inventory_iqc_rework_order;

TRUNCATE inventory_iqc_scrap_order;

TRUNCATE inventory_iqc_disposition_order;

TRUNCATE inventory_iqc_quarantine;

-- v15 补漏：IQC 批次谱系（必须在 quarantine/disposition/rework/scrap/return 之后清，
-- 且早于入库明细/单据；自引用 FK 依赖脚本里的 FOREIGN_KEY_CHECKS=0）
TRUNCATE inventory_iqc_batch;

-- ==================== 7. 生产与质量模块 ====================
-- 【移除 2026-09-22 v17】production_quality_inspection(_item) 已由迁移 182 归档后 DROP、其归档表又由迁移 192 DROP；
--   三张表均已不存在，保留 TRUNCATE 会在执行时报 ERROR 1146 并中断后续清理，故删除该三项。

-- 报工和任务流水均引用统一生产任务，必须先于 production_task 清理
TRUNCATE production_work_report;

TRUNCATE production_task_event;

TRUNCATE production_task;

TRUNCATE production_operation_record;

TRUNCATE production_operation_execution;

TRUNCATE production_trace_log;

-- 【v23 新增 2026-10-11，dev-20261011-015】工单换版执行区间记录（迁移 266 建，业务表；先于 production_order）
TRUNCATE work_spec_usage;

-- 【2026-12-20 新增，dev-20261219-024】开工跳过审核记录（业务表；先于 production_order 清理）
TRUNCATE production_start_skip;

TRUNCATE production_order;

-- 【v31 新增 2026-12-03，dev-20261202-023】迁移 433 制造需求确认/分配/执行（业务表；子表先于主表清理）
TRUNCATE manufacturing_requirement_allocation;

TRUNCATE manufacturing_requirement_execution;

TRUNCATE manufacturing_requirement;

-- dev-20261125-005：生产设备档案保留，不清理 production_equipment。

-- ==================== 8. 库存模块（v4 起物料/仓库也清） ====================
TRUNCATE inventory_alert_log;

TRUNCATE order_material_reserve;

-- v21 新增：订单缺料欠交台账（齐套 P4d 派生，挂 sales_order；迁移 239）→ 属派生业务数据，清
TRUNCATE order_shortage_ledger;


TRUNCATE inventory_transaction;

TRUNCATE inventory_transfer_item;

TRUNCATE inventory_transfer_order;

TRUNCATE inventory_outbound_item;

TRUNCATE inventory_outbound_order;

TRUNCATE inventory_inbound_item;

TRUNCATE inventory_inbound_order;

TRUNCATE inventory_stocktake_item;

TRUNCATE inventory_stocktake_order;

TRUNCATE inventory_stock_item;

TRUNCATE inventory_stock;

-- dev-20261125-005：库位结构保留，不清理 inventory_storage_location。

-- v8：仓库保留不清（基础档案，出库单创建依赖默认仓库）
-- TRUNCATE inventory_warehouse;

-- v7：物料及分类保留不清（基础档案）
-- TRUNCATE inventory_material_category;
-- 保留 inventory_attribute_template（物料主数据属性模板，dev-20261024-001；与分类/字典一同保留）
-- TRUNCATE inventory_material;

-- v8：仓库保留不清（基础档案，出库单创建依赖默认仓库）
-- TRUNCATE inventory_warehouse;

-- ==================== 9. 门户相关 ====================
TRUNCATE portal_product_display;

TRUNCATE portal_page_content;

-- dev-20261125-005：门户语言配置保留，不清理 portal_language_config。

-- ==================== 10. 任务模块（保留开发任务） ====================
-- 只清 office/emergency 演示任务，保留 kanban_module='dev' 开发任务
DELETE FROM sys_task WHERE kanban_module IS NULL OR kanban_module != 'dev';

-- ==================== 11. 跨业务流水及系统可清理数据 ====================
-- 通用审核为多态业务流水，应在各业务主数据之后清理
TRUNCATE review_flow;

-- 只清打印留痕，模板注册配置保留
TRUNCATE quality_template_print_log;

-- v14 新增：质量重构新模型业务表（此前遗漏，易与 sales_sample_order 同类残留）
-- 【新增 2026-09-24 v18】质量新表的子表/引用表必须先清：
--   quality_scrap_order 引用 quality_ncr_action.action_id（UNIQUE）+ ncr_id / lot_id / order_id →
--   quality_ncr_piece_defect 引用 quality_ncr_piece.piece_id →
--   quality_ncr_piece 引用 ncr_id / lot_id / action_id / order_id
TRUNCATE quality_scrap_order;

TRUNCATE quality_ncr_piece_defect;

TRUNCATE quality_ncr_piece;

-- 【新增 2026-09-22】quality_capa（迁移 180 新建的 CAPA 纠正预防措施台账，业务表；先于 quality_ncr 清）
TRUNCATE quality_capa;

TRUNCATE quality_ncr_action;

-- 【新增 2026-09-28】quality_lot_history（检验批事实快照，随质量测试数据清理）
TRUNCATE quality_lot_history;

TRUNCATE quality_ncr;

TRUNCATE quality_lot_item;

TRUNCATE quality_lot;

-- 【v22 修正】附件表：默认保留「配置/基础档案类上传资产」，只清业务单据/测试附件（dev-20261010-004）。
--   保留来源仍有效的共用附件不删除；已清版本不再作为保留理由。
--   保留（不清）：engineering_jjx_icon（工序图标）、system_config（公司 logo）、quality_template（质量模板）、
--     inventory_material（物料附件）、purchase_supplier（供应商附件）
--     —— 这些挂在清库后仍保留的主数据/配置上，清了会断链。
--   【v24 特例】product（产品文件）在全量清理（含产品）时必须一并删除
--     （见下方产品块），否则产品 ID 复用会把旧附件错挂到新产品。
--   清理：下方列出的业务单据类型（其主表本身会被清空，附件随之清空；含 bom/routing，工程 BOM/工艺会被清）。
-- 【v25 清库窗口】附件物理删除会被迁移 271 建的触发器 trg_attachment_v1_no_delete 无条件拦截
--   （2026-10-13 实测清库执行 ERROR 1644）；故清库时先摘掉该守卫、删完立即按原样恢复。
--   同时清掉被删附件的引用行（sys_attachment_ref），否则 FK/悬空引用会留下孤儿引用。
DROP TRIGGER IF EXISTS trg_attachment_v1_no_delete;
DELETE FROM sys_attachment_ref WHERE attachment_id IN (SELECT id FROM sys_attachment WHERE biz_type IN ('inquiry','quotation','sales_order','sales_order_confirmation','order_confirmation_item','sample','order','sales_delivery','purchase_payment','requirement','task','bom','routing','print_artwork_version','engineering_film','engineering_screen_plate','engineering_screen_frame') AND id NOT IN (SELECT file_id FROM quality_template_registry WHERE file_id IS NOT NULL) AND id NOT IN (SELECT attachment_id FROM (SELECT DISTINCT attachment_id FROM sys_attachment_ref WHERE (source_type='engineering_die' OR (deleted=0 AND ref_state='active' AND source_type NOT IN ('inquiry','quotation','sales_order','sales_order_confirmation','order_confirmation_item','sample','order','sales_delivery','purchase_payment','requirement','task','bom','routing','print_artwork_version')))) AS retained_attachment_refs));
DELETE FROM sys_attachment WHERE biz_type IN ('inquiry','quotation','sales_order','sales_order_confirmation','order_confirmation_item','sample','order','sales_delivery','purchase_payment','requirement','task','bom','routing','print_artwork_version','engineering_film','engineering_screen_plate','engineering_screen_frame') AND id NOT IN (SELECT file_id FROM quality_template_registry WHERE file_id IS NOT NULL) AND id NOT IN (SELECT attachment_id FROM (SELECT DISTINCT attachment_id FROM sys_attachment_ref WHERE (source_type='engineering_die' OR (deleted=0 AND ref_state='active' AND source_type NOT IN ('inquiry','quotation','sales_order','sales_order_confirmation','order_confirmation_item','sample','order','sales_delivery','purchase_payment','requirement','task','bom','routing','print_artwork_version')))) AS retained_attachment_refs);
CREATE TRIGGER trg_attachment_v1_no_delete BEFORE DELETE ON sys_attachment
FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V1-A: physical attachment deletion disabled; preview only';

-- 审核后处理异步事件 outbox（dev-20261215-003）
TRUNCATE sys_event_outbox;

TRUNCATE sys_notification;

TRUNCATE sys_oper_log;

TRUNCATE sys_login_log;

TRUNCATE sys_error_log;

-- v14：单号流水清空重置（否则测试单号持续往后跳；清了下次从 1 开始）
TRUNCATE sys_number_sequence;

TRUNCATE sales_sample_order;

-- 产品清理：v14 起产品档案默认保留；2026-10-13（v25）起 db-clean-test-data.sh 全量清理默认包含产品
-- （域模式不含产品）。以下语句由脚本解析后激活，直接运行本 SQL 不会清产品。
-- 关联业务表清理完成后，先选项、模型，再产品和分类；物料与刀模继续保留。
-- 【v24】产品档案附件随产品一并清理（biz_type='product'，含工程上传客供稿/结构图等）：
--   否则 product 被 TRUNCATE 后自增 ID 归零，新产品复用同一 ID → 遗留附件错挂到新产品的客供资料。
-- 【v25 清库窗口】同第 11 节：删前先摘触发器、清引用行，删完按原样恢复。
-- INCLUDE_PRODUCTS: DROP TRIGGER IF EXISTS trg_attachment_v1_no_delete;
-- INCLUDE_PRODUCTS: DELETE FROM sys_attachment_ref WHERE attachment_id IN (SELECT id FROM sys_attachment WHERE biz_type = 'product' AND id NOT IN (SELECT file_id FROM quality_template_registry WHERE file_id IS NOT NULL) AND id NOT IN (SELECT attachment_id FROM (SELECT DISTINCT attachment_id FROM sys_attachment_ref WHERE (source_type='engineering_die' OR (deleted=0 AND ref_state='active' AND source_type NOT IN ('inquiry','quotation','sales_order','sales_order_confirmation','order_confirmation_item','sample','order','sales_delivery','purchase_payment','requirement','task','bom','routing','print_artwork_version')))) AS retained_attachment_refs));
-- INCLUDE_PRODUCTS: DELETE FROM sys_attachment WHERE biz_type = 'product' AND id NOT IN (SELECT file_id FROM quality_template_registry WHERE file_id IS NOT NULL) AND id NOT IN (SELECT attachment_id FROM (SELECT DISTINCT attachment_id FROM sys_attachment_ref WHERE (source_type='engineering_die' OR (deleted=0 AND ref_state='active' AND source_type NOT IN ('inquiry','quotation','sales_order','sales_order_confirmation','order_confirmation_item','sample','order','sales_delivery','purchase_payment','requirement','task','bom','routing','print_artwork_version')))) AS retained_attachment_refs);
-- INCLUDE_PRODUCTS: CREATE TRIGGER trg_attachment_v1_no_delete BEFORE DELETE ON sys_attachment
-- INCLUDE_PRODUCTS: FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V1-A: physical attachment deletion disabled; preview only';
-- 刀模图归属仍为 engineering_die/source_id；清空旧产品上下文，防产品ID或编码复用错挂。
-- 仅脚本全量含产品时激活；域模式及直接运行本SQL均不解除产品关联。
-- INCLUDE_PRODUCTS: UPDATE sys_attachment_ref SET product_id=NULL,product_code=NULL,update_by='clean-test-data',update_time=NOW() WHERE source_type='engineering_die' AND (product_id IS NOT NULL OR product_code IS NOT NULL);
-- v33：刀模机种关联行保留机种号，只解除旧产品ID（产品ID归零后，新产品复用同一ID也不会错挂）。
-- INCLUDE_PRODUCTS: UPDATE engineering_resource_product_rel SET product_id=NULL,update_by='clean-test-data',update_time=NOW() WHERE resource_type='DIE' AND product_id IS NOT NULL;
-- INCLUDE_PRODUCTS: TRUNCATE product_config_option;
-- INCLUDE_PRODUCTS: TRUNCATE product_config_model;
-- INCLUDE_PRODUCTS: TRUNCATE product;
-- INCLUDE_PRODUCTS: TRUNCATE product_category;

-- 孤儿库存身份：inventory_item 是保留主数据，但产品删除后遗留的 PRODUCT 身份不能继续占用编码。
-- 仅清理来源产品已不存在且没有任何库存/单据引用的身份；有业务引用的行保留并由体检暴露。
DELETE FROM inventory_item WHERE item_type = 'PRODUCT' AND NOT EXISTS (SELECT 1 FROM product p WHERE p.product_id = inventory_item.source_id) AND NOT EXISTS (SELECT 1 FROM inventory_stock s WHERE s.inventory_item_id = inventory_item.inventory_item_id) AND NOT EXISTS (SELECT 1 FROM inventory_stock_item si WHERE si.inventory_item_id = inventory_item.inventory_item_id) AND NOT EXISTS (SELECT 1 FROM inventory_transaction t WHERE t.inventory_item_id = inventory_item.inventory_item_id) AND NOT EXISTS (SELECT 1 FROM inventory_inbound_item ib WHERE ib.inventory_item_id = inventory_item.inventory_item_id) AND NOT EXISTS (SELECT 1 FROM inventory_outbound_item ob WHERE ob.inventory_item_id = inventory_item.inventory_item_id) AND NOT EXISTS (SELECT 1 FROM inventory_stocktake_item st WHERE st.inventory_item_id = inventory_item.inventory_item_id) AND NOT EXISTS (SELECT 1 FROM inventory_transfer_item tf WHERE tf.inventory_item_id = inventory_item.inventory_item_id) AND NOT EXISTS (SELECT 1 FROM sales_order_stock_reserve r WHERE r.inventory_item_id = inventory_item.inventory_item_id);

-- ==================== 12. 基础资料 + 系统权限/配置（全部保留，不动） ====================
-- 权限：sys_user / sys_role / sys_menu / sys_role_menu / sys_user_role / sys_dept
--       sys_dept 已按 83_rebuild_sys_dept_org.sql 新组织架构重建（16 部门），本脚本不清
-- 配置：sys_config / sys_dict / sys_dict_item / sys_event_config
-- 附件类型：sys_attachment_type / sys_attachment_type_source（dev-20261204-014 由字典迁出的基础配置，保留）
-- 物料属性模板：inventory_attribute_template（dev-20261024-001，随物料分类保留）
-- 事件基建：sys_event_last_payload（事件最近一次 payload 缓存，事件配置页试渲染用；v18 起保留，与 sys_event_config 同类）
-- 事件基建：sys_event_var（事件变量累积表，键集合漂移收敛用；source=collected/manual，与 sys_event_config 同类，保留）
-- 质量模板：quality_template_registry
-- 质量配置：抽样方案（AQL）已于 2026-09-24 从 quality_sampling_plan 表迁入
--             sys_config（group=quality_config, key=quality.sampling_plan，JSON 数组；迁移 219，dev-20260924-021）
-- 生产基础资料：engineering_standard_process
-- 图标学习样本：engineering_process_icon_sample（v14 起保留）
-- 仓储/生产/门户基础资料：inventory_storage_location / production_equipment / portal_language_config（dev-20261125-005，用户确认保留）
-- 油墨位置基础资料：ink_location / ink_location_legacy（dev-20261213-006，随inventory_storage_location保留）。占用视图由批次派生，不清理视图。
-- 业务基础资料：sales_customer / purchase_supplier / inventory_material /
--               inventory_material_category / inventory_warehouse /
--               inventory_item（统一库存物品主数据，由物料派生，与物料同级）
--               sales_customer_address（客户收货地址簿，随客户档案保留；迁移 247，dev-20261008-029）
-- 物料必填矩阵：inventory_material_required_field（品类→字段，迁移 300；基础配置，随分类保留）
-- 物料归类规则：inventory_material_classify_rule（关键词→品类，迁移 308；基础配置，随分类保留）
-- 302 旧规格属性双表已由迁移309退役（dev-20261024-015），不再列入保留名单。
-- 产品基础资料：product / product_category / product_config_model / product_config_option（v14 起保留）
-- 标签：sys_tag / sys_tag_rel（v14 起保留）
-- 人事基础档案：hr_employee（员工档案）/ hr_dept_mapping（导入部门映射）
-- 历史配置备份：sys_event_config_bak_20260814（迁移 241 退役，当前 0 行）
-- 工装台账：engineering_die（刀模实体）仍保留。
-- engineering_die_return 随 engineering_die_usage 保留（544/dev-20261219-007），不清空分次归还事实。
-- 刀模机种号：engineering_resource_product_rel 的 DIE 行随刀模保留（machine_model 不清，v33/dev-20261205-005）；非 DIE 行照清。
-- 印刷资源已按dev-20261128-009改入第4节清理：engineering_screen_frame / engineering_screen_plate /
-- print_frame_stretch / engineering_screen_plate_pattern。
-- 旧模型 print_artwork / print_artwork_version / print_style / print_film / print_film_pattern /
-- print_film_copy / print_film_copy_pattern / print_film_request 已由迁移 430 退役，不再列出。
-- 样式、制版来源与实际排布随版本/网版行清理，维护/发布/幂等履历随engineering_resource_maintenance清理。
-- 以上保留

-- Legacy-table coverage decision (2026-09-30): archive_production_quality_inspection(_item)
-- and sales_order_review remain because application code still references them;
-- quality_sampling_plan remains until its 8 legacy rows are compared with sys_config.
-- engineering_bom_backup_20260809 and sys_event_config_bak_20260814 are retired by migration 241.
-- Keep synchronized with scripts/db-clean-test-data.sh RETAINED_TABLES.
-- sys_attachment_ref 不整表清空：先清已删除印刷/产品来源引用，其余随被删附件清理；保留来源的有效共用引用及质量模板硬引用继续保护。
SET FOREIGN_KEY_CHECKS = @OLD_FOREIGN_KEY_CHECKS;

-- ==================== 13. 执行结果核验 ====================
-- 下列业务表 count 均应为 0；sys_task 仅保留 kanban_module='dev'。
SELECT 'biz_requirement' AS table_name, COUNT(*) AS remaining_rows FROM biz_requirement
UNION ALL SELECT 'sales_order', COUNT(*) FROM sales_order
UNION ALL SELECT 'order_shortage_ledger', COUNT(*) FROM order_shortage_ledger
UNION ALL SELECT 'sales_return_item', COUNT(*) FROM sales_return_item
UNION ALL SELECT 'purchase_order', COUNT(*) FROM purchase_order
UNION ALL SELECT 'purchase_payment', COUNT(*) FROM purchase_payment
UNION ALL SELECT 'purchase_processing_disposition', COUNT(*) FROM purchase_processing_disposition
UNION ALL SELECT 'inventory_inbound_order', COUNT(*) FROM inventory_inbound_order
UNION ALL SELECT 'inventory_iqc_quarantine', COUNT(*) FROM inventory_iqc_quarantine
UNION ALL SELECT 'inventory_iqc_batch', COUNT(*) FROM inventory_iqc_batch
UNION ALL SELECT 'inventory_iqc_disposition_order', COUNT(*) FROM inventory_iqc_disposition_order
UNION ALL SELECT 'production_order', COUNT(*) FROM production_order
UNION ALL SELECT 'manufacturing_requirement', COUNT(*) FROM manufacturing_requirement
UNION ALL SELECT 'manufacturing_requirement_allocation', COUNT(*) FROM manufacturing_requirement_allocation
UNION ALL SELECT 'manufacturing_requirement_execution', COUNT(*) FROM manufacturing_requirement_execution
UNION ALL SELECT 'quality_lot', COUNT(*) FROM quality_lot
UNION ALL SELECT 'quality_lot_item', COUNT(*) FROM quality_lot_item
UNION ALL SELECT 'quality_lot_history', COUNT(*) FROM quality_lot_history
UNION ALL SELECT 'quality_ncr', COUNT(*) FROM quality_ncr
UNION ALL SELECT 'quality_ncr_action', COUNT(*) FROM quality_ncr_action
UNION ALL SELECT 'quality_capa', COUNT(*) FROM quality_capa
UNION ALL SELECT 'quality_ncr_piece', COUNT(*) FROM quality_ncr_piece
UNION ALL SELECT 'quality_ncr_piece_defect', COUNT(*) FROM quality_ncr_piece_defect
UNION ALL SELECT 'quality_scrap_order', COUNT(*) FROM quality_scrap_order
UNION ALL SELECT 'print_use_segment', COUNT(*) FROM print_use_segment
UNION ALL SELECT 'print_kit_shortage', COUNT(*) FROM print_kit_shortage
UNION ALL SELECT 'engineering_screen_plate', COUNT(*) FROM engineering_screen_plate
UNION ALL SELECT 'engineering_screen_plate_pattern', COUNT(*) FROM engineering_screen_plate_pattern
UNION ALL SELECT 'print_frame_stretch', COUNT(*) FROM print_frame_stretch
UNION ALL SELECT 'engineering_screen_frame', COUNT(*) FROM engineering_screen_frame
UNION ALL SELECT 'engineering_resource_maintenance', COUNT(*) FROM engineering_resource_maintenance
UNION ALL SELECT 'engineering_archive_import', COUNT(*) FROM engineering_archive_import
UNION ALL SELECT 'engineering_resource_product_rel_non_die', COUNT(*) FROM engineering_resource_product_rel WHERE resource_type <> 'DIE'
UNION ALL SELECT 'bom_change_request_item', COUNT(*) FROM bom_change_request_item
UNION ALL SELECT 'bom_change_request', COUNT(*) FROM bom_change_request
UNION ALL SELECT 'sys_number_sequence', COUNT(*) FROM sys_number_sequence
UNION ALL SELECT 'review_flow', COUNT(*) FROM review_flow
UNION ALL SELECT 'quality_template_print_log', COUNT(*) FROM quality_template_print_log
UNION ALL SELECT 'sys_task_non_dev', COUNT(*) FROM sys_task
    WHERE kanban_module IS NULL OR kanban_module <> 'dev';

-- 下列基础资料只展示数量，不应因本脚本减少。
SELECT
    (SELECT COUNT(*) FROM inventory_material) AS materials,
    (SELECT COUNT(*) FROM purchase_supplier) AS suppliers,
    (SELECT COUNT(*) FROM inventory_warehouse) AS warehouses,
    (SELECT COUNT(*) FROM inventory_storage_location) AS storage_locations,
    (SELECT COUNT(*) FROM production_equipment) AS production_equipment,
    (SELECT COUNT(*) FROM portal_language_config) AS portal_language_configs,
    (SELECT COUNT(*) FROM engineering_standard_process) AS standard_processes,
    (SELECT COUNT(*) FROM quality_template_registry) AS quality_templates,
    (SELECT COUNT(*) FROM sys_config WHERE config_key = 'quality.sampling_plan') AS sampling_plan_configs,
    (SELECT COUNT(*) FROM engineering_process_icon_sample) AS icon_samples,
    (SELECT COUNT(*) FROM product) AS products,
    (SELECT COUNT(*) FROM product_category) AS product_categories,
    (SELECT COUNT(*) FROM sys_tag) AS tags,
    (SELECT COUNT(*) FROM sales_customer) AS customers,
    (SELECT COUNT(*) FROM inventory_item) AS inventory_items,
    (SELECT COUNT(*) FROM hr_employee) AS hr_employees,
    (SELECT COUNT(*) FROM sys_dept) AS departments;
