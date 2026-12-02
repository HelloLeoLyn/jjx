package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 样式聚合删除写模型：按主键锁定/删除，引用由既有读模型逐表核查，无 JOIN。 */
@Repository
@RequiredArgsConstructor
public class StyleDeletionRepository {
    private final JdbcTemplate jdbc;

    public record Style(long id, String styleNo, String status, int revision) {}

    Style lock(long styleId) {
        var rows = jdbc.query("""
            SELECT style_id, style_no, status, lock_version FROM style WHERE style_id=? FOR UPDATE
            """, (rs, index) -> new Style(rs.getLong("style_id"), rs.getString("style_no"),
                rs.getString("status"), rs.getInt("lock_version")), styleId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    int delete(Style style) {
        return jdbc.update("DELETE FROM style WHERE style_id=? AND status=? AND lock_version=?",
                style.id(), FilmService.STYLE_DRAFT, style.revision());
    }

    void recordDeletion(Style style, String user) {
        jdbc.update("""
            INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,
                operator,description,result_snapshot,operate_time)
            VALUES('STYLE',?,'deleteStyle',?,?,JSON_OBJECT('styleNo',?,'status',?,'revision',?),NOW(3))
            """, style.id(), user, "删除未启用且无引用的草稿样式", style.styleNo(), style.status(), style.revision());
    }
}
