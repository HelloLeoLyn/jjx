-- dev-20261218-013：补历史自动建档产品漏写的 customer_name（数据订正）。
-- 根因：ProductDraftFactory.fromForm / ProductServiceImpl.ensureDraftProductWithSpec 自动建档只写 customer_id，
--       未写 customer_name；本迁移只按 customer_id 从客户档案回填名称。
-- 盘点（2026-12-18）：product.customer_id 非空且 customer_name 空/空白的仅 product_id=5
--       YL-001-MEOO（customer_id=17，客户档案=友隆）。
-- 范围：只更新 customer_id 非空且 customer_name 空/空白的行；不改编码、归属、状态；已有名称不覆盖。
-- 幂等：重复执行只命中仍为空名的行；正常执行后再次执行为 0 行。
-- risk: high（数据订正；执行前必须由用户手工做当前全库备份，agent 不得自行生成）
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SELECT 'before' AS phase, COUNT(*) AS missing_customer_name
FROM product p
JOIN sales_customer c ON c.customer_id = p.customer_id
WHERE p.customer_id IS NOT NULL
  AND (p.customer_name IS NULL OR TRIM(p.customer_name) = '')
  AND c.customer_name IS NOT NULL
  AND TRIM(c.customer_name) <> '';

UPDATE product p
JOIN sales_customer c ON c.customer_id = p.customer_id
SET p.customer_name = TRIM(c.customer_name)
WHERE p.customer_id IS NOT NULL
  AND (p.customer_name IS NULL OR TRIM(p.customer_name) = '')
  AND c.customer_name IS NOT NULL
  AND TRIM(c.customer_name) <> '';

SELECT 'after' AS phase, ROW_COUNT() AS backfilled_rows;

SELECT p.product_id, p.product_code, p.customer_id, p.customer_name, p.product_status
FROM product p
WHERE p.product_id = 5;
