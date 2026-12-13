package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 写模型：用墨记录只增不改；罐剩余量由 InkLedgerService 的 OUT 流水重算，不在此直接扣减。 */
@Repository
@RequiredArgsConstructor
public class InkUsageRepository {
    private final JdbcTemplate jdbc;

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
