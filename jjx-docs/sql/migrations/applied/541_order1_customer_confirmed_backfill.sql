-- dev-20261217-020：回签后确认阶段补数据（仅 SO261217001 / order_id=1）。
-- 根因：dev-20261215-002（4b9039d2）删除回签后逐明细 customerConfirmed；确认记录停在 DECIDED，
--       OrderConfirmationQuery.history 只认 stage='CUSTOMER_CONFIRMED'，导致历史基准为空。
-- 范围：只向 sales_order_confirmation 追加新的 CUSTOMER_CONFIRMED 记录；旧行不更新（确认记录只增不改）；
--       只处理 order_id=1 且存在有效客户回签、最新记录为 DECIDED 且早于回签时间的明细；其他订单不补。
-- 证据：回签记录 # / 确认书版本 V / 附件 #，写入新记录 reason；create_by='sub-confirm-history'。
-- 幂等：已存在 CUSTOMER_CONFIRMED 的订单明细不再插入；重复执行插入 0 行。
-- 回滚（手工）：DELETE FROM sales_order_confirmation WHERE order_id=1 AND create_by='sub-confirm-history'
--   AND JSON_UNQUOTE(JSON_EXTRACT(record_json,'$.reason')) LIKE '%dev-20261217-020%';
-- risk: high（数据订正；执行前使用当日手工全库备份，仅追加 order_id=1 一条记录）
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SELECT 'before' AS phase,
       (SELECT COUNT(*) FROM sales_order_confirmation WHERE order_id=1 AND stage='CUSTOMER_CONFIRMED') AS customer_confirmed_rows;

INSERT INTO sales_order_confirmation (order_id,order_item_id,customer_id,product_id,stage,record_json,create_by)
SELECT src.order_id,src.order_item_id,src.customer_id,src.product_id,'CUSTOMER_CONFIRMED',
       JSON_SET(src.record_json,
                '$.stage','CUSTOMER_CONFIRMED',
                '$.reason',CONCAT('客户回签 #',r.id,'，确认书 V',r.document_version_no,'，附件 #',r.attachment_id,
                                  '；历史阶段补数据（任务码 dev-20261217-020）'),
                '$.operator','sub-confirm-history',
                '$.operatedAt',DATE_FORMAT(r.create_time,'%Y-%m-%dT%H:%i:%s.%f')),
       'sub-confirm-history'
FROM sales_order_confirmation src
JOIN sales_order o ON o.order_id=src.order_id AND o.deleted=0 AND o.order_status=6
JOIN sales_order_product p ON p.order_id=src.order_id AND p.id=src.order_item_id
JOIN sales_order_customer_receipt r ON r.order_id=src.order_id
JOIN sales_order_confirmation_document d ON d.id=r.document_id AND d.order_id=r.order_id
WHERE src.order_id=1
  AND src.id=(SELECT MAX(s2.id) FROM sales_order_confirmation s2 WHERE s2.order_id=src.order_id AND s2.order_item_id=src.order_item_id)
  AND src.stage='DECIDED'
  AND r.id=(SELECT MAX(r2.id) FROM sales_order_customer_receipt r2 WHERE r2.order_id=src.order_id)
  AND d.version_no=r.document_version_no
  AND d.sent_time IS NOT NULL
  AND r.document_id=(SELECT d2.id FROM sales_order_confirmation_document d2 WHERE d2.order_id=src.order_id AND d2.sent_time IS NOT NULL ORDER BY d2.version_no DESC,d2.id DESC LIMIT 1)
  AND src.create_time<=r.create_time
  AND NOT EXISTS (SELECT 1 FROM sales_order_confirmation c WHERE c.order_id=src.order_id AND c.order_item_id=src.order_item_id AND c.stage='CUSTOMER_CONFIRMED');

SELECT 'after' AS phase, ROW_COUNT() AS backfilled_rows;

SELECT id,order_item_id,stage,create_by,
       JSON_UNQUOTE(JSON_EXTRACT(record_json,'$.reason')) AS reason
FROM sales_order_confirmation
WHERE order_id=1
ORDER BY id;