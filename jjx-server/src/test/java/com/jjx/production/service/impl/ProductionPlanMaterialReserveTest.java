package com.jjx.production.service.impl;

import com.jjx.inventory.service.OrderMaterialReserveService;
import com.jjx.inventory.service.OrderStockReserveService;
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
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductionPlanMaterialReserveTest {
    @Mock ProductionOrderMapper productionOrderMapper;
    @Mock ManufacturingRequirementAllocationService manufacturingAllocations;
    @Mock WorkSpecBindingService workSpecBindingService;
    @Mock OrderMaterialReserveService orderMaterialReserveService;
    @Mock OrderStockReserveService orderStockReserveService;
    @Spy @InjectMocks ProductionOrderServiceImpl service;

    @Test
    void approvingPlanNoLongerConfirmsOrderMaterialReserve() {
        ProductionOrder plan = new ProductionOrder();
        plan.setOrderId(11L);
        plan.setOrderNo("PL-11");
        plan.setOrderType("PLAN");
        plan.setOrderStatus(ProductionOrderStatusEnum.PENDING_APPROVAL.getValue());
        plan.setSalesOrderId(99L);
        when(productionOrderMapper.selectForUpdate(11L)).thenReturn(plan);
        doReturn(true).when(service).updateById(plan);

        assertTrue(service.updateOrderStatus(11L, ProductionOrderStatusEnum.APPROVED.getValue(), "审批通过"));

        verify(orderMaterialReserveService, never()).confirmReserve(99L);
    }

    @Test
    void rejectingPlanReleasesReservedResourcesWhenNoOtherActivePlan() {
        ProductionOrder plan = new ProductionOrder();
        plan.setOrderId(11L);
        plan.setOrderNo("PL-11");
        plan.setOrderType("PLAN");
        plan.setOrderStatus(ProductionOrderStatusEnum.PENDING_APPROVAL.getValue());
        plan.setSalesOrderId(99L);
        when(productionOrderMapper.selectForUpdate(11L)).thenReturn(plan);
        doReturn(true).when(service).updateById(plan);
        when(productionOrderMapper.selectCount(any())).thenReturn(0L);

        assertTrue(service.updateOrderStatus(11L, ProductionOrderStatusEnum.REJECTED.getValue(), "审批驳回"));

        verify(orderStockReserveService).releaseByOrder(99L);
        verify(orderMaterialReserveService).releaseByOrder(eq(99L), anyString());
    }

    @Test
    void cancellingPlanReleasesReservedResourcesWhenNoOtherActivePlan() {
        ReflectionTestUtils.setField(service, "baseMapper", productionOrderMapper);
        ProductionOrder plan = new ProductionOrder();
        plan.setOrderId(11L);
        plan.setOrderNo("PL-11");
        plan.setOrderType("PLAN");
        plan.setOrderStatus(ProductionOrderStatusEnum.APPROVED.getValue());
        plan.setSalesOrderId(99L);
        when(productionOrderMapper.selectById(11L)).thenReturn(plan);
        doReturn(true).when(service).updateById(plan);
        when(productionOrderMapper.selectCount(any())).thenReturn(0L);

        assertTrue(service.cancelOrder(11L));

        verify(orderStockReserveService).releaseByOrder(99L);
        verify(orderMaterialReserveService).releaseByOrder(eq(99L), anyString());
    }
}
