-- 487 旧附件类型编码迁移到 ENG_*（dev-20261211-009）
-- 范围：sys_attachment_ref.document_type（引用，含 draft 行）、product.work_spec_json（草稿）、
--       product_work_spec_item.snapshot_json（版本快照，只改 documentType 编码，不动其它字段）。
-- 幂等：只改仍为旧编码的行；重复执行不再命中。

-- 1) 引用表
UPDATE sys_attachment_ref SET document_type='ENG_EXP' WHERE document_type='EXPLODED_VIEW';
UPDATE sys_attachment_ref SET document_type='ENG_PC' WHERE document_type='PRODUCT_COLOR_IMAGE';
UPDATE sys_attachment_ref SET document_type='ENG_DD_FE' WHERE document_type='DIE_DESIGN_FRONT_EDGE';
UPDATE sys_attachment_ref SET document_type='ENG_DD_FB' WHERE document_type='DIE_DESIGN_FRONT_BACK';
UPDATE sys_attachment_ref SET document_type='ENG_DD_RE' WHERE document_type='DIE_DESIGN_REAR_EDGE';
UPDATE sys_attachment_ref SET document_type='ENG_DD_RB' WHERE document_type='DIE_DESIGN_REAR_BACK';
UPDATE sys_attachment_ref SET document_type='ENG_DD_FIN' WHERE document_type='DIE_DESIGN_FINISHED';
UPDATE sys_attachment_ref SET document_type='ENG_DD_EMB' WHERE document_type='DIE_DESIGN_EMBOSS';
UPDATE sys_attachment_ref SET document_type='ENG_DIE' WHERE document_type='DIE_DRAWING';
UPDATE sys_attachment_ref SET document_type='ENG_FLM' WHERE document_type='FILM';
UPDATE sys_attachment_ref SET document_type='ENG_STR' WHERE document_type='STRUCTURE_DRAWING';
UPDATE sys_attachment_ref SET document_type='ENG_PNL_PM' WHERE document_type='PRINT_MAIN_PANEL';
UPDATE sys_attachment_ref SET document_type='ENG_PNL_FV' WHERE document_type='FRONT_VIEW_PANEL';
UPDATE sys_attachment_ref SET document_type='ENG_PNL_RV' WHERE document_type='REVERSE_VIEW_PANEL';
UPDATE sys_attachment_ref SET document_type='ENG_PNL_DV' WHERE document_type='DESIGN_VIEW_PANEL';
UPDATE sys_attachment_ref SET document_type='ENG_CFM' WHERE document_type='CONFIRM_DRAWING';
UPDATE sys_attachment_ref SET document_type='ENG_PLATE' WHERE document_type='FILM_STYLE_IMAGE';
UPDATE sys_attachment_ref SET document_type='ENG_UPR_PM' WHERE document_type='PRINT_MAIN_UP_LINE';
UPDATE sys_attachment_ref SET document_type='ENG_UPR_FV' WHERE document_type='FRONT_VIEW_UP_LINE';
UPDATE sys_attachment_ref SET document_type='ENG_UPR_RV' WHERE document_type='REVERSE_VIEW_UP_LINE';
UPDATE sys_attachment_ref SET document_type='ENG_UPR_DV' WHERE document_type='DESIGN_VIEW_UP_LINE';
UPDATE sys_attachment_ref SET document_type='ENG_LWR_PM' WHERE document_type='PRINT_MAIN_DOWN_LINE';
UPDATE sys_attachment_ref SET document_type='ENG_LWR_FV' WHERE document_type='FRONT_VIEW_DOWN_LINE';
UPDATE sys_attachment_ref SET document_type='ENG_LWR_RV' WHERE document_type='REVERSE_VIEW_DOWN_LINE';
UPDATE sys_attachment_ref SET document_type='ENG_LWR_DV' WHERE document_type='DESIGN_VIEW_DOWN_LINE';

-- 2) 规范草稿 JSON（product.work_spec_json 为 JSON 类型）
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"EXPLODED_VIEW"', '"ENG_EXP"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"EXPLODED_VIEW"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"PRODUCT_COLOR_IMAGE"', '"ENG_PC"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"PRODUCT_COLOR_IMAGE"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"DIE_DESIGN_FRONT_EDGE"', '"ENG_DD_FE"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"DIE_DESIGN_FRONT_EDGE"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"DIE_DESIGN_FRONT_BACK"', '"ENG_DD_FB"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"DIE_DESIGN_FRONT_BACK"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"DIE_DESIGN_REAR_EDGE"', '"ENG_DD_RE"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"DIE_DESIGN_REAR_EDGE"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"DIE_DESIGN_REAR_BACK"', '"ENG_DD_RB"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"DIE_DESIGN_REAR_BACK"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"DIE_DESIGN_FINISHED"', '"ENG_DD_FIN"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"DIE_DESIGN_FINISHED"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"DIE_DESIGN_EMBOSS"', '"ENG_DD_EMB"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"DIE_DESIGN_EMBOSS"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"DIE_DRAWING"', '"ENG_DIE"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"DIE_DRAWING"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"FILM"', '"ENG_FLM"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"FILM"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"STRUCTURE_DRAWING"', '"ENG_STR"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"STRUCTURE_DRAWING"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"PRINT_MAIN_PANEL"', '"ENG_PNL_PM"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"PRINT_MAIN_PANEL"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"FRONT_VIEW_PANEL"', '"ENG_PNL_FV"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"FRONT_VIEW_PANEL"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"REVERSE_VIEW_PANEL"', '"ENG_PNL_RV"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"REVERSE_VIEW_PANEL"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"DESIGN_VIEW_PANEL"', '"ENG_PNL_DV"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"DESIGN_VIEW_PANEL"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"CONFIRM_DRAWING"', '"ENG_CFM"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"CONFIRM_DRAWING"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"FILM_STYLE_IMAGE"', '"ENG_PLATE"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"FILM_STYLE_IMAGE"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"PRINT_MAIN_UP_LINE"', '"ENG_UPR_PM"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"PRINT_MAIN_UP_LINE"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"FRONT_VIEW_UP_LINE"', '"ENG_UPR_FV"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"FRONT_VIEW_UP_LINE"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"REVERSE_VIEW_UP_LINE"', '"ENG_UPR_RV"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"REVERSE_VIEW_UP_LINE"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"DESIGN_VIEW_UP_LINE"', '"ENG_UPR_DV"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"DESIGN_VIEW_UP_LINE"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"PRINT_MAIN_DOWN_LINE"', '"ENG_LWR_PM"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"PRINT_MAIN_DOWN_LINE"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"FRONT_VIEW_DOWN_LINE"', '"ENG_LWR_FV"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"FRONT_VIEW_DOWN_LINE"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"REVERSE_VIEW_DOWN_LINE"', '"ENG_LWR_RV"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"REVERSE_VIEW_DOWN_LINE"%';
UPDATE product SET work_spec_json = CAST(REPLACE(CAST(work_spec_json AS CHAR), '"DESIGN_VIEW_DOWN_LINE"', '"ENG_LWR_DV"') AS JSON) WHERE CAST(work_spec_json AS CHAR) LIKE '%"DESIGN_VIEW_DOWN_LINE"%';

-- 3) 版本快照 JSON（只替换带引号的编码 token）
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"EXPLODED_VIEW"', '"ENG_EXP"') WHERE snapshot_json LIKE '%"EXPLODED_VIEW"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"PRODUCT_COLOR_IMAGE"', '"ENG_PC"') WHERE snapshot_json LIKE '%"PRODUCT_COLOR_IMAGE"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"DIE_DESIGN_FRONT_EDGE"', '"ENG_DD_FE"') WHERE snapshot_json LIKE '%"DIE_DESIGN_FRONT_EDGE"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"DIE_DESIGN_FRONT_BACK"', '"ENG_DD_FB"') WHERE snapshot_json LIKE '%"DIE_DESIGN_FRONT_BACK"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"DIE_DESIGN_REAR_EDGE"', '"ENG_DD_RE"') WHERE snapshot_json LIKE '%"DIE_DESIGN_REAR_EDGE"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"DIE_DESIGN_REAR_BACK"', '"ENG_DD_RB"') WHERE snapshot_json LIKE '%"DIE_DESIGN_REAR_BACK"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"DIE_DESIGN_FINISHED"', '"ENG_DD_FIN"') WHERE snapshot_json LIKE '%"DIE_DESIGN_FINISHED"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"DIE_DESIGN_EMBOSS"', '"ENG_DD_EMB"') WHERE snapshot_json LIKE '%"DIE_DESIGN_EMBOSS"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"DIE_DRAWING"', '"ENG_DIE"') WHERE snapshot_json LIKE '%"DIE_DRAWING"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"FILM"', '"ENG_FLM"') WHERE snapshot_json LIKE '%"FILM"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"STRUCTURE_DRAWING"', '"ENG_STR"') WHERE snapshot_json LIKE '%"STRUCTURE_DRAWING"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"PRINT_MAIN_PANEL"', '"ENG_PNL_PM"') WHERE snapshot_json LIKE '%"PRINT_MAIN_PANEL"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"FRONT_VIEW_PANEL"', '"ENG_PNL_FV"') WHERE snapshot_json LIKE '%"FRONT_VIEW_PANEL"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"REVERSE_VIEW_PANEL"', '"ENG_PNL_RV"') WHERE snapshot_json LIKE '%"REVERSE_VIEW_PANEL"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"DESIGN_VIEW_PANEL"', '"ENG_PNL_DV"') WHERE snapshot_json LIKE '%"DESIGN_VIEW_PANEL"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"CONFIRM_DRAWING"', '"ENG_CFM"') WHERE snapshot_json LIKE '%"CONFIRM_DRAWING"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"FILM_STYLE_IMAGE"', '"ENG_PLATE"') WHERE snapshot_json LIKE '%"FILM_STYLE_IMAGE"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"PRINT_MAIN_UP_LINE"', '"ENG_UPR_PM"') WHERE snapshot_json LIKE '%"PRINT_MAIN_UP_LINE"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"FRONT_VIEW_UP_LINE"', '"ENG_UPR_FV"') WHERE snapshot_json LIKE '%"FRONT_VIEW_UP_LINE"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"REVERSE_VIEW_UP_LINE"', '"ENG_UPR_RV"') WHERE snapshot_json LIKE '%"REVERSE_VIEW_UP_LINE"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"DESIGN_VIEW_UP_LINE"', '"ENG_UPR_DV"') WHERE snapshot_json LIKE '%"DESIGN_VIEW_UP_LINE"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"PRINT_MAIN_DOWN_LINE"', '"ENG_LWR_PM"') WHERE snapshot_json LIKE '%"PRINT_MAIN_DOWN_LINE"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"FRONT_VIEW_DOWN_LINE"', '"ENG_LWR_FV"') WHERE snapshot_json LIKE '%"FRONT_VIEW_DOWN_LINE"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"REVERSE_VIEW_DOWN_LINE"', '"ENG_LWR_RV"') WHERE snapshot_json LIKE '%"REVERSE_VIEW_DOWN_LINE"%';
UPDATE product_work_spec_item SET snapshot_json = REPLACE(snapshot_json, '"DESIGN_VIEW_DOWN_LINE"', '"ENG_LWR_DV"') WHERE snapshot_json LIKE '%"DESIGN_VIEW_DOWN_LINE"%';
