package com.jjx.production.query;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/** 用料方案来源所需的单表读模型：作业规范版本的BOM引用。 */
@Repository
@RequiredArgsConstructor
public class MaterialPlanQuery {
    private final JdbcTemplate jdbc;

    public Long workSpecBomId(long specVersionId) {
        List<Long> rows = jdbc.queryForList(
                "SELECT source_id FROM product_work_spec_item WHERE spec_version_id=? AND resource_type='BOM' "
                        + "AND source_id IS NOT NULL ORDER BY id LIMIT 1",
                Long.class, specVersionId);
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
