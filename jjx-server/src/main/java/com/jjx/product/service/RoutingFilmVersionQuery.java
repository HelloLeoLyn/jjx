package com.jjx.product.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/** 路线印刷行版本推导读模型（任务码 dev-20261207-004），只读 film_version 单表。 */
@Repository
@RequiredArgsConstructor
public class RoutingFilmVersionQuery {
    private final JdbcTemplate jdbc;

    /** 该产品主档下包含指定样式的已发布版本；正常至多一条，多条由调用方阻断。 */
    public List<Map<String, Object>> publishedVersionsForStyle(long masterId, long styleId) {
        return jdbc.queryForList("SELECT version_id AS versionId,version_no AS versionNo"
                + " FROM film_version WHERE master_id=? AND status='PUBLISHED'"
                + " AND JSON_CONTAINS(content_snapshot->'$.styles[*].styleId',CAST(? AS JSON))"
                + " ORDER BY version_no", masterId, Long.toString(styleId));
    }
}
