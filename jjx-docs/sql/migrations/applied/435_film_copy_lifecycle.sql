-- dev-20261203-027：菲林片从申请开始逐张建档。
-- 编号：目标库ops.schema.version/applied及目录最大434，取435。
-- 保留已有片号与状态，不伪造历史内容快照/回片时间。迁移前由Owner手工备份。
SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='film_copy' AND COLUMN_NAME='received_time'),
 'SELECT ''received_time exists''','ALTER TABLE film_copy ADD COLUMN received_time DATETIME(3) NULL COMMENT ''实物回片确认时间；历史未知保留NULL''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl=IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='film_copy' AND COLUMN_NAME='content_snapshot'),
 'SELECT ''content_snapshot exists''','ALTER TABLE film_copy ADD COLUMN content_snapshot JSON NULL COMMENT ''申请时冻结的档案和样式；历史缺失保留NULL''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
ALTER TABLE film_copy MODIFY COLUMN status VARCHAR(24) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'AVAILABLE'
 COMMENT 'REQUESTED/AVAILABLE/REMAINING/EXHAUSTED/ARCHIVED/DESTROYED/CANCELLED';

-- 先拒绝无法按张补登的数据；临时表仅本连接存在，不新增正式基础表。
CREATE TEMPORARY TABLE film_lifecycle_guard(valid TINYINT CHECK(valid=1));
INSERT INTO film_lifecycle_guard SELECT IF(COUNT(*)=0,1,0) FROM biz_request
 WHERE biz_type='PRINT_FILM' AND status IN ('PENDING','PARTIAL')
 AND (quantity<1 OR quantity>5000 OR quantity<>FLOOR(quantity));
DROP TEMPORARY TABLE film_lifecycle_guard;

-- 离线兼容迁移：按申请剩余张数补片；旧实片不改，补登采用独立FC-MIG435号段，避免占用Redis正常号段。
-- 三源：biz_request主表、按request_id索引聚合film_copy、连接内序列。无历史快照则保持NULL。
SET SESSION cte_max_recursion_depth=5001;
INSERT INTO film_copy(copy_no,film_id,request_id,status,create_by,create_time)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<5000)
SELECT CONCAT('FC-MIG435-',r.request_id,'-',COALESCE(c.amount,0)+seq.n),r.biz_id,r.request_id,'REQUESTED','db-migrate',NOW(3)
 FROM biz_request r
 LEFT JOIN (SELECT request_id,COUNT(*) AS amount FROM film_copy WHERE request_id IS NOT NULL GROUP BY request_id) c ON c.request_id=r.request_id
 JOIN seq ON seq.n<=r.quantity-COALESCE(c.amount,0)
 WHERE r.biz_type='PRINT_FILM' AND r.status IN ('PENDING','PARTIAL');

-- 仅记录本次补登事实，不追写不存在的原申请/回片流水。
INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,after_status,description,operator,batch_request_id,result_snapshot)
SELECT 'FILM_COPY',c.copy_id,'LEGACY_REGISTER','REQUESTED','历史待回申请补登；原内容快照缺失，回片时需核对档案','db-migrate','migration435',
 JSON_OBJECT('requestId',c.request_id,'copyNo',c.copy_no,'snapshotMissing',TRUE)
 FROM film_copy c WHERE c.copy_no LIKE 'FC-MIG435-%'
 AND NOT EXISTS(SELECT 1 FROM engineering_resource_maintenance m WHERE m.resource_type='FILM_COPY' AND m.resource_id=c.copy_id AND m.action_type='LEGACY_REGISTER');
