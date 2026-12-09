-- 作业规范草稿改为版本行（任务 dev-20261210-003）。
-- 存量：product.work_spec_json 里的“未定版草稿”转成 product_work_spec_version(status=DRAFT) + SPEC_JSON 条目；
-- 之后工作态只读写版本行，旧列置空（已发布产品也置空，页面按最新 PUBLISHED 快照只读展示）。
-- 幂等：已存在 DRAFT/PENDING 行的产品不再建行；列置空后重复执行为空操作。

INSERT INTO product_work_spec_version (product_id, version_no, status, based_on_version_id, create_by, create_time)
SELECT p.product_id,
       CONCAT('V', (SELECT COUNT(*) FROM product_work_spec_version v
                     WHERE v.product_id = p.product_id AND v.deleted = 0 AND v.status <> 'DRAFT') + 1, '.0'),
       'DRAFT',
       CAST(JSON_UNQUOTE(JSON_EXTRACT(p.work_spec_json, '$.basedOnVersionId')) AS UNSIGNED),
       'migration-479', NOW()
  FROM product p
 WHERE p.work_spec_json IS NOT NULL
   AND JSON_VALID(p.work_spec_json)
   AND COALESCE(JSON_UNQUOTE(JSON_EXTRACT(p.work_spec_json, '$.draftManaged')), 'false') = 'true'
   AND JSON_EXTRACT(p.work_spec_json, '$.finalizedVersionId') IS NULL
   AND NOT EXISTS (SELECT 1 FROM product_work_spec_version v2
                    WHERE v2.product_id = p.product_id AND v2.deleted = 0 AND v2.status IN ('DRAFT','PENDING'));

INSERT INTO product_work_spec_item (spec_version_id, resource_type, snapshot_json, sort_order, create_by, create_time)
SELECT v.id, 'SPEC_JSON', p.work_spec_json, 0, 'migration-479', NOW()
  FROM product p
  JOIN product_work_spec_version v
    ON v.product_id = p.product_id AND v.status = 'DRAFT' AND v.create_by = 'migration-479' AND v.deleted = 0
 WHERE p.work_spec_json IS NOT NULL
   AND NOT EXISTS (SELECT 1 FROM product_work_spec_item i
                    WHERE i.spec_version_id = v.id AND i.resource_type = 'SPEC_JSON');

UPDATE product p
   SET p.work_spec_json = NULL
 WHERE p.work_spec_json IS NOT NULL
   AND EXISTS (SELECT 1 FROM product_work_spec_version v
                WHERE v.product_id = p.product_id AND v.deleted = 0
                  AND v.status IN ('DRAFT','PENDING','PUBLISHED'));
