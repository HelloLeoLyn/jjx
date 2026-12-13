package com.jjx.sales.handover;

import com.jjx.engineering.workitem.EngineeringWorkItemDispatcher;
import com.jjx.sales.confirmation.OrderConfirmationService;
import com.jjx.system.utils.SecurityUtils;
import org.mockito.MockedStatic;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 审核后派发：成功清错误；失败写错误并抛出，供 afterCommit 外层 catch。 */
class OrderWorkItemDispatchServiceTest {
    @Test
    void successClearsDispatchError() {
        var confirmations = mock(OrderConfirmationService.class);
        var dispatcher = mock(EngineeringWorkItemDispatcher.class);
        var jdbc = mock(JdbcTemplate.class);
        var writer = mock(OrderWorkItemDispatchErrorWriter.class);
        var service = new OrderWorkItemDispatchService(confirmations, dispatcher, jdbc, writer);

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester");
            service.dispatchAfterApproval(1L);
        }

        verify(dispatcher).dispatchForApprovedOrder(eq(1L), any(), anyString());
        verify(jdbc).update("UPDATE sales_order SET work_item_dispatch_error=NULL WHERE order_id=?", 1L);
        verifyNoInteractions(writer);
    }

    @Test
    void failureWritesErrorAndRethrows() {
        var confirmations = mock(OrderConfirmationService.class);
        var dispatcher = mock(EngineeringWorkItemDispatcher.class);
        doThrow(new IllegalStateException("该产品已有待处理的规范准备任务"))
                .when(dispatcher).dispatchForApprovedOrder(eq(1L), any(), anyString());
        var jdbc = mock(JdbcTemplate.class);
        var writer = mock(OrderWorkItemDispatchErrorWriter.class);
        var service = new OrderWorkItemDispatchService(confirmations, dispatcher, jdbc, writer);

        var error = assertThrows(IllegalStateException.class, () -> {
            try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
                security.when(SecurityUtils::getUsername).thenReturn("tester");
                service.dispatchAfterApproval(1L);
            }
        });
        assertEquals("该产品已有待处理的规范准备任务", error.getMessage());
        verify(writer).record(1L, "该产品已有待处理的规范准备任务");
        verify(jdbc, never()).update(contains("work_item_dispatch_error=NULL"), eq(1L));
    }
}
