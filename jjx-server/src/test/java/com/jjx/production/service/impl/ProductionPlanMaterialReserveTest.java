package com.jjx.production.service.impl;

import com.jjx.inventory.service.OrderMaterialReserveService;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.product.service.WorkSpecBindingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductionPlanMaterialReserveTest {
    @Mock ProductionOrderMapper productionOrderMapper;
    @Mock ManufacturingRequirementAllocationService manufacturingAllocations;
    @Mock WorkSpecBindingService workSpecBindingService;
    @Mock OrderMaterialReserveService orderMaterialReserveService;
    @Spy @InjectMocks ProductionOrderServiceImpl service;

    @Test
    void approvingPlanConfirmsOrderMaterialReserveInsteadOfApprovalFlow() {
        ProductionOrder plan = new ProductionOrder();
        plan.setOrderId(11L);
        plan.setOrderNo("PL-11");
        plan.setOrderType("PLAN");
        plan.setOrderStatus(ProductionOrderStatusEnum.PENDING_APPROVAL.getValue());
        plan.setSalesOrderId(99L);
        when(productionOrderMapper.selectForUpdate(11L)).thenReturn(plan);
        doReturn(true).when(service).updateById(plan);

        assertTrue(service.updateOrderStatus(11L, ProductionOrderStatusEnum.APPROVED.getValue(), "审批通过"));

        verify(orderMaterialReserveService).confirmReserve(99L);
    }
}
