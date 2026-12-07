-- dev-20261207-003：产品唯一菲林主档 + 不可变版本；版本不复用原组合 parent_film_id。
-- 新增两表；旧 film/style/实体片/网版/路线快照一律保留原ID与内容。
-- 先手工备份，再经 db-migrate.sh 执行；本文件幂等，legacy_film_id 防止重复回填。
-- 多产品/无归属档案不猜产品；同产品多档案仅导入草稿，需人工选定发布版本。
-- 回退：回退应用后保留两表，不删历史；若已有新版本下游引用禁止回退到无版本代码。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS film_master (
 master_id BIGINT NOT NULL AUTO_INCREMENT,
 product_id BIGINT NOT NULL,
 revision INT NOT NULL DEFAULT 0,
 create_by VARCHAR(64) NULL,
 create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 update_by VARCHAR(64) NULL,
 update_time DATETIME(3) NULL,
 PRIMARY KEY(master_id),
 UNIQUE KEY uk_film_master_product(product_id),
 CONSTRAINT fk_film_master_product FOREIGN KEY(product_id) REFERENCES product(product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='每产品唯一菲林主档';

CREATE TABLE IF NOT EXISTS film_version (
 version_id BIGINT NOT NULL AUTO_INCREMENT,
 master_id BIGINT NOT NULL,
 version_no INT NOT NULL,
 status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
 content_snapshot JSON NOT NULL,
 revision INT NOT NULL DEFAULT 0,
 legacy_film_id BIGINT NULL COMMENT '一次性历史导入身份，不作为实时内容来源',
 active_master_id BIGINT GENERATED ALWAYS AS (CASE WHEN status='PUBLISHED' THEN master_id ELSE NULL END) STORED,
 create_by VARCHAR(64) NULL,
 create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 update_by VARCHAR(64) NULL,
 update_time DATETIME(3) NULL,
 published_by VARCHAR(64) NULL,
 published_time DATETIME(3) NULL,
 PRIMARY KEY(version_id),
 UNIQUE KEY uk_film_version_number(master_id,version_no),
 UNIQUE KEY uk_film_version_active(active_master_id),
 UNIQUE KEY uk_film_version_legacy(legacy_film_id),
 CONSTRAINT fk_film_version_master FOREIGN KEY(master_id) REFERENCES film_master(master_id),
 CONSTRAINT chk_film_version_status CHECK(status IN ('DRAFT','PUBLISHED','SUPERSEDED')),
 CONSTRAINT chk_film_version_number CHECK(version_no>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菲林版本内容快照（发布后不可变）';

-- 迁移读模型：离线归属报告，唯一产品归属才纳入；不修改旧表。
SELECT f.film_id,f.film_no,COUNT(r.style_id) AS styles,COUNT(DISTINCT s.product_id) AS products
FROM film f LEFT JOIN film_style_rel r ON r.film_id=f.film_id LEFT JOIN style s ON s.style_id=r.style_id
GROUP BY f.film_id,f.film_no
HAVING COUNT(r.style_id)=0 OR COUNT(s.product_id)<>COUNT(r.style_id) OR COUNT(DISTINCT s.product_id)<>1;

INSERT INTO film_master(product_id,create_by)
SELECT DISTINCT s.product_id,'migration455'
FROM film_style_rel r JOIN style s ON s.style_id=r.style_id
WHERE s.product_id IS NOT NULL
  AND EXISTS(SELECT 1 FROM product p WHERE p.product_id=s.product_id)
  AND NOT EXISTS(SELECT 1 FROM film_master m WHERE m.product_id=s.product_id)
  AND r.film_id IN (
    SELECT r2.film_id FROM film_style_rel r2 LEFT JOIN style s2 ON s2.style_id=r2.style_id
    GROUP BY r2.film_id HAVING COUNT(s2.product_id)=COUNT(*) AND COUNT(DISTINCT s2.product_id)=1
  );

-- 离线迁移聚合，豁免在线3表限制：所有旧样式字段冻结，不回写原表。
-- 仅单档案/启用样式/有效图片自动发布，多档案保留草稿，不选择“最新”。
INSERT INTO film_version(master_id,version_no,status,content_snapshot,legacy_film_id,create_by,published_by,published_time)
SELECT x.master_id,x.version_no,
 CASE WHEN x.eligible=1 AND x.film_count=1 THEN 'PUBLISHED' ELSE 'DRAFT' END,
 x.content_snapshot,x.film_id,'migration455',
 CASE WHEN x.eligible=1 AND x.film_count=1 THEN 'migration455' ELSE NULL END,
 CASE WHEN x.eligible=1 AND x.film_count=1 THEN CURRENT_TIMESTAMP(3) ELSE NULL END
FROM (
 SELECT m.master_id,f.film_id,
 ROW_NUMBER() OVER(PARTITION BY m.master_id ORDER BY f.film_id) AS version_no,
 COUNT(*) OVER(PARTITION BY m.master_id) AS film_count,
 CASE WHEN f.status='ACTIVE' AND MIN(s.status='ACTIVE')=1
  AND COUNT(*)<=100 AND MIN(s.name IS NOT NULL AND s.name<>'' AND s.color_no IS NOT NULL AND s.color_no<>'')=1
  AND MIN(a.id IS NOT NULL AND a.deleted=0 AND a.upload_state='BOUND'
      AND a.biz_type='film-style' AND a.biz_id=s.style_id AND a.file_type LIKE 'image/%')=1
  AND (f.design_file_id IS NULL OR MAX(d.id IS NOT NULL AND d.deleted=0 AND d.upload_state='BOUND'
      AND d.biz_type='print_film' AND d.biz_id=f.film_id)=1)
 THEN 1 ELSE 0 END AS eligible,
 JSON_OBJECT('schemaVersion',1,'productId',m.product_id,
 'sourceFilm',JSON_OBJECT('filmId',f.film_id,'filmNo',f.film_no,'filmName',f.name,
 'designFileId',f.design_file_id,'designSourceJson',f.design_source_json,'status',f.status,'revision',f.lock_version),
 'styles',JSON_ARRAYAGG(JSON_OBJECT('styleId',s.style_id,'styleNo',s.style_no,'name',s.name,
 'productId',s.product_id,'colorNo',s.color_no,'inkColor',COALESCE(s.color_no,''),
 'printSide',s.print_side,'finish',s.finish,'mesh',s.mesh,'imageFileId',s.image_file_id,'revision',s.lock_version))) AS content_snapshot
 FROM film f JOIN film_style_rel r ON r.film_id=f.film_id JOIN style s ON s.style_id=r.style_id
 JOIN film_master m ON m.product_id=s.product_id
 LEFT JOIN sys_attachment a ON a.id=s.image_file_id LEFT JOIN sys_attachment d ON d.id=f.design_file_id
 WHERE NOT EXISTS(SELECT 1 FROM film_style_rel r2 LEFT JOIN style s2 ON s2.style_id=r2.style_id
                  WHERE r2.film_id=f.film_id AND (s2.product_id IS NULL OR s2.product_id<>m.product_id))
 GROUP BY m.master_id,m.product_id,f.film_id
) x
WHERE NOT EXISTS(SELECT 1 FROM film_version v WHERE v.legacy_film_id=x.film_id)
  AND NOT EXISTS(SELECT 1 FROM film_version v WHERE v.master_id=x.master_id AND v.legacy_film_id IS NULL);

SELECT m.product_id,v.version_id,v.version_no,v.status,v.legacy_film_id
FROM film_master m JOIN film_version v ON v.master_id=m.master_id ORDER BY m.product_id,v.version_no;
