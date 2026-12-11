-- 486 工程图片类型整理（dev-20261211-009）
-- 新增 ENG_* 叶子（沿用旧行规则字段），来源按确认映射；旧编码行软删，历史引用保留原编码。
-- 幂等：按 type_code 判重；来源按 (type_id, source_code) 判重；软删只动未删行。

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_EXP','爆炸图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'爆炸图',NULL,10,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='EXPLODED_VIEW' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_EXP');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_EXP'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_EXP'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_PC','产品彩图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'产品彩图',NULL,11,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='PRODUCT_COLOR_IMAGE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_PC');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_PC'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_PC'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_DD_FE','刀模设计·正面刀锋图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'刀模设计','正面刀锋图',20,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='DIE_DESIGN_FRONT_EDGE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_DD_FE');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_FE'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_FE'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_DD_FB','刀模设计·正面刀背图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'刀模设计','正面刀背图',21,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='DIE_DESIGN_FRONT_BACK' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_DD_FB');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_FB'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_FB'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_DD_RE','刀模设计·反面刀锋图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'刀模设计','反面刀锋图',22,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='DIE_DESIGN_REAR_EDGE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_DD_RE');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_RE'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_RE'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_DD_RB','刀模设计·反面刀背图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'刀模设计','反面刀背图',23,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='DIE_DESIGN_REAR_BACK' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_DD_RB');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_RB'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_RB'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_DD_FIN','刀模设计·刀模成品图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'刀模设计','刀模成品图',24,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='DIE_DESIGN_FINISHED' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_DD_FIN');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_FIN'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_FIN'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_DD_EMB','刀模设计·压印效果图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'刀模设计','压印效果图',25,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='DIE_DESIGN_EMBOSS' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_DD_EMB');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_EMB'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_DD_EMB'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_DIE','刀模图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'刀模图',NULL,30,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='DIE_DRAWING' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_DIE');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'engineering_die' FROM sys_attachment_type t WHERE t.type_code='ENG_DIE'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='engineering_die');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_FLM','菲林',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'菲林',NULL,31,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='FILM' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_FLM');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'print_artwork_version' FROM sys_attachment_type t WHERE t.type_code='ENG_FLM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='print_artwork_version');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_STR','结构图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'结构图',NULL,32,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='STRUCTURE_DRAWING' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_STR');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_STR'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_STR'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_PNL_PM','印刷主图·面板',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'面板','印刷主图',40,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='PRINT_MAIN_PANEL' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_PNL_PM');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_PNL_PM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_PNL_PM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_PNL_FV','正视图·面板',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'面板','正视图',41,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='FRONT_VIEW_PANEL' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_PNL_FV');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_PNL_FV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_PNL_FV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_PNL_RV','反视图·面板',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'面板','反视图',42,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='REVERSE_VIEW_PANEL' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_PNL_RV');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_PNL_RV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_PNL_RV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_PNL_DV','设计图·面板',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'面板','设计图',43,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='DESIGN_VIEW_PANEL' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_PNL_DV');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_PNL_DV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_PNL_DV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_CFM','确认图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'确认图',NULL,50,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='CONFIRM_DRAWING' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_CFM');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_CFM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'inquiry' FROM sys_attachment_type t WHERE t.type_code='ENG_CFM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='inquiry');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'quotation' FROM sys_attachment_type t WHERE t.type_code='ENG_CFM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='quotation');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'sales_order' FROM sys_attachment_type t WHERE t.type_code='ENG_CFM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='sales_order');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'sample' FROM sys_attachment_type t WHERE t.type_code='ENG_CFM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='sample');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'purchase_order' FROM sys_attachment_type t WHERE t.type_code='ENG_CFM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='purchase_order');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'production_order' FROM sys_attachment_type t WHERE t.type_code='ENG_CFM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='production_order');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'material' FROM sys_attachment_type t WHERE t.type_code='ENG_CFM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='material');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_CFM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_PLATE','色版图',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'色版图',NULL,51,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='FILM_STYLE_IMAGE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_PLATE');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'film-style' FROM sys_attachment_type t WHERE t.type_code='ENG_PLATE'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='film-style');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_UPR_PM','印刷主图·上线',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'上线','印刷主图',60,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='PRINT_MAIN_UP_LINE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_UPR_PM');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_UPR_PM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_UPR_PM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_UPR_FV','正视图·上线',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'上线','正视图',61,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='FRONT_VIEW_UP_LINE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_UPR_FV');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_UPR_FV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_UPR_FV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_UPR_RV','反视图·上线',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'上线','反视图',62,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='REVERSE_VIEW_UP_LINE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_UPR_RV');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_UPR_RV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_UPR_RV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_UPR_DV','设计图·上线',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'上线','设计图',63,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='DESIGN_VIEW_UP_LINE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_UPR_DV');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_UPR_DV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_UPR_DV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_LWR_PM','印刷主图·下线',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'下线','印刷主图',70,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='PRINT_MAIN_DOWN_LINE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_LWR_PM');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_LWR_PM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_LWR_PM'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_LWR_FV','正视图·下线',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'下线','正视图',71,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='FRONT_VIEW_DOWN_LINE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_LWR_FV');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_LWR_FV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_LWR_FV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_LWR_RV','反视图·下线',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'下线','反视图',72,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='REVERSE_VIEW_DOWN_LINE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_LWR_RV');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_LWR_RV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_LWR_RV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

INSERT INTO sys_attachment_type (parent_id,type_code,type_name,group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,legacy,category_name,sub_type_name,sort_order,is_active,hidden,deleted,tenant_id,create_by,create_time)
SELECT 3,'ENG_LWR_DV','设计图·下线',group_no,required_level,allow_multi,dup_policy,default_print,print_module,print_position,0,'下线','设计图',73,1,0,0,tenant_id,'lead',NOW()
FROM sys_attachment_type WHERE type_code='DESIGN_VIEW_DOWN_LINE' AND deleted=0
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_LWR_DV');

INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'product' FROM sys_attachment_type t WHERE t.type_code='ENG_LWR_DV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='product');
INSERT INTO sys_attachment_type_source (type_id,source_code)
SELECT t.type_id,'work_spec' FROM sys_attachment_type t WHERE t.type_code='ENG_LWR_DV'
AND NOT EXISTS (SELECT 1 FROM sys_attachment_type_source x WHERE x.type_id=t.type_id AND x.source_code='work_spec');

-- 旧编码软删（用户确认：历史引用显示原始编码，不再保留别名行）
UPDATE sys_attachment_type SET deleted=1, update_by='lead', update_time=NOW()
 WHERE type_id IN (12,14,26,30,31,60,73,74,76,77,78,79,80,81,96,97,98,99,100,101,102,103,104,105,106,107,108) AND deleted=0;
