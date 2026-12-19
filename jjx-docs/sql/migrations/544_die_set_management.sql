-- dev-20261219-007 刀模整套管理与分次归还。
-- 只写不执行：Owner手工备份（排除hr_employee）并授权后使用db-migrate.sh。
-- quantity始终为把数；历史模式保持NULL，历史借还不重写，不将旧数量推定为套数。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='engineering_die' AND column_name='management_mode'), 'ALTER TABLE engineering_die ADD COLUMN management_mode VARCHAR(12) NULL COMMENT ''SET整套/SINGLE单把；历史NULL待确认''', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='engineering_die' AND column_name='set_label'), 'ALTER TABLE engineering_die ADD COLUMN set_label VARCHAR(50) NULL COMMENT ''实体套装标识，如A套/B套''', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='engineering_die' AND column_name='members_json'), 'ALTER TABLE engineering_die ADD COLUMN members_json JSON NULL COMMENT ''套内清单：名称/把数/项目/图纸编号/状态；不强制逐把编号''', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='engineering_die_usage' AND column_name='management_mode'), 'ALTER TABLE engineering_die_usage ADD COLUMN management_mode VARCHAR(12) NULL COMMENT ''领用时管理方式快照，NULL为历史规则''', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @ddl = IF(NOT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='engineering_die_usage' AND column_name='set_label'), 'ALTER TABLE engineering_die_usage ADD COLUMN set_label VARCHAR(50) NULL COMMENT ''领用时套装标识快照''', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS engineering_die_return (
 return_id BIGINT NOT NULL AUTO_INCREMENT,
 usage_id BIGINT NOT NULL COMMENT '原领用记录',
 quantity INT NOT NULL COMMENT '本次实还把数，累计从本表派生',
 request_id VARCHAR(64) NOT NULL COMMENT '同一领用内幂等请求号',
 remark VARCHAR(500) NULL COMMENT '归还说明/缺件原因',
 operator VARCHAR(64) NOT NULL,
 return_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 PRIMARY KEY(return_id),
 UNIQUE KEY uk_die_return_request(usage_id,request_id),
 CONSTRAINT fk_die_return_usage FOREIGN KEY(usage_id) REFERENCES engineering_die_usage(usage_id),
 CONSTRAINT chk_die_return_quantity CHECK(quantity>0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='刀模分次归还事实，只追加；随刀模领用台账保留';
