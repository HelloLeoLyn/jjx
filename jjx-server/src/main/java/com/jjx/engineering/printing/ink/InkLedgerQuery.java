package com.jjx.engineering.printing.ink;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 油墨账本读模型：色号汇总、罐明细、流水列表与派生结存核对。
 * JOIN 仅 ink_batch + ink_ledger（ink_ledger.batch_id 有索引），服务于列表/下钻展示。
 */
@Repository
@RequiredArgsConstructor
public class InkLedgerQuery {
    private final JdbcTemplate jdbc;

    /** 色号结存 = SUM(direction*grams) GROUP BY color_no；收发结存三栏由同一账本聚合。 */
    public List<Map<String, Object>> summary(String keyword) {
        var args = new ArrayList<Object>();
        String where = "";
        if (keyword != null && !keyword.isBlank()) {
            where = " WHERE color_no LIKE ?";
            args.add("%" + InkBatchService.color(keyword) + "%");
        }
        return jdbc.queryForList("""
                SELECT color_no AS colorNo,
                       COUNT(DISTINCT batch_id) AS batchCount,
                       COALESCE(SUM(CASE WHEN direction>0 THEN grams ELSE 0 END),0) AS inGrams,
                       COALESCE(SUM(CASE WHEN direction<0 THEN grams ELSE 0 END),0) AS outGrams,
                       COALESCE(SUM(CASE WHEN transaction_type='ADJUST' THEN direction*grams ELSE 0 END),0) AS adjustGrams,
                       COALESCE(SUM(direction*grams),0) AS balanceGrams
                  FROM ink_ledger""" + where + """
                 GROUP BY color_no
                 ORDER BY color_no
                """, args.toArray());
    }

    /** 按色号下钻到罐/批次：批次主表 + 该批次流水聚合，两表 JOIN（成本受 color_no 过滤约束）。 */
    public List<Map<String, Object>> batches(String colorNo) {
        return jdbc.queryForList("""
                SELECT b.batch_id AS batchId, b.batch_no AS batchNo, b.tank_no AS tankNo, b.slot_no AS slotNo, b.color_no AS colorNo,
                       b.status, b.revision, b.remaining_grams AS remainingGrams,
                       COALESCE(SUM(CASE WHEN l.direction>0 THEN l.grams ELSE 0 END),0) AS inGrams,
                       COALESCE(SUM(CASE WHEN l.direction<0 THEN l.grams ELSE 0 END),0) AS outGrams,
                       COALESCE(SUM(CASE WHEN l.transaction_type='ADJUST' THEN l.direction*l.grams ELSE 0 END),0) AS adjustGrams,
                       COALESCE(SUM(l.direction*l.grams),0) AS balanceGrams
                  FROM ink_batch b LEFT JOIN ink_ledger l ON l.batch_id=b.batch_id
                 WHERE b.color_no=?
                 GROUP BY b.batch_id,b.batch_no,b.tank_no,b.slot_no,b.color_no,b.status,b.revision,b.remaining_grams
                 ORDER BY b.tank_no,b.batch_id
                """, InkBatchService.color(colorNo));
    }

    /** Bounded colour-set read, same two-table ledger aggregation as batches(). batch_id is indexed. */
    public List<Map<String,Object>> batchesByColors(java.util.Collection<String> colors) {
        if (colors==null || colors.isEmpty()) return List.of();
        var values=colors.stream().map(InkBatchService::color).distinct().sorted().toList();
        return jdbc.queryForList("""
            SELECT b.batch_id AS batchId,b.color_no AS colorNo,b.status,
                   COALESCE(SUM(l.direction*l.grams),0) AS balanceGrams
            FROM ink_batch b LEFT JOIN ink_ledger l ON l.batch_id=b.batch_id
            WHERE b.color_no IN (
            """+String.join(",",java.util.Collections.nCopies(values.size(),"?"))+") GROUP BY b.batch_id,b.color_no,b.status ORDER BY b.batch_id",values.toArray());
    }

    /** 流水明细：可按色号 / 罐筛选；只读，不可改。 */
    public Map<String, Object> list(String colorNo, Long batchId, int page, int size) {
        var args = new ArrayList<Object>();
        String where = " WHERE 1=1";
        if (colorNo != null && !colorNo.isBlank()) {
            where += " AND l.color_no=?";
            args.add(InkBatchService.color(colorNo));
        }
        if (batchId != null && batchId > 0) {
            where += " AND l.batch_id=?";
            args.add(batchId);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger l" + where, Long.class, args.toArray());
        args.add(size);
        args.add((page - 1) * size);
        var records = jdbc.queryForList("""
                SELECT l.ledger_id AS ledgerId, l.batch_id AS batchId, b.batch_no AS batchNo, b.tank_no AS tankNo, b.slot_no AS slotNo,
                       l.color_no AS colorNo, l.direction, l.transaction_type AS transactionType, l.grams,
                       l.order_id AS orderId, l.source_type AS sourceType, l.source_id AS sourceId, l.source_no AS sourceNo,
                       l.operator_name AS operatorName, l.occurred_at AS occurredAt, l.request_id AS requestId,
                       l.reverse_of AS reverseOf, l.remark
                  FROM ink_ledger l JOIN ink_batch b ON b.batch_id=l.batch_id
                """ + where + """
                 ORDER BY l.ledger_id DESC
                 LIMIT ? OFFSET ?
                """, args.toArray());
        return Map.of("records", records, "total", total == null ? 0 : total);
    }

    /** 反例巡检：罐上 remaining_grams 与账本重算值不一致的批次（正常为空）。 */
    public List<Map<String, Object>> reconcile() {
        return jdbc.queryForList("""
                SELECT b.batch_id AS batchId, b.batch_no AS batchNo, b.color_no AS colorNo,
                       b.remaining_grams AS remainingGrams, COALESCE(SUM(l.direction*l.grams),0) AS ledgerGrams
                  FROM ink_batch b LEFT JOIN ink_ledger l ON l.batch_id=b.batch_id
                 GROUP BY b.batch_id,b.batch_no,b.color_no,b.remaining_grams
                HAVING b.remaining_grams <> COALESCE(SUM(l.direction*l.grams),0)
                """);
    }
}
