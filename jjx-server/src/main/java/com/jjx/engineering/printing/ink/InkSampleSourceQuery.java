package com.jjx.engineering.printing.ink;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Map;

/**
 * 打样来源只读模型：样品单/轮次/印刷工序与打样用墨关联。
 * 仅读索引列：sales_sample_order.order_id、sales_sample_process(order_id,round_no)、ink_usage.request_id。
 */
@Repository
@RequiredArgsConstructor
public class InkSampleSourceQuery {
    private final JdbcTemplate jdbc;

    public Map<String, Object> sampleOrder(long orderId) {
        var rows = jdbc.queryForList("""
                SELECT o.order_id AS orderId, o.order_no AS orderNo, s.sample_status AS sampleStatus,
                       s.sample_round AS sampleRound, s.sample_order_id AS sampleOrderId
                  FROM sales_order o
                  JOIN sales_sample_order s ON s.order_id = o.order_id AND s.deleted = 0
                 WHERE o.order_id = ? AND o.deleted = 0
                """, orderId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Map<String, Object> printProcess(long orderId, int roundNo, long processId) {
        var rows = jdbc.queryForList("""
                SELECT process_id AS processId, order_id AS orderId, round_no AS roundNo,
                       major_category AS majorCategory, process_name AS processName,
                       custom_process_params AS customProcessParams, print_requirements AS printRequirements
                  FROM sales_sample_process
                 WHERE process_id = ? AND order_id = ? AND round_no = ? AND major_category = 'PRINT'
                """, processId, orderId, roundNo);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Map<String, Object> usageByRequest(String requestId) {
        var rows = jdbc.queryForList("""
                SELECT usage_id AS usageId, usage_kind AS usageKind, source_type AS sourceType,
                       source_id AS sourceId, source_round_no AS sourceRoundNo, source_process_id AS sourceProcessId,
                       demand_line_id AS demandLineId, batch_id AS batchId, color_no AS colorNo, grams
                  FROM ink_usage WHERE request_id = ?
                """, requestId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 新建/变更引用必须选启用色号；历史记录只读展示不经过本校验。 */
    public String requireActiveColor(String raw) {
        return ColorSampleQuery.requireActive(jdbc, raw);
    }
}
