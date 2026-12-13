-- dev-20261213-008：原卡504已被订单派发修复占用并执行，Owner同意顺延505。
-- 只写不执行：503尚未执行；Owner授权并手工备份后，先503再505。
-- 新表准入：需求生命周期/行、跨需求共享罐预占、需求与真实流水多对多分配。
-- 可用量复用007的InkLedgerQuery；本迁移不维护第二份油墨余额。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS ink_demand (
 demand_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,demand_no VARCHAR(40) NOT NULL,
 source_type VARCHAR(32) NOT NULL,source_id BIGINT NULL,source_no VARCHAR(100) NULL,
 nature VARCHAR(16) NOT NULL,status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
 request_id VARCHAR(64) NOT NULL,command_hash VARCHAR(64) NOT NULL,spec_version_id BIGINT NULL,
 remark VARCHAR(500) NULL,close_reason VARCHAR(300) NULL,
 create_by VARCHAR(64) NOT NULL,update_by VARCHAR(64) NOT NULL,create_time DATETIME(3) NOT NULL,update_time DATETIME(3) NOT NULL,
 UNIQUE KEY uk_ink_demand_no(demand_no),UNIQUE KEY uk_ink_demand_request(request_id),
 KEY idx_ink_demand_source(source_type,source_id,status),KEY idx_ink_demand_state(nature,status,create_time),
 CONSTRAINT chk_ink_demand_nature CHECK(nature IN ('CONSUME','REPLENISH')),
 CONSTRAINT chk_ink_demand_source CHECK(source_type IN ('PRODUCTION_ORDER','ENGINEERING_SAMPLE','MANUAL')),
 CONSTRAINT chk_ink_demand_state CHECK(status IN ('OPEN','PARTIAL','FULFILLED','COMPLETED','CLOSED'))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS ink_demand_line (
 line_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,demand_id BIGINT NOT NULL,color_no VARCHAR(100) NOT NULL,demand_grams DECIMAL(15,3) NOT NULL,
 UNIQUE KEY uk_ink_demand_color(demand_id,color_no),KEY idx_ink_demand_color(color_no),
 CONSTRAINT fk_ink_demand_line FOREIGN KEY(demand_id) REFERENCES ink_demand(demand_id),
 CONSTRAINT chk_ink_demand_grams CHECK(demand_grams>0)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS ink_demand_reservation (
 reservation_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,line_id BIGINT NOT NULL,batch_id BIGINT NOT NULL,
 grams DECIMAL(15,3) NOT NULL,used_grams DECIMAL(15,3) NOT NULL DEFAULT 0,status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
 request_id VARCHAR(64) NOT NULL,create_by VARCHAR(64) NOT NULL,create_time DATETIME(3) NOT NULL,
 release_time DATETIME(3) NULL,release_reason VARCHAR(300) NULL,
 UNIQUE KEY uk_ink_reservation_request(request_id),KEY idx_ink_reservation_batch(batch_id,status),KEY idx_ink_reservation_line(line_id,status),
 CONSTRAINT fk_ink_reservation_line FOREIGN KEY(line_id) REFERENCES ink_demand_line(line_id),
 CONSTRAINT fk_ink_reservation_batch FOREIGN KEY(batch_id) REFERENCES ink_batch(batch_id),
 CONSTRAINT chk_ink_reservation_grams CHECK(grams>0 AND used_grams>=0 AND used_grams<=grams),
 CONSTRAINT chk_ink_reservation_state CHECK(status IN ('ACTIVE','USED','RELEASED'))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS ink_demand_allocation (
 allocation_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,line_id BIGINT NOT NULL,batch_id BIGINT NOT NULL,ledger_id BIGINT NULL,
 grams DECIMAL(15,3) NOT NULL,status VARCHAR(16) NOT NULL,request_id VARCHAR(64) NOT NULL,
 create_by VARCHAR(64) NOT NULL,create_time DATETIME(3) NOT NULL,posted_time DATETIME(3) NULL,
 UNIQUE KEY uk_ink_allocation_request(request_id),KEY idx_ink_allocation_ledger(ledger_id),KEY idx_ink_allocation_line(line_id,status),KEY idx_ink_allocation_batch(batch_id,status),
 CONSTRAINT fk_ink_allocation_line FOREIGN KEY(line_id) REFERENCES ink_demand_line(line_id),
 CONSTRAINT fk_ink_allocation_batch FOREIGN KEY(batch_id) REFERENCES ink_batch(batch_id),
 CONSTRAINT fk_ink_allocation_ledger FOREIGN KEY(ledger_id) REFERENCES ink_ledger(ledger_id),
 CONSTRAINT chk_ink_allocation_grams CHECK(grams>0),CONSTRAINT chk_ink_allocation_state CHECK(status IN ('PLANNED','POSTED'))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
-- 菜单按path找既有油墨管理，不另建父菜单；可重跑。
INSERT INTO sys_menu(menu_name,parent_id,path,component,perms,icon,menu_type,visible,status,order_num,ancestors,create_by,create_time,remark)
SELECT '油墨需求',p.menu_id,'demand','views/ink/demand/index.vue','ink:view','Tickets','C','0','0',40,CONCAT('0,',p.menu_id),'Codex',NOW(),'dev-20261213-008'
FROM sys_menu p WHERE p.parent_id=0 AND TRIM(BOTH '/' FROM p.path)='ink'
AND NOT EXISTS(SELECT 1 FROM sys_menu c WHERE c.parent_id=p.menu_id AND c.path='demand');
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT r.role_id,c.menu_id FROM sys_role_menu r JOIN sys_menu c ON c.parent_id=r.menu_id AND c.path='demand'
WHERE EXISTS(SELECT 1 FROM sys_menu p WHERE p.menu_id=r.menu_id AND p.parent_id=0 AND TRIM(BOTH '/' FROM p.path)='ink')
AND NOT EXISTS(SELECT 1 FROM sys_role_menu x WHERE x.role_id=r.role_id AND x.menu_id=c.menu_id);
