-- 489 工程技术资料类型改三级树（任务码 dev-20261211-019）
-- 结构：ENGINEERING_DOC 下新增 4 个二级分组（面板/上线/下线/刀模设计），把对应 18 个叶子挂到分组；
--       其余 7 个叶子（ENG_STR/ENG_EXP/ENG_PC/ENG_PLATE/ENG_DIE/ENG_FLM/ENG_CFM）保持二级不动。
-- 叶子仅改 parent_id 与组内 sort_order（1..n），type_code/type_name/required_level/group_no/hidden 不变。
-- 幂等：分组按 type_code 判重；来源按 (type_id,source_code) 判重；叶子 UPDATE 重复执行结果一致。

-- 1) 4 个二级分组（hidden=0、is_active=1；sort_order 20/40/60/70）
INSERT INTO sys_attachment_type
    (parent_id, type_code, type_name, required_level, allow_multi, dup_policy, default_print,
     sort_order, is_active, hidden, legacy, deleted, tenant_id, create_by, update_by, create_time, update_time)
SELECT p.type_id, 'ENG_PNL', '面板', 'OPTIONAL', 0, 'NONE', 1, 20, 1, 0, 0, 0, p.tenant_id,
       'migration-489', 'migration-489', NOW(), NOW()
FROM sys_attachment_type p
WHERE p.type_code='ENGINEERING_DOC' AND p.deleted=0
  AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_PNL');

INSERT INTO sys_attachment_type
    (parent_id, type_code, type_name, required_level, allow_multi, dup_policy, default_print,
     sort_order, is_active, hidden, legacy, deleted, tenant_id, create_by, update_by, create_time, update_time)
SELECT p.type_id, 'ENG_UPR', '上线', 'OPTIONAL', 0, 'NONE', 1, 40, 1, 0, 0, 0, p.tenant_id,
       'migration-489', 'migration-489', NOW(), NOW()
FROM sys_attachment_type p
WHERE p.type_code='ENGINEERING_DOC' AND p.deleted=0
  AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_UPR');

INSERT INTO sys_attachment_type
    (parent_id, type_code, type_name, required_level, allow_multi, dup_policy, default_print,
     sort_order, is_active, hidden, legacy, deleted, tenant_id, create_by, update_by, create_time, update_time)
SELECT p.type_id, 'ENG_LWR', '下线', 'OPTIONAL', 0, 'NONE', 1, 60, 1, 0, 0, 0, p.tenant_id,
       'migration-489', 'migration-489', NOW(), NOW()
FROM sys_attachment_type p
WHERE p.type_code='ENGINEERING_DOC' AND p.deleted=0
  AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_LWR');

INSERT INTO sys_attachment_type
    (parent_id, type_code, type_name, required_level, allow_multi, dup_policy, default_print,
     sort_order, is_active, hidden, legacy, deleted, tenant_id, create_by, update_by, create_time, update_time)
SELECT p.type_id, 'ENG_DD', '刀模设计', 'OPTIONAL', 0, 'NONE', 1, 70, 1, 0, 0, 0, p.tenant_id,
       'migration-489', 'migration-489', NOW(), NOW()
FROM sys_attachment_type p
WHERE p.type_code='ENGINEERING_DOC' AND p.deleted=0
  AND NOT EXISTS (SELECT 1 FROM sys_attachment_type x WHERE x.type_code='ENG_DD');

-- 2) 分组来源行：作业规范 + 产品（参考 454 的写法，按 (type_id,source_code) 幂等）
INSERT INTO sys_attachment_type_source (type_id, source_code, create_time)
SELECT t.type_id, s.source_code, NOW()
FROM sys_attachment_type t
JOIN (SELECT 'work_spec' AS source_code UNION ALL SELECT 'product') s
WHERE t.type_code IN ('ENG_PNL','ENG_UPR','ENG_LWR','ENG_DD') AND t.deleted=0
  AND NOT EXISTS (
      SELECT 1 FROM sys_attachment_type_source existing
      WHERE existing.type_id=t.type_id AND existing.source_code=s.source_code
  );

-- 3) 叶子挂到分组，并按组内顺序重排（FIELD 返回 1..n）
UPDATE sys_attachment_type t
JOIN sys_attachment_type g ON g.type_code='ENG_PNL' AND g.deleted=0
SET t.parent_id=g.type_id,
    t.sort_order=FIELD(t.type_code,'ENG_PNL_PM','ENG_PNL_FV','ENG_PNL_RV','ENG_PNL_DV')
WHERE t.type_code IN ('ENG_PNL_PM','ENG_PNL_FV','ENG_PNL_RV','ENG_PNL_DV') AND t.deleted=0;

UPDATE sys_attachment_type t
JOIN sys_attachment_type g ON g.type_code='ENG_UPR' AND g.deleted=0
SET t.parent_id=g.type_id,
    t.sort_order=FIELD(t.type_code,'ENG_UPR_PM','ENG_UPR_FV','ENG_UPR_RV','ENG_UPR_DV')
WHERE t.type_code IN ('ENG_UPR_PM','ENG_UPR_FV','ENG_UPR_RV','ENG_UPR_DV') AND t.deleted=0;

UPDATE sys_attachment_type t
JOIN sys_attachment_type g ON g.type_code='ENG_LWR' AND g.deleted=0
SET t.parent_id=g.type_id,
    t.sort_order=FIELD(t.type_code,'ENG_LWR_PM','ENG_LWR_FV','ENG_LWR_RV','ENG_LWR_DV')
WHERE t.type_code IN ('ENG_LWR_PM','ENG_LWR_FV','ENG_LWR_RV','ENG_LWR_DV') AND t.deleted=0;

UPDATE sys_attachment_type t
JOIN sys_attachment_type g ON g.type_code='ENG_DD' AND g.deleted=0
SET t.parent_id=g.type_id,
    t.sort_order=FIELD(t.type_code,'ENG_DD_FE','ENG_DD_FB','ENG_DD_RE','ENG_DD_RB','ENG_DD_FIN','ENG_DD_EMB')
WHERE t.type_code IN ('ENG_DD_FE','ENG_DD_FB','ENG_DD_RE','ENG_DD_RB','ENG_DD_FIN','ENG_DD_EMB') AND t.deleted=0;
