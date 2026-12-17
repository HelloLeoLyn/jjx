package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 油墨流水写模型：ink_ledger 只增不改，不提供 update/delete。
 * 结存一律由 {@link #balance(long)} / 按色号聚合重算，不另存余额表。
 */
@Repository
@RequiredArgsConstructor
public class InkLedgerRepository {
    private final JdbcTemplate jdbc;

    /** 罐状态快照：写流水前先锁行，串行化同一罐的并发入出库。 */
    public record BatchState(long batchId, String batchNo, String tankNo, String colorNo, String status, int revision) {}

    /** 流水行：REVERSE 需要读取原流水的方向/克重/色号。 */
    public record Row(long ledgerId, long batchId, String colorNo, int direction, InkLedgerType type,
                      BigDecimal grams, Long orderId, String requestId, Long reverseOf) {}

    /** 一次流水写入参数；grams 恒为正，direction 表达方向。returnOf 仅退回流水关联原领用。 */
    public record Write(String requestId, long batchId, String colorNo, int direction, InkLedgerType type,
                        BigDecimal grams, Long orderId, String sourceType, Long sourceId, String sourceNo,
                        Long operatorId, String operatorName, LocalDateTime occurredAt, String remark, Long reverseOf,
                        Long returnOf) {
        public Write(String requestId, long batchId, String colorNo, int direction, InkLedgerType type,
                     BigDecimal grams, Long orderId, String sourceType, Long sourceId, String sourceNo,
                     Long operatorId, String operatorName, LocalDateTime occurredAt, String remark, Long reverseOf) {
            this(requestId, batchId, colorNo, direction, type, grams, orderId, sourceType, sourceId, sourceNo,
                    operatorId, operatorName, occurredAt, remark, reverseOf, null);
        }
    }

    public BatchState lock(long batchId) {
        List<BatchState> rows = jdbc.query(
                "SELECT batch_id,batch_no,tank_no,color_no,status,revision FROM ink_batch WHERE batch_id=? FOR UPDATE",
                (rs, n) -> new BatchState(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getInt(6)),
                batchId);
        if (rows.isEmpty()) throw new BusinessException(404, "油墨罐不存在");
        return rows.getFirst();
    }

    /** 罐结存 = SUM(direction*grams) GROUP BY batch_id。 */
    public BigDecimal balance(long batchId) {
        BigDecimal value = jdbc.queryForObject(
                "SELECT COALESCE(SUM(direction*grams),0) FROM ink_ledger WHERE batch_id=?", BigDecimal.class, batchId);
        return value == null ? BigDecimal.ZERO : value;
    }

    public Row find(long ledgerId) {
        List<Row> rows = jdbc.query("SELECT ledger_id,batch_id,color_no,direction,transaction_type,grams,order_id,request_id,reverse_of FROM ink_ledger WHERE ledger_id=?",
                (rs, n) -> read(rs), ledgerId);
        if (rows.isEmpty()) throw new BusinessException(404, "油墨流水不存在");
        return rows.getFirst();
    }

    public Row findByRequest(String requestId) {
        List<Row> rows = jdbc.query("SELECT ledger_id,batch_id,color_no,direction,transaction_type,grams,order_id,request_id,reverse_of FROM ink_ledger WHERE request_id=?",
                (rs, n) -> read(rs), requestId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public boolean existsRequest(String requestId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger WHERE request_id=?", Integer.class, requestId) > 0;
    }

    /**
     * 当前有效的入库流水（未被红冲）；配方总重/色号纠错时先冲销它。
     * 分两步查再在内存过滤：MySQL 临时表不允许同一语句二次打开（测试夹具用临时表）。
     */
    public Row activeInbound(long batchId) {
        List<Row> rows = jdbc.query("""
                SELECT ledger_id,batch_id,color_no,direction,transaction_type,grams,order_id,request_id,reverse_of
                  FROM ink_ledger WHERE batch_id=? AND transaction_type='IN' ORDER BY ledger_id DESC
                """, (rs, n) -> read(rs), batchId);
        if (rows.isEmpty()) return null;
        List<Long> reversedIds = jdbc.queryForList(
                "SELECT reverse_of FROM ink_ledger WHERE batch_id=? AND reverse_of IS NOT NULL", Long.class, batchId);
        for (Row row : rows) if (!reversedIds.contains(row.ledgerId())) return row;
        return null;
    }

    /** 该罐的流水条数：用来判断色号纠错是否发生在“尚未发生出入库”的新批次上。 */
    public int count(long batchId) {
        Integer value = jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=?", Integer.class, batchId);
        return value == null ? 0 : value;
    }

    /** 该流水是否已被红冲；同一行只允许红冲一次。 */
    public boolean reversed(long ledgerId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger WHERE reverse_of=?", Integer.class, ledgerId) > 0;
    }

    public long insert(Write write) {
        if (write.returnOf() != null) {
            jdbc.update("""
                    INSERT INTO ink_ledger(request_id,batch_id,color_no,direction,transaction_type,grams,order_id,
                                           source_type,source_id,source_no,operator_id,operator_name,occurred_at,remark,reverse_of,return_of,create_time)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(3))
                    """, write.requestId(), write.batchId(), write.colorNo(), write.direction(), write.type().name(),
                    write.grams(), write.orderId(), write.sourceType(), write.sourceId(), write.sourceNo(),
                    write.operatorId(), write.operatorName(), write.occurredAt(), write.remark(), write.reverseOf(), write.returnOf());
        } else {
            jdbc.update("""
                    INSERT INTO ink_ledger(request_id,batch_id,color_no,direction,transaction_type,grams,order_id,
                                           source_type,source_id,source_no,operator_id,operator_name,occurred_at,remark,reverse_of,create_time)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(3))
                    """, write.requestId(), write.batchId(), write.colorNo(), write.direction(), write.type().name(),
                    write.grams(), write.orderId(), write.sourceType(), write.sourceId(), write.sourceNo(),
                    write.operatorId(), write.operatorName(), write.occurredAt(), write.remark(), write.reverseOf());
        }
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (id == null) throw new BusinessException("油墨流水保存失败");
        return id;
    }

    /** 原领用流水已退回的累计量；每次退回均由引用原 OUT 的 RETURN 流水累计。 */
    public BigDecimal returned(long originalLedgerId) {
        BigDecimal value = jdbc.queryForObject(
                "SELECT COALESCE(SUM(grams),0) FROM ink_ledger WHERE return_of=? AND transaction_type='RETURN'",
                BigDecimal.class, originalLedgerId);
        return value == null ? BigDecimal.ZERO : value;
    }

    private Row read(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Row(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4),
                InkLedgerType.valueOf(rs.getString(5)), rs.getBigDecimal(6),
                rs.getObject(7) == null ? null : rs.getLong(7), rs.getString(8),
                rs.getObject(9) == null ? null : rs.getLong(9));
    }
}
