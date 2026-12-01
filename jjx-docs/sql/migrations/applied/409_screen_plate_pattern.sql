-- 网版多图案：网版-图案关系（任务码 dev-20261201-006）
-- 依据：sys_task dev-20261201-006 卡面；新表批准写入 scripts/model-baseline.json approvedNewTables。
-- 说明：关系只记「哪张网版覆盖哪些图案」，不记版位号（版位仍在 engineering_screen_plate.position）；
--       一张网版可挂多个图案，同一图案也可落在多张网版上（不同目数/印法）。
-- 回填：现有 v2 网版按 version_id 与 sources_json 里登记的版本，还原图案覆盖集合。

CREATE TABLE IF NOT EXISTS engineering_screen_plate_pattern (
  plate_id BIGINT NOT NULL COMMENT '网版ID（engineering_screen_plate.plate_id）',
  artwork_id BIGINT NOT NULL COMMENT '图案ID（print_artwork.artwork_id）',
  create_by VARCHAR(64) NULL COMMENT '创建人账号',
  create_time DATETIME(3) NULL COMMENT '创建时间',
  PRIMARY KEY (plate_id, artwork_id),
  KEY idx_screen_plate_pattern_artwork (artwork_id),
  CONSTRAINT fk_screen_plate_pattern_plate FOREIGN KEY (plate_id) REFERENCES engineering_screen_plate (plate_id),
  CONSTRAINT fk_screen_plate_pattern_artwork FOREIGN KEY (artwork_id) REFERENCES print_artwork (artwork_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='网版-图案（多图案覆盖，不带版位号）';

INSERT INTO engineering_screen_plate_pattern(plate_id, artwork_id, create_by, create_time)
SELECT p.plate_id, v.artwork_id, 'migration408', NOW(3)
FROM engineering_screen_plate p
JOIN print_artwork_version v ON v.version_id = p.version_id
WHERE p.v2_registered = 1
ON DUPLICATE KEY UPDATE artwork_id = VALUES(artwork_id);

INSERT INTO engineering_screen_plate_pattern(plate_id, artwork_id, create_by, create_time)
SELECT p.plate_id, v.artwork_id, 'migration408', NOW(3)
FROM engineering_screen_plate p
JOIN JSON_TABLE(p.sources_json, '$[*]' COLUMNS(versionId BIGINT PATH '$.versionId')) jt
JOIN print_artwork_version v ON v.version_id = jt.versionId
WHERE p.sources_json IS NOT NULL AND p.v2_registered = 1
ON DUPLICATE KEY UPDATE artwork_id = VALUES(artwork_id);

SELECT (SELECT COUNT(*) FROM engineering_screen_plate_pattern) AS plate_patterns;
