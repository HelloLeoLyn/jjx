package com.jjx.event.outbox;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 审核后处理独立 worker（dev-20261215-003）。
 *
 * <p>不在请求线程执行；每条事件 CAS 抢占后在各自服务事务内处理，失败按退避重试，
 * 重试次数用尽置失败，交由现有交接页人工重试。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AsyncEventOutboxWorker {
    private static final int BATCH_SIZE = 20;

    private final AsyncEventOutboxService outbox;
    private final OrderAsyncEventProcessor processor;

    @Scheduled(fixedDelayString = "${jjx.async-event.poll-interval-ms:3000}")
    public void poll() {
        try {
            outbox.recoverStale();
        } catch (Exception e) {
            log.warn("异步事件超时回收失败: {}", e.getMessage());
        }
        try {
            for (Long id : outbox.findDueIds(BATCH_SIZE)) {
                if (!outbox.claim(id)) continue;
                AsyncEventOutboxService.OutboxEvent event = outbox.load(id);
                if (event == null) continue;
                try {
                    processor.handle(event);
                } catch (Exception e) {
                    log.error("异步事件处理失败: id={}, eventCode={}, retry={}, error={}",
                            id, event.eventCode(), event.retryCount() + 1, e.getMessage(), e);
                    try {
                        outbox.markRetry(id, e.getMessage());
                    } catch (Exception markError) {
                        log.error("异步事件记录失败状态失败: id={}, {}", id, markError.getMessage());
                    }
                    continue;
                }
                try {
                    outbox.markSuccess(id);
                } catch (Exception e) {
                    log.error("异步事件标记成功失败，等待超时回收重试: id={}, {}", id, e.getMessage());
                }
            }
        } catch (Exception e) {
            log.error("异步事件轮询失败: {}", e.getMessage(), e);
        }
    }
}
