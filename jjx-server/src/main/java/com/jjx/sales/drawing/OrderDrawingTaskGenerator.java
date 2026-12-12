package com.jjx.sales.drawing;

import com.jjx.common.exception.BusinessException;
import com.jjx.sales.confirmation.OrderConfirmation;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

/**
 * 出图任务生成/失效的唯一入口（dev-20261212-016）。
 * 由确认结论变更（decide）与订单审核通过/取消调用；不依赖出图任务服务，避免与完成入口形成循环依赖。
 */
@Component
@RequiredArgsConstructor
public class OrderDrawingTaskGenerator {
    /** 订单已过商务审核后才有工程出图；草稿/审核中/已驳回不派任务。 */
    private static final Set<Integer> DRAWABLE_STATUS = Set.of(
            SalesOrderStatusEnum.APPROVED.getValue(),
            SalesOrderStatusEnum.CONFIRMED.getValue(),
            SalesOrderStatusEnum.IN_PRODUCTION.getValue(),
            SalesOrderStatusEnum.SHIPPED.getValue(),
            SalesOrderStatusEnum.COMPLETED.getValue());

    private final OrderDrawingTaskRepository repository;
    private final OrderDrawingTaskQuery query;

    /** 一个明细同一时刻最多一条待出图任务；已有未完成任务时拒绝重复发起。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public long create(OrderConfirmation.Record record, Long reopenFromTaskId, String operator) {
        if (record == null || record.conclusion() != OrderConfirmation.Conclusion.NEW_DRAWING)
            throw new BusinessException("只有新出图结论才能生成工程出图任务");
        if (record.basis().specVersionId() == null)
            throw new BusinessException("订单明细未绑定有效作业规范版本，不能派发工程出图任务");
        if (query.openForItem(record.basis().itemId()) != null)
            throw new BusinessException("该明细已有未完成的出图任务，不能重复发起");
        var task = new OrderDrawingTask.Task(0, record.basis().orderId(), record.basis().itemId(),
                record.basis().customerId(), record.basis().productId(), record.basis().specVersionId(),
                record.id(), record.basis().fingerprint(), nullSafe(record.basis().customerVersion()),
                nullSafe(record.basis().changeDescription()), record.historyId(),
                query.expectDate(record.basis().orderId(), record.basis().itemId()),
                OrderDrawingTask.Status.PENDING, null, 0, null, null, reopenFromTaskId, null, null,
                operator, null);
        return repository.insert(task);
    }

    /**
     * 确认结论更新：先把该明细未完成出图任务置失效，再按新结论决定是否补派。
     * 订单仍在草稿/审核中/已驳回或已取消时不派任务，等审核通过或人工发起。
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onDecision(OrderConfirmation.Record record) {
        if (record == null) return;
        long itemId = record.basis().itemId();
        repository.closeOpenForItem(itemId, OrderDrawingTask.Status.INVALID,
                "确认结论已更新，原出图任务失效", record.operator());
        if (record.conclusion() != OrderConfirmation.Conclusion.NEW_DRAWING) return;
        Integer orderStatus = query.orderStatus(record.basis().orderId());
        if (orderStatus == null || !DRAWABLE_STATUS.contains(orderStatus)) return;
        create(record, null, record.operator());
    }

    /** 订单取消：未完成任务全部失效，保留原行与原因。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int invalidateForOrder(long orderId, String reason, String operator) {
        return repository.closeOpenForOrder(orderId, OrderDrawingTask.Status.INVALID, reason, operator);
    }

    private static String nullSafe(String value) { return value == null ? "" : value; }
}
