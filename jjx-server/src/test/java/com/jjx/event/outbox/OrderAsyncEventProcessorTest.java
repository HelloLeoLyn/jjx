package com.jjx.event.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.sales.handover.OrderHandoverSampleService;
import com.jjx.system.utils.SecurityUtils;
import com.jjx.sales.handover.OrderWorkItemDispatchService;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

class OrderAsyncEventProcessorTest {
    private final AsyncEventNotificationService notifications = mock(AsyncEventNotificationService.class);
    private final AsyncPostProcessTx postProcess = mock(AsyncPostProcessTx.class);
    private final OrderWorkItemDispatchService workItems = mock(OrderWorkItemDispatchService.class);
    private final OrderHandoverSampleService samples = mock(OrderHandoverSampleService.class);
    private final OrderAsyncEventProcessor processor = new OrderAsyncEventProcessor(
            notifications, postProcess, workItems, samples, new ObjectMapper());

    private AsyncEventOutboxService.OutboxEvent event(String code) {
        return new AsyncEventOutboxService.OutboxEvent(9L, code, "order", 10L, "SO-10",
                "{\"bizId\":10,\"orderId\":10,\"triggerUserName\":\"tester\"}", code + ":10", 0, 5);
    }

    @Test
    void orderApprovedNotificationUsesOutboxDeliveryKey() {
        processor.handle(event(AsyncEventOutboxService.ORDER_APPROVED));
        verify(notifications).fire(eq(AsyncEventOutboxService.ORDER_APPROVED), anyMap(), eq("outbox:9"));
    }

    @Test
    void postProcessEventsRouteToIndependentTransactionsAndSampleService() {
        processor.handle(event(AsyncEventOutboxService.ORDER_SHORTAGE_RECHECK));
        processor.handle(event(AsyncEventOutboxService.ORDER_STOCK_RESERVE));
        processor.handle(event(AsyncEventOutboxService.ORDER_SAMPLE_CREATE));
        processor.handle(event(AsyncEventOutboxService.ORDER_WORKITEM_DISPATCH));
        verify(postProcess).recheckOrderShortage(10L);
        verify(postProcess).reserveFinishedStock(10L);
        verify(samples).processForOutbox(10L, "tester");
        verify(workItems).dispatchAfterApproval(10L, "tester");
    }

    @Test
    void asyncWorkerBindsTriggerOperatorForAuditFieldsAndClearsIt() {
        doAnswer(invocation -> {
            assertEquals("tester", SecurityUtils.getAsyncActor());
            assertEquals("tester", SecurityUtils.getUsername());
            return null;
        }).when(samples).processForOutbox(10L, "tester");
        processor.handle(event(AsyncEventOutboxService.ORDER_SAMPLE_CREATE));
        assertNull(SecurityUtils.getAsyncActor());
    }
}
