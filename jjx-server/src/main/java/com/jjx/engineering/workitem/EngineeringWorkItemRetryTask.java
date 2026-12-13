package com.jjx.engineering.workitem;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 规范发布后复评的定时补跑（dev-20261213-002）：afterCommit 失败或订单稍后才绑定时，
 * 按同一幂等入口重试；失败痕迹写 engineering_work_item.retry_count/last_error。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EngineeringWorkItemRetryTask {
    private final EngineeringWorkItemQuery query;
    private final EngineeringWorkItemReconciler reconciler;

    @Scheduled(cron = "0 */5 * * * ?")
    public void retryOpenSpecPreps() {
        for (Long productId : query.productsWithOpenSpecPrep()) {
            try {
                reconciler.reconcileProduct(productId, null);
            } catch (Exception e) {
                log.error("工程规范准备任务定时复评失败 product={}: {}", productId, e.getMessage(), e);
            }
        }
    }
}
