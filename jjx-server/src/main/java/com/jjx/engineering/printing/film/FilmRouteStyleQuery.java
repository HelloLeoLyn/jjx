package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * 路线印刷行可选色版读模型（任务码 dev-20261208-151）：只读，按产品列 ACTIVE 行；
 * 生效版本取 film_style_current 指针，无指针回退该主档唯一 PUBLISHED 版本。
 */
@Repository
@RequiredArgsConstructor
public class FilmRouteStyleQuery {
    private final JdbcTemplate jdbc;

    Map<String, Object> master(long productId) {
        var rows = jdbc.queryForList("SELECT master_id AS masterId FROM film_master WHERE product_id=?", productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    List<Map<String, Object>> styles(long productId, String keyword) {
        StringBuilder sql = new StringBuilder("""
            SELECT style_id AS styleId, style_no AS styleNo, name, color_no AS colorNo, ink_no AS inkNo,
                   print_side AS printSide, print_options AS printOptions, finish, mesh, status
              FROM style WHERE product_id=? AND status=?
            """);
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + keyword.trim() + "%";
            sql.append(" AND (style_no LIKE ? OR name LIKE ? OR color_no LIKE ?)");
            return jdbc.queryForList(sql.append(" ORDER BY style_no").toString(), productId,
                    FilmEngineeringQuery.STYLE_ACTIVE, like, like, like);
        }
        return jdbc.queryForList(sql.append(" ORDER BY style_no").toString(), productId,
                FilmEngineeringQuery.STYLE_ACTIVE);
    }

    /** 行级指针：版本可能是 PUBLISHED 或 SUPERSEDED（该行内容自旧版后未变）。 */
    List<Map<String, Object>> pointers(long masterId) {
        return jdbc.queryForList("""
            SELECT c.style_id AS styleId, c.version_id AS versionId, v.version_no AS versionNo, v.status
              FROM film_style_current c
              JOIN film_version v ON v.version_id=c.version_id
             WHERE c.master_id=? AND v.status IN ('PUBLISHED','SUPERSEDED')
            """, masterId);
    }

    /** 主档唯一 PUBLISHED 版本；用于无指针样式的回退。 */
    List<Map<String, Object>> publishedVersions(long masterId) {
        return jdbc.queryForList("""
            SELECT version_id AS versionId, version_no AS versionNo, content_snapshot AS contentSnapshot
              FROM film_version WHERE master_id=? AND status='PUBLISHED'
            """, masterId);
    }
}
