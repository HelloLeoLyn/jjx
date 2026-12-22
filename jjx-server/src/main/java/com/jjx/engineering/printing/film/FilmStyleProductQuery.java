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
        var ids = jdbc.queryForList("SELECT DISTINCT product_id FROM style WHERE product_id IS NOT NULL", Long.class);
        if (ids.isEmpty()) return List.of();
        var args = new ArrayList<Object>(ids);
        var sql = new StringBuilder("SELECT product_id,product_code,product_name,machine_model FROM product WHERE product_id IN (")
                .append(FilmQuery.marks(ids.size())).append(")");
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (machine_model LIKE ? OR product_code LIKE ? OR product_name LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like); args.add(like); args.add(like);
        }
        sql.append(" ORDER BY product_code,product_id LIMIT ?");
        args.add(Math.max(1, Math.min(limit, 100)));
        return jdbc.query(sql.toString(), (rs, i) -> new ProductOption(rs.getLong("product_id"),
                rs.getString("product_code"), rs.getString("product_name"), rs.getString("machine_model")), args.toArray());
    }
}
