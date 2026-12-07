-- dev-20261207-021：变更需求明细表
-- 单头复用 biz_requirement（RQ- 号、会签、执行、关闭），本表只存"改了哪个对象"。
-- 一行只表达一个对象的变更；跨模块影响靠同一张单表达，不建行间依赖。
-- 备份口径：属表结构变更，执行前由 owner 手工做一次全库备份（jjx-docs/sql/backups/，只留最新一份）。

CREATE TABLE biz_requirement_item (
  item_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '明细ID',
  requirement_id BIGINT NOT NULL COMMENT '需求ID（biz_requirement）',
  module VARCHAR(20) NOT NULL COMMENT '模块: BOM/ROUTING/FILM/DRAWING/SPEC',
  action VARCHAR(20) NOT NULL COMMENT '动作: ADD/UPDATE/REMOVE',
  target_type VARCHAR(30) NULL COMMENT '对象类型: MATERIAL/PROCESS/STYLE/DRAWING/SPEC_ITEM',
  target_id BIGINT NULL COMMENT '对象ID（物料/工序/样式/附件等）',
  target_label VARCHAR(200) NULL COMMENT '对象显示名快照',
  field VARCHAR(50) NULL COMMENT '变更字段',
  new_value VARCHAR(500) NULL COMMENT '变更后内容',
  remark VARCHAR(500) NULL COMMENT '依据/备注',
  sort_order INT NOT NULL DEFAULT 0,
  create_by VARCHAR(64) NULL,
  create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (item_id),
  KEY idx_biz_requirement_item_req (requirement_id, sort_order),
  CONSTRAINT fk_biz_requirement_item_req FOREIGN KEY (requirement_id) REFERENCES biz_requirement (requirement_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='变更需求明细（一行一个对象）';
