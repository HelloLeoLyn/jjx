package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.ArrayList;
import java.util.List;

/** 共版机种候选读模型：style按idx_style_product单表去重取ID，product主键IN查展示信息，不跨聚合JOIN、不筛产品状态。 */
@Repository
@RequiredArgsConstructor
public class FilmStyleProductQuery {
    private final JdbcTemplate jdbc;
    public record ProductOption(long productId, String productCode, String productName, String machineModel) {}

    @Transactional(readOnly = true)
    public List<ProductOption> search(String keyword, int limit) {
        @SuppressWarnings("unchecked")
        var rows = (List<ProductOption>) page(keyword, 1, Math.max(1, Math.min(limit, 100))).get("records");
        return rows;
    }

    @Transactional(readOnly = true)
    public ProductOption get(long productId) {
        if (jdbc.queryForList("SELECT style_id FROM style WHERE product_id=? LIMIT 1",Long.class,productId).isEmpty())
            throw new com.jjx.common.exception.BusinessException(404,"产品未建立色版");
        var rows = jdbc.query("SELECT product_id,product_code,product_name,machine_model FROM product WHERE product_id=?",
                (rs, i) -> new ProductOption(rs.getLong("product_id"),rs.getString("product_code"),rs.getString("product_name"),rs.getString("machine_model")),productId);
        if (rows.isEmpty()) throw new com.jjx.common.exception.BusinessException(404,"产品不存在");
        return rows.getFirst();
    }

    /** 来源产品远程分页；与旧搜索复用同一候选口径，产品状态不限制。 */
    @Transactional(readOnly = true)
    public java.util.Map<String,Object> page(String keyword, int pageNum, int pageSize) {
        int page = Math.min(Math.max(pageNum, 1), 1000000), size = Math.min(Math.max(pageSize, 1), 100);
        var ids = jdbc.queryForList("SELECT DISTINCT product_id FROM style WHERE product_id IS NOT NULL", Long.class);
        if (ids.isEmpty()) return java.util.Map.of("records", List.of(), "total", 0);
        var args = new ArrayList<Object>(ids);
        var where = new StringBuilder(" FROM product WHERE product_id IN (").append(FilmQuery.marks(ids.size())).append(")");
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (machine_model LIKE ? OR product_code LIKE ? OR product_name LIKE ?)");
            String like = "%" + keyword.trim() + "%"; args.add(like); args.add(like); args.add(like);
        }
        long total = jdbc.queryForObject("SELECT COUNT(*)" + where, Long.class, args.toArray());
        args.add(size); args.add((page - 1) * size);
        var rows = jdbc.query("SELECT product_id,product_code,product_name,machine_model" + where + " ORDER BY product_code,product_id LIMIT ? OFFSET ?",
                (rs, i) -> new ProductOption(rs.getLong("product_id"), rs.getString("product_code"), rs.getString("product_name"), rs.getString("machine_model")), args.toArray());
        return java.util.Map.of("records", rows, "total", total);
    }
}
