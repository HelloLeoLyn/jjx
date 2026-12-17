package com.jjx.engineering.printing.ink;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 读模型：工单/油墨罐/用墨记录，单表查询。 */
@Repository
@RequiredArgsConstructor
public class InkUsageQuery {
    private static final String COLUMNS = "usage_id AS usageId, order_id AS orderId, order_no AS orderNo, batch_id AS batchId,"
            + " tank_no AS tankNo, color_no AS colorNo, grams, used_by AS usedBy, used_at AS usedAt, remark";
    private static final String SAMPLE_COLUMNS = "usage_id AS usageId, request_id AS requestId, order_id AS orderId, order_no AS orderNo,"
            + " batch_id AS batchId, tank_no AS tankNo, color_no AS colorNo, grams, used_by AS usedBy, used_at AS usedAt, remark,"
            + " usage_kind AS usageKind, return_of_usage_id AS returnOfUsageId, source_type AS sourceType, source_id AS sourceId,"
            + " source_no AS sourceNo, source_round_no AS sourceRoundNo, source_process_id AS sourceProcessId,"
            + " demand_line_id AS demandLineId";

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

    /** 按请求号读取记录（含新来源列），供打样幂等/来源冲突识别；不限定来源，调用方必须核对。 */
    public Map<String, Object> sampleUsageByRequest(String requestId) {
        var rows = jdbc.queryForList("SELECT " + SAMPLE_COLUMNS + " FROM ink_usage WHERE request_id=?", requestId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Map<String, Object> sampleUsageById(long usageId) {
        var rows = jdbc.queryForList("SELECT " + SAMPLE_COLUMNS + " FROM ink_usage WHERE usage_id=?", usageId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 打样用墨/退回记录：只读单表，退回累计按原 USE 行单表聚合，返回可退量。 */
    public List<Map<String, Object>> sampleList(long sampleOrderId, int roundNo, Long processId) {
        var args = new ArrayList<Object>(List.of(sampleOrderId, roundNo));
        String sql = "SELECT " + SAMPLE_COLUMNS + " FROM ink_usage WHERE source_type='ENGINEERING_SAMPLE' AND source_id=? AND source_round_no=?";
        if (processId != null) { sql += " AND source_process_id=?"; args.add(processId); }
        sql += " ORDER BY usage_id";
        var rows = jdbc.queryForList(sql, args.toArray());
        if (rows.isEmpty()) return rows;
        var ids = rows.stream().filter(r -> "USE".equals(r.get("usageKind")))
                .map(r -> ((Number) r.get("usageId")).longValue()).toList();
        Map<Long, BigDecimal> returned = new HashMap<>();
        if (!ids.isEmpty()) {
            var returnArgs = new ArrayList<Object>(ids);
            for (var row : jdbc.queryForList("SELECT return_of_usage_id AS usageId,COALESCE(SUM(grams),0) AS grams FROM ink_usage "
                    + "WHERE usage_kind='RETURN' AND return_of_usage_id IN (" + marks(ids.size()) + ") GROUP BY return_of_usage_id", returnArgs.toArray())) {
                returned.put(((Number) row.get("usageId")).longValue(), new BigDecimal(String.valueOf(row.get("grams"))));
            }
        }
        for (var row : rows) {
            if (!"USE".equals(row.get("usageKind"))) continue;
            long usageId = ((Number) row.get("usageId")).longValue();
            BigDecimal gross = new BigDecimal(String.valueOf(row.get("grams")));
            BigDecimal back = returned.getOrDefault(usageId, BigDecimal.ZERO);
            row.put("returnedGrams", back);
            row.put("returnableGrams", gross.subtract(back).max(BigDecimal.ZERO));
        }
        return rows;
    }

    private static String marks(int count) { return String.join(",", java.util.Collections.nCopies(count, "?")); }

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
