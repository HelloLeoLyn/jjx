package com.jjx.engineering.workitem;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 规范发布后触发器（dev-20261213-002）：只在发布事务提交后复评 SPEC_PREP，避免回滚的版本被工程任务消费。
 * 复评失败不阻断发布；失败写 retry_count/last_error，由定时任务重试。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EngineeringWorkItemPublishHook {
    private final EngineeringWorkItemReconciler reconciler;

    public void afterPublish(long productId, long versionId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    run(productId, versionId);
                }
            });
        } else {
            run(productId, versionId);
        }
    }

    private void run(long productId, long versionId) {
        try {
            reconciler.reconcileProduct(productId, versionId);
        } catch (Exception e) {
            log.error("工程任务复评失败（规范已发布，待定时重试）product={} version={}: {}",
                    productId, versionId, e.getMessage(), e);
        }
    }
}
