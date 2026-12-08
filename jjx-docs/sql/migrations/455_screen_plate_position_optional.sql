-- dev-20261206-004：网版登记的印刷位置为选填；仅放宽对应 CHECK 条件。
-- 保留迁移 427 的新旧来源身份、绷网、状态及放行信息校验；不修改已有网版数据。
ALTER TABLE engineering_screen_plate
  DROP CHECK chk_screen_plate_identity,
  ADD CONSTRAINT chk_screen_plate_identity CHECK (
    v2_registered = 0 OR (
      v2_registered = 1 AND film_id IS NULL AND stretch_id IS NOT NULL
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
