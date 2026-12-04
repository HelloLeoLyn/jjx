package com.jjx.engineering.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.util.*;

/** 将同一份已规划分组固化成数据迁移；不重新解析、不另算共享规则。 */
public class DieRegisterMigrationWriter {
    public String sql(DieRegisterPlanner.Plan plan,String sourceHash,int oldCount) throws Exception {
        if(plan.groups().isEmpty())throw new IllegalArgumentException("无有效组，不能生成清空迁移");
        String json=new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .writeValueAsString(Map.of("groups",plan.groups()));
        String hex=HexFormat.of().formatHex(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return """
-- dev-20261204-003 刀模数据重建；用户确认清旧刀模不新增备份。
-- 同一DieRegisterPlanner预演结果；错误组不导入，不猜主行，不取文件刀模编号。
-- 来源Excel SHA256：%s
-- 预演：%d组 / %d关联；原刀模必须恰好%d条；依赖必须全0。
-- 唯一入口db-migrate.sh；不TRUNCATE、不禁用外键、不启动服务。
SET @die003_payload=CONVERT(0x%s USING utf8mb4);
DELIMITER $$
DROP PROCEDURE IF EXISTS jjx_die_register_439$$
CREATE PROCEDURE jjx_die_register_439()
BEGIN
 DECLARE old_count INT DEFAULT 0;
 DECLARE blockers INT DEFAULT 0;
 DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;
 -- 每条依赖检查都是单表查询，不跨聚合JOIN。
 SELECT COUNT(*) INTO old_count FROM engineering_die;
 SELECT COUNT(*) INTO blockers FROM engineering_die_usage;
 IF blockers<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='刀模usage非0，禁止清空'; END IF;
 SELECT COUNT(*) INTO blockers FROM sys_attachment WHERE biz_type='engineering_die' OR category='DIE_DRAWING';
 IF blockers<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='刀模附件非0，禁止清空'; END IF;
 SELECT COUNT(*) INTO blockers FROM sys_attachment_ref WHERE source_type='engineering_die' OR document_type='DIE_DRAWING';
 IF blockers<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='刀模附件引用非0，禁止清空'; END IF;
 SELECT COUNT(*) INTO blockers FROM engineering_resource_product_rel WHERE resource_type='DIE';
 IF blockers<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='刀模关联非0，禁止重复重建'; END IF;
 SELECT COUNT(*) INTO blockers FROM engineering_resource_maintenance WHERE resource_type='DIE';
 IF blockers<>0 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='刀模维护履历非0，禁止清空'; END IF;
 IF old_count<>%d THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='旧刀模数量与授权前置不符，停止重建'; END IF;
 DROP TEMPORARY TABLE IF EXISTS tmp_die003_groups;
 CREATE TEMPORARY TABLE tmp_die003_groups (
   seq INT PRIMARY KEY, die_no VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
   detail VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
   quantity INT NULL, stock_in_date DATE NULL,
   location VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
   remark VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
   UNIQUE KEY(die_no)
 );
 INSERT INTO tmp_die003_groups
 SELECT seq,CONCAT('DM-',LPAD(seq,6,'0')),NULLIF(detail,''),quantity,stock_in_date,location,remark
 FROM JSON_TABLE(@die003_payload,'$.groups[*]' COLUMNS(
   seq FOR ORDINALITY,detail VARCHAR(500) PATH '$.detail',quantity INT PATH '$.main.quantity' NULL ON EMPTY,
   stock_in_date DATE PATH '$.main.date' NULL ON EMPTY,
   location VARCHAR(200) PATH '$.main.location' NULL ON EMPTY,remark VARCHAR(500) PATH '$.main.remark' NULL ON EMPTY
 )) t;
 DROP TEMPORARY TABLE IF EXISTS tmp_die003_models;
 CREATE TEMPORARY TABLE tmp_die003_models (
   seq INT NOT NULL,machine_model VARCHAR(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
   resource_id BIGINT NULL,product_id BIGINT NULL,PRIMARY KEY(machine_model),KEY(seq),KEY(resource_id)
 );
 INSERT INTO tmp_die003_models(seq,machine_model)
 SELECT seq,machine_model FROM JSON_TABLE(@die003_payload,'$.groups[*]' COLUMNS(
 seq FOR ORDINALITY,NESTED PATH '$.models[*]' COLUMNS(machine_model VARCHAR(50) PATH '$'))) t;
 SELECT COUNT(*) INTO blockers FROM tmp_die003_groups;
 IF blockers<>%d THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='规划组数不符'; END IF;
 SELECT COUNT(*) INTO blockers FROM tmp_die003_models;
 IF blockers<>%d THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='规划关联数不符'; END IF;
 START TRANSACTION;
 UPDATE engineering_die SET predecessor_id=NULL;
 DELETE FROM engineering_die;
 INSERT INTO engineering_die(die_no,die_name,detail,quantity,stock_in_date,location,remark,status,create_by)
 SELECT die_no,die_no,detail,quantity,stock_in_date,location,remark,
 IF(detail LIKE '%%报废%%','SCRAPPED','AVAILABLE'),'Codex' FROM tmp_die003_groups ORDER BY seq;
 -- 临时映射/业务表各有die_no或machine_model索引，类型与collation相同；每次仅两表。
 UPDATE tmp_die003_models m JOIN tmp_die003_groups g ON g.seq=m.seq SET m.resource_id=(SELECT die_id FROM engineering_die WHERE die_no=g.die_no);
 UPDATE tmp_die003_models m JOIN product p ON p.machine_model=m.machine_model SET m.product_id=p.product_id;
 INSERT INTO engineering_resource_product_rel(resource_type,resource_id,machine_model,product_id,is_active,create_by)
 SELECT 'DIE',resource_id,machine_model,product_id,1,'Codex' FROM tmp_die003_models;
 SELECT COUNT(*) INTO blockers FROM engineering_die;
 IF blockers<>%d THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='导入后刀模数不符，回滚'; END IF;
 SELECT COUNT(*) INTO blockers FROM engineering_resource_product_rel WHERE resource_type='DIE' AND is_active=1;
 IF blockers<>%d THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='导入后关联数不符，回滚'; END IF;
 COMMIT;
 SELECT old_count AS cleared,%d AS groups_imported,%d AS relations_imported;
 DROP TEMPORARY TABLE tmp_die003_models;
 DROP TEMPORARY TABLE tmp_die003_groups;
END$$
CALL jjx_die_register_439()$$
DROP PROCEDURE jjx_die_register_439$$
DELIMITER ;
SET @die003_payload=NULL;
""".formatted(sourceHash,plan.groups().size(),plan.relations(),oldCount,hex,oldCount,plan.groups().size(),plan.relations(),plan.groups().size(),plan.relations(),plan.groups().size(),plan.relations());
    }
}
