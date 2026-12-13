package com.jjx.engineering.workitem;

import com.jjx.sales.confirmation.OrderConfirmation;
import com.jjx.sales.confirmation.OrderConfirmationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/**
 * 规范发布后的复评器（dev-20261213-002）：只处理 SPEC_PREP 的 demand。
 * 幂等：规范已发布且明细已绑定后，按确认子流程当前 flow 关闭 demand / 转出图 / 等待下次重试。
 * 发布事务提交后由 afterCommit 调用；失败由定时任务按同一入口重试并写 retry_count/last_error。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EngineeringWorkItemReconciler {
    private final EngineeringWorkItemRepository repository;
    private final EngineeringWorkItemQuery query;
    private final EngineeringWorkItemDispatcher dispatcher;
    private final OrderConfirmationService confirmations;

    /** versionId 为空表示定时补跑，接受当前已绑定的任一已发布版本。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public int reconcileProduct(long productId, Long versionId) {
        int closed = 0;
        for (EngineeringWorkItem.Task task : query.openSpecPreps(productId)) {
            try {
                for (EngineeringWorkItem.Demand demand : query.demands(task.id())) {
                    if (demand.status() != EngineeringWorkItem.DemandStatus.PENDING) continue;
                    Map<String, Object> item = query.orderItem(demand.orderId(), demand.orderItemId());
                    if (item == null) {
                        repository.closeDemand(demand.id(), "ORDER_ITEM_MISSING", "订单明细已不存在", "system");
                        closed++;
                        continue;
                    }
                    Integer orderStatus = query.orderStatus(demand.orderId());
                    if (orderStatus == null || orderStatus == com.jjx.sales.enums.SalesOrderStatusEnum.CANCELLED.getValue()) {
                        repository.closeDemand(demand.id(), "ORDER_CANCELLED", "订单已取消", "system");
                        closed++;
                        continue;
                    }
                    Long bound = item.get("specVersionId") == null ? null : ((Number) item.get("specVersionId")).longValue();
                    if (bound == null || !query.publishedSpec(productId, bound)) {
                        repository.noteDemandRetry(demand.id(), "等待订单明细绑定已发布作业规范版本");
                        continue;
                    }
                    if (versionId != null && !versionId.equals(bound)) {
                        repository.noteDemandRetry(demand.id(), "等待订单明细绑定本次发布版本");
                        continue;
                    }
                    OrderConfirmation.Summary summary = confirmations.summary(demand.orderId());
                    OrderConfirmation.Line line = summary.lines().stream()
                            .filter(l -> l.itemId() == demand.orderItemId()).findFirst().orElse(null);
                    if (line == null || line.flow() == OrderConfirmation.Flow.UNDECIDED
                            || line.flow() == OrderConfirmation.Flow.WAITING_APPROVAL) {
                        repository.noteDemandRetry(demand.id(), "确认结论尚未具备复评条件");
                        continue;
                    }
                    if (line.flow() == OrderConfirmation.Flow.WAITING_DRAWING) {
                        dispatcher.ensureDrawing(line.record(), null, "system");
                        repository.closeDemand(demand.id(), "DRAWING", "规范已发布并绑定，转工程出图", "system");
                    } else {
                        repository.closeDemand(demand.id(), "READY", "规范已发布并绑定，复评通过", "system");
                    }
                    closed++;
                }
                repository.closeSpecPrepIfEmpty(task.id(), "规范已发布并绑定，复评完成", "system");
            } catch (Exception e) {
                log.error("工程规范准备任务复评失败 task={} product={}: {}", task.id(), productId, e.getMessage(), e);
                repository.recordRetry(task.id(), abbreviate(e.getMessage()));
            }
        }
        return closed;
    }

    private static String abbreviate(String message) {
        if (message == null) return "复评失败";
        return message.length() <= 480 ? message : message.substring(0, 480);
    }
}
