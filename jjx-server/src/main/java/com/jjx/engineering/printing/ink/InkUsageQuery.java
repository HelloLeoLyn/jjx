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

    public List<Map<String, Object>> byOrder(long orderId) {
        return jdbc.queryForList("SELECT " + COLUMNS + " FROM ink_usage WHERE order_id=? ORDER BY usage_id", orderId);
    }
}
