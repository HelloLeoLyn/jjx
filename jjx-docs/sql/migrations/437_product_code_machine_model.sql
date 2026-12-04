-- dev-20261204-002 产品编码带横线规则与机种号字段
-- 仅通过 db-migrate.sh，在用户授权且已手工备份后执行；不启停服务。
-- 预演：下方 -- BEGIN READ ONLY 至 WITH p AS (
 SELECT product_id,product_code,
 CASE WHEN REGEXP_LIKE(product_code,'^[A-Za-z]{1,3}-[0-9]{3,4}-[MSP][EWHO][OMP][OLCH]$','c') THEN product_code
 WHEN REGEXP_LIKE(product_code,'^[A-Za-z]{1,3}-?[0-9]{3,4}[MSP][EWHO][OMP][OLCH]$','c') THEN
 CONCAT(REGEXP_SUBSTR(product_code,'^[A-Za-z]+'),'-',REGEXP_SUBSTR(product_code,'[0-9]{3,4}'),'-',RIGHT(product_code,4)) ELSE NULL END AS new_code FROM product
), targets AS (
 SELECT 'BOM' AS kind,b.bom_id AS id,b.bom_code AS old_code,
 CASE WHEN p.new_code IS NULL THEN b.bom_code ELSE CONCAT('BOM-',p.new_code,'-V',IF(LEFT(b.bom_version,1)='V',SUBSTRING(b.bom_version,2),b.bom_version)) END AS new_code,
 b.bom_version AS version FROM engineering_bom b LEFT JOIN p ON p.product_id=b.product_id
 UNION ALL
 SELECT 'ROUTE',r.routing_id,r.routing_code,
 CASE WHEN p.new_code IS NULL THEN r.routing_code ELSE CONCAT('ROUTE-',p.new_code,'-V',IF(LEFT(r.routing_version,1)='V',SUBSTRING(r.routing_version,2),r.routing_version)) END,
 r.routing_version FROM engineering_routing r LEFT JOIN p ON p.product_id=r.product_id
 UNION ALL
 SELECT 'INST',i.instance_id,i.instance_code,
 CASE WHEN p.new_code IS NULL THEN i.instance_code ELSE CONCAT('INST-',p.new_code,SUBSTRING(i.instance_code,CHAR_LENGTH(p.product_code)+6)) END,''
 FROM product_instance i LEFT JOIN p ON p.product_id=i.product_id
)
SELECT *,COUNT(*) OVER(PARTITION BY kind,new_code,version) AS target_count,
 CHAR_LENGTH(new_code) AS target_length FROM targets ORDER BY kind,id;
-- END READ ONLY 可直接用 jjx_ro 执行。
-- 无法解析/撞号必须停止，不猜。DDL 隐式提交；DML 事务失败回滚，失败不得自动重试。
-- 离线迁移：仅临时映射与单个业务表两表 JOIN，映射主键/old_code 有索引。
-- 业务快照 JSON、历史导入原文、审计日志和库存流水不改；编码引用列仅精确替换。
-- BEGIN READ ONLY
WITH parsed AS (
 SELECT product_id, product_code, product_name,
 CASE
 WHEN REGEXP_LIKE(product_code, '^[A-Za-z]{1,3}-[0-9]{3,4}-[MSP][EWHO][OMP][OLCH]$', 'c') THEN product_code
 WHEN REGEXP_LIKE(product_code, '^[A-Za-z]{1,3}-?[0-9]{3,4}[MSP][EWHO][OMP][OLCH]$', 'c') THEN
 CONCAT(REGEXP_SUBSTR(product_code,'^[A-Za-z]+'),'-',REGEXP_SUBSTR(product_code,'[0-9]{3,4}'),'-',RIGHT(product_code,4))
 ELSE NULL END AS new_code FROM product
), planned AS (
 SELECT *, SUBSTRING_INDEX(new_code,'-',2) AS machine_model FROM parsed
)
SELECT *, COUNT(*) OVER (PARTITION BY new_code) AS code_count,
 COUNT(*) OVER (PARTITION BY machine_model) AS model_count FROM planned ORDER BY product_id;
SELECT b.bom_id,b.bom_code,b.bom_version,b.product_id FROM engineering_bom b WHERE b.product_id IS NOT NULL;
SELECT routing_id,routing_code,routing_version,product_id FROM engineering_routing;
SELECT instance_id,instance_code,product_id FROM product_instance;
WITH p AS (
 SELECT product_id,product_code,
 CASE WHEN REGEXP_LIKE(product_code,'^[A-Za-z]{1,3}-[0-9]{3,4}-[MSP][EWHO][OMP][OLCH]$','c') THEN product_code
 WHEN REGEXP_LIKE(product_code,'^[A-Za-z]{1,3}-?[0-9]{3,4}[MSP][EWHO][OMP][OLCH]$','c') THEN
 CONCAT(REGEXP_SUBSTR(product_code,'^[A-Za-z]+'),'-',REGEXP_SUBSTR(product_code,'[0-9]{3,4}'),'-',RIGHT(product_code,4)) ELSE NULL END AS new_code FROM product
), targets AS (
 SELECT 'BOM' AS kind,b.bom_id AS id,b.bom_code AS old_code,
 CASE WHEN p.new_code IS NULL THEN b.bom_code ELSE CONCAT('BOM-',p.new_code,'-V',IF(LEFT(b.bom_version,1)='V',SUBSTRING(b.bom_version,2),b.bom_version)) END AS new_code,
 b.bom_version AS version FROM engineering_bom b LEFT JOIN p ON p.product_id=b.product_id
 UNION ALL
 SELECT 'ROUTE',r.routing_id,r.routing_code,
 CASE WHEN p.new_code IS NULL THEN r.routing_code ELSE CONCAT('ROUTE-',p.new_code,'-V',IF(LEFT(r.routing_version,1)='V',SUBSTRING(r.routing_version,2),r.routing_version)) END,
 r.routing_version FROM engineering_routing r LEFT JOIN p ON p.product_id=r.product_id
 UNION ALL
 SELECT 'INST',i.instance_id,i.instance_code,
 CASE WHEN p.new_code IS NULL THEN i.instance_code ELSE CONCAT('INST-',p.new_code,SUBSTRING(i.instance_code,CHAR_LENGTH(p.product_code)+6)) END,''
 FROM product_instance i LEFT JOIN p ON p.product_id=i.product_id
)
SELECT *,COUNT(*) OVER(PARTITION BY kind,new_code,version) AS target_count,
 CHAR_LENGTH(new_code) AS target_length FROM targets ORDER BY kind,id;
-- END READ ONLY

DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_product_identity_437$$
CREATE PROCEDURE jjx_product_identity_437()
BEGIN
 DECLARE bad INT DEFAULT 0;
 DECLARE EXIT HANDLER FOR SQLEXCEPTION
 BEGIN
   ROLLBACK;
   RESIGNAL;
 END;
 DROP TEMPORARY TABLE IF EXISTS tmp_product_identity_437;
 CREATE TEMPORARY TABLE tmp_product_identity_437 (
   product_id BIGINT PRIMARY KEY,
   old_code VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
   new_code VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
   model VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
   KEY(old_code), KEY(new_code), KEY(model)
 );
 INSERT INTO tmp_product_identity_437(product_id,old_code,new_code)
 SELECT product_id,product_code,
 CASE
 WHEN REGEXP_LIKE(product_code,'^[A-Za-z]{1,3}-[0-9]{3,4}-[MSP][EWHO][OMP][OLCH]$','c') THEN product_code
 WHEN REGEXP_LIKE(product_code,'^[A-Za-z]{1,3}-?[0-9]{3,4}[MSP][EWHO][OMP][OLCH]$','c') THEN
 CONCAT(REGEXP_SUBSTR(product_code,'^[A-Za-z]+'),'-',REGEXP_SUBSTR(product_code,'[0-9]{3,4}'),'-',RIGHT(product_code,4))
 ELSE NULL END FROM product;
 UPDATE tmp_product_identity_437 SET model=SUBSTRING_INDEX(new_code,'-',2);
 SELECT product_id,old_code AS unparseable FROM tmp_product_identity_437 WHERE new_code IS NULL;
 SELECT COUNT(*) INTO bad FROM tmp_product_identity_437 WHERE new_code IS NULL;
 IF bad>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='无法解析的产品编码：已列出；停止迁移，机种号不猜'; END IF;
 SELECT model,GROUP_CONCAT(product_id) AS conflicting_products FROM tmp_product_identity_437 GROUP BY model HAVING COUNT(*)>1;
 SELECT COUNT(*) INTO bad FROM (SELECT model FROM tmp_product_identity_437 GROUP BY model HAVING COUNT(*)>1) c;
 IF bad>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='产品编码或机种号冲突，停止迁移'; END IF;

 -- 外键未强制的历史孤儿也可能占目标编码；不能遗漏或覆盖。
 -- 离线查询，豁免3表基线：UNION/标量子查询分支各为下游+主表两表，产品主键索引匹配，仅维护期执行。
 SELECT 'BOM' AS kind,b.bom_id AS id,b.product_id FROM engineering_bom b LEFT JOIN product p ON p.product_id=b.product_id WHERE b.product_id IS NOT NULL AND p.product_id IS NULL
 UNION ALL SELECT 'ROUTE',r.routing_id,r.product_id FROM engineering_routing r LEFT JOIN product p ON p.product_id=r.product_id WHERE r.product_id IS NOT NULL AND p.product_id IS NULL
 UNION ALL SELECT 'INST',i.instance_id,i.product_id FROM product_instance i LEFT JOIN product p ON p.product_id=i.product_id WHERE p.product_id IS NULL;
 SELECT (SELECT COUNT(*) FROM engineering_bom b LEFT JOIN product p ON p.product_id=b.product_id WHERE b.product_id IS NOT NULL AND p.product_id IS NULL)
 + (SELECT COUNT(*) FROM engineering_routing r LEFT JOIN product p ON p.product_id=r.product_id WHERE r.product_id IS NOT NULL AND p.product_id IS NULL)
 + (SELECT COUNT(*) FROM product_instance i LEFT JOIN product p ON p.product_id=i.product_id WHERE p.product_id IS NULL) INTO bad;
 IF bad>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='下游存在产品孤儿引用，停止迁移'; END IF;
 DROP TEMPORARY TABLE IF EXISTS tmp_embedded_identity_437;
 CREATE TEMPORARY TABLE tmp_embedded_identity_437 (
   kind VARCHAR(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
   id BIGINT NOT NULL,
   old_code VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
   new_code VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
   version VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
   PRIMARY KEY(kind,id), KEY(old_code), KEY(new_code)
 );
 INSERT INTO tmp_embedded_identity_437
 SELECT 'BOM',b.bom_id,b.bom_code,CONCAT('BOM-',p.new_code,'-V',IF(LEFT(b.bom_version,1)='V',SUBSTRING(b.bom_version,2),b.bom_version)),b.bom_version
 FROM engineering_bom b JOIN tmp_product_identity_437 p ON p.product_id=b.product_id;
 INSERT INTO tmp_embedded_identity_437
 SELECT 'ROUTE',r.routing_id,r.routing_code,CONCAT('ROUTE-',p.new_code,'-V',IF(LEFT(r.routing_version,1)='V',SUBSTRING(r.routing_version,2),r.routing_version)),r.routing_version
 FROM engineering_routing r JOIN tmp_product_identity_437 p ON p.product_id=r.product_id;
 -- 实例仅识别明确的 INST-{原编码}-后缀；未知格式列出并中止。
 SELECT i.instance_id,i.instance_code FROM product_instance i JOIN tmp_product_identity_437 p ON p.product_id=i.product_id
 WHERE LEFT(i.instance_code,CHAR_LENGTH(CONCAT('INST-',p.old_code,'-')))<>CONCAT('INST-',p.old_code,'-');
 SELECT COUNT(*) INTO bad FROM product_instance i JOIN tmp_product_identity_437 p ON p.product_id=i.product_id
 WHERE LEFT(i.instance_code,CHAR_LENGTH(CONCAT('INST-',p.old_code,'-')))<>CONCAT('INST-',p.old_code,'-');
 IF bad>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='无法解析实例编码，停止迁移'; END IF;
 INSERT INTO tmp_embedded_identity_437
 SELECT 'INST',i.instance_id,i.instance_code,CONCAT('INST-',p.new_code,SUBSTRING(i.instance_code,CHAR_LENGTH(p.old_code)+6)),''
 FROM product_instance i JOIN tmp_product_identity_437 p ON p.product_id=i.product_id;
 -- 补入无产品关联的编码，检查迁移目标与未迁移行的碰撞。
 INSERT INTO tmp_embedded_identity_437 SELECT 'BOM',bom_id,bom_code,bom_code,bom_version FROM engineering_bom WHERE product_id IS NULL;
 INSERT INTO tmp_embedded_identity_437 SELECT 'ROUTE',routing_id,routing_code,routing_code,routing_version FROM engineering_routing WHERE product_id IS NULL;
 SELECT kind,new_code,version,GROUP_CONCAT(id) AS conflicting_ids FROM tmp_embedded_identity_437 GROUP BY kind,new_code,version HAVING COUNT(*)>1;
 SELECT COUNT(*) INTO bad FROM (SELECT kind,new_code,version FROM tmp_embedded_identity_437 GROUP BY kind,new_code,version HAVING COUNT(*)>1) c;
 IF bad>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='BOM/路线/实例目标编码冲突，停止迁移'; END IF;
 SELECT kind,id,new_code FROM tmp_embedded_identity_437 WHERE CHAR_LENGTH(new_code)>50;
 SELECT COUNT(*) INTO bad FROM tmp_embedded_identity_437 WHERE CHAR_LENGTH(new_code)>50;
 IF bad>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='下游编码超过50字符，停止迁移'; END IF;
 -- 没有关联 ID 的工单编码无法唯一对应版本时，不做猜测。
 SELECT o.order_id,o.bom_code,o.routing_code FROM production_order o
 WHERE (o.bom_code IS NOT NULL AND o.bom_id IS NULL) OR (o.routing_code IS NOT NULL AND o.routing_id IS NULL);
 SELECT COUNT(*) INTO bad FROM production_order o
 WHERE (o.bom_code IS NOT NULL AND o.bom_id IS NULL) OR (o.routing_code IS NOT NULL AND o.routing_id IS NULL);
 IF bad>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='工单缺少BOM/路线关联ID，请先人工核实'; END IF;

 IF NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='product' AND column_name='machine_model') THEN
   ALTER TABLE product ADD COLUMN machine_model VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '机种号，由产品编码前两段派生' AFTER product_code;
 END IF;
 IF NOT EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='product' AND index_name='uk_machine_model') THEN
   ALTER TABLE product ADD UNIQUE INDEX uk_machine_model(machine_model);
 END IF;
 START TRANSACTION;
 UPDATE product p JOIN tmp_product_identity_437 m ON p.product_id=m.product_id SET p.product_code=m.new_code,p.machine_model=m.model;
 UPDATE engineering_bom b JOIN tmp_embedded_identity_437 m ON m.kind='BOM' AND m.id=b.bom_id SET b.bom_code=m.new_code;
 UPDATE engineering_routing r JOIN tmp_embedded_identity_437 m ON m.kind='ROUTE' AND m.id=r.routing_id SET r.routing_code=m.new_code;
 UPDATE product_instance i JOIN tmp_embedded_identity_437 m ON m.kind='INST' AND m.id=i.instance_id SET i.instance_code=m.new_code;
 UPDATE production_order o JOIN tmp_embedded_identity_437 m ON m.kind='BOM' AND m.id=o.bom_id SET o.bom_code=m.new_code;
 UPDATE production_order o JOIN tmp_embedded_identity_437 m ON m.kind='ROUTE' AND m.id=o.routing_id SET o.routing_code=m.new_code;
 UPDATE engineering_film t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE engineering_routing t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE production_order t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE quality_lot t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE quality_ncr t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE quality_scrap_order t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE sales_delivery_item t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE sales_inquiry t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE sales_order_product t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE sales_quotation_item t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE sales_return_item t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE sales_sample_order t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 UPDATE sys_attachment t JOIN tmp_product_identity_437 m ON t.customer_product_code=m.old_code SET t.customer_product_code=m.new_code;
 UPDATE sys_attachment_ref t JOIN tmp_product_identity_437 m ON t.product_code=m.old_code SET t.product_code=m.new_code;
 COMMIT;
 SELECT product_id,product_code,machine_model FROM product;
 SELECT bom_id,bom_code,bom_version FROM engineering_bom;
 SELECT routing_id,routing_code,routing_version FROM engineering_routing;
 SELECT instance_id,instance_code FROM product_instance;
 DROP TEMPORARY TABLE tmp_embedded_identity_437;
 DROP TEMPORARY TABLE tmp_product_identity_437;
END$$
CALL jjx_product_identity_437()$$
DROP PROCEDURE jjx_product_identity_437$$
DELIMITER ;
