package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/**
 * 印刷链读模型（任务码 dev-20261203-020）：样式主表 + 档案/网版批量 IN 装配。
 * 样式页查询最多三表（style + film_style_rel + film），网版用 JSON_TABLE 单表按样式批量读取，
 * 不把网版并进主查询，避免行数放大与分页失真（CONVENTIONS §17）。
 */
@Repository
@RequiredArgsConstructor
public class PrintChainQuery {
    private final JdbcTemplate jdbc;

    private StringBuilder conditions(StringBuilder sql, List<Object> args, Long productId, String keyword, Collection<Long> plateHitStyleIds) {
        sql.append(" AND s.status NOT IN (?,?)");
        args.add(FilmEngineeringQuery.STYLE_DISABLED);
        args.add(FilmEngineeringQuery.STYLE_VOID);
        if (productId != null) {
            sql.append(" AND (s.product_id=? OR s.product_id IS NULL)");
            args.add(productId);
        }
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + keyword.trim() + "%";
            sql.append("""
                 AND (s.style_no LIKE ? OR s.name LIKE ? OR s.color_no LIKE ? OR EXISTS (
                       SELECT 1 FROM film_style_rel r JOIN film f ON f.film_id=r.film_id
                        WHERE r.style_id=s.style_id AND f.status<>'DISABLED' AND f.film_no LIKE ?))
                """);
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        if (plateHitStyleIds != null && !plateHitStyleIds.isEmpty()) {
            sql.append(" AND s.style_id IN (").append(FilmQuery.marks(plateHitStyleIds.size())).append(")");
            args.addAll(plateHitStyleIds);
        }
        return sql;
    }

    public List<Map<String, Object>> stylePage(Long productId, String keyword, Collection<Long> plateHitStyleIds, int limit, int offset) {
        List<Object> args = new ArrayList<>();
        StringBuilder sql = conditions(new StringBuilder("""
            SELECT s.style_id AS styleId, s.style_no AS styleNo, s.name, s.color_no AS colorNo,
                   s.ink_no AS inkNo, s.print_side AS printSide, s.print_options AS printOptions, s.finish, s.mesh, s.status,
                   s.product_id AS productId
              FROM style s WHERE 1=1
            """), args, productId, keyword, plateHitStyleIds);
        sql.append(" ORDER BY s.style_id DESC LIMIT ? OFFSET ?");
        args.add(limit);
        args.add(offset);
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    public long styleCount(Long productId, String keyword, Collection<Long> plateHitStyleIds) {
        List<Object> args = new ArrayList<>();
        StringBuilder sql = conditions(new StringBuilder("SELECT COUNT(*) FROM style s WHERE 1=1"),
                args, productId, keyword, plateHitStyleIds);
        Long count = jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0L : count;
    }

    /** 样式-档案：两表批读，不在样式分页里做聚合。 */
    public List<Map<String, Object>> filmsOfStyles(Collection<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return List.of();
        return jdbc.queryForList("""
            SELECT r.style_id AS styleId, f.film_id AS filmId, f.film_no AS filmNo, f.name AS filmName,
                   f.design_file_id AS designFileId, f.status AS filmStatus
              FROM film_style_rel r JOIN film f ON f.film_id=r.film_id
             WHERE r.style_id IN (""" + FilmQuery.marks(styleIds.size()) + ") ORDER BY f.film_id", styleIds.toArray());
    }

    /** 样式-网版：单表 JSON_TABLE，来源里带 styleId 的版；按样式批量 IN。 */
    public List<Map<String, Object>> platesOfStyles(Collection<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return List.of();
        return jdbc.queryForList("""
            SELECT jt.style_id AS styleId, p.plate_id AS plateId, p.plate_no AS plateNo, p.status,
                   p.position AS position, p.frame_id AS frameId, p.stretch_id AS stretchId, jt.film_id AS filmId
              FROM engineering_screen_plate p
              CROSS JOIN JSON_TABLE(p.sources_json, '$[*]' COLUMNS (
                   film_id BIGINT PATH '$.filmId' NULL ON EMPTY,
                   NESTED PATH '$.styles[*]' COLUMNS (
                       style_id BIGINT PATH '$.styleId' NULL ON EMPTY))) jt
             WHERE p.v2_registered=1 AND p.version_id IS NULL AND p.sources_json IS NOT NULL
               AND jt.style_id IN (""" + FilmQuery.marks(styleIds.size()) + ") ORDER BY p.plate_id", styleIds.toArray());
    }

    /** 关键字命中网版号时反查样式；单表 JSON_TABLE，不参与样式分页 JOIN。 */
    public List<Long> styleIdsByPlateKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) return List.of();
        String like = "%" + keyword.trim() + "%";
        return jdbc.queryForList("""
            SELECT DISTINCT jt.style_id
              FROM engineering_screen_plate p
              CROSS JOIN JSON_TABLE(p.sources_json, '$[*]' COLUMNS (
                   NESTED PATH '$.styles[*]' COLUMNS (style_id BIGINT PATH '$.styleId' NULL ON EMPTY))) jt
             WHERE p.sources_json IS NOT NULL AND jt.style_id IS NOT NULL AND p.plate_no LIKE ?
            """, Long.class, like);
    }
}
