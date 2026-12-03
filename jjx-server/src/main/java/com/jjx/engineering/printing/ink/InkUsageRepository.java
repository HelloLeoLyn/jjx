package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 写模型：用墨记录只增不改；扣减与记录同事务。 */
@Repository
@RequiredArgsConstructor
public class InkUsageRepository {
    private final JdbcTemplate jdbc;

    /** 条件扣减：仅可用罐且剩余足够才成功；扣到 0 自动置用完。 */
    public int deduct(long batchId, BigDecimal grams, String actor) {
        return jdbc.update("""
                UPDATE ink_batch
                   SET remaining_grams=remaining_grams-?,
                       status=CASE WHEN remaining_grams-?=0 THEN 'EXHAUSTED' ELSE status END,
                       revision=revision+1, update_by=?, update_time=NOW(3)
                 WHERE batch_id=? AND status='AVAILABLE' AND remaining_grams>=?
                """, grams, grams, actor, batchId, grams);
    }

    public long insert(String requestId, long batchId, long orderId, String orderNo, String tankNo,
                       String colorNo, BigDecimal grams, String actor, LocalDateTime usedAt, String remark) {
        jdbc.update("""
                INSERT INTO ink_usage(request_id,batch_id,order_id,order_no,tank_no,color_no,grams,used_by,used_at,remark,create_time)
                VALUES(?,?,?,?,?,?,?,?,?,?,NOW(3))
                """, requestId, batchId, orderId, orderNo, tankNo, colorNo, grams, actor, usedAt, remark);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (id == null) throw new BusinessException("用墨记录保存失败");
        return id;
    }
}
