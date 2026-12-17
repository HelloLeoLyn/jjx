package com.jjx.production.query;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 生产计划资源占用读模型（dev-20261215-004）。
 *
 * <p>仅做单表批量查询：销售订单库存预留、订单原料占用均按 order_id 批量 IN，
 * 读模型不 JOIN 聚合，不返回写模型实体；调用方在内存按订单组装状态。</p>
 */
@Repository
@RequiredArgsConstructor
public class ProductionPlanResourceQuery {

    private final JdbcTemplate jdbc;

    public Map<Long, List<Map<String, Object>>> activeStockReserves(Collection<Long> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> ids = new ArrayList<>(orderIds);
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT order_id, product_id, material_code AS product_code, material_name AS product_name, reserve_quantity, reserve_type, status, create_time "
                        + "FROM sales_order_stock_reserve WHERE status=0 AND order_id IN (" + placeholders + ") ORDER BY id",
                (rs, rowNum) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("orderId", rs.getLong("order_id"));
                    row.put("productId", rs.getObject("product_id") == null ? null : rs.getLong("product_id"));
                    row.put("productCode", rs.getString("product_code"));
                    row.put("productName", rs.getString("product_name"));
                    row.put("reserveQuantity", rs.getBigDecimal("reserve_quantity"));
                    row.put("reserveType", rs.getObject("reserve_type") == null ? null : rs.getInt("reserve_type"));
                    row.put("status", rs.getObject("status") == null ? null : rs.getInt("status"));
                    row.put("createTime", rs.getTimestamp("create_time") == null ? null : rs.getTimestamp("create_time").toLocalDateTime());
                    return row;
                },
                ids.toArray());
        return groupByOrder(rows);
    }

    public Map<Long, List<Map<String, Object>>> activeMaterialReserves(Collection<Long> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> ids = new ArrayList<>(orderIds);
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT order_id, material_id, material_code, material_name, reserve_quantity, status, reserve_time, expire_time "
                        + "FROM order_material_reserve WHERE status=0 AND order_id IN (" + placeholders + ") ORDER BY id",
                (rs, rowNum) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("orderId", rs.getLong("order_id"));
                    row.put("materialId", rs.getObject("material_id") == null ? null : rs.getLong("material_id"));
                    row.put("materialCode", rs.getString("material_code"));
                    row.put("materialName", rs.getString("material_name"));
                    row.put("reserveQuantity", rs.getBigDecimal("reserve_quantity"));
                    row.put("status", rs.getObject("status") == null ? null : rs.getInt("status"));
                    row.put("reserveTime", rs.getTimestamp("reserve_time") == null ? null : rs.getTimestamp("reserve_time").toLocalDateTime());
                    row.put("expireTime", rs.getTimestamp("expire_time") == null ? null : rs.getTimestamp("expire_time").toLocalDateTime());
                    return row;
                },
                ids.toArray());
        return groupByOrder(rows);
    }

    private static Map<Long, List<Map<String, Object>>> groupByOrder(List<Map<String, Object>> rows) {
        Map<Long, List<Map<String, Object>>> grouped = new HashMap<>();
        for (Map<String, Object> row : rows) {
            Object orderId = row.get("orderId");
            if (!(orderId instanceof Number number)) {
                continue;
            }
            grouped.computeIfAbsent(number.longValue(), ignored -> new ArrayList<>()).add(row);
        }
        return grouped;
    }
}
