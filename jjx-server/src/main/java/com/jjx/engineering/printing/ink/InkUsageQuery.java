package com.jjx.engineering.printing.ink;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/** 读模型：工单/油墨罐/用墨记录，单表查询。 */
@Repository
@RequiredArgsConstructor
public class InkUsageQuery {
    private static final String COLUMNS = "usage_id AS usageId, order_id AS orderId, order_no AS orderNo, batch_id AS batchId,"
            + " tank_no AS tankNo, color_no AS colorNo, grams, used_by AS usedBy, used_at AS usedAt, remark";

    private final JdbcTemplate jdbc;

    public Map<String, Object> batch(long batchId) {
        var rows = jdbc.queryForList("""
                SELECT batch_id AS batchId, tank_no AS tankNo, color_no AS colorNo, status, remaining_grams AS remainingGrams
                FROM ink_batch WHERE batch_id=?
                """, batchId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Map<String, Object> order(long orderId) {
        var rows = jdbc.queryForList("""
                SELECT order_id AS orderId, order_no AS orderNo, product_id AS productId
                FROM production_order WHERE order_id=?
                """, orderId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Map<String, Object> byRequest(String requestId) {
        var rows = jdbc.queryForList("SELECT " + COLUMNS + " FROM ink_usage WHERE request_id=?", requestId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Map<String, Object> byId(long usageId) {
        var rows = jdbc.queryForList("SELECT " + COLUMNS + " FROM ink_usage WHERE usage_id=?", usageId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 工单用墨读模型：主表单表查工单，再按产品 ID 单表查名称/机种后内存组装，不跨聚合 JOIN。 */
    public List<Map<String, Object>> byOrder(long orderId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT " + COLUMNS + " FROM ink_usage WHERE order_id=? ORDER BY usage_id", orderId);
        if (rows.isEmpty()) return rows;
        Map<String, Object> order = order(orderId);
        Object productId = order == null ? null : order.get("productId");
        if (!(productId instanceof Number)) return rows;
        long id = ((Number) productId).longValue();
        List<Map<String, Object>> products = jdbc.queryForList(
                "SELECT product_id AS productId, product_name AS productName, machine_model AS machineModel FROM product WHERE product_id=?", id);
        if (products.isEmpty()) return rows;
        Map<String, Object> product = products.getFirst();
        Object machineModel = product.get("machineModel");
        for (Map<String, Object> row : rows) {
            row.put("productId", id);
            row.put("productName", product.get("productName"));
            row.put("machineType", machineModel == null ? "" : machineModel);
        }
        return rows;
    }
}
