-- 菲林样式独立表（dev-20261201-001）
CREATE TABLE IF NOT EXISTS print_style (
  style_id BIGINT NOT NULL AUTO_INCREMENT,
  style_no VARCHAR(64) NOT NULL COMMENT '样式号',
  product_id BIGINT NULL COMMENT '所属产品（样式只属于产品）',
  artwork_id BIGINT NULL COMMENT '对应菲林图案（一样式一图案）',
  name VARCHAR(200) NOT NULL,
  print_side VARCHAR(10) NULL COMMENT '正印/反印',
  color_no VARCHAR(100) NULL COMMENT '颜色',
  ink_no VARCHAR(200) NULL COMMENT '油墨',
  finish VARCHAR(100) NULL COMMENT '覆膜/表面效果',
  mesh INT NULL COMMENT '推荐目数',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  revision INT NOT NULL DEFAULT 0,
  remark VARCHAR(500) NULL,
  create_by VARCHAR(64) NULL,
  create_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3),
  update_by VARCHAR(64) NULL,
  update_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (style_id),
  UNIQUE KEY uk_print_style_no (style_no),
  KEY idx_print_style_product (product_id),
  KEY idx_print_style_artwork (artwork_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菲林样式（只属于产品）';

-- 把现有 styles_json 抽成行（幂等：按样式号去重）
INSERT INTO print_style(style_no, artwork_id, name, ink_no, color_no, status, revision, create_by, create_time)
SELECT j.styleNo, v.artwork_id, j.name, j.inkNo, j.inkColor, 1, 0, 'migration', NOW(3)
FROM print_artwork_version v,
     JSON_TABLE(v.styles_json, '$[*]' COLUMNS (
        styleNo VARCHAR(64) PATH '$.styleNo',
        name VARCHAR(200) PATH '$.name',
        inkNo VARCHAR(200) PATH '$.inkNo',
        inkColor VARCHAR(100) PATH '$.inkColor')) j
WHERE v.styles_json IS NOT NULL AND JSON_VALID(v.styles_json)
  AND j.styleNo IS NOT NULL AND j.styleNo <> ''
ON DUPLICATE KEY UPDATE name=VALUES(name), ink_no=VALUES(ink_no), color_no=VALUES(color_no);

SELECT COUNT(*) styles FROM print_style;
