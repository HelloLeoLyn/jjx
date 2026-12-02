-- dev-20261202-011：结构兼容方案（迁移427；执行前需用户手工全库备份，不执行旧表删除）。
-- 不新增表/列，不迁移/清理历史业务记录；保留全部旧外键与历史身份。
-- 新网版来源存现有 sources_json，model=FILM，copyId 指新 film_copy；由服务锁片并核验所选样式。
-- 历史网版继续使用 version_id + film_copy_id；同一网版不得混用两种来源身份。
ALTER TABLE engineering_screen_plate DROP CHECK chk_screen_plate_identity,
ADD CONSTRAINT chk_screen_plate_identity CHECK (
  v2_registered = 0 OR (
    v2_registered = 1 AND film_id IS NULL AND stretch_id IS NOT NULL AND position IS NOT NULL
    AND status IN ('PENDING','FAILED','RELEASED','WASHED','SCRAPPED')
    AND (status <> 'RELEASED' OR (released_by IS NOT NULL AND released_time IS NOT NULL))
    AND (
      (version_id IS NOT NULL AND film_copy_id IS NOT NULL)
      OR (version_id IS NULL AND film_copy_id IS NULL AND sources_json IS NOT NULL
        AND JSON_TYPE(sources_json)='ARRAY' AND JSON_LENGTH(sources_json)>0
        AND COALESCE(JSON_UNQUOTE(JSON_EXTRACT(sources_json,'$[0].model'))='FILM',FALSE))
    )
  )
);
-- 新用版段不再伪造旧版本ID，新身份与冻结要求沿用现有 snapshot；旧段不改。
ALTER TABLE print_use_segment MODIFY COLUMN version_id BIGINT NULL COMMENT '旧图案版本ID；新档案身份存snapshot.filmId',
ADD CONSTRAINT chk_print_use_segment_identity CHECK (
  version_id IS NOT NULL OR (snapshot IS NOT NULL AND COALESCE(JSON_EXTRACT(snapshot,'$.filmId')>0,FALSE))
);
-- 不在这里 DROP 旧表：需先完成新链路行为验收及旧读/写引用清单核对。
-- 回退应用时保留本迁移的兼容结构与新模型历史；只恢复旧维护入口须显式配置 legacy-read-only=false。
-- 恢复旧约束须另行评审全部 version_id IS NULL 行（包括已结束历史）；结束活动记录不等于可恢复 NOT NULL。
