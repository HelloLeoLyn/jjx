package com.jjx.event.outbox;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.sales.handover.OrderHandoverSampleService;
import com.jjx.sales.handover.OrderWorkItemDispatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 订单审核/客户回签等异步事件的处理器分发（dev-20261215-003）。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderAsyncEventProcessor {
    private final AsyncEventNotificationService notifications;
    private final AsyncPostProcessTx postProcessTx;
    private final OrderWorkItemDispatchService workItemDispatch;
    private final OrderHandoverSampleService handoverSamples;
    private final ObjectMapper objectMapper;

    public void handle(AsyncEventOutboxService.OutboxEvent event) {
        Map<String, Object> payload = parsePayload(event.payload());
        switch (event.eventCode()) {
            case AsyncEventOutboxService.ORDER_APPROVED,
                 AsyncEventOutboxService.ORDER_CONFIRMED ->
                    notifications.fire(event.eventCode(), payload, "outbox:" + event.id());
            case AsyncEventOutboxService.ORDER_SHORTAGE_RECHECK ->
                    postProcessTx.recheckOrderShortage(orderId(event, payload));
            case AsyncEventOutboxService.ORDER_STOCK_RESERVE ->
                    postProcessTx.reserveFinishedStock(orderId(event, payload));
            case AsyncEventOutboxService.ORDER_WORKITEM_DISPATCH ->
                    workItemDispatch.dispatchAfterApproval(orderId(event, payload), operator(payload));
            case AsyncEventOutboxService.ORDER_SAMPLE_CREATE ->
                    handoverSamples.processForOutbox(orderId(event, payload));
            default -> throw new IllegalStateException("未知异步事件: " + event.eventCode());
        }
    }

    private Map<String, Object> parsePayload(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("异步事件载荷解析失败: " + e.getMessage(), e);
        }
    }

    private static long orderId(AsyncEventOutboxService.OutboxEvent event, Map<String, Object> payload) {
        if (event.bizId() != null) return event.bizId();
        Object value = payload.get("orderId");
        if (value instanceof Number number) return number.longValue();
        if (value != null) {
            try {
                return Long.parseLong(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        throw new IllegalStateException("异步订单事件缺少订单ID: " + event.eventCode());
    }

    private static String operator(Map<String, Object> payload) {
        Object value = payload.get("triggerUserName");
        return value == null || String.valueOf(value).isBlank() ? "system" : String.valueOf(value);
    }
}
