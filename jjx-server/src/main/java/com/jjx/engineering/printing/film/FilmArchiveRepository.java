package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 菲林档案归档写模型（任务码 dev-20261205-003）：锁定、引用核查、删除与启停。
 * 只做单表查询与单表写入；JSON 关联用 JSON 提取判等，避免 LIKE '%filmId": 2%' 误命中 20。
 */
@Repository
@RequiredArgsConstructor
public class FilmArchiveRepository {
    /** 出片申请单的 biz_type（biz_request）。 */
    static final String REQUEST_BIZ_TYPE = "PRINT_FILM";
    /** 设计图附件挂在 film 的来源类型（sys_attachment.biz_type，小写口径）。 */
    static final String ATTACHMENT_BIZ_TYPE = "print_film";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate jdbc;

    record Film(long id, String filmNo, String status, int revision, Long parentFilmId) {}

    /** 归档动作串行化：同一档案的删除与启停互斥。 */
    Film lock(long filmId) {
        var rows = jdbc.query("""
            SELECT film_id, film_no, status, lock_version, parent_film_id FROM film WHERE film_id=? FOR UPDATE
            """, (rs, index) -> new Film(rs.getLong("film_id"), rs.getString("film_no"),
                rs.getString("status"), rs.getInt("lock_version"),
                rs.getObject("parent_film_id", Long.class)), filmId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 引用核查：逐表单表计数，返回值只含仍存在的引用类别。 */
    Map<String, Integer> references(long filmId) {
        Map<String, Integer> refs = new LinkedHashMap<>();
        put(refs, "菲林片", count("SELECT COUNT(*) FROM film_copy WHERE film_id=?", filmId));
        put(refs, "出片申请", count("SELECT COUNT(*) FROM biz_request WHERE biz_type=? AND biz_id=?", REQUEST_BIZ_TYPE, filmId));
        put(refs, "组合成员", count("SELECT COUNT(*) FROM film WHERE parent_film_id=?", filmId));
        put(refs, "工艺路线", count("""
            SELECT COUNT(*) FROM engineering_routing_item
             WHERE film_id=? OR JSON_EXTRACT(film_style_json,'$.filmId')=?
            """, filmId, filmId));
        put(refs, "作业规范", count("""
            SELECT COUNT(*) FROM product_work_spec_item
             WHERE film_id=? OR JSON_EXTRACT(film_style_json,'$.filmId')=?
            """, filmId, filmId));
        put(refs, "打样", count("""
            SELECT COUNT(*) FROM sales_sample_process
             WHERE film_id=? OR JSON_EXTRACT(film_style_json,'$.filmId')=?
            """, filmId, filmId));
        put(refs, "网版", count("""
            SELECT COUNT(*) FROM engineering_screen_plate
             WHERE film_id=? OR EXISTS (
                   SELECT 1 FROM JSON_TABLE(sources_json,'$[*]' COLUMNS (film_id BIGINT PATH '$.filmId')) jt
                    WHERE jt.film_id=?)
            """, filmId, filmId));
        return refs;
    }

    void bindDesign(long filmId, long fileId) {
        jdbc.update("UPDATE film SET design_file_id=?, lock_version=lock_version+1, update_time=NOW(3) WHERE film_id=?",
                fileId, filmId);
    }

    void bindStyleImage(long styleId, long fileId) {
        jdbc.update("UPDATE style SET image_file_id=?, lock_version=lock_version+1, update_time=NOW(3) WHERE style_id=?",
                fileId, styleId);
    }

    int deleteRelations(long filmId) {
        return jdbc.update("DELETE FROM film_style_rel WHERE film_id=?", filmId);
    }

    int delete(Film film) {
        return jdbc.update("DELETE FROM film WHERE film_id=? AND lock_version=?", film.id(), film.revision());
    }

    int updateStatus(Film film, String status, String user) {
        return jdbc.update("""
            UPDATE film SET status=?, lock_version=lock_version+1, update_by=?, update_time=NOW(3)
             WHERE film_id=? AND lock_version=?
            """, status, user, film.id(), film.revision());
    }

    void recordDeletion(Film film, String user, String reason) {
        jdbc.update("""
            INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,
                operator,description,result_snapshot,operate_time)
            VALUES('FILM',?,'deleteFilm',?,?,?,NOW(3))
            """, film.id(), user, "删除无引用的菲林档案", snapshot(Map.of("filmNo", film.filmNo(),
                "status", film.status(), "reason", reason == null ? "" : reason)));
    }

    void recordStatus(Film film, String target, String user, String reason) {
        jdbc.update("""
            INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,
                before_status,after_status,operator,description,result_snapshot,operate_time)
            VALUES('FILM',?,?,?,?,?,?,?,NOW(3))
            """, film.id(), "DISABLED".equals(target) ? "disableFilm" : "enableFilm",
                film.status(), target, user, "DISABLED".equals(target) ? "停用菲林档案" : "启用菲林档案",
                snapshot(Map.of("filmNo", film.filmNo(), "reason", reason == null ? "" : reason)));
    }

    private static void put(Map<String, Integer> refs, String label, int count) {
        if (count > 0) refs.put(label, count);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private static String snapshot(Map<String, Object> value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("档案归档履历格式异常", error);
        }
    }
}
