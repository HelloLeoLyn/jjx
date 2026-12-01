-- 出片去版本：实体片与申请以菲林号为主体（任务码 dev-20261201-018）
-- 依据：用户已定模型——工程侧保留图案版本；工厂侧出片以菲林号为单位，
--       菲林号可含多图案、可跨产品；实体片不带 version_id，覆盖图案写 print_film_copy_pattern。
-- 三张表当前均为 0 行，无历史数据迁移。
-- 注：engineering_screen_plate 的复合外键 fk_screen_plate_copy 依赖 copy 的 (version_id, film_id) 唯一键，
--     不解除则无法删列；本步只把该外键降为单列（film_copy_id → copy.film_id），制版逻辑改造属第二步。

-- 1）制版侧：解除对 copy.version_id 的结构依赖
ALTER TABLE engineering_screen_plate DROP FOREIGN KEY fk_screen_plate_copy;
ALTER TABLE engineering_screen_plate ADD KEY idx_screen_plate_copy (film_copy_id);
ALTER TABLE engineering_screen_plate ADD CONSTRAINT fk_screen_plate_copy FOREIGN KEY (film_copy_id) REFERENCES print_film_copy (film_id);

-- 2）实体片：拆掉所有依赖 version_id 的外键与索引，再删列
ALTER TABLE print_film_copy DROP FOREIGN KEY fk_print_film_copy_request;
ALTER TABLE print_film_copy DROP FOREIGN KEY fk_print_film_copy_version;
ALTER TABLE print_film_copy DROP INDEX uk_print_film_copy_version;
ALTER TABLE print_film_copy DROP INDEX idx_print_film_copy_status;
ALTER TABLE print_film_copy DROP INDEX fk_print_film_copy_request;
ALTER TABLE print_film_copy DROP COLUMN version_id;
ALTER TABLE print_film_copy ADD KEY idx_print_film_copy_status (status);
ALTER TABLE print_film_copy ADD CONSTRAINT fk_print_film_copy_request FOREIGN KEY (film_request_id) REFERENCES print_film_request (request_id);

-- 3）出片申请：version_id 降级为历史兼容列（可空），film_id 升为出片主体（必填）
ALTER TABLE print_film_request MODIFY COLUMN version_id BIGINT NULL COMMENT '图案版本ID（历史兼容；按菲林号出片后不再写入）';
ALTER TABLE print_film_request MODIFY COLUMN film_id BIGINT NOT NULL COMMENT '拼版菲林号ID（print_film），出片主体';

SELECT (SELECT COUNT(*) FROM print_film_copy) AS copies,
       (SELECT COUNT(*) FROM print_film_request) AS requests;
