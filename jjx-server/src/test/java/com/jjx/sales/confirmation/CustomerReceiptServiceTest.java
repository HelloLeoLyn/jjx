package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CustomerReceiptServiceTest {
    private final OrderConfirmationQuery confirmationQuery = mock(OrderConfirmationQuery.class);
    private final CustomerReceiptQuery receipts = mock(CustomerReceiptQuery.class);
    private final CustomerReceiptRepository receiptsWrite = mock(CustomerReceiptRepository.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final com.jjx.event.outbox.AsyncEventOutboxService asyncEventOutbox =
            mock(com.jjx.event.outbox.AsyncEventOutboxService.class);
    private final ProductWorkSpecVersionMapper versions = mock(ProductWorkSpecVersionMapper.class);
    private final ObjectMapper json = new ObjectMapper();
    private final CustomerReceiptService service = new CustomerReceiptService(confirmationQuery, receipts,
            receiptsWrite, orders, asyncEventOutbox, versions, json);
    private final LocalDateTime confirmedAt = LocalDateTime.now().minusMinutes(1);

    private CustomerReceiptService.Request request() {
        // documentId 为新流程可选/忽略字段，不再要求确认书版本。
        return new CustomerReceiptService.Request(null, "签字回传", "客户甲", confirmedAt, "已核对", 88);
    }

    private void ready() {
        SalesOrder order = new SalesOrder();
        order.setOrderId(10L);
        order.setOrderNo("SO-10");
        order.setOrderStatus(SalesOrderStatusEnum.APPROVED.getValue());
        when(orders.selectByIdForUpdate(10L)).thenReturn(order);
        when(confirmationQuery.items(10L)).thenReturn(List.of(Map.of("itemId", 11L, "productId", 1L)));
        var latest = new ProductWorkSpecVersion();
        latest.setId(4L);
        latest.setProductId(1L);
        latest.setVersionNo("V2.0");
        when(versions.selectLatestPublished(1L)).thenReturn(latest);
        when(confirmationQuery.attachment(88)).thenReturn(Map.of(
                "bizType", "sales_order", "bizId", 10L, "uploadState", "BOUND",
                "deleted", false, "fileType", "application/pdf", "sha256", "a".repeat(64)));
        when(receiptsWrite.append(eq(10L), eq("签字回传"), eq("客户甲"), eq(confirmedAt), eq("已核对"),
                eq(88L), eq("a".repeat(64)), eq("tester"), anyString())).thenReturn(5L);
        when(orders.updateStatusWithCheck(10L, SalesOrderStatusEnum.CONFIRMED.getValue(),
                SalesOrderStatusEnum.APPROVED.getValue())).thenReturn(1);
    }

    @Test void receiptRecordsConfirmedSpecVersionsAndConfirmsEveryLine() {
        ready();
        try (var permission = mockStatic(StpUtil.class); var identity = mockStatic(SecurityUtils.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            assertEquals(5L, service.confirm(10L, request()));
        }
        var snapshot = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(receiptsWrite).append(eq(10L), eq("签字回传"), eq("客户甲"), eq(confirmedAt), eq("已核对"),
                eq(88L), eq("a".repeat(64)), eq("tester"), snapshot.capture());
        assertTrue(snapshot.getValue().contains("\"versionId\":4"));
        assertTrue(snapshot.getValue().contains("\"versionNo\":\"V2.0\""));
        verify(orders).updateStatusWithCheck(10L, SalesOrderStatusEnum.CONFIRMED.getValue(),
                SalesOrderStatusEnum.APPROVED.getValue());
        verify(orders).updateById(argThat((SalesOrder o) -> "客户甲".equals(o.getConfirmBy())));
        verify(asyncEventOutbox).enqueue(eq(com.jjx.event.outbox.AsyncEventOutboxService.ORDER_CONFIRMED),
                eq("order"), eq(10L), eq("SO-10"), anyMap(), eq("order.confirmed:10"));
        // dev-20261215-004：回签事件不再自动触发本单齐套/成品预留，统一到生成计划动作。
        verify(asyncEventOutbox, never()).enqueue(eq(com.jjx.event.outbox.AsyncEventOutboxService.ORDER_SHORTAGE_RECHECK),
                anyString(), anyLong(), anyString(), anyMap(), anyString());
        verify(asyncEventOutbox, never()).enqueue(eq(com.jjx.event.outbox.AsyncEventOutboxService.ORDER_STOCK_RESERVE),
                anyString(), anyLong(), anyString(), anyMap(), anyString());
        verify(asyncEventOutbox).markGlobalShortageDirty();
    }

    @Test void boundHistoricalVersionIsSnapshottedInsteadOfLatest() {
        ready();
        when(confirmationQuery.items(10L)).thenReturn(List.of(
                Map.of("itemId", 11L, "productId", 1L, "specVersionId", 3L)));
        var bound = new ProductWorkSpecVersion();
        bound.setId(3L);
        bound.setProductId(1L);
        bound.setVersionNo("V1.0");
        when(versions.selectById(3L)).thenReturn(bound);
        try (var permission = mockStatic(StpUtil.class); var identity = mockStatic(SecurityUtils.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            assertEquals(5L, service.confirm(10L, request()));
        }
        var snapshot = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(receiptsWrite).append(anyLong(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString(), snapshot.capture());
        assertTrue(snapshot.getValue().contains("\"versionId\":3"));
        verify(versions, never()).selectLatestPublished(1L);
    }

    @Test void attachmentFromAnotherOrderCannotConfirmOrder() {
        ready();
        when(confirmationQuery.attachment(88)).thenReturn(Map.of(
                "bizType", "sales_order", "bizId", 99L, "uploadState", "BOUND",
                "deleted", false, "fileType", "application/pdf", "sha256", "a".repeat(64)));
        try (var permission = mockStatic(StpUtil.class)) {
            assertThrows(BusinessException.class, () -> service.confirm(10L, request()));
        }
        verify(receiptsWrite, never()).append(anyLong(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString(), anyString());
        verify(orders, never()).updateStatusWithCheck(anyLong(), anyInt(), anyInt());
    }

    @Test void missingConfirmedVersionSnapshotIsRecordedAsNull() {
        ready();
        when(versions.selectLatestPublished(1L)).thenReturn(null);
        try (var permission = mockStatic(StpUtil.class); var identity = mockStatic(SecurityUtils.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            assertEquals(5L, service.confirm(10L, request()));
        }
        var snapshot = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(receiptsWrite).append(anyLong(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString(), snapshot.capture());
        assertTrue(snapshot.getValue().contains("\"versionId\":null"));
    }
}
