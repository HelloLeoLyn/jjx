-- dev-20261216-006：油墨等重量物料单位码定为 G（显示克），替换旧 Grammage。
-- 编号说明：ops.schema.applied 最大号 523、migrations 目录最大号 523，本迁移顺延取 524；
--           执行前按 scripts/db-migrate.sh --status 复核。
-- 口径：
--   ① 仅订正 sys_dict unit 的克单位：item_value='Grammage' 改为 'G'，label 保持/补为 '克'，
--     不新增第二个可用单位；若目标库已存在可用 G，则把旧 Grammage 行逻辑停用，避免重复。
--   ② 不改其它单位、不改业务表/字段、不动库存流水；G/g/克/Grammage 别名由代码 UnitCodes 兼容。
-- 幂等：UPDATE 以旧值/目标存在性守卫，INSERT 以不存在可用 G 为守卫，可重复执行。
-- 回查：unit/G 恰好 1 条且 label=克；unit/Grammage 可用行 0 条。
-- risk: low（仅 sys_dict_item 字典单行订正/补建，不涉及表结构）
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @has_g := (
  SELECT COUNT(1) FROM sys_dict_item
   WHERE dict_code = 'unit' AND tenant_id = 1 AND item_value = 'G' AND deleted = 0
);

UPDATE sys_dict_item
   SET item_value = 'G', label = '克', update_time = NOW()
 WHERE dict_code = 'unit' AND tenant_id = 1 AND item_value = 'Grammage' AND deleted = 0
   AND @has_g = 0;

UPDATE sys_dict_item
   SET is_active = 0, deleted = 1, update_time = NOW()
 WHERE dict_code = 'unit' AND tenant_id = 1 AND item_value = 'Grammage' AND deleted = 0
   AND @has_g > 0;

INSERT INTO sys_dict_item (dict_code, item_key, item_value, label, sort_order, is_active, deleted, tenant_id)
SELECT 'unit', 'master_G', 'G', '克', 3, 1, 0, 1 FROM DUAL
 WHERE NOT EXISTS (
   SELECT 1 FROM sys_dict_item
    WHERE dict_code = 'unit' AND tenant_id = 1 AND item_value = 'G' AND deleted = 0
 );
