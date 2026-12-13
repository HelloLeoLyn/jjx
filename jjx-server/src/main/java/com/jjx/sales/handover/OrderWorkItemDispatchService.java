package com.jjx.sales.handover;

import com.jjx.engineering.workitem.EngineeringWorkItemDispatcher;
import com.jjx.sales.confirmation.OrderConfirmationService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 审核通过后工程任务派发（dev-20261213-003 返工）：独立事务重新读取确认 summary 后调用 002 Dispatcher。
 * 派发失败只写 work_item_dispatch_error 并抛给调用方；afterCommit 外层 catch，不影响审核状态。
 */
@Service
@RequiredArgsConstructor
public class OrderWorkItemDispatchService {
    private final OrderConfirmationService confirmations;
    private final EngineeringWorkItemDispatcher dispatcher;
    private final JdbcTemplate jdbc;
    private final OrderWorkItemDispatchErrorWriter errorWriter;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void dispatchAfterApproval(long orderId) {
        try {
            String operator = SecurityUtils.getUsername();
            if (operator == null || operator.isBlank()) operator = "system";
            dispatcher.dispatchForApprovedOrder(orderId, confirmations.summary(orderId), operator);
            jdbc.update("UPDATE sales_order SET work_item_dispatch_error=NULL WHERE order_id=?", orderId);
        } catch (RuntimeException e) {
            errorWriter.record(orderId, e.getMessage());
            throw e;
        }
    }
}
