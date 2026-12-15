package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * 产品菲林聚合建档写模型（任务码 dev-20261208-121）。
 * 只做单表读写：产品 → 档案 → 色版行 → 关联；版本与行级指针仍由 FilmVersionRepository 维护。
 */
@Repository
@RequiredArgsConstructor
public class FilmProductArchiveRepository {
    private final JdbcTemplate jdbc;

    /** 建档前读取产品身份；不存在返回 null，由服务层给 404。 */
    Map<String, Object> product(long productId) {
        var rows = jdbc.queryForList("""
            SELECT product_id AS productId, product_code AS productCode, product_name AS productName
              FROM product WHERE product_id=?
            """, productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 一产品一张菲林规范：主档唯一键是最终防线，服务层先用本查询给出 409。 */
    boolean masterExists(long productId) {
        return !jdbc.queryForList("SELECT master_id FROM film_master WHERE product_id=?", productId).isEmpty();
    }

    /** 产品已有色版行；用于识别历史流程建过档案但还没有主档的产品。 */
    List<Long> styleIdsOfProduct(long productId) {
        return jdbc.queryForList("SELECT style_id FROM style WHERE product_id=?", Long.class, productId);
    }

    /** 色版行关联过的档案；单表 IN 查询，跨聚合在服务层内存组装。 */
    List<Long> filmIdsOfStyles(List<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT DISTINCT film_id FROM film_style_rel WHERE style_id IN ("
                + FilmQuery.marks(styleIds.size()) + ")", Long.class, styleIds.toArray());
    }

    /** 只认叶子档案；组合成员不算该产品自己的规范。 */
    int leafFilmCount(List<Long> filmIds) {
        if (filmIds == null || filmIds.isEmpty()) return 0;
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM film WHERE parent_film_id IS NULL AND film_id IN ("
                + FilmQuery.marks(filmIds.size()) + ")", Integer.class, filmIds.toArray());
        return count == null ? 0 : count;
    }

    /** 复用色版行前的身份读取；锁定样式行，避免并发改产品归属。 */
    Map<String, Object> style(long styleId) {
        var rows = jdbc.queryForList("""
            SELECT style_id AS styleId, style_no AS styleNo, name, product_id AS productId,
                   color_no AS colorNo, image_file_id AS imageFileId, status
              FROM style WHERE style_id=? FOR SHARE
            """, styleId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    long createFilm(String filmNo, String name, String user) {
        jdbc.update("""
            INSERT INTO film(film_no,name,design_file_id,status,create_by,create_time)
            VALUES(?,?,NULL,?,?,NOW(3))
            """, filmNo, name, FilmService.STATUS_ACTIVE, user);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 新建色版行直接写 ACTIVE：建档即定稿，首版发布沿用 FilmVersionService 的启用校验口径。 */
    long createStyle(long productId, String styleNo, String name, String colorNo, String inkNo,
                     String printSide, String finish, Integer mesh, String user) {
        jdbc.update("""
            INSERT INTO style(style_no,name,product_id,color_no,ink_no,print_side,finish,mesh,status,create_by,create_time)
            VALUES(?,?,?,?,?,?,?,?,?,?,NOW(3))
            """, styleNo, name, productId, colorNo, inkNo, printSide, finish, mesh,
                FilmService.STATUS_ACTIVE, user);
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    void setPrintOptions(long styleId, String options) {
        if (options != null) jdbc.update("UPDATE style SET print_options=? WHERE style_id=?", options, styleId);
    }

    void link(long filmId, long styleId, String user) {
        jdbc.update("""
            INSERT INTO film_style_rel(film_id,style_id,create_by,create_time) VALUES(?,?,?,NOW(3))
            """, filmId, styleId, user);
    }

    void unlink(long filmId, long styleId) {
        jdbc.update("DELETE FROM film_style_rel WHERE film_id=? AND style_id=?", filmId, styleId);
    }
    /** 仅用于草稿里新建、从未发布的色版行。 */
    int deleteDraftStyle(long styleId) {
        return jdbc.update("DELETE FROM style WHERE style_id=?", styleId);
    }
    String styleNo(long styleId) {
        var rows = jdbc.queryForList("SELECT style_no FROM style WHERE style_id=?", String.class, styleId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    void bindDesign(long filmId, long fileId, String user) {
        jdbc.update("""
            UPDATE film SET design_file_id=?, lock_version=lock_version+1, update_by=?, update_time=NOW(3)
             WHERE film_id=?
            """, fileId, user, filmId);
    }

    void bindStyleImage(long styleId, long fileId, String user) {
        jdbc.update("""
            UPDATE style SET image_file_id=?, lock_version=lock_version+1, update_by=?, update_time=NOW(3)
             WHERE style_id=?
            """, fileId, user, styleId);
    }
}
