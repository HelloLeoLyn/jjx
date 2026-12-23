package com.jjx.engineering.printing.screen;

import com.jjx.sales.enums.SampleProcessStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 网版实际占用只读模型（任务码 dev-20261223-015）。
 * 生产按 print_use_segment 的开放用版段读取，打样按 sales_sample_process 进行中记录读取；
 * 不改写占用、不新增强制占用表，也不把读取失败/缺资料伪装成空闲。
 */
@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScreenPlateUsageQuery {
    private final JdbcTemplate db;

    public enum State { IDLE, IN_USE, UNKNOWN }

    public record ProductionUse(Long segmentId, Long executionId, Long orderId, String orderNo,
                                String processName, Integer processOrder, String startTime,
                                String operatorName) {}

    public record SampleUse(Long processId, Long orderId, String orderNo, Integer roundNo,
                            String processName, String startTime) {}

    public record Usage(State state, List<ProductionUse> production, List<SampleUse> samples,
                        List<String> anomalies) {}

    public Map<Long, Usage> byPlateIds(Collection<Long> rawIds) {
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        if (rawIds != null) for (Long id : rawIds) if (id != null && id > 0) ids.add(id);
        Map<Long, Builder> builders = new LinkedHashMap<>();
        for (Long id : ids) builders.put(id, new Builder());
        if (ids.isEmpty()) return Map.of();

        String marks = String.join(",", Collections.nCopies(ids.size(), "?"));
        boolean productionError = false;
        boolean sampleError = false;
        List<Map<String, Object>> productionRows = List.of();
        List<Map<String, Object>> sampleRows = List.of();
        try {
            productionRows = db.queryForList("""
                SELECT s.open_plate_id AS plateId, s.segment_id AS segmentId, s.execution_id AS executionId,
                       e.order_id AS orderId, o.order_no AS orderNo, e.process_name AS processName,
                       e.process_order AS processOrder, DATE_FORMAT(s.start_time,'%Y-%m-%d %H:%i') AS startTime,
                       s.operator_name AS operatorName
                  FROM print_use_segment s
                  LEFT JOIN production_operation_execution e ON e.execution_id = s.execution_id
                  LEFT JOIN production_order o ON o.order_id = e.order_id
                 WHERE s.open_plate_id IN (""" + marks + """
                ) AND s.end_time IS NULL
                 ORDER BY s.segment_id
                """, ids.toArray());
        } catch (DataAccessException ignored) {
            productionError = true;
        }
        try {
            Object[] sampleArgs = new Object[ids.size() + 1];
            int index = 0;
            for (Long id : ids) sampleArgs[index++] = id;
            sampleArgs[index] = SampleProcessStatusEnum.IN_PROGRESS.getValue();
            sampleRows = db.queryForList("""
                SELECT p.actual_plate_id AS plateId, p.process_id AS processId, p.order_id AS orderId,
                       o.order_no AS orderNo, p.round_no AS roundNo, p.process_name AS processName,
                       DATE_FORMAT(p.start_time,'%Y-%m-%d %H:%i') AS startTime
                  FROM sales_sample_process p
                  LEFT JOIN sales_order o ON o.order_id = p.order_id
                 WHERE p.actual_plate_id IN (""" + marks + """
                ) AND p.status = ?
                 ORDER BY p.process_id
                """, sampleArgs);
        } catch (DataAccessException ignored) {
            sampleError = true;
        }

        for (Map<String, Object> row : productionRows) {
            Builder builder = builders.get(number(row.get("plateId")));
            if (builder == null) continue;
            Long executionId = nullableLong(row.get("executionId"));
            String orderNo = text(row.get("orderNo"));
            String processName = text(row.get("processName"));
            builder.production.add(new ProductionUse(
                    nullableLong(row.get("segmentId")), executionId, nullableLong(row.get("orderId")),
                    orderNo, processName, nullableInt(row.get("processOrder")),
                    text(row.get("startTime")), text(row.get("operatorName"))));
            if (orderNo == null || orderNo.isBlank() || processName == null || processName.isBlank()) {
                builder.anomalies.add("生产占用缺少工单或工序资料" + (executionId == null ? "" : "（执行 #" + executionId + "）"));
            }
        }
        for (Map<String, Object> row : sampleRows) {
            Builder builder = builders.get(number(row.get("plateId")));
            if (builder == null) continue;
            Long processId = nullableLong(row.get("processId"));
            String orderNo = text(row.get("orderNo"));
            String processName = text(row.get("processName"));
            builder.samples.add(new SampleUse(processId, nullableLong(row.get("orderId")), orderNo,
                    nullableInt(row.get("roundNo")), processName, text(row.get("startTime"))));
            if (orderNo == null || orderNo.isBlank() || processName == null || processName.isBlank()) {
                builder.anomalies.add("打样占用缺少打样单或工序资料" + (processId == null ? "" : "（工序 #" + processId + "）"));
            }
        }

        Map<Long, Usage> result = new LinkedHashMap<>();
        for (Map.Entry<Long, Builder> entry : builders.entrySet()) {
            result.put(entry.getKey(), entry.getValue().build(productionError, sampleError));
        }
        return result;
    }

    private static final class Builder {
        private final List<ProductionUse> production = new ArrayList<>();
        private final List<SampleUse> samples = new ArrayList<>();
        private final LinkedHashSet<String> anomalies = new LinkedHashSet<>();

        private Usage build(boolean productionError, boolean sampleError) {
            if (productionError) anomalies.add("生产占用读取失败");
            if (sampleError) anomalies.add("打样占用读取失败");
            if (!production.isEmpty() && !samples.isEmpty()) anomalies.add("同时存在生产占用与打样占用");
            State state = !production.isEmpty() || !samples.isEmpty() ? State.IN_USE
                    : productionError || sampleError ? State.UNKNOWN : State.IDLE;
            return new Usage(state, List.copyOf(production), List.copyOf(samples), List.copyOf(anomalies));
        }
    }

    private static long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private static Long nullableLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Integer nullableInt(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String text(Object value) {
        return value == null ? null : Objects.toString(value, null);
    }
}
