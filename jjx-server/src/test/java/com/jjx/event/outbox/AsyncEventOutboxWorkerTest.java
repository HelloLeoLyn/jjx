package com.jjx.event.outbox;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.Mockito.*;

class AsyncEventOutboxWorkerTest {
    @Test
    void successAndFailureUpdateOutboxAndDoNotStopOtherEvents() {
        AsyncEventOutboxService outbox = mock(AsyncEventOutboxService.class);
        OrderAsyncEventProcessor processor = mock(OrderAsyncEventProcessor.class);
        AsyncEventOutboxService.OutboxEvent first = new AsyncEventOutboxService.OutboxEvent(
                1L, AsyncEventOutboxService.ORDER_APPROVED, "order", 10L, "SO-10", "{}", "a", 0, 5);
        AsyncEventOutboxService.OutboxEvent second = new AsyncEventOutboxService.OutboxEvent(
                2L, AsyncEventOutboxService.ORDER_SAMPLE_CREATE, "order", 10L, "SO-10", "{}", "b", 0, 5);
        when(outbox.findDueIds(20)).thenReturn(List.of(1L, 2L));
        when(outbox.claim(1L)).thenReturn(true);
        when(outbox.claim(2L)).thenReturn(true);
        when(outbox.load(1L)).thenReturn(first);
        when(outbox.load(2L)).thenReturn(second);
        doThrow(new IllegalStateException("boom")).when(processor).handle(second);

        new AsyncEventOutboxWorker(outbox, processor).poll();

        verify(outbox).recoverStale();
        verify(processor).handle(first);
        verify(processor).handle(second);
        verify(outbox).markSuccess(1L);
        verify(outbox).markRetry(2L, "boom");
    }
}
