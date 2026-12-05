-- 452_die_machine_model_view.sql
-- 任务码：dev-20261205-005
-- 目的：只读视图，直接回答「这把刀模是哪个机种的」。
-- 背景：机种号不在 engineering_die，只存在 engineering_resource_product_rel.machine_model；
--       2026-12-04 该关联被清理脚本截断后，直接看刀模主表看不出机种，故提供只读视图便于排查。
-- 口径：只读视图，不落数据、不构成第二真源；写入仍只走 engineering_resource_product_rel。
-- 查询归属（CONVENTIONS §17 豁免）：视图不是业务读模型，供 DBA/排查直接查询；
--       驱动表 engineering_die 主键范围 + del_flag 过滤，关联表走 uk_resource_machine(resource_type,resource_id,machine_model)
--       的最左前缀（resource_type, resource_id），共 2 表，无函数/隐式转换。
CREATE OR REPLACE VIEW v_die_machine_model AS
SELECT d.die_id,
       d.die_no,
       d.die_name,
       d.status,
       d.quantity,
       d.location,
       r.machine_model,
       r.product_id,
       r.is_active,
       r.create_time AS relation_create_time
  FROM engineering_die d
  JOIN engineering_resource_product_rel r
    ON r.resource_type = 'DIE'
   AND r.resource_id = d.die_id
 WHERE d.del_flag = '0';
