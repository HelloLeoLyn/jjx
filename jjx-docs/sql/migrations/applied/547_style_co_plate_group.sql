-- 547_style_co_plate_group.sql
-- 任务码：dev-20261222-010
-- 目标：给色版行增加手工共版组字段；组内色版共享可用底片/网版，系统不比较图案、颜色、产品或版本。
-- 影响：仅 style 增加可空字段与索引；不修改既有色版图片、版本快照、底片或网版来源记录。
-- 幂等：是（列/索引按存在性处理）。
-- 回滚：删除索引 idx_style_co_plate_group 与 style.co_plate_group_id 列；不恢复任何底片/网版来源。
SET NAMES utf8mb4;

SET @ddl = IF(
  EXISTS(SELECT 1 FROM information_schema.columns
          WHERE table_schema=DATABASE() AND table_name='style' AND column_name='co_plate_group_id'),
  'SELECT 1',
  'ALTER TABLE style ADD COLUMN co_plate_group_id BIGINT NULL COMMENT ''手工共版组ID，组内色版共享底片/网版；空=未共版'' AFTER product_id'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl = IF(
  EXISTS(SELECT 1 FROM information_schema.statistics
          WHERE table_schema=DATABASE() AND table_name='style' AND index_name='idx_style_co_plate_group'),
  'SELECT 1',
  'ALTER TABLE style ADD INDEX idx_style_co_plate_group (co_plate_group_id)'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
