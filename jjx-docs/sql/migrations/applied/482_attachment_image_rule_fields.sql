-- 482: 作业规范图片新规则（类型/子类型/组/必填/重复/打印/命名基础）
-- 任务码：dev-20261210-029
-- 口径真源：jjx-docs/reference/attachment-image-rules-dev-20261210.md
-- 可重入：列存在则跳过；字典行 INSERT IGNORE + UPDATE，不依赖首次执行

-- 1) 结构（列不存在才加）
SET @ddl = (SELECT IF(COUNT(*)=0, 'ALTER TABLE sys_attachment_type ADD COLUMN category_name VARCHAR(50) NULL COMMENT ''图片大类''', 'DO 0')
  FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sys_attachment_type' AND column_name='category_name');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @ddl = (SELECT IF(COUNT(*)=0, 'ALTER TABLE sys_attachment_type ADD COLUMN sub_type_name VARCHAR(50) NULL COMMENT ''子图类型''', 'DO 0')
  FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sys_attachment_type' AND column_name='sub_type_name');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @ddl = (SELECT IF(COUNT(*)=0, 'ALTER TABLE sys_attachment_type ADD COLUMN group_no INT NULL COMMENT ''必填判定分组号''', 'DO 0')
  FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sys_attachment_type' AND column_name='group_no');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @ddl = (SELECT IF(COUNT(*)=0, 'ALTER TABLE sys_attachment_type ADD COLUMN required_level VARCHAR(16) NOT NULL DEFAULT ''OPTIONAL'' COMMENT ''REQUIRED/GROUP_ANY/OPTIONAL''', 'DO 0')
  FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sys_attachment_type' AND column_name='required_level');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @ddl = (SELECT IF(COUNT(*)=0, 'ALTER TABLE sys_attachment_type ADD COLUMN allow_multi TINYINT NOT NULL DEFAULT 0 COMMENT ''同类型是否允许多张''', 'DO 0')
  FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sys_attachment_type' AND column_name='allow_multi');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @ddl = (SELECT IF(COUNT(*)=0, 'ALTER TABLE sys_attachment_type ADD COLUMN dup_policy VARCHAR(16) NOT NULL DEFAULT ''NONE'' COMMENT ''BLOCK/WARN/NONE''', 'DO 0')
  FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sys_attachment_type' AND column_name='dup_policy');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @ddl = (SELECT IF(COUNT(*)=0, 'ALTER TABLE sys_attachment_type ADD COLUMN default_print TINYINT NOT NULL DEFAULT 1 COMMENT ''默认勾选打印''', 'DO 0')
  FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sys_attachment_type' AND column_name='default_print');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @ddl = (SELECT IF(COUNT(*)=0, 'ALTER TABLE sys_attachment_type ADD COLUMN print_module VARCHAR(16) NULL COMMENT ''ATLAS/PRINT_SPEC/WORK_SPEC/CUSTOMER''', 'DO 0')
  FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sys_attachment_type' AND column_name='print_module');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @ddl = (SELECT IF(COUNT(*)=0, 'ALTER TABLE sys_attachment_type ADD COLUMN print_position INT NULL COMMENT ''模块内位置''', 'DO 0')
  FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sys_attachment_type' AND column_name='print_position');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @ddl = (SELECT IF(COUNT(*)=0, 'ALTER TABLE sys_attachment_type ADD COLUMN legacy TINYINT NOT NULL DEFAULT 0 COMMENT ''历史类型''', 'DO 0')
  FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='sys_attachment_type' AND column_name='legacy');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- 2) 既有类型
UPDATE sys_attachment_type SET category_name=NULL, sub_type_name=NULL, group_no=1, required_level='REQUIRED',
  allow_multi=0, dup_policy='BLOCK', default_print=1, print_module='ATLAS', print_position=2, legacy=0
WHERE type_code='EXPLODED_VIEW';

UPDATE sys_attachment_type SET type_name='色版图', category_name=NULL, sub_type_name=NULL, group_no=7,
  required_level='REQUIRED', allow_multi=1, dup_policy='NONE', default_print=1,
  print_module='PRINT_SPEC', print_position=2, legacy=0
WHERE type_code='FILM_STYLE_IMAGE';

UPDATE sys_attachment_type SET category_name=NULL, sub_type_name=NULL, group_no=8, required_level='REQUIRED',
  allow_multi=0, dup_policy='NONE', default_print=1, print_module='WORK_SPEC', print_position=1, legacy=0
WHERE type_code='STRUCTURE_DRAWING';

UPDATE sys_attachment_type SET category_name=NULL, sub_type_name=NULL, group_no=9, required_level='REQUIRED',
  allow_multi=1, dup_policy='NONE', default_print=1, print_module='CUSTOMER', print_position=1, legacy=0
WHERE type_code='CUSTOMER_SOURCE_IMAGE';

UPDATE sys_attachment_type SET category_name=NULL, sub_type_name=NULL, group_no=NULL, required_level='OPTIONAL',
  allow_multi=1, dup_policy='NONE', default_print=0, print_module='ATLAS', print_position=18, legacy=0
WHERE type_code='CONFIRM_DRAWING';

UPDATE sys_attachment_type SET category_name='面板', sub_type_name='印刷主图', group_no=10, required_level='REQUIRED',
  allow_multi=0, dup_policy='BLOCK', default_print=1, print_module='PRINT_SPEC', print_position=1, legacy=0
WHERE type_code='PRINT_MAIN_PANEL';

UPDATE sys_attachment_type SET category_name='面板', sub_type_name='正视图', group_no=11, required_level='GROUP_ANY',
  allow_multi=0, dup_policy='BLOCK', default_print=1, print_module='ATLAS', print_position=3, legacy=0
WHERE type_code='FRONT_VIEW_PANEL';

UPDATE sys_attachment_type SET category_name='上线', sub_type_name='印刷主图', group_no=14, required_level='REQUIRED',
  allow_multi=0, dup_policy='BLOCK', default_print=1, print_module='PRINT_SPEC', print_position=1, legacy=0
WHERE type_code='PRINT_MAIN_UP_LINE';

UPDATE sys_attachment_type SET category_name='上线', sub_type_name='正视图', group_no=15, required_level='GROUP_ANY',
  allow_multi=0, dup_policy='BLOCK', default_print=1, print_module='ATLAS', print_position=6, legacy=0
WHERE type_code='FRONT_VIEW_UP_LINE';

UPDATE sys_attachment_type SET category_name='下线', sub_type_name='印刷主图', group_no=18, required_level='REQUIRED',
  allow_multi=0, dup_policy='BLOCK', default_print=1, print_module='PRINT_SPEC', print_position=1, legacy=0
WHERE type_code='PRINT_MAIN_DOWN_LINE';

UPDATE sys_attachment_type SET category_name='下线', sub_type_name='正视图', group_no=19, required_level='GROUP_ANY',
  allow_multi=0, dup_policy='BLOCK', default_print=1, print_module='ATLAS', print_position=9, legacy=0
WHERE type_code='FRONT_VIEW_DOWN_LINE';

-- 3) 新增类型（存在则跳过）
INSERT IGNORE INTO sys_attachment_type
  (parent_id, type_code, type_name, sort_order, is_active, hidden, deleted, create_by, create_time)
VALUES
(3,'PRODUCT_COLOR_IMAGE','产品彩图',120,1,0,0,'migration-482',NOW()),
(3,'REVERSE_VIEW_PANEL','反视图·面板',121,1,0,0,'migration-482',NOW()),
(3,'DESIGN_VIEW_PANEL','设计图·面板',122,1,0,0,'migration-482',NOW()),
(3,'REVERSE_VIEW_UP_LINE','反视图·上线',123,1,0,0,'migration-482',NOW()),
(3,'DESIGN_VIEW_UP_LINE','设计图·上线',124,1,0,0,'migration-482',NOW()),
(3,'REVERSE_VIEW_DOWN_LINE','反视图·下线',125,1,0,0,'migration-482',NOW()),
(3,'DESIGN_VIEW_DOWN_LINE','设计图·下线',126,1,0,0,'migration-482',NOW()),
(3,'DIE_DESIGN_FRONT_EDGE','刀模设计·正面刀锋图',127,1,0,0,'migration-482',NOW()),
(3,'DIE_DESIGN_FRONT_BACK','刀模设计·正面刀背图',128,1,0,0,'migration-482',NOW()),
(3,'DIE_DESIGN_REAR_EDGE','刀模设计·反面刀锋图',129,1,0,0,'migration-482',NOW()),
(3,'DIE_DESIGN_REAR_BACK','刀模设计·反面刀背图',130,1,0,0,'migration-482',NOW()),
(3,'DIE_DESIGN_FINISHED','刀模设计·刀模成品图',131,1,0,0,'migration-482',NOW()),
(3,'DIE_DESIGN_EMBOSS','刀模设计·压印效果图',132,1,0,0,'migration-482',NOW());

-- 4) 新增类型规则字段
UPDATE sys_attachment_type SET category_name=NULL, sub_type_name=NULL, group_no=2, required_level='REQUIRED',
  allow_multi=0, dup_policy='BLOCK', default_print=0, print_module='ATLAS', print_position=1, legacy=0
WHERE type_code='PRODUCT_COLOR_IMAGE';

UPDATE sys_attachment_type SET category_name='面板', sub_type_name='反视图', group_no=11, required_level='GROUP_ANY',
  allow_multi=0, dup_policy='BLOCK', default_print=1, print_module='ATLAS', print_position=4, legacy=0
WHERE type_code='REVERSE_VIEW_PANEL';
UPDATE sys_attachment_type SET category_name='面板', sub_type_name='设计图', group_no=11, required_level='GROUP_ANY',
  allow_multi=1, dup_policy='NONE', default_print=1, print_module='ATLAS', print_position=5, legacy=0
WHERE type_code='DESIGN_VIEW_PANEL';
UPDATE sys_attachment_type SET category_name='上线', sub_type_name='反视图', group_no=15, required_level='GROUP_ANY',
  allow_multi=0, dup_policy='BLOCK', default_print=1, print_module='ATLAS', print_position=7, legacy=0
WHERE type_code='REVERSE_VIEW_UP_LINE';
UPDATE sys_attachment_type SET category_name='上线', sub_type_name='设计图', group_no=15, required_level='GROUP_ANY',
  allow_multi=1, dup_policy='NONE', default_print=1, print_module='ATLAS', print_position=8, legacy=0
WHERE type_code='DESIGN_VIEW_UP_LINE';
UPDATE sys_attachment_type SET category_name='下线', sub_type_name='反视图', group_no=19, required_level='GROUP_ANY',
  allow_multi=0, dup_policy='BLOCK', default_print=1, print_module='ATLAS', print_position=10, legacy=0
WHERE type_code='REVERSE_VIEW_DOWN_LINE';
UPDATE sys_attachment_type SET category_name='下线', sub_type_name='设计图', group_no=19, required_level='GROUP_ANY',
  allow_multi=1, dup_policy='NONE', default_print=1, print_module='ATLAS', print_position=11, legacy=0
WHERE type_code='DESIGN_VIEW_DOWN_LINE';
UPDATE sys_attachment_type SET category_name='刀模设计', sub_type_name='正面刀锋图', group_no=3, required_level='GROUP_ANY',
  allow_multi=1, dup_policy='WARN', default_print=1, print_module='ATLAS', print_position=12, legacy=0
WHERE type_code='DIE_DESIGN_FRONT_EDGE';
UPDATE sys_attachment_type SET category_name='刀模设计', sub_type_name='正面刀背图', group_no=3, required_level='GROUP_ANY',
  allow_multi=1, dup_policy='WARN', default_print=1, print_module='ATLAS', print_position=13, legacy=0
WHERE type_code='DIE_DESIGN_FRONT_BACK';
UPDATE sys_attachment_type SET category_name='刀模设计', sub_type_name='反面刀锋图', group_no=3, required_level='GROUP_ANY',
  allow_multi=1, dup_policy='WARN', default_print=1, print_module='ATLAS', print_position=14, legacy=0
WHERE type_code='DIE_DESIGN_REAR_EDGE';
UPDATE sys_attachment_type SET category_name='刀模设计', sub_type_name='反面刀背图', group_no=3, required_level='GROUP_ANY',
  allow_multi=1, dup_policy='WARN', default_print=1, print_module='ATLAS', print_position=15, legacy=0
WHERE type_code='DIE_DESIGN_REAR_BACK';
UPDATE sys_attachment_type SET category_name='刀模设计', sub_type_name='刀模成品图', group_no=3, required_level='GROUP_ANY',
  allow_multi=1, dup_policy='WARN', default_print=1, print_module='ATLAS', print_position=16, legacy=0
WHERE type_code='DIE_DESIGN_FINISHED';
UPDATE sys_attachment_type SET category_name='刀模设计', sub_type_name='压印效果图', group_no=3, required_level='GROUP_ANY',
  allow_multi=1, dup_policy='WARN', default_print=1, print_module='ATLAS', print_position=17, legacy=0
WHERE type_code='DIE_DESIGN_EMBOSS';

-- 5) 旧类型标历史（不再新增）
UPDATE sys_attachment_type SET legacy=1
WHERE parent_id=3 AND deleted=0
  AND type_code NOT IN (
    'EXPLODED_VIEW','PRODUCT_COLOR_IMAGE','FILM_STYLE_IMAGE','STRUCTURE_DRAWING','CUSTOMER_SOURCE_IMAGE','CONFIRM_DRAWING',
    'PRINT_MAIN_PANEL','FRONT_VIEW_PANEL','REVERSE_VIEW_PANEL','DESIGN_VIEW_PANEL',
    'PRINT_MAIN_UP_LINE','FRONT_VIEW_UP_LINE','REVERSE_VIEW_UP_LINE','DESIGN_VIEW_UP_LINE',
    'PRINT_MAIN_DOWN_LINE','FRONT_VIEW_DOWN_LINE','REVERSE_VIEW_DOWN_LINE','DESIGN_VIEW_DOWN_LINE',
    'DIE_DESIGN_FRONT_EDGE','DIE_DESIGN_FRONT_BACK','DIE_DESIGN_REAR_EDGE','DIE_DESIGN_REAR_BACK','DIE_DESIGN_FINISHED','DIE_DESIGN_EMBOSS'
  );
