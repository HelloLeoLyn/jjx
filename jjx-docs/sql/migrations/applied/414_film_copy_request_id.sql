-- 实体片关联出片申请（任务码 dev-20261202-003）
-- 设计缺口补充：film_copy 原设计未记 request_id，导致「申请 N 张、回来几张」无法核对。
ALTER TABLE film_copy
  ADD COLUMN request_id BIGINT NULL COMMENT '出片申请ID（biz_request）' AFTER film_id,
  ADD KEY idx_film_copy_request (request_id),
  ADD CONSTRAINT fk_film_copy_request FOREIGN KEY (request_id) REFERENCES biz_request (request_id);

SELECT (SELECT COUNT(*) FROM film_copy WHERE request_id IS NOT NULL) AS linked_copies;
