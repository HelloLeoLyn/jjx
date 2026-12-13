package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static com.jjx.sales.confirmation.OrderConfirmation.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CustomerReceiptServiceTest {
    private final OrderConfirmationDocumentRepository documentsWrite = mock(OrderConfirmationDocumentRepository.class);
    private final OrderConfirmationDocumentQuery documentsRead = mock(OrderConfirmationDocumentQuery.class);
    private final OrderConfirmationDocumentService documents = mock(OrderConfirmationDocumentService.class);
    private final OrderConfirmationService confirmations = mock(OrderConfirmationService.class);
    private final OrderConfirmationQuery confirmationQuery = mock(OrderConfirmationQuery.class);
    private final OrderConfirmationRepository confirmationRepository = mock(OrderConfirmationRepository.class);
    private final CustomerReceiptQuery receipts = mock(CustomerReceiptQuery.class);
    private final CustomerReceiptRepository receiptsWrite = mock(CustomerReceiptRepository.class);
    private final OrderMapper orders = mock(OrderMapper.class);
    private final com.jjx.event.EventPublisher events = mock(com.jjx.event.EventPublisher.class);
    private final com.jjx.inventory.service.InventoryAlertService inventoryAlerts =
            mock(com.jjx.inventory.service.InventoryAlertService.class);
    private final CustomerReceiptService service = new CustomerReceiptService(documentsWrite, documentsRead, documents,
            confirmations, confirmationQuery, confirmationRepository, receipts, receiptsWrite, orders, events, inventoryAlerts);
    private final ObjectMapper json = new ObjectMapper();
    private final LocalDateTime confirmedAt = LocalDateTime.now().minusMinutes(1);

    private CustomerReceiptService.Request request() {
        return new CustomerReceiptService.Request(77, "签字回传", "客户甲", confirmedAt, "已核对", 88);
    }

    private void ready() {
        SalesOrder order = new SalesOrder();
        order.setOrderId(10L);
        order.setOrderStatus(SalesOrderStatusEnum.APPROVED.getValue());
        when(orders.selectById(10L)).thenReturn(order);
        when(documentsRead.versions(10L)).thenReturn(List.of(Map.of("id", 77L)));
        var snapshot = json.createObjectNode();
        snapshot.putArray("items").addObject().put("itemId", 11).put("confirmationRecordId", 31);
        when(documents.detail(10L, 77L)).thenReturn(Map.of("versionNo", 1, "snapshot", snapshot));
        var basis = new Basis(10, 11, 20, 30, 40L, "fingerprint", json.createObjectNode(), "V1", "");
        var image = json.createObjectNode().put("kind", "ORDER_CONFIRMATION").put("attachmentId", 50);
        var record = new OrderConfirmation.Record(31, basis, Conclusion.NEW_DRAWING, Stage.IMAGE_READY, null, image,
                "", "reviewer", null, null);
        var assessment = new Assessment(basis, Suggestion.FIRST_CONFIRMATION, List.of(), List.of());
        when(confirmations.requireReady(10L)).thenReturn(new Summary(10, Flow.READY,
                List.of(new Line(11, "P1", "产品", assessment, record, Flow.READY))));
        when(confirmationQuery.attachment(88)).thenReturn(Map.of(
                "bizType", "sales_order_confirmation_document", "bizId", 77L, "uploadState", "BOUND",
                "deleted", false, "fileType", "application/pdf", "sha256", "a".repeat(64)));
        when(receiptsWrite.append(anyLong(), anyLong(), anyInt(), anyString(), anyString(), any(), anyString(),
                anyLong(), anyString(), anyString())).thenReturn(5L);
        when(orders.updateStatusWithCheck(10L, SalesOrderStatusEnum.CONFIRMED.getValue(),
                SalesOrderStatusEnum.APPROVED.getValue())).thenReturn(1);
    }

    @Test void receiptLinksExactVersionAndConfirmsEveryLineBeforeStatusChange() {
        ready();
        try (var permission = mockStatic(StpUtil.class); var identity = mockStatic(SecurityUtils.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            assertEquals(5, service.confirm(10, request()));
        }
        verify(receiptsWrite).append(eq(10L), eq(77L), eq(1), eq("签字回传"), eq("客户甲"),
                eq(confirmedAt), eq("已核对"), eq(88L), eq("a".repeat(64)), eq("tester"));
        var ordered = inOrder(confirmations, orders);
        ordered.verify(confirmations).customerConfirmed(eq(10L), eq(11L), eq(31L), contains("回签 #5"));
        ordered.verify(orders).updateStatusWithCheck(10L, SalesOrderStatusEnum.CONFIRMED.getValue(),
                SalesOrderStatusEnum.APPROVED.getValue());
        verify(orders).updateById(argThat((SalesOrder o) -> "客户甲".equals(o.getConfirmBy())));
    }

    @Test void wrongDocumentAttachmentCannotConfirmOrder() {
        ready();
        when(confirmationQuery.attachment(88)).thenReturn(Map.of(
                "bizType", "sales_order_confirmation_document", "bizId", 99L, "uploadState", "BOUND",
                "deleted", false, "fileType", "application/pdf", "sha256", "a".repeat(64)));
        try (var permission = mockStatic(StpUtil.class)) {
            assertThrows(BusinessException.class, () -> service.confirm(10, request()));
        }
        verifyNoInteractions(receiptsWrite);
        verify(orders, never()).updateStatusWithCheck(anyLong(), anyInt(), anyInt());
    }

    @Test void staleDocumentCannotConfirmOrder() {
        ready();
        when(documentsRead.versions(10L)).thenReturn(List.of(Map.of("id", 78L)));
        try (var permission = mockStatic(StpUtil.class)) {
            assertThrows(BusinessException.class, () -> service.confirm(10, request()));
        }
        verifyNoInteractions(receiptsWrite);
        verify(orders, never()).updateStatusWithCheck(anyLong(), anyInt(), anyInt());
    }
}
