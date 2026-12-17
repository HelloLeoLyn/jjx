package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 产品菲林台账读模型（任务码 dev-20261208-130）：只读，不写业务表。
 * 主档/版本/色版行按单表或聚合内三表 JOIN；可用底片、网版按样式批量 IN 统计，跨聚合在服务层组装。
 */
@Repository
@RequiredArgsConstructor
public class FilmLedgerQuery {
    private final JdbcTemplate jdbc;

    Map<String, Object> product(long productId) {
        var rows = jdbc.queryForList("""
            SELECT product_id AS productId, product_code AS productCode, product_name AS productName
              FROM product WHERE product_id=?
            """, productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 已建档产品ID（任务码 dev-20261208-134）：建主档或历史叶子档案都算，只读批量判断。 */
    List<Long> archivedProductIds() {
        return jdbc.queryForList("""
            SELECT product_id FROM film_master
            UNION
            SELECT s.product_id
              FROM style s
              JOIN film_style_rel r ON r.style_id=s.style_id
              JOIN film f ON f.film_id=r.film_id AND f.parent_film_id IS NULL
            """, Long.class);
    }

    Map<String, Object> master(long productId) {
        var rows = jdbc.queryForList("SELECT master_id AS masterId,product_id AS productId,revision"
                + " FROM film_master WHERE product_id=?", productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 当前生效版本：film_version 的 active_master_id 唯一键保证每主档至多一条 PUBLISHED。 */
    Map<String, Object> currentVersion(long masterId) {
        var rows = jdbc.queryForList("""
            SELECT version_id AS versionId, version_no AS versionNo, status,
                   JSON_UNQUOTE(JSON_EXTRACT(content_snapshot,'$.sourceFilm.filmId')) AS filmId,
                   JSON_UNQUOTE(JSON_EXTRACT(content_snapshot,'$.sourceFilm.filmNo')) AS filmNo,
                   create_by AS createBy, create_time AS createTime,
                   published_by AS publishedBy, published_time AS publishedTime
              FROM film_version WHERE master_id=? AND status='PUBLISHED'
            """, masterId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 未发布草稿：一主档至多一份，台账头卡与“编辑中”状态用。 */
    Map<String, Object> draft(long masterId) {
        var rows = jdbc.queryForList("""
            SELECT version_id AS versionId, version_no AS versionNo, revision,
                   JSON_LENGTH(content_snapshot,'$.styles') AS styleCount
              FROM film_version WHERE master_id=? AND status='DRAFT'
             ORDER BY version_id DESC LIMIT 1
            """, masterId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 色版行 = 产品 style + 行级生效指针 + 指针版本号；三表 JOIN 均在主键/唯一键上。 */
    List<Map<String, Object>> styles(long masterId, long productId) {
        return jdbc.queryForList("""
            SELECT s.style_id AS styleId, s.style_no AS styleNo, s.name, s.color_no AS colorNo,
                   s.ink_no AS inkNo, s.print_side AS printSide, s.print_options AS printOptions, s.finish, s.mesh, s.status,
                   s.image_file_id AS imageFileId,
                   c.version_id AS effectiveVersionId, v.version_no AS effectiveVersionNo
              FROM style s
              JOIN film_style_current c ON c.style_id=s.style_id AND c.master_id=?
              JOIN film_version v ON v.version_id=c.version_id
             WHERE s.product_id=?
             ORDER BY s.style_no
            """, masterId, productId);
    }

    /**
     * 游离草稿色版行（任务码 dev-20261217-017）：本产品 status=DRAFT 且尚无 film_style_current 指针的行。
     * 路线手录印刷工序生成的草稿行不建主档/版本，台账也要能看到；无生效版本字段返回 null。
     */
    List<Map<String, Object>> orphanDraftStyles(long productId) {
        return jdbc.queryForList("""
            SELECT s.style_id AS styleId, s.style_no AS styleNo, s.name, s.color_no AS colorNo,
                   s.ink_no AS inkNo, s.print_side AS printSide, s.print_options AS printOptions, s.finish, s.mesh, s.status,
                   s.image_file_id AS imageFileId,
                   NULL AS effectiveVersionId, NULL AS effectiveVersionNo
              FROM style s
             WHERE s.product_id=? AND s.status='DRAFT'
               AND NOT EXISTS (SELECT 1 FROM film_style_current c WHERE c.style_id=s.style_id)
             ORDER BY s.style_no
            """, productId);
    }

    /** 可用底片：按样式统计 status=AVAILABLE 的实体片，单样式多片去重。 */
    Map<Long, Integer> availableCopyCounts(List<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return Map.of();
        Map<Long, Integer> result = new LinkedHashMap<>();
        var rows = jdbc.queryForList("""
            SELECT cs.style_id AS styleId, COUNT(DISTINCT c.copy_id) AS count
              FROM film_copy_style cs
              JOIN film_copy c ON c.copy_id=cs.copy_id
             WHERE cs.style_id IN (""" + FilmQuery.marks(styleIds.size()) + ")"
                + " AND c.status='AVAILABLE' GROUP BY cs.style_id", styleIds.toArray());
        for (var row : rows)
            result.put(((Number) row.get("styleId")).longValue(), ((Number) row.get("count")).intValue());
        return result;
    }

    /** 可用网版：sources_json 覆盖该样式且 status=RELEASED 的网版，单表 JSON_TABLE 批量统计。 */
    Map<Long, Integer> availablePlateCounts(List<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return Map.of();
        Map<Long, Integer> result = new LinkedHashMap<>();
        var rows = jdbc.queryForList("""
            SELECT jt.style_id AS styleId, COUNT(DISTINCT p.plate_id) AS count
              FROM engineering_screen_plate p
              CROSS JOIN JSON_TABLE(p.sources_json, '$[*]' COLUMNS (
                   NESTED PATH '$.styles[*]' COLUMNS (style_id BIGINT PATH '$.styleId' NULL ON EMPTY))) jt
             WHERE p.status='RELEASED' AND p.sources_json IS NOT NULL
               AND jt.style_id IN (""" + FilmQuery.marks(styleIds.size()) + ") GROUP BY jt.style_id",
                styleIds.toArray());
        for (var row : rows)
            result.put(((Number) row.get("styleId")).longValue(), ((Number) row.get("count")).intValue());
        return result;
    }

    /** 产品级可用底片去重总数；不能把逐行数直接相加，否则跨行共用的片会重复。 */
    int availableCopyTotal(List<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return 0;
        Integer count = jdbc.queryForObject("""
            SELECT COUNT(DISTINCT c.copy_id) FROM film_copy_style cs
              JOIN film_copy c ON c.copy_id=cs.copy_id
             WHERE cs.style_id IN (""" + FilmQuery.marks(styleIds.size()) + ") AND c.status='AVAILABLE'",
                Integer.class, styleIds.toArray());
        return count == null ? 0 : count;
    }

    /** 产品级可用网版去重总数。 */
    int availablePlateTotal(List<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return 0;
        Integer count = jdbc.queryForObject("""
            SELECT COUNT(DISTINCT p.plate_id)
              FROM engineering_screen_plate p
              CROSS JOIN JSON_TABLE(p.sources_json, '$[*]' COLUMNS (
                   NESTED PATH '$.styles[*]' COLUMNS (style_id BIGINT PATH '$.styleId' NULL ON EMPTY))) jt
             WHERE p.status='RELEASED' AND p.sources_json IS NOT NULL
               AND jt.style_id IN (""" + FilmQuery.marks(styleIds.size()) + ")",
                Integer.class, styleIds.toArray());
        return count == null ? 0 : count;
    }
}
