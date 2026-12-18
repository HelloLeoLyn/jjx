package com.jjx.sales.handover;

import com.jjx.common.constant.LogActions;
import com.jjx.sales.domain.dto.SalesOrderBatchSampleDTO;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SampleOrderStatusEnum;
import com.jjx.sales.service.ISampleOrderService;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.domain.entity.SysOperLog;
import com.jjx.system.service.LogSaveService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** 单次打样创建事务：独立事务，失败只回滚样品单，不影响审核或失败记录。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderHandoverSampleCreateTx {
    private final ISampleOrderService sampleOrders;
    private final LogSaveService logSaveService;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void create(long orderId, SalesOrderBatchSampleDTO dto) {
        List<SalesOrder> created = sampleOrders.createBatchFromSalesOrder(orderId, dto);
        for (SalesOrder sample : created) {
            writeAutoCreateLog(sample, orderId);
        }
    }

    /** 交接后自动建单不经过 Controller，补一条带来源订单 traceId 的创建流水。 */
    private void writeAutoCreateLog(SalesOrder sample, long sourceOrderId) {
        if (sample == null || sample.getOrderId() == null) return;
        try {
            SysOperLog operLog = new SysOperLog();
            operLog.setModule("样品单管理");
            operLog.setBusinessType(BusinessType.INSERT.getCode());
            operLog.setOperUrl("sample.create.auto");
            operLog.setBizType("sample");
            operLog.setBizId(String.valueOf(sample.getOrderId()));
            operLog.setTraceId(sample.getTraceId());
            operLog.setBizStatus(SampleOrderStatusEnum.CREATED.getLabel());
            operLog.setAction(LogActions.SAMPLE_CREATE_AUTO);
            StringBuilder message = new StringBuilder("系统自动创建样品单");
            if (sample.getOrderNo() != null && !sample.getOrderNo().isBlank()) {
                message.append(" ").append(sample.getOrderNo());
            }
            if (sample.getSourceNo() != null && !sample.getSourceNo().isBlank()) {
                message.append("，来源 ").append(sample.getSourceNo());
            } else {
                message.append("，来源销售订单ID ").append(sourceOrderId);
            }
            operLog.setOperParam(message.toString());
            operLog.setStatus(1);
            operLog.setCreateTime(LocalDateTime.now());
            try {
                operLog.setUserId(SecurityUtils.getUserId());
                operLog.setUsername(SecurityUtils.getUsername());
                operLog.setRealName(SecurityUtils.getRealName());
            } catch (Exception ignored) {
            }
            logSaveService.saveOperLog(operLog);
        } catch (Exception e) {
            log.warn("记录系统自动创建样品单日志失败: sampleOrderId={}, err={}",
                    sample.getOrderId(), e.getMessage());
        }
    }
}
