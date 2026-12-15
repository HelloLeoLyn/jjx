package com.jjx.inventory.task;

import com.jjx.event.outbox.AsyncEventOutboxService;
import com.jjx.event.outbox.AsyncPostProcessTx;
import com.jjx.inventory.service.InventoryAlertService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.Mockito.*;

class InventoryAlertTaskTest {
    @Test
    void dirtyMarkerRunsSingleGlobalShortageRefresh() {
        InventoryAlertService alerts = mock(InventoryAlertService.class);
        AsyncEventOutboxService outbox = mock(AsyncEventOutboxService.class);
        AsyncPostProcessTx postProcess = mock(AsyncPostProcessTx.class);
        when(outbox.findDueIds(AsyncEventOutboxService.SHORTAGE_GLOBAL_DIRTY, 5)).thenReturn(List.of(7L));
        when(outbox.claim(7L)).thenReturn(true);
        var task = new InventoryAlertTask(alerts, outbox, postProcess);

        task.refreshGlobalShortage();

        verify(postProcess).refreshGlobalShortage();
        verify(outbox).markSuccess(7L);
        verifyNoInteractions(alerts);
    }
}
