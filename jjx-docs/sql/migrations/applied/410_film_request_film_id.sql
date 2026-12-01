-- 出片申请挂菲林号（任务码 dev-20261201-010）
-- 依据：sys_task dev-20261201-010 卡面（A 方案：可空 film_id，向前兼容按版本申请）。
-- 口径：film_id 非空 = 按菲林号（拼版）出片，回片生成的实体片写 print_film_id 并记录覆盖图案；
--       film_id 为空 = 维持现有按版本申请与回片，行为不变。

ALTER TABLE print_film_request
  ADD COLUMN film_id BIGINT NULL COMMENT '拼版菲林号ID（print_film）；非空=按菲林号出片，空=按版本出片' AFTER version_id,
  ADD KEY idx_print_film_request_film (film_id),
  ADD CONSTRAINT fk_print_film_request_film FOREIGN KEY (film_id) REFERENCES print_film (film_id);

SELECT (SELECT COUNT(*) FROM print_film_request WHERE film_id IS NOT NULL) AS film_requests;
