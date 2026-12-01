-- 菲林样式独立表 print_style，并把 print_artwork_version.styles_json 现存样式迁入（dev-20261201-004）
-- 前置：用户手工全库备份 jjx-docs/sql/backups/jjx_erp_db_backup_20261201-1538.sql。
-- 可重复执行：表用 IF NOT EXISTS，迁入按 style_no 唯一键幂等（ON DUPLICATE KEY UPDATE）。
CREATE TABLE IF NOT EXISTS print_style (
  style_id BIGINT NOT NULL AUTO_INCREMENT,
  style_no VARCHAR(64) NOT NULL COMMENT '样式号，全局唯一',
  version_id BIGINT NOT NULL COMMENT '所属图案版本',
  artwork_id BIGINT NOT NULL COMMENT '所属图案',
  product_id BIGINT NULL COMMENT '所属产品；图案只挂一个产品时回填，其余留空',
  name VARCHAR(200) NOT NULL COMMENT '样式名称',
  print_side VARCHAR(10) NULL COMMENT '正印/反印',
  color_no VARCHAR(100) NULL COMMENT '油墨色号',
  ink_no VARCHAR(300) NULL COMMENT '默认油墨（文字快照，不随物料改名重算）',
  ink_material_id BIGINT NULL COMMENT '默认油墨物料',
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
  KEY idx_print_style_version (version_id),
  KEY idx_print_style_artwork (artwork_id),
  KEY idx_print_style_product (product_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='菲林样式（按图案版本独立存储）';

-- 现有 styles_json 抽成行：样式号、名称、色号、默认油墨原样搬入，不猜 print_side/finish/mesh。
INSERT INTO print_style(style_no,version_id,artwork_id,product_id,name,color_no,ink_no,ink_material_id,status,revision,create_by,create_time)
SELECT j.styleNo, v.version_id, v.artwork_id,
       (SELECT CASE WHEN COUNT(*)=1 THEN MIN(rel.product_id) END
          FROM engineering_resource_product_rel rel
         WHERE rel.resource_type='ARTWORK' AND rel.resource_id=v.artwork_id AND rel.is_active=1),
       j.name, COALESCE(j.inkColor,''), j.inkNo, j.inkMaterialId, 1, 0, 'migration', NOW(3)
FROM print_artwork_version v,
     JSON_TABLE(v.styles_json, '$[*]' COLUMNS (
        styleNo VARCHAR(64) PATH '$.styleNo',
        name VARCHAR(200) PATH '$.name',
        inkColor VARCHAR(100) PATH '$.inkColor',
        inkNo VARCHAR(300) PATH '$.inkNo',
        inkMaterialId BIGINT PATH '$.inkMaterialId')) j
WHERE v.styles_json IS NOT NULL AND JSON_VALID(v.styles_json)
  AND j.styleNo IS NOT NULL AND j.styleNo <> '' AND j.name IS NOT NULL
ON DUPLICATE KEY UPDATE version_id=VALUES(version_id),artwork_id=VALUES(artwork_id),product_id=VALUES(product_id),
  name=VALUES(name),color_no=VALUES(color_no),ink_no=VALUES(ink_no),ink_material_id=VALUES(ink_material_id);

SELECT COUNT(*) AS print_style_rows,COUNT(DISTINCT version_id) AS style_versions FROM print_style;
