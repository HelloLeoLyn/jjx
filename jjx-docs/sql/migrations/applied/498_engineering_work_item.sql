-- 498_engineering_work_item.sql
-- dev-20261213-002（2026-12-13）：工程工作项——规范准备（产品级）与工程出图（订单明细级）
--   ① 新建 engineering_work_item / engineering_work_item_demand，替换 sales_order_drawing_task；
--   ② 旧出图任务数据按 DRAWING 迁入，需求行保留原订单明细事实；迁移数量核对通过后才删旧表；
--   ③ 菜单 472/473/474 保留 menu_id 与 sys_role_menu 授权，改为工程任务/工程任务查看·处理·管理权限。
-- risk: medium（新增两表 + 旧表数据迁移后删除；菜单按 menu_id 原地改；不写业务表）
--
-- 设计口径：
--   - 任务是需求/派工层，规范版本仍是唯一交付物；不在任务行复制规范内容或新增订单齐套字段；
--   - SPEC_PREP 任务主体是产品，DRAWING 任务主体是订单明细；
--   - active_key 生成列 + 唯一键：同产品只允许一条待处理 SPEC_PREP，同明细只允许一条待处理 DRAWING；
--   - 状态流转只改本行，旧任务保留；需求关闭写 reassess_result/close_reason，不覆盖历史。
--
-- 回滚（仅当权限/数据迁移导致不可用，且未产生新业务数据时）：
--   旧表无法从新表完整还原 reopen_from/legacy 关联；须使用执行前全库备份恢复，
--   或按 dbo 备份中的 sales_order_drawing_task 重建后删除两新表与菜单改动。
--   菜单回滚：472 name/path/component/perms 还原出图任务；473/474 perms 还原
--   sales:order:confirmation:drawing:edit / :manage。

SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS engineering_work_item (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  item_type VARCHAR(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SPEC_PREP/DRAWING',
  status VARCHAR(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'PENDING/DONE/INVALID',
  product_id BIGINT NOT NULL,
  order_id BIGINT NULL COMMENT 'DRAWING 必填；SPEC_PREP 取首个需求订单，完整需求见 demand',
  order_item_id BIGINT NULL COMMENT 'DRAWING 必填；SPEC_PREP 为空',
  group_key VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT '工程组：CAT:<类别ID>/PROC:<工序编码>/ENGINEERING',
  assignee_id BIGINT NULL,
  assignee_name VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  assigned_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  assigned_time DATETIME NULL,
  priority VARCHAR(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'NORMAL',
  expect_date DATE NULL,
  spec_version_id BIGINT NULL COMMENT 'DRAWING 派发时绑定的已发布规范版本；SPEC_PREP 为空',
  confirmation_record_id BIGINT NULL COMMENT 'DRAWING 派发依据的确认事实版本',
  basis_hash CHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  customer_version VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  change_description VARCHAR(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  history_record_id BIGINT NULL,
  attachment_id BIGINT NULL COMMENT 'DRAWING 完成时冻结的工厂确认图附件',
  urge_count INT NOT NULL DEFAULT 0,
  last_urge_time DATETIME NULL,
  retry_count INT NOT NULL DEFAULT 0 COMMENT '规范发布后复评重试次数',
  last_error VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  last_retry_time DATETIME NULL,
  close_reason VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  reopen_from_id BIGINT NULL COMMENT '重开来源任务；旧任务保留',
  complete_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  complete_time DATETIME NULL,
  create_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  update_time DATETIME(3) NULL,
  legacy_task_id BIGINT NULL COMMENT '迁移前 sales_order_drawing_task.task_id，仅审计',
  active_key VARCHAR(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
    GENERATED ALWAYS AS (
      CASE WHEN status IN ('PENDING') THEN
        CASE WHEN item_type='SPEC_PREP' THEN CONCAT('SPEC_PREP:',product_id)
             ELSE CONCAT('DRAWING:',order_item_id) END
      END
    ) STORED COMMENT '未完成唯一键：同产品一条 SPEC_PREP，同明细一条 DRAWING',
  UNIQUE KEY uk_work_item_active (active_key),
  KEY idx_work_item_status (status, expect_date),
  KEY idx_work_item_product (product_id, item_type, id),
  KEY idx_work_item_item (order_item_id, id),
  KEY idx_work_item_assignee (assignee_id, status),
  CONSTRAINT chk_work_item_type CHECK (item_type IN ('SPEC_PREP','DRAWING')),
  CONSTRAINT chk_work_item_status CHECK (status IN ('PENDING','DONE','INVALID'))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
  COMMENT='工程工作项（规范准备产品级/工程出图明细级；任务只做需求派工，规范版本是唯一交付物）';

CREATE TABLE IF NOT EXISTS engineering_work_item_demand (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  work_item_id BIGINT NOT NULL,
  order_id BIGINT NOT NULL,
  order_item_id BIGINT NOT NULL,
  confirmation_record_id BIGINT NULL,
  spec_version_id BIGINT NULL,
  basis_hash CHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  customer_version VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  change_description VARCHAR(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  expect_date DATE NULL,
  status VARCHAR(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/CLOSED',
  reassess_result VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL COMMENT 'WAITING/READY/DRAWING/DONE/ORDER_CANCELLED/CONFIRMATION_CHANGED/BASIS_CHANGED',
  close_reason VARCHAR(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  create_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NULL,
  update_time DATETIME(3) NULL,
  UNIQUE KEY uk_demand_item (work_item_id, order_item_id),
  KEY idx_demand_item (order_item_id, status),
  KEY idx_demand_order (order_id, status),
  CONSTRAINT chk_demand_status CHECK (status IN ('PENDING','CLOSED'))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci
  COMMENT='工程任务需求：订单明细对任务的诉求与复评结果，关闭保留历史';

-- 1) 旧出图任务迁为 DRAWING；数量核对通过后才删旧表。
DROP PROCEDURE IF EXISTS migrate_drawing_task_498;
DELIMITER //
CREATE PROCEDURE migrate_drawing_task_498()
BEGIN
  DECLARE old_count INT DEFAULT 0;
  DECLARE new_count INT DEFAULT 0;
  SELECT COUNT(*) INTO old_count FROM sales_order_drawing_task;

  INSERT INTO engineering_work_item
    (item_type,status,product_id,order_id,order_item_id,group_key,assignee_id,assignee_name,priority,
     expect_date,spec_version_id,confirmation_record_id,basis_hash,customer_version,change_description,
     history_record_id,attachment_id,urge_count,last_urge_time,close_reason,reopen_from_id,complete_by,
     complete_time,create_by,create_time,legacy_task_id)
  SELECT 'DRAWING',
         CASE status WHEN 'PENDING' THEN 'PENDING' WHEN 'DONE' THEN 'DONE' ELSE 'INVALID' END,
         product_id,order_id,order_item_id,NULL,NULL,NULL,'NORMAL',expect_date,spec_version_id,
         confirmation_record_id,basis_hash,customer_version,change_description,history_record_id,
         attachment_id,urge_count,last_urge_time,close_reason,NULL,complete_by,complete_time,
         create_by,create_time,task_id
  FROM sales_order_drawing_task;

  INSERT INTO engineering_work_item_demand
    (work_item_id,order_id,order_item_id,confirmation_record_id,spec_version_id,basis_hash,customer_version,
     change_description,expect_date,status,reassess_result,close_reason,create_by,create_time)
  SELECT w.id,t.order_id,t.order_item_id,t.confirmation_record_id,t.spec_version_id,t.basis_hash,
         t.customer_version,t.change_description,t.expect_date,
         CASE WHEN t.status='PENDING' THEN 'PENDING' ELSE 'CLOSED' END,
         CASE WHEN t.status='DONE' THEN 'DONE' ELSE 'LEGACY' END,
         t.close_reason,t.create_by,t.create_time
  FROM sales_order_drawing_task t
  JOIN engineering_work_item w ON w.legacy_task_id=t.task_id;

  SELECT COUNT(*) INTO new_count FROM engineering_work_item WHERE legacy_task_id IS NOT NULL;
  IF new_count <> old_count THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='工程任务迁移数量不一致，禁止删除旧表';
  END IF;
  DROP TABLE sales_order_drawing_task;
END//
DELIMITER ;
CALL migrate_drawing_task_498();
DROP PROCEDURE migrate_drawing_task_498;

-- 2) 菜单原地改名改权限，menu_id 不变，sys_role_menu 授权保留。
UPDATE sys_menu
SET menu_name='工程任务', path='work-item', component='views/engineering/work-item/index.vue',
    perms='engineering:work-item:view', update_by='lead', update_time=NOW()
WHERE menu_id=472;

UPDATE sys_menu
SET menu_name='处理工程任务', perms='engineering:work-item:edit', update_by='lead', update_time=NOW()
WHERE menu_id=473;

UPDATE sys_menu
SET menu_name='管理工程任务', perms='engineering:work-item:manage', update_by='lead', update_time=NOW()
WHERE menu_id=474;
