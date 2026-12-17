package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.utils.Sha256Utils;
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
    private final OrderConfirmationService confirmations = mock(OrderConfirmationService.class);
    private final OrderConfirmationDocumentQuery documents = mock(OrderConfirmationDocumentQuery.class);
    private final CustomerReceiptQuery receipts = mock(CustomerReceiptQuery.class);
    private final CustomerReceiptRepository receiptsWrite = mock(CustomerReceiptRepository.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final com.jjx.event.outbox.AsyncEventOutboxService asyncEventOutbox =
            mock(com.jjx.event.outbox.AsyncEventOutboxService.class);
    private final ProductWorkSpecVersionMapper versions = mock(ProductWorkSpecVersionMapper.class);
    private final ObjectMapper json = new ObjectMapper();
    private final CustomerReceiptService service = new CustomerReceiptService(confirmationQuery, confirmations,
            documents, receipts, receiptsWrite, orders, asyncEventOutbox, versions, json);
    private final LocalDateTime confirmedAt = LocalDateTime.now().minusMinutes(1);

    private CustomerReceiptService.Request request() {
        return new CustomerReceiptService.Request(50L, "签字回传", "客户甲", confirmedAt, "已核对", 88);
    }

    private void ready() {
        SalesOrder order = new SalesOrder();
        order.setOrderId(10L);
        order.setOrderNo("SO-10");
        order.setCustomerName("客户公司");
        order.setOrderStatus(SalesOrderStatusEnum.APPROVED.getValue());
        when(orders.selectByIdForUpdate(10L)).thenReturn(order);
        when(confirmationQuery.items(10L)).thenReturn(List.of(Map.of("itemId", 11L, "productId", 1L)));
        var basis = new OrderConfirmation.Basis(10L, 11L, 1L, 1L, 4L, "fp", json.createObjectNode(), "", "");
        var record = new OrderConfirmation.Record(31L, basis, OrderConfirmation.Conclusion.NEW_DRAWING,
                OrderConfirmation.Stage.DECIDED, null, null, "", "reviewer", null, null);
        when(confirmations.requireReady(10L)).thenReturn(new OrderConfirmation.Summary(10L,
                OrderConfirmation.Flow.READY, List.of(new OrderConfirmation.Line(11L, "P001", "产品A",
                null, record, OrderConfirmation.Flow.READY))));
        when(documents.latestSent(10L)).thenReturn(Map.of(
                "id", 50L, "orderId", 10L, "versionNo", 2, "sha256", "b".repeat(64)));
        stubDocument(snapshotJson(true));
        when(confirmationQuery.attachment(88)).thenReturn(Map.of(
                "bizType", "sales_order", "bizId", 10L, "uploadState", "BOUND",
                "deleted", false, "fileType", "application/pdf", "sha256", "a".repeat(64)));
        when(receiptsWrite.append(eq(10L), eq(50L), eq(2), eq("签字回传"), eq("客户甲"), eq(confirmedAt),
                eq("已核对"), eq(88L), eq("a".repeat(64)), eq("tester"), anyString())).thenReturn(5L);
        when(orders.updateStatusWithCheck(10L, SalesOrderStatusEnum.CONFIRMED.getValue(),
                SalesOrderStatusEnum.APPROVED.getValue())).thenReturn(1);
    }

    private String snapshotJson(boolean withSource) {
        String source = withSource ? "\"confirmationSourceVersionId\":4,"
                + "\"confirmationSourceVersionNo\":\"V2.0\","
                + "\"confirmationSourceStatus\":\"PUBLISHED\"," : "";
        String images = withSource ? "\"confirmationImages\":[{\"attachmentId\":501,"
                + "\"fileName\":\"cfm.png\",\"documentType\":\"ENG_CFM\","
                + "\"sha256\":\"" + "c".repeat(64) + "\",\"version\":\"V2\"}]," : "";
        return "{\"items\":[{\"itemId\":11,\"productId\":1,\"productCode\":\"P001\","
                + "\"productName\":\"产品A\",\"confirmationRecordId\":31," + source + images
                + "\"conclusion\":\"NEW_DRAWING\"}]}";
    }

    private void stubDocument(String snapshotJson) {
        when(documents.version(10L, 50L)).thenReturn(Map.of(
                "snapshotJson", snapshotJson, "sha256", Sha256Utils.ofText(snapshotJson)));
    }

    @Test void receiptRecordsConfirmedSpecVersionsAndConfirmsEveryLine() {
        ready();
        try (var permission = mockStatic(StpUtil.class); var identity = mockStatic(SecurityUtils.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            assertEquals(5L, service.confirm(10L, request()));
        }
        var snapshot = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(receiptsWrite).append(eq(10L), eq(50L), eq(2), eq("签字回传"), eq("客户甲"), eq(confirmedAt),
                eq("已核对"), eq(88L), eq("a".repeat(64)), eq("tester"), snapshot.capture());
        assertTrue(snapshot.getValue().contains("\"versionId\":4"));
        assertTrue(snapshot.getValue().contains("\"versionNo\":\"V2.0\""));
        assertTrue(snapshot.getValue().contains("\"confirmationImages\""));
        assertTrue(snapshot.getValue().contains("\"attachmentId\":501"));
        var ordered = inOrder(confirmations, orders);
        ordered.verify(confirmations).customerConfirmed(eq(10L), eq(11L), eq(31L),
                argThat(evidence -> evidence.contains("客户回签 #5")
                        && evidence.contains("确认书 V2") && evidence.contains("附件 #88")));
        ordered.verify(orders).updateStatusWithCheck(10L, SalesOrderStatusEnum.CONFIRMED.getValue(),
                SalesOrderStatusEnum.APPROVED.getValue());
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

    @Test void sentSnapshotSourceVersionWinsOverCurrentBinding() {
        ready();
        when(confirmationQuery.items(10L)).thenReturn(List.of(
                Map.of("itemId", 11L, "productId", 1L, "specVersionId", 3L)));
        try (var permission = mockStatic(StpUtil.class); var identity = mockStatic(SecurityUtils.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            assertEquals(5L, service.confirm(10L, request()));
        }
        var snapshot = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(receiptsWrite).append(eq(10L), eq(50L), eq(2), anyString(), anyString(), eq(confirmedAt),
                anyString(), eq(88L), anyString(), anyString(), snapshot.capture());
        assertTrue(snapshot.getValue().contains("\"versionId\":4"));
        verify(versions, never()).selectById(3L);
    }

    @Test void attachmentFromAnotherOrderCannotConfirmOrder() {
        ready();
        when(confirmationQuery.attachment(88)).thenReturn(Map.of(
                "bizType", "sales_order", "bizId", 99L, "uploadState", "BOUND",
                "deleted", false, "fileType", "application/pdf", "sha256", "a".repeat(64)));
        try (var permission = mockStatic(StpUtil.class)) {
            BusinessException error = assertThrows(BusinessException.class, () -> service.confirm(10L, request()));
            assertTrue(error.getMessage().contains("不属于当前订单"));
        }
        verify(receiptsWrite, never()).append(anyLong(), anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString(), anyString());
        verify(orders, never()).updateStatusWithCheck(anyLong(), anyInt(), anyInt());
    }

    @Test void missingConfirmedVersionSnapshotIsRecordedAsNull() {
        ready();
        stubDocument(snapshotJson(false));
        when(versions.selectLatestPublished(1L)).thenReturn(null);
        try (var permission = mockStatic(StpUtil.class); var identity = mockStatic(SecurityUtils.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            assertEquals(5L, service.confirm(10L, request()));
        }
        var snapshot = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(receiptsWrite).append(eq(10L), eq(50L), eq(2), anyString(), anyString(), eq(confirmedAt),
                anyString(), eq(88L), anyString(), anyString(), snapshot.capture());
        assertTrue(snapshot.getValue().contains("\"versionId\":null"));
    }

    @Test void unreadyConfirmationsCannotReceipt() {
        ready();
        when(confirmations.requireReady(10L)).thenThrow(new BusinessException("订单确认资料尚未齐套"));
        try (var permission = mockStatic(StpUtil.class)) {
            BusinessException error = assertThrows(BusinessException.class, () -> service.confirm(10L, request()));
            assertTrue(error.getMessage().contains("尚未齐套"));
        }
        verify(receiptsWrite, never()).append(anyLong(), anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString(), anyString());
        verify(orders, never()).updateStatusWithCheck(anyLong(), anyInt(), anyInt());
    }

    @Test void unsentConfirmationDocumentCannotReceipt() {
        ready();
        when(documents.latestSent(10L)).thenReturn(null);
        try (var permission = mockStatic(StpUtil.class)) {
            BusinessException error = assertThrows(BusinessException.class, () -> service.confirm(10L, request()));
            assertTrue(error.getMessage().contains("尚未发送"));
        }
        verify(receiptsWrite, never()).append(anyLong(), anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString(), anyString());
    }

    @Test void olderDocumentVersionCannotReceiptAfterResend() {
        ready();
        when(documents.latestSent(10L)).thenReturn(Map.of(
                "id", 60L, "orderId", 10L, "versionNo", 3, "sha256", "c".repeat(64)));
        try (var permission = mockStatic(StpUtil.class)) {
            BusinessException error = assertThrows(BusinessException.class, () -> service.confirm(10L, request()));
            assertTrue(error.getMessage().contains("最新已发送"));
        }
        verify(receiptsWrite, never()).append(anyLong(), anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString(), anyString());
    }

    @Test void missingDocumentIdCannotReceipt() {
        ready();
        var withoutDocument = new CustomerReceiptService.Request(null, "签字回传", "客户甲", confirmedAt, "已核对", 88);
        try (var permission = mockStatic(StpUtil.class)) {
            BusinessException error = assertThrows(BusinessException.class, () -> service.confirm(10L, withoutDocument));
            assertTrue(error.getMessage().contains("最新已发送"));
        }
        verify(receiptsWrite, never()).append(anyLong(), anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString(), anyString());
    }

    @Test void oldDocumentAttachmentIsNotAcceptedForLatestVersion() {
        ready();
        when(confirmationQuery.attachment(88)).thenReturn(Map.of(
                "bizType", "sales_order_confirmation_document", "bizId", 40L, "uploadState", "BOUND",
                "deleted", false, "fileType", "application/pdf", "sha256", "a".repeat(64)));
        try (var permission = mockStatic(StpUtil.class)) {
            BusinessException error = assertThrows(BusinessException.class, () -> service.confirm(10L, request()));
            assertTrue(error.getMessage().contains("不属于当前订单"));
        }
        verify(receiptsWrite, never()).append(anyLong(), anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString(), anyString());
    }

    @Test void repeatedReceiptReplayIsIdempotent() {
        ready();
        SalesOrder confirmed = new SalesOrder();
        confirmed.setOrderId(10L);
        confirmed.setOrderNo("SO-10");
        confirmed.setOrderStatus(SalesOrderStatusEnum.CONFIRMED.getValue());
        when(orders.selectByIdForUpdate(10L)).thenReturn(confirmed);
        when(receipts.replayReceiptId(10L, 50L, 88L)).thenReturn(9L);
        try (var permission = mockStatic(StpUtil.class)) {
            assertEquals(9L, service.confirm(10L, request()));
        }
        verify(receiptsWrite, never()).append(anyLong(), anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString(), anyString());
        verify(confirmations, never()).customerConfirmed(anyLong(), anyLong(), anyLong(), anyString());
        verify(orders, never()).updateStatusWithCheck(anyLong(), anyInt(), anyInt());
        verify(asyncEventOutbox, never()).enqueue(anyString(), anyString(), anyLong(), anyString(), anyMap(), anyString());
    }

    @Test void changedConclusionAfterSendCannotReceiptAgainstStaleSnapshot() {
        ready();
        stubDocument(snapshotJson(true).replace("\"confirmationRecordId\":31", "\"confirmationRecordId\":99"));
        try (var permission = mockStatic(StpUtil.class)) {
            BusinessException error = assertThrows(BusinessException.class, () -> service.confirm(10L, request()));
            assertTrue(error.getMessage().contains("确认书内容已变化"));
        }
        verify(receiptsWrite, never()).append(anyLong(), anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString(), anyString());
        verify(orders, never()).updateStatusWithCheck(anyLong(), anyInt(), anyInt());
    }

    @Test void receiptAdvancesEveryLineWithSameEvidence() {
        ready();
        var basis2 = new OrderConfirmation.Basis(10L, 12L, 1L, 1L, 4L, "fp", json.createObjectNode(), "", "");
        var record1 = new OrderConfirmation.Record(31L,
                new OrderConfirmation.Basis(10L, 11L, 1L, 1L, 4L, "fp", json.createObjectNode(), "", ""),
                OrderConfirmation.Conclusion.NEW_DRAWING, OrderConfirmation.Stage.DECIDED,
                null, null, "", "reviewer", null, null);
        var record2 = new OrderConfirmation.Record(32L, basis2, OrderConfirmation.Conclusion.NEW_DRAWING,
                OrderConfirmation.Stage.DECIDED, null, null, "", "reviewer", null, null);
        when(confirmations.requireReady(10L)).thenReturn(new OrderConfirmation.Summary(10L,
                OrderConfirmation.Flow.READY, List.of(
                new OrderConfirmation.Line(11L, "P001", "产品A", null, record1, OrderConfirmation.Flow.READY),
                new OrderConfirmation.Line(12L, "P002", "产品B", null, record2, OrderConfirmation.Flow.READY))));
        stubDocument("{\"items\":[{\"itemId\":11,\"productId\":1,\"productCode\":\"P001\",\"productName\":\"产品A\","
                + "\"confirmationRecordId\":31,\"conclusion\":\"NEW_DRAWING\"},"
                + "{\"itemId\":12,\"productId\":1,\"productCode\":\"P002\",\"productName\":\"产品B\","
                + "\"confirmationRecordId\":32,\"conclusion\":\"NEW_DRAWING\"}]}");
        try (var permission = mockStatic(StpUtil.class); var identity = mockStatic(SecurityUtils.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            assertEquals(5L, service.confirm(10L, request()));
        }
        verify(confirmations).customerConfirmed(eq(10L), eq(11L), eq(31L), eq("客户回签 #5，确认书 V2，附件 #88"));
        verify(confirmations).customerConfirmed(eq(10L), eq(12L), eq(32L), eq("客户回签 #5，确认书 V2，附件 #88"));
    }

    @Test void confirmChecksReceiptPermission() {
        ready();
        try (var permissions = mockStatic(StpUtil.class); var identity = mockStatic(SecurityUtils.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            service.confirm(10L, request());
            permissions.verify(() -> StpUtil.checkPermission("sales:order:confirmation:receipt:edit"));
        }
    }
}
