-- 任务码：dev-20261208-016
-- 色版行级生效指针：发布新版本时按 style 行内容逐行比对，内容未变的行继续指向上一个已发布
-- 版本，只有变化/新增的行指向新版本；版本表与 content_snapshot 结构不变，不引入变更单/拼版。
-- 只写不执行；由 lead 在手工全库备份后经 scripts/db-migrate.sh 执行。
-- 回填只认当前 PUBLISHED 版本（每个菲林主档至多一条），不猜、不回填草稿与历史版本。
-- 幂等：建表 IF NOT EXISTS + 回填 INSERT IGNORE；重复执行不覆盖已生效指针（发布逻辑维护的最新值优先）。
-- 回退：删表即可回到“按版本整体生效”；film_version 与已冻结快照不受影响。
SET NAMES utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS film_style_current (
 style_id BIGINT NOT NULL COMMENT '色版样式ID；每个样式只保留一条当前生效指针',
 master_id BIGINT NOT NULL COMMENT '指针所属菲林主档，冗余校验用',
 version_id BIGINT NOT NULL COMMENT '当前生效版本ID；可为 SUPERSEDED（该行内容自该版本后未变）',
 changed_at DATETIME(3) NULL COMMENT '指针最近一次换版时间；未换版不更新',
 changed_by VARCHAR(64) NULL COMMENT '指针最近一次换版操作人',
 PRIMARY KEY(style_id),
 KEY idx_film_style_current_version(version_id),
 CONSTRAINT fk_film_style_current_version FOREIGN KEY(version_id) REFERENCES film_version(version_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='色版行级生效版本指针';

-- 回填当前已发布版本的全部样式行；已在表内的指针不覆盖，避免重复执行把行级旧版指针拉回最新。
-- 用 JSON_TABLE 展开 styles 数组（MySQL 8.0+），与发布逻辑使用的 styleId 同一身份。
INSERT IGNORE INTO film_style_current(style_id,master_id,version_id,changed_at,changed_by)
SELECT j.style_id,v.master_id,v.version_id,CURRENT_TIMESTAMP(3),'migration460'
FROM film_version v
JOIN JSON_TABLE(v.content_snapshot,'$.styles[*]' COLUMNS(style_id BIGINT PATH '$.styleId')) j
WHERE v.status='PUBLISHED' AND j.style_id>0;
