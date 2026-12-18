package com.jjx.production.service;

import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.service.InventoryOutboundService;
import com.jjx.production.domain.dto.MaterialPlanRequest;
import com.jjx.production.domain.model.ManufacturingRequirementState;
import com.jjx.production.domain.vo.MaterialPlanView;
import com.jjx.production.domain.vo.ProductRequirementVO;
import com.jjx.production.domain.vo.RequirementLineVO;
import com.jjx.production.domain.vo.RequirementSummaryVO;
import com.jjx.production.domain.vo.SemiCoverageRowVO;
import com.jjx.production.domain.vo.SemiProjectCoverageVO;
import com.jjx.production.mapper.ManufacturingRequirementRepository;
import com.jjx.production.mapper.ManufacturingSupplySnapshotMapper;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.production.query.MaterialPlanQuery;
import com.jjx.production.service.impl.ManufacturingRequirementAllocationService;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.EngineeringBomMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.domain.entity.SalesOrderProduct;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.mapper.SalesOrderProductMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MaterialPlanServiceTest {
    @Mock ManufacturingRequirementService requirements;
    @Mock ManufacturingRequirementRepository repository;
    @Mock ManufacturingRequirementAllocationService allocations;
    @Mock ManufacturingSupplySnapshotMapper supplyMapper;
    @Mock InventoryOutboundService outboundService;
    @Mock InventoryMaterialMapper materialMapper;
    @Mock OrderMapper orderMapper;
    @Mock SalesOrderProductMapper salesProductMapper;
    @Mock ProductionOrderMapper productionOrderMapper;
    @Mock ProductionOrderService productionOrderService;
    @Mock ProductionBomResolver productionBomResolver;
    @Mock EngineeringBomMapper bomMapper;
    @Mock ProductWorkSpecVersionMapper specVersionMapper;
    @Mock MaterialPlanQuery planQuery;
    @InjectMocks MaterialPlanService service;

    private RequirementSummaryVO summary() {
        var summary = new RequirementSummaryVO();
        summary.setProductId(1L);
        summary.setProductCode("GF-001-MEOO");
        summary.setProductName("gts-rel2");
        summary.setProductUnit("PCS");
        summary.setRequestedQuantity(new BigDecimal("500"));
        summary.setBomId(4L);
        summary.setBomCode("BOM-V1.2");
        summary.setPreviewToken("a".repeat(64));
        var product = new ProductRequirementVO();
        product.setDemandQuantity(new BigDecimal("500"));
        product.setAvailableForDemand(BigDecimal.ZERO);
        product.setAllocatedStock(BigDecimal.ZERO);
        product.setProductionQtyApprox(new BigDecimal("500"));
        summary.setProductRequirement(product);
        var semi = new SemiCoverageRowVO();
        semi.setMaterialId(2017L);
        semi.setMaterialCode("SFG-GF-001-MEOO-101-103-104");
        semi.setAllocatedQty(new BigDecimal("200"));
        summary.setSemiCoverage(List.of(semi));
        summary.setSemiCoveredQuantity(new BigDecimal("200"));
        summary.setSemiDemandQuantity(new BigDecimal("500"));
        var project = new SemiProjectCoverageVO();
        project.setProjectId(1L);
        project.setProjectName("项目1");
        project.setDemandQty(new BigDecimal("500"));
        project.setSemiCoveredQty(new BigDecimal("200"));
        project.setRemainingQty(new BigDecimal("300"));
        summary.setSemiProjectCoverage(List.of(project));
        summary.setLines(new java.util.ArrayList<>(List.of(new RequirementLineVO())));
        return summary;
    }

    private void salesOrderSource() {
        var order = new SalesOrder();
        order.setOrderId(3L);
        order.setOrderNo("SO261217002");
        order.setCustomerName("客户");
        order.setOrderStatus(6);
        order.setRemark("测试");
        var item = new SalesOrderProduct();
        item.setId(3L);
        item.setOrderId(3L);
        item.setProductId(1L);
        item.setQuantity(500);
        when(orderMapper.selectById(3L)).thenReturn(order);
        when(salesProductMapper.selectList(any())).thenReturn(List.of(item));
    }

    private void commonPreview() {
        var summary = summary();
        when(requirements.preview(any())).thenReturn(summary);
        when(bomMapper.selectById(4L)).thenReturn(new EngineeringBom() {{
            setBomId(4L);
            setBomVersion("V1.2");
        }});
        when(repository.latestSourcePlan(anyString())).thenReturn(null);
    }

    @Test
    void previewSalesOrderBuildsThreeLayersAndMaterialRowsFromRemainingQuantity() {
        salesOrderSource();
        commonPreview();
        when(outboundService.previewMaterialRows(eq(4L), eq(new BigDecimal("500")), eq(true), eq(Map.of(1L, new BigDecimal("300")))))
                .thenReturn(List.of(Map.of("materialId", 2012L, "qtyPick", new BigDecimal("25"))));
        var request = new MaterialPlanRequest();
        request.setSourceType("salesOrder");
        request.setSourceId(3L);
        var view = service.preview(request);

        assertEquals("salesOrder", view.getSourceType());
        assertEquals("SO261217002", view.getSourceNo());
        assertEquals(new BigDecimal("500"), view.getRequestedQuantity());
        assertEquals(new BigDecimal("300"), view.getRemainingProductionQuantity());
        assertEquals(new BigDecimal("200"), view.getSemiCoveredQuantity());
        assertEquals(1, view.getSemiProjectCoverage().size());
        assertEquals(new BigDecimal("300"), view.getSemiProjectCoverage().getFirst().getRemainingQty());
        assertEquals(List.of("FINISHED", "SEMI", "MATERIAL"), view.getConsumptionOrder());
        assertEquals(1, view.getMaterialRows().size());
        ArgumentCaptor<com.jjx.production.domain.dto.RequirementPreviewRequest> captor =
                ArgumentCaptor.forClass(com.jjx.production.domain.dto.RequirementPreviewRequest.class);
        verify(requirements).preview(captor.capture());
        assertEquals("salesOrder", captor.getValue().getSourceType());
        assertEquals(3L, captor.getValue().getSourceId());
    }

    @Test
    void previewWorkOrderUsesBoundBomAndRemainingProductionQuantity() {
        var order = new com.jjx.production.domain.entity.ProductionOrder();
        order.setOrderId(6L);
        order.setOrderNo("WO261218001");
        order.setOrderType("WORK_ORDER");
        order.setOrderStatus(4);
        order.setProductId(1L);
        order.setPlannedQuantity(new BigDecimal("500"));
        order.setBomId(3L);
        when(productionOrderMapper.selectById(6L)).thenReturn(order);
        var bom = new EngineeringBom();
        bom.setBomId(3L);
        bom.setBomVersion("V1.1");
        when(productionBomResolver.resolve(order)).thenReturn(bom);
        when(bomMapper.selectById(3L)).thenReturn(bom);
        var summary = summary();
        summary.setBomId(3L);
        summary.setBomCode("BOM-V1.1");
        when(requirements.preview(any())).thenReturn(summary);
        when(outboundService.previewMaterialRows(eq(3L), eq(new BigDecimal("500")), eq(true), eq(Map.of(1L, new BigDecimal("300")))))
                .thenReturn(List.of(Map.of("materialId", 2007L, "qtyPick", new BigDecimal("50"))));
        when(repository.latestSourcePlan(anyString())).thenReturn(null);
        var request = new MaterialPlanRequest();
        request.setSourceType("workOrder");
        request.setSourceId(6L);
        var view = service.preview(request);

        assertEquals("workOrder", view.getSourceType());
        assertEquals("WO261218001", view.getSourceNo());
        assertEquals("V1.1", view.getBomVersion());
        assertEquals(new BigDecimal("300"), view.getRemainingProductionQuantity());
        ArgumentCaptor<com.jjx.production.domain.dto.RequirementPreviewRequest> captor =
                ArgumentCaptor.forClass(com.jjx.production.domain.dto.RequirementPreviewRequest.class);
        verify(requirements).preview(captor.capture());
        assertEquals(3L, captor.getValue().getBomId());
        assertEquals("workOrder", captor.getValue().getSourceType());
    }

    @Test
    void saveWithoutReserveWritesSavedPlanWithoutStockCalls() {
        salesOrderSource();
        commonPreview();
        when(repository.installedTables()).thenReturn(3);
        AtomicReference<ManufacturingRequirementState.Request> saved = new AtomicReference<>();
        when(repository.insertRequest(any())).thenAnswer(invocation -> {
            ManufacturingRequirementState.Request header = invocation.getArgument(0);
            header.setId(99L);
            saved.set(header);
            return 1;
        });
        when(repository.lockByKey(anyString())).thenAnswer(invocation -> saved.get());
        when(repository.updateRequest(any())).thenReturn(1);
        when(outboundService.previewMaterialRows(eq(4L), eq(new BigDecimal("500")), eq(true), eq(Map.of(1L, new BigDecimal("300")))))
                .thenReturn(List.of());
        try (var security = mockStatic(com.jjx.system.utils.SecurityUtils.class)) {
            security.when(com.jjx.system.utils.SecurityUtils::getUsername).thenReturn("tester");
            var request = new MaterialPlanRequest();
            request.setSourceType("salesOrder");
            request.setSourceId(3L);
            request.setReserve(false);
            MaterialPlanView view = service.save(request);

            assertEquals(99L, view.getSavedPlanId());
            assertEquals(Boolean.FALSE, view.getSavedReserve());
            assertEquals(com.jjx.production.enums.ManufacturingRequirementEnums.RequirementStatus.SAVED,
                    saved.get().getStatus());
            verify(allocations, never()).reserve(any(), any());
            verify(allocations, never()).lockStocks(any());
        }
    }

    @Test
    void reserveTrueUsesReservationPath() {
        salesOrderSource();
        commonPreview();
        when(repository.installedTables()).thenReturn(3);
        AtomicReference<ManufacturingRequirementState.Request> saved = new AtomicReference<>();
        when(repository.insertRequest(any())).thenAnswer(invocation -> {
            ManufacturingRequirementState.Request header = invocation.getArgument(0);
            header.setId(100L);
            saved.set(header);
            return 1;
        });
        when(repository.lockByKey(anyString())).thenAnswer(invocation -> saved.get());
        when(repository.updateRequest(any())).thenReturn(1);
        when(outboundService.previewMaterialRows(eq(4L), eq(new BigDecimal("500")), eq(true), eq(Map.of(1L, new BigDecimal("300")))))
                .thenReturn(List.of());
        try (var security = mockStatic(com.jjx.system.utils.SecurityUtils.class)) {
            security.when(com.jjx.system.utils.SecurityUtils::getUsername).thenReturn("tester");
            var request = new MaterialPlanRequest();
            request.setSourceType("salesOrder");
            request.setSourceId(3L);
            request.setReserve(true);
            MaterialPlanView view = service.save(request);

            assertEquals(Boolean.TRUE, view.getSavedReserve());
            assertEquals(com.jjx.production.enums.ManufacturingRequirementEnums.RequirementStatus.CONFIRMED,
                    saved.get().getStatus());
            verify(allocations).lockStocks(any());
            verify(allocations).reserve(any(), any());
        }
    }
    private com.jjx.production.domain.vo.ProductionOrderVO planSource() {
        var plan = new com.jjx.production.domain.vo.ProductionOrderVO();
        plan.setOrderId(7L);
        plan.setOrderNo("PM261218001");
        plan.setOrderType("PLAN");
        plan.setProductId(1L);
        plan.setPlannedQuantity(new BigDecimal("1000"));
        // Authoritative dynamic quota is smaller than original planned quantity.
        plan.setRemainingQuantity(new BigDecimal("300"));
        plan.setWorkSpecVersionId(12L);
        when(productionOrderService.getOrderById(7L)).thenReturn(plan);
        return plan;
    }

    private ProductWorkSpecVersion publishedPlanVersion() {
        var version = new ProductWorkSpecVersion();
        version.setId(12L);
        version.setProductId(1L);
        version.setVersionNo("V1.2");
        version.setStatus("PUBLISHED");
        when(specVersionMapper.selectById(12L)).thenReturn(version);
        return version;
    }

    private MaterialPlanRequest planRequest(String quantity) {
        var request = new MaterialPlanRequest();
        request.setSourceType("productionPlan");
        request.setSourceId(7L);
        request.setRequestedQuantity(quantity == null ? null : new BigDecimal(quantity));
        return request;
    }

    @Test
    void planPreviewUsesFrozenBomAndSplitQuantityThroughExistingThreeLayerCalculationWithoutWriting() {
        var plan = planSource();
        // No current-product BOM fallback: use exactly the locked manifest BOM.
        var stored = new com.jjx.production.domain.entity.ProductionOrder();
        when(productionOrderMapper.selectById(7L)).thenReturn(stored);
        publishedPlanVersion();
        when(planQuery.workSpecBomId(12L)).thenReturn(4L);
        var bom = new EngineeringBom();
        bom.setBomId(4L);
        bom.setBomVersion("V1.2");
        when(productionBomResolver.resolve(any())).thenReturn(bom);
        when(bomMapper.selectById(4L)).thenReturn(bom);
        var summary = summary();
        summary.setRequestedQuantity(new BigDecimal("300"));
        summary.getProductRequirement().setProductionQtyApprox(new BigDecimal("300"));
        when(requirements.preview(any())).thenReturn(summary);
        when(outboundService.previewMaterialRows(eq(4L), eq(new BigDecimal("300")), eq(true), anyMap()))
                .thenReturn(List.of(Map.of("materialId", 2007L, "qtyPick", new BigDecimal("50"))));
        var request = planRequest("300");
        request.setFinishedConsume(new BigDecimal("20"));
        request.setSemiConsume(Map.of(2017L, new BigDecimal("100")));
        var view = service.preview(request);
        assertEquals("productionPlan", view.getSourceType());
        assertEquals("V1.2", view.getBomVersion());
        assertEquals("V1.2", view.getWorkSpecVersionNo());
        assertEquals(new BigDecimal("300"), view.getSourceQuantity());
        assertEquals(1, view.getMaterialRows().size());
        var input = ArgumentCaptor.forClass(com.jjx.production.domain.dto.RequirementPreviewRequest.class);
        verify(requirements).preview(input.capture());
        assertEquals(4L, input.getValue().getBomId());
        assertEquals(new BigDecimal("300"), input.getValue().getQuantity());
        assertEquals(new BigDecimal("20"), input.getValue().getFinishedConsume());
        assertEquals(request.getSemiConsume(), input.getValue().getSemiConsume());
        var frozen = ArgumentCaptor.forClass(com.jjx.production.domain.entity.ProductionOrder.class);
        verify(productionBomResolver).resolve(frozen.capture());
        assertEquals(4L, frozen.getValue().getBomId());
        verifyNoInteractions(repository, allocations);
    }

    @Test
    void planRejectsMissingFractionalZeroNegativeAndOverDynamicQuotaQuantities() {
        planSource();
        for (String quantity : new String[]{null, "0", "-1", "1.5", "301"})
            assertThrows(com.jjx.common.exception.BusinessException.class, () -> service.preview(planRequest(quantity)));
        verifyNoInteractions(specVersionMapper, requirements, outboundService, repository);
    }

    @Test
    void planRejectsWorkOrderAndMissingOrUnpublishedOrWrongProductSpec() {
        var plan = planSource();
        plan.setOrderType("WORK_ORDER");
        assertThrows(com.jjx.common.exception.BusinessException.class, () -> service.preview(planRequest("300")));
        plan.setOrderType("PLAN");
        plan.setWorkSpecVersionId(null);
        assertThrows(com.jjx.common.exception.BusinessException.class, () -> service.preview(planRequest("300")));
        plan.setWorkSpecVersionId(12L);
        var version = publishedPlanVersion();
        version.setStatus("RETIRED");
        assertThrows(com.jjx.common.exception.BusinessException.class, () -> service.preview(planRequest("300")));
        version.setStatus("PUBLISHED");
        version.setProductId(99L);
        assertThrows(com.jjx.common.exception.BusinessException.class, () -> service.preview(planRequest("300")));
        version.setProductId(1L);
        version.setOutputType("MATERIAL");
        version.setOutputId(100L);
        assertThrows(com.jjx.common.exception.BusinessException.class, () -> service.preview(planRequest("300")));
        verifyNoInteractions(requirements, productionBomResolver);
    }

    @Test
    void planCannotFallBackToCurrentBomWhenManifestMissingOrDisagrees() {
        planSource();
        publishedPlanVersion();
        var stored = new com.jjx.production.domain.entity.ProductionOrder();
        stored.setBomId(4L);
        when(productionOrderMapper.selectById(7L)).thenReturn(stored);
        assertThrows(com.jjx.common.exception.BusinessException.class, () -> service.preview(planRequest("300")));
        when(planQuery.workSpecBomId(12L)).thenReturn(99L);
        assertThrows(com.jjx.common.exception.BusinessException.class, () -> service.preview(planRequest("300")));
        verifyNoInteractions(requirements, productionBomResolver);
    }

    @Test
    void planDirectSaveWithOrWithoutReserveIsRejectedBeforeAnyStorageAccess() {
        var request = planRequest("300");
        for (String type : List.of("productionPlan", "PRODUCTION_PLAN", "production-plan")) {
            request.setSourceType(type);
            for (boolean reserve : new boolean[]{false, true}) {
                request.setReserve(reserve);
                var error = assertThrows(com.jjx.common.exception.BusinessException.class, () -> service.save(request));
                assertTrue(error.getMessage().contains("仅支持用料预览"));
            }
        }
        verifyNoInteractions(repository, allocations, requirements, productionOrderService);
    }

}
