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

    /** 打样领用：order_id 为空，来源/轮次/工序/需求行显式落库，不冒充生产工单。 */
    public long insertSample(String requestId, long batchId, String tankNo, String colorNo, BigDecimal grams,
                             String actor, LocalDateTime usedAt, String remark, long sampleOrderId,
                             String sampleOrderNo, int roundNo, long processId, long lineId) {
        jdbc.update("""
                INSERT INTO ink_usage(request_id,batch_id,order_id,order_no,tank_no,color_no,grams,used_by,used_at,remark,create_time,
                                      usage_kind,source_type,source_id,source_no,source_round_no,source_process_id,demand_line_id)
                VALUES(?,?,NULL,NULL,?,?,?,?,?,?,NOW(3),'USE','ENGINEERING_SAMPLE',?,?,?,?,?)
                """, requestId, batchId, tankNo, colorNo, grams, actor, usedAt, remark, sampleOrderId, sampleOrderNo,
                roundNo, processId, lineId);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (id == null) throw new BusinessException("打样用墨记录保存失败");
        return id;
    }

    /** 打样退回：新增 RETURN 记录引用原 USE；原记录保留。 */
    public long insertReturn(String requestId, long originalUsageId, long batchId, String tankNo, String colorNo,
                             BigDecimal grams, String actor, LocalDateTime usedAt, String remark, long sampleOrderId,
                             String sampleOrderNo, Integer roundNo, Long processId, Long demandLineId) {
        jdbc.update("""
                INSERT INTO ink_usage(request_id,batch_id,order_id,order_no,tank_no,color_no,grams,used_by,used_at,remark,create_time,
                                      usage_kind,return_of_usage_id,source_type,source_id,source_no,source_round_no,source_process_id,demand_line_id)
                VALUES(?,?,NULL,NULL,?,?,?,?,?,?,NOW(3),'RETURN',?,'ENGINEERING_SAMPLE',?,?,?,?,?)
                """, requestId, batchId, tankNo, colorNo, grams, actor, usedAt, remark, originalUsageId, sampleOrderId,
                sampleOrderNo, roundNo, processId, demandLineId);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (id == null) throw new BusinessException("打样退回记录保存失败");
        return id;
    }
}
