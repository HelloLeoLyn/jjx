package com.jjx.sales;

import com.jjx.common.exception.BusinessException;
import com.jjx.sales.domain.dto.SalesOrderEditDTO;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.service.impl.OrderServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderEditAfterApprovalGateTest {
    @Mock OrderMapper orders;
    @InjectMocks OrderServiceImpl service;

    @Test void approvedOrderCannotBeRewrittenBehindFrozenConfirmationDocument() {
        var dto = new SalesOrderEditDTO();
        dto.setOrderId(10L);
        var order = new SalesOrder();
        order.setOrderId(10L);
        order.setOrderStatus(SalesOrderStatusEnum.APPROVED.getValue());
        when(orders.selectByIdForUpdate(10L)).thenReturn(order);

        assertThrows(BusinessException.class, () -> service.updateOrder(dto));
        verify(orders, never()).updateById(any(SalesOrder.class));
    }
}
