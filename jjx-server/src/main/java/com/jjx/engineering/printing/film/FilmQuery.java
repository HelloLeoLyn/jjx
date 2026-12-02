package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/**
 * 印刷三对象模型读模型（CONVENTIONS §17，任务码 dev-20261202-003）。
 * 只做单表查询与批量 IN，跨表组装在 Service 内存完成；组合层级用 film 单表的递归 CTE。
 */
@Repository
@RequiredArgsConstructor
public class FilmQuery {
    private final JdbcTemplate jdbc;

    static String marks(int size) {
        return size <= 0 ? "" : "?" + ",?".repeat(size - 1);
    }

    List<Map<String, Object>> films(String keyword, String status, int pageSize, int offset) {
        StringBuilder sql = new StringBuilder("""
            SELECT film_id AS filmId, film_no AS filmNo, name, design_file_id AS designFileId,
                   parent_film_id AS parentFilmId, status, lock_version AS revision,
                   create_by AS createBy, create_time AS createTime
            FROM film WHERE 1=1
            """);
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (film_no LIKE ? OR name LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status=?");
            args.add(status);
        }
        sql.append(" ORDER BY film_id DESC LIMIT ? OFFSET ?");
        args.add(pageSize);
        args.add(offset);
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    long filmCount(String keyword, String status) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM film WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (film_no LIKE ? OR name LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status=?");
            args.add(status);
        }
        Long count = jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0L : count;
    }

    Map<String, Object> film(long filmId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT film_id AS filmId, film_no AS filmNo, name, design_file_id AS designFileId,
                   design_source_json AS designSourceJson, parent_film_id AS parentFilmId,
                   status, lock_version AS revision, create_by AS createBy, create_time AS createTime,
                   update_by AS updateBy, update_time AS updateTime
            FROM film WHERE film_id=?
            """, filmId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    List<Map<String, Object>> stylesOfFilms(Collection<Long> filmIds) {
        if (filmIds == null || filmIds.isEmpty()) return List.of();
        return jdbc.queryForList("""
            SELECT r.film_id AS filmId, s.style_id AS styleId, s.style_no AS styleNo, s.name,
                   s.color_no AS colorNo, s.ink_no AS inkNo, s.print_side AS printSide,
                   s.finish, s.mesh, s.status
            FROM film_style_rel r JOIN style s ON s.style_id=r.style_id
            WHERE r.film_id IN (""" + marks(filmIds.size()) + ") ORDER BY s.style_no", filmIds.toArray());
    }

    /** 组合层级（含自身），单表递归 CTE。 */
    List<Long> selfAndDescendants(long filmId) {
        return jdbc.queryForList("""
            WITH RECURSIVE tree AS (
                SELECT film_id FROM film WHERE film_id=?
                UNION ALL
                SELECT f.film_id FROM film f JOIN tree t ON f.parent_film_id=t.film_id
            ) SELECT film_id FROM tree
            """, Long.class, filmId);
    }

    List<Long> childFilmIds(long filmId) {
        return jdbc.queryForList("SELECT film_id FROM film WHERE parent_film_id=?", Long.class, filmId);
    }

    List<Map<String, Object>> copiesOfFilm(long filmId) {
        return jdbc.queryForList("""
            SELECT copy_id AS copyId, copy_no AS copyNo, film_id AS filmId, status, location, size,
                   material, thickness_mm AS thicknessMm, parent_copy_id AS parentCopyId,
                   design_file_id AS designFileId, lock_version AS revision
            FROM film_copy WHERE film_id=? ORDER BY copy_id
            """, filmId);
    }

    Map<Long, Integer> styleCounts(Collection<Long> filmIds) {
        Map<Long, Integer> found = new LinkedHashMap<>();
        if (filmIds == null || filmIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT film_id AS filmId, COUNT(*) AS c FROM film_style_rel WHERE film_id IN ("
                        + marks(filmIds.size()) + ") GROUP BY film_id", filmIds.toArray()))
            found.put(((Number) row.get("filmId")).longValue(), ((Number) row.get("c")).intValue());
        return found;
    }

    Map<Long, Integer> childCounts(Collection<Long> filmIds) {
        Map<Long, Integer> found = new LinkedHashMap<>();
        if (filmIds == null || filmIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT parent_film_id AS filmId, COUNT(*) AS c FROM film WHERE parent_film_id IN ("
                        + marks(filmIds.size()) + ") GROUP BY parent_film_id", filmIds.toArray()))
            found.put(((Number) row.get("filmId")).longValue(), ((Number) row.get("c")).intValue());
        return found;
    }

    Map<Long, Integer> copyCounts(Collection<Long> filmIds) {
        Map<Long, Integer> found = new LinkedHashMap<>();
        if (filmIds == null || filmIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT film_id AS filmId, COUNT(*) AS c FROM film_copy WHERE film_id IN ("
                        + marks(filmIds.size()) + ") GROUP BY film_id", filmIds.toArray()))
            found.put(((Number) row.get("filmId")).longValue(), ((Number) row.get("c")).intValue());
        return found;
    }

    List<Long> styleIdsOfFilms(Collection<Long> filmIds) {
        if (filmIds == null || filmIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT DISTINCT style_id FROM film_style_rel WHERE film_id IN ("
                + marks(filmIds.size()) + ")", Long.class, filmIds.toArray());
    }

    List<Map<String, Object>> stylesByIds(Collection<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT style_id AS styleId, style_no AS styleNo, name, status FROM style WHERE style_id IN ("
                + marks(styleIds.size()) + ")", styleIds.toArray());
    }

    List<Map<String, Object>> requests(String bizType, long bizId) {
        return jdbc.queryForList("""
            SELECT request_id AS requestId, request_no AS requestNo, biz_type AS bizType, biz_id AS bizId,
                   quantity, unit, due_date AS dueDate, status, remark, lock_version AS revision,
                   create_by AS createBy, create_time AS createTime
            FROM biz_request WHERE biz_type=? AND biz_id=? ORDER BY request_id DESC
            """, bizType, bizId);
    }

    Map<String, Object> request(long requestId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
            SELECT request_id AS requestId, request_no AS requestNo, biz_type AS bizType, biz_id AS bizId,
                   quantity, status, lock_version AS revision
            FROM biz_request WHERE request_id=?
            """, requestId);
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
