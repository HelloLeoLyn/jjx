package com.jjx.engineering.workitem;

import com.jjx.common.exception.BusinessException;
import com.jjx.sales.confirmation.OrderConfirmation;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 工程工作项派发唯一入口（dev-20261213-002）。
 * 只依赖写模型/读模型/责任矩阵，不依赖 OrderConfirmationService，避免与完成入口循环依赖。
 */
@Component
@RequiredArgsConstructor
public class EngineeringWorkItemDispatcher {
    /** 订单已过商务审核后才派工程任务；草稿/审核中/已驳回不派。 */
    private static final Set<Integer> DRAWABLE_STATUS = Set.of(
            SalesOrderStatusEnum.APPROVED.getValue(),
            SalesOrderStatusEnum.CONFIRMED.getValue(),
            SalesOrderStatusEnum.IN_PRODUCTION.getValue(),
            SalesOrderStatusEnum.SHIPPED.getValue(),
            SalesOrderStatusEnum.COMPLETED.getValue());

    private final EngineeringWorkItemRepository repository;
    private final EngineeringWorkItemQuery query;
    private final EngineeringWorkItemAssignmentResolver assignments;

    /** 审核通过：同产品多明细只建一条 SPEC_PREP；已有有效规范的新出图明细建 DRAWING。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void dispatchForApprovedOrder(long orderId, OrderConfirmation.Summary summary, String operator) {
        for (var line : summary.lines()) {
            var basis = line.assessment().basis();
            if (!query.publishedSpec(basis.productId(), basis.specVersionId())) {
                ensureSpecPrep(basis, operator);
                continue;
            }
            if (line.record() != null && line.record().conclusion() == OrderConfirmation.Conclusion.NEW_DRAWING
                    && line.flow() == OrderConfirmation.Flow.WAITING_DRAWING) {
                ensureDrawing(line.record(), null, operator);
            } else {
                closeOpenDrawing(line.itemId(), "当前明细无需出图或已齐套", operator);
            }
        }
    }

    /** 确认结论更新：先失效未完成 DRAWING，再按新结论决定补派 DRAWING 或 SPEC_PREP。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void onDecision(OrderConfirmation.Record record) {
        if (record == null) return;
        long itemId = record.basis().itemId();
        String operator = record.operator();
        repository.closeOpenForItem(itemId, "确认结论已更新，原工程任务失效", operator);
        if (record.conclusion() != OrderConfirmation.Conclusion.NEW_DRAWING) {
            // 规范准备需求只由发布后的复评器关闭；这里提前关会掩盖「规范仍未发布」的待办。
            return;
        }
        Integer orderStatus = query.orderStatus(record.basis().orderId());
        if (orderStatus == null || !DRAWABLE_STATUS.contains(orderStatus)) return;
        if (query.publishedSpec(record.basis().productId(), record.basis().specVersionId()))
            ensureDrawing(record, null, operator);
        else
            ensureSpecPrep(record.basis(), operator);
    }

    /** 订单取消：未完成 DRAWING 置失效；SPEC_PREP 只关闭该订单的 demand，仍有其他订单需求时保留任务。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int invalidateForOrder(long orderId, String reason, String operator) {
        int closed = repository.closeOpenForOrder(orderId, reason, operator);
        for (var demand : query.demandsForOrder(orderId)) {
            repository.closeDemand(demand.id(), "ORDER_CANCELLED", reason, operator);
            repository.closeSpecPrepIfEmpty(demand.workItemId(), "关联订单已全部取消", operator);
        }
        return closed;
    }

    /** 重开：按当前确认事实新建一条 DRAWING，旧任务保留。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public EngineeringWorkItem.Task reopenDrawing(EngineeringWorkItem.Task old, OrderConfirmation.Record record, String operator) {
        if (old.type() != EngineeringWorkItem.Type.DRAWING)
            throw new BusinessException("只有工程出图任务可以重开");
        if (record == null || record.conclusion() != OrderConfirmation.Conclusion.NEW_DRAWING)
            throw new BusinessException("当前结论不是新出图，不能重开出图任务");
        return ensureDrawing(record, old.id(), operator);
    }

    /** 产品出现待规范准备任务时，确保一条产品级任务并挂上明细 demand。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public EngineeringWorkItem.Task ensureSpecPrep(OrderConfirmation.Basis basis, String operator) {
        EngineeringWorkItem.Task task = query.openSpecPrep(basis.productId());
        if (task == null) {
            var assignment = assignments.resolve(basis.productId());
            var chosen = query.itemEngineer(basis.itemId());
            Long assigneeId = assignment.assigneeId();
            String assigneeName = assignment.assigneeName();
            if (chosen != null && chosen.get("engineerId") != null) {
                assigneeId = ((Number) chosen.get("engineerId")).longValue();
                assigneeName = String.valueOf(chosen.get("engineerName"));
            }
            var candidate = new EngineeringWorkItem.Task(0, EngineeringWorkItem.Type.SPEC_PREP,
                    EngineeringWorkItem.Status.PENDING, basis.productId(), basis.orderId(), null,
                    assignment.groupKey(), assigneeId, assigneeName,
                    assigneeId == null ? null : operator,
                    assigneeId == null ? null : java.time.LocalDateTime.now(), "NORMAL",
                    query.expectDate(basis.orderId(), basis.itemId()), null, null, null,
                    nullSafe(basis.customerVersion()), nullSafe(basis.changeDescription()), null,
                    null, 0, null, 0, null, null, null, null, null, null, operator, null, null);
            try {
                long id = repository.insert(candidate);
                task = query.findTask(id);
            } catch (BusinessException duplicate) {
                task = query.openSpecPrep(basis.productId());
                if (task == null) throw duplicate;
            }
        }
        if (query.demand(task.id(), basis.itemId()) == null) {
            repository.insertDemand(new EngineeringWorkItem.Demand(0, task.id(), basis.orderId(), basis.itemId(),
                    null, basis.specVersionId(), basis.fingerprint(), nullSafe(basis.customerVersion()),
                    nullSafe(basis.changeDescription()), query.expectDate(basis.orderId(), basis.itemId()),
                    EngineeringWorkItem.DemandStatus.PENDING, null, null, operator, null));
        } else {
            var demand = query.demand(task.id(), basis.itemId());
            repository.updateDemandFacts(demand.id(), null, basis.specVersionId(), basis.fingerprint(),
                    nullSafe(basis.customerVersion()), nullSafe(basis.changeDescription()),
                    query.expectDate(basis.orderId(), basis.itemId()));
        }
        return task;
    }

    /** 新出图明细建 DRAWING；无有效已发布规范时禁止派发。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public EngineeringWorkItem.Task ensureDrawing(OrderConfirmation.Record record, Long reopenFromId, String operator) {
        if (record == null || record.conclusion() != OrderConfirmation.Conclusion.NEW_DRAWING)
            throw new BusinessException("只有新出图结论才能生成工程出图任务");
        if (record.basis().specVersionId() == null
                || !query.publishedSpec(record.basis().productId(), record.basis().specVersionId()))
            throw new BusinessException("该产品没有已发布的作业规范版本，不能派发工程出图任务");
        EngineeringWorkItem.Task existing = query.openForItem(record.basis().itemId());
        if (existing != null) {
            if (Objects.equals(existing.confirmationRecordId(), record.id())
                    && Objects.equals(existing.specVersionId(), record.basis().specVersionId()))
                return existing;
            repository.close(existing.id(), EngineeringWorkItem.Status.INVALID,
                    "确认结论或工程基准已更新，原出图任务失效", operator);
        }
        var assignment = assignments.resolve(record.basis().productId());
        var chosen = query.itemEngineer(record.basis().itemId());
        Long assigneeId = assignment.assigneeId();
        String assigneeName = assignment.assigneeName();
        if (chosen != null && chosen.get("engineerId") != null) {
            assigneeId = ((Number) chosen.get("engineerId")).longValue();
            assigneeName = String.valueOf(chosen.get("engineerName"));
        }
        var task = new EngineeringWorkItem.Task(0, EngineeringWorkItem.Type.DRAWING,
                EngineeringWorkItem.Status.PENDING, record.basis().productId(), record.basis().orderId(),
                record.basis().itemId(), assignment.groupKey(), assigneeId, assigneeName,
                assigneeId == null ? null : operator,
                assigneeId == null ? null : java.time.LocalDateTime.now(), "NORMAL",
                query.expectDate(record.basis().orderId(), record.basis().itemId()),
                record.basis().specVersionId(), record.id(), record.basis().fingerprint(),
                nullSafe(record.basis().customerVersion()), nullSafe(record.basis().changeDescription()),
                record.historyId(), null, 0, null, 0, null, null, null,
                existing == null ? reopenFromId : Long.valueOf(existing.id()), null, null, operator, null, null);
        try {
            long id = repository.insert(task);
            var created = query.findTask(id);
            repository.insertDemand(new EngineeringWorkItem.Demand(0, id, record.basis().orderId(),
                    record.basis().itemId(), record.id(), record.basis().specVersionId(),
                    record.basis().fingerprint(), nullSafe(record.basis().customerVersion()),
                    nullSafe(record.basis().changeDescription()),
                    query.expectDate(record.basis().orderId(), record.basis().itemId()),
                    EngineeringWorkItem.DemandStatus.PENDING, null, null, operator, null));
            return created;
        } catch (BusinessException duplicate) {
            EngineeringWorkItem.Task current = query.openForItem(record.basis().itemId());
            if (current != null) return current;
            throw duplicate;
        }
    }

    private void closeOpenDrawing(long itemId, String reason, String operator) {
        EngineeringWorkItem.Task open = query.openForItem(itemId);
        if (open != null) repository.close(open.id(), EngineeringWorkItem.Status.INVALID, reason, operator);
    }

    private static String nullSafe(String value) { return value == null ? "" : value; }
}
