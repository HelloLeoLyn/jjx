package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 色版库挑选读模型（任务码 dev-20261209-011）：跨产品按关键字分页查色版行，只读，不写业务表。
 * 色版行 = style 单表；来源产品、主档与版本按 ID 批量 IN 读取，跨聚合不做 JOIN，
 * 关键字命中产品时先单查 product 取 ID 再 IN，避免把 product 拼进主查询。
 * style 已有 idx_style_product / idx_style_status；本次按 LIKE '%kw%' 过滤，表规模为色版行数，无 JOIN 放大。
 */
@Repository
@RequiredArgsConstructor
public class FilmStyleLibraryQuery {
    private final JdbcTemplate jdbc;

    /** 关键字命中产品的 ID：色版号/名称/色号以外还要能按产品搜。 */
    List<Long> productIdsByKeyword(String keyword) {
        String like = "%" + keyword + "%";
        return jdbc.queryForList(
                "SELECT product_id FROM product WHERE product_code LIKE ? OR product_name LIKE ?",
                Long.class, like, like);
    }

    List<Map<String, Object>> styles(String keyword, Long productId, List<Long> productIds, int pageSize, int offset) {
        List<Object> args = new ArrayList<>();
        String sql = styleSql("style_id AS styleId, style_no AS styleNo, name, color_no AS colorNo,"
                + " ink_no AS inkNo, print_side AS printSide, print_options AS printOptions, finish, mesh, status,"
                + " image_file_id AS imageFileId, product_id AS productId", keyword, productId, productIds, args)
                + " ORDER BY style_id DESC LIMIT ? OFFSET ?";
        args.add(pageSize);
        args.add(offset);
        return jdbc.queryForList(sql, args.toArray());
    }

    long styleCount(String keyword, Long productId, List<Long> productIds) {
        List<Object> args = new ArrayList<>();
        String sql = styleSql("COUNT(*)", keyword, productId, productIds, args);
        Long count = jdbc.queryForObject(sql, Long.class, args.toArray());
        return count == null ? 0L : count;
    }

    /** 机种条件：product_id 精确过滤（可选）；关键字条件：色版号/名称/色号，或属于命中的产品；参数顺序与 SQL 占位符一致。 */
    private static String styleSql(String columns, String keyword, Long productId, List<Long> productIds, List<Object> args) {
        StringBuilder sql = new StringBuilder("SELECT ").append(columns).append(" FROM style WHERE 1=1");
        if (productId != null && productId > 0) {
            sql.append(" AND product_id = ?");
            args.add(productId);
        }
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
            sql.append(" AND (style_no LIKE ? OR name LIKE ? OR color_no LIKE ?");
            if (!productIds.isEmpty()) {
                sql.append(" OR product_id IN (").append(FilmQuery.marks(productIds.size())).append(")");
                args.addAll(productIds);
            }
            sql.append(")");
        }
        return sql.toString();
    }

    List<Map<String, Object>> productsByIds(List<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT product_id AS productId, product_code AS productCode,"
                + " product_name AS productName FROM product WHERE product_id IN ("
                + FilmQuery.marks(productIds.size()) + ")", productIds.toArray());
    }

    /** 产品主档：一产品一主档，批量 IN 后按 productId 组装。 */
    List<Map<String, Object>> mastersByProductIds(List<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT master_id AS masterId, product_id AS productId"
                + " FROM film_master WHERE product_id IN (" + FilmQuery.marks(productIds.size()) + ")",
                productIds.toArray());
    }

    /** 草稿与已发布版本：单表批量 IN，快照内容回服务层逐行比对，不在 SQL 里解析 JSON。 */
    List<Map<String, Object>> versions(List<Long> masterIds) {
        if (masterIds == null || masterIds.isEmpty()) return List.of();
        return jdbc.queryForList("SELECT version_id AS versionId, master_id AS masterId,"
                + " version_no AS versionNo, status, content_snapshot AS contentSnapshot"
                + " FROM film_version WHERE master_id IN (" + FilmQuery.marks(masterIds.size()) + ")"
                + " AND status IN ('DRAFT','PUBLISHED')", masterIds.toArray());
    }
}
