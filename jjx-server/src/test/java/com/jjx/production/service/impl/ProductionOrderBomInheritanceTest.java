package com.jjx.production.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.production.domain.dto.ConvertPlanToWorkOrdersDTO;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.production.service.ProductionBomResolver;
import com.jjx.sales.confirmation.CustomerReceiptQuery;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductionOrderBomInheritanceTest {
    @Mock ProductionOrderMapper productionOrderMapper;
    @Mock ProductionBomResolver productionBomResolver;
    @Mock RedisSequenceService redisSequenceService;
    @Mock com.jjx.product.service.WorkSpecBindingService workSpecBindingService;
    @Mock OrderMapper salesOrderMapper;
    @Mock CustomerReceiptQuery customerReceiptQuery;
    @Mock com.jjx.production.service.ManufacturingRequirementService manufacturingRequirementService;
    @Mock com.jjx.production.printing.kit.PrintKitService printKitService;
    @Spy @InjectMocks ProductionOrderServiceImpl service;
    ProductionOrder plan;
    ConvertPlanToWorkOrdersDTO dto;

    @BeforeEach void setup() {
        plan = new ProductionOrder(); plan.setOrderId(1L); plan.setOrderType("PLAN");
        plan.setSalesOrderId(10L);
        plan.setProductId(2L); plan.setBomId(5L); plan.setPlannedQuantity(BigDecimal.TEN);
        plan.setWorkSpecVersionId(11L);
        plan.setOrderStatus(ProductionOrderStatusEnum.APPROVED.getValue());
        lenient().doReturn(plan).when(service).getById(1L);
        var salesOrder = new SalesOrder();
        salesOrder.setOrderId(10L);
        salesOrder.setOrderStatus(SalesOrderStatusEnum.CONFIRMED.getValue());
        lenient().when(salesOrderMapper.selectById(10L)).thenReturn(salesOrder);
        lenient().when(customerReceiptQuery.existsForOrder(10L)).thenReturn(true);
        ConvertPlanToWorkOrdersDTO.WorkOrderItem item = new ConvertPlanToWorkOrdersDTO.WorkOrderItem();
        item.setProductId(2L); item.setProductCode("PRODUCT-2"); item.setPlannedQuantity(BigDecimal.TEN);
        dto = new ConvertPlanToWorkOrdersDTO(); dto.setPlanId(1L); dto.setWorkOrders(List.of(item));
    }

    @Test void conversionPersistsPlanBomOnNewWorkOrder() {
        when(workSpecBindingService.bindOnIssue(2L, 11L)).thenReturn(11L);
        when(redisSequenceService.generateBusinessNumberByType("production_order", "WO", "yyMMdd", 3)).thenReturn("WO-TEST");
        doAnswer(call -> { ProductionOrder workOrder = call.getArgument(0); workOrder.setOrderId(20L); return true; })
                .when(service).save(any(ProductionOrder.class));
        doReturn(true).when(service).updateById(plan);
        assertEquals(List.of(20L), service.convertPlanToWorkOrders(dto));
        ArgumentCaptor<ProductionOrder> captured = ArgumentCaptor.forClass(ProductionOrder.class);
        verify(service).save(captured.capture());
        assertEquals(5L, captured.getValue().getBomId());
        assertEquals(11L, captured.getValue().getWorkSpecVersionId());
        assertEquals(plan.getProductId(), captured.getValue().getProductId());
        assertEquals(plan.getOrderId(), captured.getValue().getParentOrderId());
        verify(productionBomResolver).resolve(plan);
        verify(workSpecBindingService).requirePublished(2L, 11L);
    }

    @Test void workOrderCannotChooseDifferentVersionFromPlan() {
        dto.getWorkOrders().get(0).setWorkSpecVersionId(99L);
        assertThrows(BusinessException.class, () -> service.convertPlanToWorkOrders(dto));
        verify(workSpecBindingService).requirePublished(2L, 11L);
        verify(workSpecBindingService, never()).bindOnIssue(anyLong(), anyLong());
        verify(service, never()).save(any(ProductionOrder.class));
        verify(service, never()).updateById(any(ProductionOrder.class));
    }

    @Test void planWithoutLockedVersionCannotConvert() {
        plan.setWorkSpecVersionId(null);
        assertThrows(BusinessException.class, () -> service.convertPlanToWorkOrders(dto));
        verifyNoInteractions(workSpecBindingService);
        verify(service, never()).save(any(ProductionOrder.class));
    }

    @Test void invalidPlanBomOnlyWarnsAndStillConverts() {
        when(productionBomResolver.resolve(plan)).thenThrow(new BusinessException("BOM未批准"));
        when(workSpecBindingService.bindOnIssue(2L, 11L)).thenReturn(11L);
        when(redisSequenceService.generateBusinessNumberByType("production_order", "WO", "yyMMdd", 3)).thenReturn("WO-TEST");
        doAnswer(call -> { ProductionOrder workOrder = call.getArgument(0); workOrder.setOrderId(20L); return true; })
                .when(service).save(any(ProductionOrder.class));
        doReturn(true).when(service).updateById(plan);
        assertEquals(List.of(20L), service.convertPlanToWorkOrders(dto));
        verify(service).save(any(ProductionOrder.class));
    }

    @Test void differentProductCannotInheritPlanBom() {
        dto.getWorkOrders().get(0).setProductId(99L);
        assertThrows(BusinessException.class, () -> service.convertPlanToWorkOrders(dto));
        verify(service, never()).save(any(ProductionOrder.class));
        verifyNoInteractions(redisSequenceService);
    }

    @Test void missingCustomerReceiptBlocksConversion() {
        when(customerReceiptQuery.existsForOrder(10L)).thenReturn(false);
        assertThrows(BusinessException.class, () -> service.convertPlanToWorkOrders(dto));
        verify(service, never()).save(any(ProductionOrder.class));
    }

    @Test void planConvertPrecheckBlocksOnSpecButResourceGapsOnlyWarn() {
        when(workSpecBindingService.requirePublished(2L, 11L)).thenReturn(11L);
        var kit = new java.util.LinkedHashMap<String, Object>();
        kit.put("verified", true);
        kit.put("gaps", List.of(Map.of("resourceType", "SCREEN_PLATE", "resourceName", "样式一")));
        kit.put("warnings", List.of("刀模 D1 仍在借"));
        when(printKitService.orderKit(1L)).thenReturn(kit);
        var ok = service.precheckConvertPlan(1L);
        assertFalse(ok.isBlocked());
        assertTrue(ok.getWarnings().stream()
                .anyMatch(item -> "PRINT_RESOURCE".equals(item.getCode()) && !item.isPassed()));
        doThrow(new BusinessException("作业规范版本未发布"))
                .when(workSpecBindingService).requirePublished(2L, 11L);
        var blocked = service.precheckConvertPlan(1L);
        assertTrue(blocked.isBlocked());
        assertTrue(blocked.getBlockers().stream()
                .anyMatch(item -> "WORK_SPEC_VERSION".equals(item.getCode()) && !item.isPassed()));
    }

    @Test void planApprovalRequiresPublishedSpecVersion() {
        plan.setOrderStatus(ProductionOrderStatusEnum.PENDING_APPROVAL.getValue());
        when(productionOrderMapper.selectForUpdate(1L)).thenReturn(plan);
        doThrow(new BusinessException("作业规范版本未发布"))
                .when(workSpecBindingService).requirePublished(2L, 11L);
        assertThrows(BusinessException.class, () -> service.updateOrderStatus(1L, 2, "审批"));
        verify(productionOrderMapper, never()).updateById(any(ProductionOrder.class));
    }

    @Test void unpublishedSpecVersionBlocksBeforeCreatingAnyWorkOrder() {
        doThrow(new BusinessException("所绑作业规范版本未发布"))
                .when(workSpecBindingService).requirePublished(2L, 11L);
        assertThrows(BusinessException.class, () -> service.convertPlanToWorkOrders(dto));
        verify(service, never()).save(any(ProductionOrder.class));
    }
}
