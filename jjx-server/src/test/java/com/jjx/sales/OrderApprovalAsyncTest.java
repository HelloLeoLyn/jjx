package com.jjx.sales;

import com.jjx.event.outbox.AsyncEventOutboxService;
import com.jjx.sales.domain.dto.ReviewDTO;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.service.impl.OrderStatusServiceImpl;
import com.jjx.system.service.SysConfigService;
import com.jjx.system.service.ReviewFlowService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 审核接口只落事件，不再同步执行齐套/缺料/预留/占用/工程任务/样品单（dev-20261215-003）。 */
class OrderApprovalAsyncTest {
    @Test
    void approveOnlyPersistsAsyncEventsAndDoesNotRunPostProcessing() {
        Map<Class<?>, Object> deps = new HashMap<>();
        OrderMapper orders = mock(OrderMapper.class);
        SysConfigService config = mock(SysConfigService.class);
        AsyncEventOutboxService outbox = mock(AsyncEventOutboxService.class);
        ReviewFlowService reviewFlow = mock(ReviewFlowService.class);
        deps.put(OrderMapper.class, orders);
        deps.put(SysConfigService.class, config);
        deps.put(AsyncEventOutboxService.class, outbox);
        deps.put(ReviewFlowService.class, reviewFlow);
        deps.put(com.jjx.system.mapper.SysAttachmentRefMapper.class,
                mock(com.jjx.system.mapper.SysAttachmentRefMapper.class));
        var service = service(deps);

        SalesOrder order = new SalesOrder();
        order.setOrderId(10L);
        order.setOrderNo("SO-10");
        order.setOrderStatus(SalesOrderStatusEnum.REVIEWING.getValue());
        order.setCustomerName("客户甲");
        when(orders.selectById(10L)).thenReturn(order);
        when(orders.updateStatusWithCheck(10L, SalesOrderStatusEnum.APPROVED.getValue(),
                SalesOrderStatusEnum.REVIEWING.getValue())).thenReturn(1);
        when(config.getValue(anyString())).thenReturn("true");

        ReviewDTO dto = new ReviewDTO();
        dto.setOrderId(10L);
        dto.setRemark("通过");
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester");
            assertDoesNotThrow(() -> service.approveOrder(dto));
        }

        verify(orders).updateStatusWithCheck(10L, SalesOrderStatusEnum.APPROVED.getValue(),
                SalesOrderStatusEnum.REVIEWING.getValue());
        verify(reviewFlow).recordWithRefs(eq("sales_order"), eq(10L), eq("APPROVE"), eq("审核通过"),
                eq(SalesOrderStatusEnum.REVIEWING.getValue()), eq(SalesOrderStatusEnum.APPROVED.getValue()),
                eq("通过"), isNull());
        verify(outbox).enqueue(eq(AsyncEventOutboxService.ORDER_APPROVED), eq("order"), eq(10L),
                eq("SO-10"), anyMap(), eq("order.approved:10"));
        // dev-20261215-004：审核通过事件不再触发本单齐套，统一到生成计划动作。
        verify(outbox, never()).enqueue(eq(AsyncEventOutboxService.ORDER_SHORTAGE_RECHECK), anyString(),
                anyLong(), anyString(), anyMap(), anyString());
        verify(outbox).enqueue(eq(AsyncEventOutboxService.ORDER_WORKITEM_DISPATCH), eq("order"), eq(10L),
                eq("SO-10"), anyMap(), eq("order.workitem:10"));
        verify(outbox).enqueue(eq(AsyncEventOutboxService.ORDER_SAMPLE_CREATE), eq("order"), eq(10L),
                eq("SO-10"), anyMap(), eq("order.sample:10"));
        verify(outbox).markGlobalShortageDirty();
        verifyNoInteractions(deps.get(com.jjx.inventory.service.InventoryAlertService.class));
        verifyNoInteractions(deps.get(com.jjx.inventory.service.OrderStockReserveService.class));
        verifyNoInteractions(deps.get(com.jjx.inventory.service.OrderMaterialReserveService.class));
        verifyNoInteractions(deps.get(com.jjx.engineering.workitem.EngineeringWorkItemDispatcher.class));
    }

    static OrderStatusServiceImpl service(Map<Class<?>, Object> deps) {
        try {
            var constructor = Arrays.stream(OrderStatusServiceImpl.class.getDeclaredConstructors())
                    .max(Comparator.comparingInt(java.lang.reflect.Constructor::getParameterCount)).orElseThrow();
            Object[] args = Arrays.stream(constructor.getParameterTypes())
                    .map(type -> deps.computeIfAbsent(type, ignored -> mock(type))).toArray();
            return (OrderStatusServiceImpl) constructor.newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
