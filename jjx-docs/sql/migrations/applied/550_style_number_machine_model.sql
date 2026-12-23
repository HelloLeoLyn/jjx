-- 任务码 dev-20261223-007：现有色版主数据统一改为「机种号-三位序号」。
-- 用户确认：已发布快照不可覆盖。本次只改 style 主数据与 PRINT_STYLE:<机种号> 持久序列；
-- 不改 film_version/film_copy/网版/路线/资源维护等历史或冻结快照中的 styleNo 文本，
-- 不删除/重建任何样式ID、底片ID、网版ID、路线ID，也不改版本号与行级生效指针。
-- 机种号为空的产品不猜测产品编码；首个缺失即中止改号。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

DROP PROCEDURE IF EXISTS tmp_style_renumber_guard;
DELIMITER //
CREATE PROCEDURE tmp_style_renumber_guard()
BEGIN
  IF EXISTS (
      SELECT 1
        FROM style s
        JOIN product p ON p.product_id = s.product_id
       WHERE p.machine_model IS NULL OR TRIM(p.machine_model) = ''
  ) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '存在机种号未填写的产品/色版，停止统一改号';
  END IF;
END//
DELIMITER ;
CALL tmp_style_renumber_guard();
DROP PROCEDURE tmp_style_renumber_guard;

DROP TEMPORARY TABLE IF EXISTS tmp_style_number_map;
CREATE TEMPORARY TABLE tmp_style_number_map (
  style_id BIGINT NOT NULL PRIMARY KEY,
  old_style_no VARCHAR(64) NOT NULL,
  new_style_no VARCHAR(64) NOT NULL
);

INSERT INTO tmp_style_number_map(style_id, old_style_no, new_style_no)
SELECT style_id, old_style_no,
       CONCAT(machine_model, '-',
              CASE WHEN seq < 1000 THEN LPAD(seq, 3, '0') ELSE CAST(seq AS CHAR) END)
  FROM (
        SELECT s.style_id,
               s.style_no AS old_style_no,
               TRIM(p.machine_model) AS machine_model,
               ROW_NUMBER() OVER (PARTITION BY TRIM(p.machine_model) ORDER BY s.style_id) AS seq
          FROM style s
          JOIN product p ON p.product_id = s.product_id
       ) ranked;

UPDATE style s
  JOIN tmp_style_number_map m ON m.style_id = s.style_id
   SET s.style_no = m.new_style_no;

-- 新序列按机种累计，后续新增从既有最大号继续；作废/删除不复用已记账的序列值。
INSERT INTO sys_number_sequence(sequence_key, period_key, current_value, create_time, update_time)
SELECT CONCAT('PRINT_STYLE:', counts.machine_model), '', counts.seq_value, NOW(), NOW()
  FROM (
        SELECT TRIM(p.machine_model) AS machine_model, COUNT(*) AS seq_value
          FROM style s
          JOIN product p ON p.product_id = s.product_id
         WHERE p.machine_model IS NOT NULL AND TRIM(p.machine_model) <> ''
         GROUP BY TRIM(p.machine_model)
       ) counts
ON DUPLICATE KEY UPDATE current_value = GREATEST(current_value, VALUES(current_value)), update_time = NOW();

DROP TEMPORARY TABLE IF EXISTS tmp_style_number_map;
