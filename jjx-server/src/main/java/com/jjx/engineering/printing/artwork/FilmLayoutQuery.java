package com.jjx.engineering.printing.artwork;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/**
 * 菲林拼版读模型（CONVENTIONS §17，任务码 dev-20261201-011）。
 * 只做单表查询与批量 IN；跨表字段在调用方内存组装，返回字段名与改造前保持一致。
 */
@Repository
@RequiredArgsConstructor
public class FilmLayoutQuery {
    private final JdbcTemplate jdbc;

    static String marks(int size) {
        return size <= 0 ? "" : "?" + ",?".repeat(size - 1);
    }

    /** 拼版主档：单表，图案数/已出片数由调用方批量补齐。 */
    List<Map<String, Object>> films(String keyword, String status) {
        return films(keyword, status, null);
    }

    /** 拼版主档（可限定菲林号集合）：单表，集合为空时返回空结果。 */
    List<Map<String, Object>> films(String keyword, String status, Collection<Long> restrictFilmIds) {
        if (restrictFilmIds != null && restrictFilmIds.isEmpty()) return List.of();
        StringBuilder sql = new StringBuilder("""
            SELECT film_id AS filmId, film_no AS filmNo, name, status, remark, lock_version AS revision
            FROM print_film WHERE 1=1
            """);
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + keyword.trim() + "%";
            sql.append(" AND (film_no LIKE ? OR name LIKE ?)");
            args.add(like);
            args.add(like);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status=?");
            args.add(status);
        }
        if (restrictFilmIds != null) {
            sql.append(" AND film_id IN (").append(marks(restrictFilmIds.size())).append(")");
            args.addAll(restrictFilmIds);
        }
        sql.append(" ORDER BY film_id DESC LIMIT 200");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    Map<Long, Long> patternCounts(Collection<Long> filmIds) {
        Map<Long, Long> counts = new HashMap<>();
        if (filmIds == null || filmIds.isEmpty()) return counts;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT film_id AS filmId, COUNT(*) AS patternCount FROM print_film_pattern WHERE film_id IN ("
                        + marks(filmIds.size()) + ") GROUP BY film_id", filmIds.toArray()))
            counts.put(((Number) row.get("filmId")).longValue(), ((Number) row.get("patternCount")).longValue());
        return counts;
    }

    /**
     * 已出片数：只数母片（parent_film_id IS NULL）。
     * 拆出的子片是同一张实物片派生，不是新出片，计入会把「出 1 张再拆 2 张」放大成 3（dev-20261201-021）。
     */
    Map<Long, Integer> copyCounts(Collection<Long> filmIds) {
        Map<Long, Integer> counts = new HashMap<>();
        if (filmIds == null || filmIds.isEmpty()) return counts;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT print_film_id AS filmId, COUNT(*) AS copyCount FROM print_film_copy"
                        + " WHERE parent_film_id IS NULL AND print_film_id IN (" + marks(filmIds.size())
                        + ") GROUP BY print_film_id", filmIds.toArray()))
            if (row.get("filmId") != null)
                counts.put(((Number) row.get("filmId")).longValue(), ((Number) row.get("copyCount")).intValue());
        return counts;
    }

    /** 含指定图案的菲林号：单表 IN。 */
    List<Long> filmIdsForArtwork(long artworkId) {
        return jdbc.queryForList("SELECT film_id FROM print_film_pattern WHERE artwork_id=? ORDER BY film_id",
                Long.class, artworkId);
    }

    /** 指定实体片覆盖的图案：单表 IN。 */
    List<Long> artworkIdsOfCopy(long copyId) {
        return jdbc.queryForList("SELECT artwork_id FROM print_film_copy_pattern WHERE copy_id=? ORDER BY artwork_id",
                Long.class, copyId);
    }

    /** 拼版内的图案行：单表，按 sort_no、artwork_id 排序。 */
    List<Map<String, Object>> patternsOfFilm(long filmId) {
        return jdbc.queryForList("""
            SELECT artwork_id AS artworkId, sort_no AS sortNo
            FROM print_film_pattern WHERE film_id=? ORDER BY sort_no, artwork_id
            """, filmId);
    }

    /** 图案主档的名称字段：批量 IN，供调用方拼成 artworkNo/artworkName。 */
    Map<Long, Map<String, Object>> artworks(Collection<Long> artworkIds) {
        Map<Long, Map<String, Object>> found = new HashMap<>();
        if (artworkIds == null || artworkIds.isEmpty()) return found;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT artwork_id AS artworkId, artwork_no AS artworkNo, name AS artworkName "
                        + "FROM print_artwork WHERE artwork_id IN (" + marks(artworkIds.size()) + ")",
                artworkIds.toArray()))
            found.put(((Number) row.get("artworkId")).longValue(), row);
        return found;
    }

    /** 图案存在性校验：单表 IN。 */
    List<Long> existingArtworkIds(Collection<Long> artworkIds) {
        if (artworkIds == null || artworkIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT artwork_id FROM print_artwork WHERE artwork_id IN ("
                + marks(artworkIds.size()) + ")", Long.class, artworkIds.toArray());
    }

    /** 菲林号名下的实体片（含拆出的子片）：单表 IN，编辑拼版前判断哪些图案已被实物片覆盖。 */
    List<Long> copyIdsOfFilm(long filmId) {
        return jdbc.queryForList("SELECT film_id FROM print_film_copy WHERE print_film_id=? ORDER BY film_id",
                Long.class, filmId);
    }

    /** 指定实体片覆盖指定图案的命中行（copyId + artworkId）：单表 IN。 */
    List<Map<String, Object>> copyPatternHits(Collection<Long> copyIds, Collection<Long> artworkIds) {
        if (copyIds == null || copyIds.isEmpty() || artworkIds == null || artworkIds.isEmpty()) return List.of();
        List<Object> args = new ArrayList<>(copyIds);
        args.addAll(artworkIds);
        return jdbc.queryForList("SELECT copy_id AS copyId, artwork_id AS artworkId FROM print_film_copy_pattern"
                + " WHERE copy_id IN (" + marks(copyIds.size()) + ") AND artwork_id IN ("
                + marks(artworkIds.size()) + ") ORDER BY copy_id, artwork_id", args.toArray());
    }

    /** 实体片编号：批量 IN，供拒绝信息指出是哪张片。 */
    Map<Long, String> copyNos(Collection<Long> copyIds) {
        Map<Long, String> numbers = new HashMap<>();
        if (copyIds == null || copyIds.isEmpty()) return numbers;
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT film_id AS filmId, film_no AS filmNo FROM print_film_copy WHERE film_id IN ("
                        + marks(copyIds.size()) + ")", copyIds.toArray()))
            numbers.put(((Number) row.get("filmId")).longValue(), Objects.toString(row.get("filmNo"), null));
        return numbers;
    }
}
