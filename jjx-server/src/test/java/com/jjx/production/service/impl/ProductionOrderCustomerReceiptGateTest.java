package com.jjx.production.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.sales.confirmation.CustomerReceiptQuery;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.product.service.WorkSpecBindingService;
import com.jjx.production.printing.kit.PrintKitGuard;
import com.jjx.event.EventPublisher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductionOrderCustomerReceiptGateTest {
    @Mock ProductionOrderMapper productionOrders;
    @Mock WorkSpecBindingService workSpecs;
    @Mock OrderMapper salesOrders;
    @Mock CustomerReceiptQuery receipts;
    @Mock ObjectProvider<PrintKitGuard> kitGuard;
    @Mock EventPublisher events;
    @Mock com.jjx.production.query.ProductionStartRecordStore records;
    @Mock com.jjx.product.mapper.ProductWorkSpecVersionMapper versions;
    @Mock com.jjx.production.mapper.ProductionStartSkipMapper skips;
    @Mock com.jjx.inventory.mapper.InventoryOutboundOrderMapper outboundOrders;
    @Mock com.jjx.production.service.ProductionBomResolver bomResolver;
    @Mock com.jjx.product.mapper.EngineeringBomItemMapper bomItems;
    @Mock com.jjx.production.service.ProductionStartInkGate inkGate;
    @InjectMocks ProductionOrderStartTransactionService service;

    @Test void startKeepsPublishedSpecGateAndTreatsPrintKitAsWarnings() {
        var workOrder = new ProductionOrder();
        workOrder.setOrderId(100L);
        workOrder.setSalesOrderId(10L);
        workOrder.setOrderStatus(ProductionOrderStatusEnum.APPROVED.getValue());
        when(productionOrders.selectForUpdate(100L)).thenReturn(workOrder);
        var salesOrder = new SalesOrder();
        salesOrder.setOrderStatus(SalesOrderStatusEnum.CONFIRMED.getValue());
        when(salesOrders.selectByIdForUpdate(10L)).thenReturn(salesOrder);
        when(receipts.existsForOrder(10L)).thenReturn(true);
        when(workSpecs.requirePublished(any(), any())).thenReturn(11L);
        var guard = mock(PrintKitGuard.class);
        when(guard.warningsForStart(100L)).thenReturn(java.util.List.of("缺网版覆盖的样式 1 个（仅提醒）"));
        when(kitGuard.getIfAvailable()).thenReturn(guard);
        when(productionOrders.updateById(workOrder)).thenReturn(1);
        when(salesOrders.updateStatusWithCheck(10L, SalesOrderStatusEnum.IN_PRODUCTION.getValue(),
                SalesOrderStatusEnum.CONFIRMED.getValue())).thenReturn(1);
        assertTrue(service.startOrder(100L));
        assertEquals(ProductionOrderStatusEnum.IN_PROGRESS.getValue(), workOrder.getOrderStatus());
        verify(workSpecs).requirePublished(workOrder.getProductId(), workOrder.getWorkSpecVersionId());
        verify(guard).warningsForStart(100L);
    }

    @Test void unpublishedSpecVersionStillBlocksStart() {
        var workOrder = new ProductionOrder();
        workOrder.setOrderId(100L);
        workOrder.setSalesOrderId(10L);
        workOrder.setOrderStatus(ProductionOrderStatusEnum.APPROVED.getValue());
        when(productionOrders.selectForUpdate(100L)).thenReturn(workOrder);
        var salesOrder = new SalesOrder();
        salesOrder.setOrderStatus(SalesOrderStatusEnum.CONFIRMED.getValue());
        when(salesOrders.selectByIdForUpdate(10L)).thenReturn(salesOrder);
        when(receipts.existsForOrder(10L)).thenReturn(true);
        doThrow(new BusinessException("作业规范版本未发布"))
                .when(workSpecs).requirePublished(any(), any());
        assertThrows(BusinessException.class, () -> service.startOrder(100L));
        verify(productionOrders, never()).updateById(workOrder);
    }

    @Test void approvedSalesOrderCannotStartWorkOrderBeforeReceipt() {
        var workOrder = new ProductionOrder();
        workOrder.setOrderId(100L);
        workOrder.setSalesOrderId(10L);
        workOrder.setOrderStatus(ProductionOrderStatusEnum.APPROVED.getValue());
        when(productionOrders.selectForUpdate(100L)).thenReturn(workOrder);
        var salesOrder = new SalesOrder();
        salesOrder.setOrderStatus(SalesOrderStatusEnum.APPROVED.getValue());
        when(salesOrders.selectByIdForUpdate(10L)).thenReturn(salesOrder);
        assertThrows(BusinessException.class, () -> service.startOrder(100L));
        verify(productionOrders, never()).updateById(workOrder);
        verifyNoInteractions(workSpecs);
    }
}
