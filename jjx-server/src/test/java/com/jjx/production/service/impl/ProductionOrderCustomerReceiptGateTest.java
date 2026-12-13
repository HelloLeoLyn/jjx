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

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductionOrderCustomerReceiptGateTest {
    @Mock ProductionOrderMapper productionOrders;
    @Mock WorkSpecBindingService workSpecs;
    @Mock OrderMapper salesOrders;
    @Mock CustomerReceiptQuery receipts;
    @Mock ObjectProvider<PrintKitGuard> kitGuard;
    @Mock EventPublisher events;
    @InjectMocks ProductionOrderStartTransactionService service;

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
