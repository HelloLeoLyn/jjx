package com.jjx.event.outbox;

import com.jjx.event.impl.LocalEventPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

/** 异步事件通知投递：独立事务，失败回滚后可重试；按 outbox 行号去重。 */
@Service
@RequiredArgsConstructor
public class AsyncEventNotificationService {
    private final LocalEventPublisher eventPublisher;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void fire(String eventCode, Map<String, Object> payload, String deliveryKey) {
        eventPublisher.fireIdempotent(eventCode, payload, deliveryKey);
    }
}
