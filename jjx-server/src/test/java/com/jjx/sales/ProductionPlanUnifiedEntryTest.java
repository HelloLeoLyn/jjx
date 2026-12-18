package com.jjx.sales;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.common.exception.BusinessException;
import com.jjx.event.EventPublisher;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringRouting;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryMaterialCategory;
import com.jjx.inventory.mapper.InventoryMaterialCategoryMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.service.InventoryAlertService;
import com.jjx.inventory.service.OrderMaterialReserveService;
import com.jjx.inventory.service.OrderStockReserveService;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.EngineeringBomMapper;
import com.jjx.product.mapper.EngineeringRoutingMapper;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.product.service.WorkSpecBindingService;
import com.jjx.production.domain.dto.RequirementPreviewRequest;
import com.jjx.production.domain.vo.ProductRequirementVO;
import com.jjx.production.domain.vo.RequirementLineVO;
import com.jjx.production.domain.vo.RequirementSummaryVO;
import com.jjx.production.domain.vo.SemiCoverageRowVO;
import com.jjx.production.service.ManufacturingRequirementService;
import com.jjx.production.query.ProductionPlanPendingQuery;
import com.jjx.production.query.ProductionPlanResourceQuery;
import com.jjx.production.service.ProductionOrderService;
import com.jjx.sales.confirmation.CustomerReceiptQuery;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.domain.entity.SalesOrderProduct;
import com.jjx.sales.domain.vo.PendingPlanOrderVO;
import com.jjx.sales.domain.vo.PlanGenerateResultVO;
import com.jjx.sales.domain.vo.PlanPrecheckVO;
import com.jjx.sales.domain.vo.PlanResourceDetailVO;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.mapper.SalesOrderProductMapper;
import com.jjx.sales.service.ISalesOrderProductService;
import com.jjx.sales.service.impl.OrderStatusServiceImpl;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 生产计划统一入口：校验清单、缺料只警告、占用失败保计划可重试、重复点击幂等（dev-20261215-004）。 */
@ExtendWith(MockitoExtension.class)
class ProductionPlanUnifiedEntryTest {
    @Mock OrderMapper salesOrderMapper;
    @Mock ISalesOrderProductService orderProductService;
    @Mock ProductionOrderService productionOrderService;
    @Mock SalesOrderProductMapper salesOrderProductMapper;
    @Mock RedisSequenceService redisSequenceService;
    @Mock EngineeringBomMapper productBomMapper;
    @Mock ProductMapper productMapper;
    @Mock EngineeringRoutingMapper productRoutingMapper;
    @Mock ProductWorkSpecVersionMapper versions;
    @Mock EventPublisher eventPublisher;
    @Mock InventoryAlertService inventoryAlertService;
    @Mock ManufacturingRequirementService manufacturingRequirementService;
    @Mock InventoryMaterialMapper inventoryMaterialMapper;
    @Mock InventoryMaterialCategoryMapper inventoryMaterialCategoryMapper;
    @Mock OrderStockReserveService orderStockReserveService;
    @Mock OrderMaterialReserveService orderMaterialReserveService;
    @Mock CustomerReceiptQuery customerReceiptQuery;
    @Mock ProductionPlanPendingQuery pendingPlanQuery;
    @Mock ProductionPlanResourceQuery planResourceQuery;
    @InjectMocks OrderStatusServiceImpl service;
    SalesOrder order;

    @BeforeEach
    void setup() {
        for (Class<?> entity : List.of(SalesOrderProduct.class, EngineeringBom.class, EngineeringRouting.class)) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "plan-entry-test"), entity);
        }
        ReflectionTestUtils.setField(service, "workSpecBindingService", new WorkSpecBindingService(versions));
        order = new SalesOrder();
        order.setOrderId(10L);
        order.setOrderNo("SO-10");
        order.setCustomerName("客户甲");
        order.setOrderStatus(SalesOrderStatusEnum.CONFIRMED.getValue());
        order.setDeliveryDate(Date.from(LocalDate.of(2026, 12, 20)
                .atStartOfDay(ZoneId.systemDefault()).toInstant()));
        lenient().when(salesOrderMapper.selectById(10L)).thenReturn(order);
        lenient().when(salesOrderMapper.selectByIdForUpdate(10L)).thenReturn(order);
        lenient().when(customerReceiptQuery.existsForOrder(10L)).thenReturn(true);
        lenient().when(customerReceiptQuery.confirmedSpecVersions(10L)).thenReturn(List.of(confirmed(1L, 101L)));
        lenient().when(orderProductService.isExists(10L)).thenReturn(true);
        lenient().when(salesOrderProductMapper.selectList(any())).thenReturn(List.of(product(1L)));
        lenient().when(productBomMapper.selectCount(any())).thenReturn(1L);
        lenient().when(productRoutingMapper.selectCount(any())).thenReturn(1L);
        var version = new ProductWorkSpecVersion();
        version.setId(101L);
        version.setProductId(1L);
        version.setVersionNo("V1.0");
        lenient().when(versions.selectLatestPublished(1L)).thenReturn(version);
        lenient().when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(0L);
        lenient().when(inventoryMaterialMapper.selectBatchIds(anyCollection())).thenReturn(List.of());
        lenient().when(inventoryMaterialCategoryMapper.selectBatchIds(anyCollection())).thenReturn(List.of());
    }

    private SalesOrderProduct product(Long productId) {
        var line = new SalesOrderProduct();
        line.setId(11L);
        line.setProductId(productId);
        line.setProductCode("P-" + productId);
        line.setProductName("产品" + productId);
        line.setQuantity(2);
        return line;
    }

    private Map<String, Object> confirmed(Long productId, Long versionId) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("productId", productId);
        row.put("versionId", versionId);
        row.put("versionNo", "V1.0");
        return row;
    }

    private RequirementSummaryVO summary(BigDecimal needProduce, List<RequirementLineVO> lines) {
        RequirementSummaryVO summary = new RequirementSummaryVO();
        summary.setProductId(1L);
        summary.setProductCode("P-1");
        summary.setProductName("产品1");
        summary.setProductUnit("PCS");
        summary.setRequestedQuantity(BigDecimal.valueOf(2));
        summary.setDemandDate(LocalDate.of(2026, 12, 20));
        ProductRequirementVO requirement = new ProductRequirementVO();
        requirement.setDemandQuantity(BigDecimal.valueOf(2));
        requirement.setAvailableForDemand(BigDecimal.ZERO);
        requirement.setProductionQtyApprox(needProduce);
        requirement.setStockReserved(BigDecimal.ZERO);
        summary.setProductRequirement(requirement);
        summary.setLines(new ArrayList<>(lines));
        return summary;
    }

    private RequirementSummaryVO summary(BigDecimal needProduce, List<RequirementLineVO> lines,
                                         List<SemiCoverageRowVO> semiCoverage) {
        RequirementSummaryVO summary = summary(needProduce, lines);
        summary.setSemiCoverage(semiCoverage == null ? new java.util.ArrayList<>()
                : new java.util.ArrayList<>(semiCoverage));
        return summary;
    }

    /** 半成品（机种+项目集合）抵扣行（dev-20261217-015 返工）：kind FULL/COMBO/SINGLE。 */
    private SemiCoverageRowVO coverage(String code, String demand, String stock, String allocated,
                                       String gap, String kind) {
        SemiCoverageRowVO row = new SemiCoverageRowVO();
        row.setMaterialId(200L);
        row.setMaterialCode(code);
        row.setMaterialName("半成品" + code);
        row.setUnit("PCS");
        row.setProjectIds(List.of(17L));
        row.setProjectCodes(List.of("SP-101"));
        row.setProjectNames(List.of("面板"));
        row.setKind(kind);
        row.setDemandQty(new BigDecimal(demand));
        row.setStockAvailable(new BigDecimal(stock));
        row.setAllocatedQty(new BigDecimal(allocated));
        row.setGapQty(new BigDecimal(gap));
        return row;
    }

    private RequirementLineVO semiLine(String code) {
        RequirementLineVO line = new RequirementLineVO();
        line.setMaterialId(200L);
        line.setMaterialCode(code);
        line.setMaterialName("半成品" + code);
        line.setStockUnit("PCS");
        line.setMake(true);
        line.setMaterialProductionAdapterApplied(true);
        line.setLossAppliedQtyApprox(new BigDecimal("300"));
        line.setAvailableForDemand(new BigDecimal("140"));
        line.setStockReserved(BigDecimal.ZERO);
        line.setProductionSupply(new BigDecimal("50"));
        line.setPurchaseSupply(new BigDecimal("30"));
        line.setPlannedPurchaseSupply(BigDecimal.ZERO);
        line.setAllocatedStock(new BigDecimal("140"));
        line.setAllocatedProduction(new BigDecimal("50"));
        line.setAllocatedPurchase(new BigDecimal("30"));
        line.setGapQtyApprox(new BigDecimal("160"));
        line.setMakeGapQtyApprox(new BigDecimal("160"));
        line.setPurchaseGapQtyApprox(BigDecimal.ZERO);
        return line;
    }

    private RequirementLineVO materialLine(Long materialId, String code, String gap) {
        RequirementLineVO line = new RequirementLineVO();
        line.setMaterialId(materialId);
        line.setMaterialCode(code);
        line.setMaterialName("原料" + code);
        line.setStockUnit("PCS");
        line.setMake(false);
        line.setMaterialProductionAdapterApplied(false);
        line.setLossAppliedQtyApprox(new BigDecimal("1"));
        line.setAvailableForDemand(BigDecimal.ZERO);
        line.setStockReserved(BigDecimal.ZERO);
        line.setProductionSupply(BigDecimal.ZERO);
        line.setPurchaseSupply(BigDecimal.ZERO);
        line.setPlannedPurchaseSupply(BigDecimal.ZERO);
        line.setAllocatedStock(BigDecimal.ZERO);
        line.setAllocatedProduction(BigDecimal.ZERO);
        line.setAllocatedPurchase(BigDecimal.ZERO);
        line.setGapQtyApprox(new BigDecimal(gap));
        line.setMakeGapQtyApprox(BigDecimal.ZERO);
        line.setPurchaseGapQtyApprox(new BigDecimal(gap));
        return line;
    }

    @Test
    void precheckShowsShortageWarningsWithoutBlocking() {
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(0L);
        when(manufacturingRequirementService.preview(any())).thenReturn(summary(
                BigDecimal.valueOf(2), List.of(materialLine(1L, "M-1", "1")),
                List.of(coverage("SFG-2", "300", "140", "140", "160", "SINGLE"))));

        PlanPrecheckVO precheck = service.precheckProductionPlan(10L);

        assertFalse(precheck.isBlocked());
        assertEquals(4, precheck.getHardChecks().size());
        assertTrue(precheck.getHardChecks().stream().allMatch(item -> item.isPassed()));
        assertFalse(precheck.isRequiresConfirmation());
        assertEquals(List.of("ORDER_KIT", "FINISHED_STOCK", "SEMI_AVAILABILITY", "MATERIAL_AVAILABILITY"),
                precheck.getWarnings().stream().map(item -> item.getCode()).toList());
        assertTrue(precheck.getWarnings().stream().allMatch(item -> !item.isPassed()));
        assertEquals(2, ((Map<?, ?>) precheck.getKitPreview().get("summary")).get("shortageCount"));
        assertEquals(1, ((List<?>) precheck.getSemiPreview().get("semiRows")).size());
        assertEquals("P-1 半成品缺口 160",
                ((List<?>) precheck.getSemiPreview().get("shortageSemis")).get(0));
        verifyNoInteractions(inventoryAlertService);
    }

    @Test
    void precheckSemiStockCoveredPassesAndUsesOrderRequirementConditions() {
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(0L);
        when(manufacturingRequirementService.preview(any())).thenReturn(summary(BigDecimal.ZERO, List.of(),
                List.of(coverage("SFG-COVERED", "2", "2", "2", "0", "SINGLE"))));

        PlanPrecheckVO precheck = service.precheckProductionPlan(10L);

        assertTrue(precheck.getWarnings().stream().allMatch(item -> item.isPassed()));
        assertTrue(precheck.getWarnings().stream()
                .filter(item -> "SEMI_AVAILABILITY".equals(item.getCode()))
                .findFirst().orElseThrow().getMessage().contains("机种+项目集合库存已抵扣"));
        @SuppressWarnings("unchecked")
        Map<String, Object> row = ((List<Map<String, Object>>) precheck.getSemiPreview().get("semiRows")).get(0);
        assertEquals("SFG-COVERED", row.get("materialCode"));
        assertEquals(0, new BigDecimal("2").compareTo((BigDecimal) row.get("demandQty")));
        assertEquals(0, new BigDecimal("2").compareTo((BigDecimal) row.get("stockAvailable")));
        assertEquals(0, new BigDecimal("2").compareTo((BigDecimal) row.get("allocatedQty")));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) row.get("gapQty")));

        ArgumentCaptor<RequirementPreviewRequest> captor = ArgumentCaptor.forClass(RequirementPreviewRequest.class);
        verify(manufacturingRequirementService).preview(captor.capture());
        RequirementPreviewRequest request = captor.getValue();
        assertEquals(1L, request.getProductId());
        assertEquals(0, BigDecimal.valueOf(2).compareTo(request.getQuantity()));
        assertEquals(LocalDate.of(2026, 12, 20), request.getDemandDate());
        assertNull(request.getWarehouseId(), "默认全仓可用");
    }

    @Test
    void precheckWithoutSemiReportsPassedAndEmptyRows() {
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(0L);
        when(manufacturingRequirementService.preview(any())).thenReturn(summary(
                BigDecimal.ZERO, List.of(materialLine(1L, "M-1", "0"))));

        PlanPrecheckVO precheck = service.precheckProductionPlan(10L);

        assertTrue(precheck.getWarnings().stream().allMatch(item -> item.isPassed()));
        var semiWarning = precheck.getWarnings().stream()
                .filter(item -> "SEMI_AVAILABILITY".equals(item.getCode())).findFirst().orElseThrow();
        assertTrue(semiWarning.getMessage().contains("本单无可抵扣的机种+项目集合半成品库存"));
        assertEquals(0, ((List<?>) precheck.getSemiPreview().get("semiRows")).size());
        assertEquals(0, ((List<?>) precheck.getSemiPreview().get("shortageSemis")).size());
    }

    @Test
    void precheckSemiIdentifiesCategoryAndMaterialOutputIdentity() {
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(0L);
        RequirementLineVO categorySemi = semiLine("SFG-CATEGORY");
        categorySemi.setMaterialId(2008L);
        categorySemi.setMake(false);
        categorySemi.setMaterialProductionAdapterApplied(false);
        when(manufacturingRequirementService.preview(any())).thenReturn(summary(
                BigDecimal.ZERO, List.of(categorySemi, materialLine(300L, "RM-300", "0"))));

        PlanPrecheckVO precheck = service.precheckProductionPlan(10L);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> semiRows = (List<Map<String, Object>>) precheck.getSemiPreview().get("semiRows");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> materialRows =
                (List<Map<String, Object>>) precheck.getKitPreview().get("materialRows");
        assertEquals(0, semiRows.size(), "半成品不再按 SEMI 分类/make 行识别，只按机种+项目集合");
        assertEquals(2, materialRows.size());
        assertEquals("SFG-CATEGORY", materialRows.get(0).get("materialCode"));
        assertEquals("RM-300", materialRows.get(1).get("materialCode"));
    }

    @Test
    void precheckAggregatesMultipleProductsAndPathsIntoSingleSemiSnapshot() {
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(0L);
        when(salesOrderProductMapper.selectList(any())).thenReturn(List.of(product(1L), product(2L)));
        when(manufacturingRequirementService.preview(any())).thenAnswer(invocation -> {
            RequirementPreviewRequest request = invocation.getArgument(0);
            return summary(BigDecimal.valueOf(2), List.of(),
                    List.of(coverage("SFG-" + request.getProductId(), "2", "0", "0", "2", "SINGLE")));
        });

        PlanPrecheckVO precheck = service.precheckProductionPlan(10L);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) precheck.getSemiPreview().get("semiRows");
        assertEquals(2, rows.size());
        assertEquals(List.of("P-1", "P-2"), rows.stream().map(row -> row.get("productCode")).toList());
        assertEquals(List.of("SFG-1", "SFG-2"),
                rows.stream().map(row -> row.get("materialCode")).toList());
        assertEquals(2, ((Map<?, ?>) precheck.getKitPreview().get("summary")).get("shortageCount"));
        verify(manufacturingRequirementService, times(2)).preview(any());
    }

    @Test
    void precheckRequirementFailureWarnsWithoutBlocking() {
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(0L);
        when(manufacturingRequirementService.preview(any()))
                .thenThrow(new BusinessException("产品[P-1]缺少当前生效BOM"));

        PlanPrecheckVO precheck = service.precheckProductionPlan(10L);

        assertFalse(precheck.isBlocked());
        assertTrue(precheck.getWarnings().stream().noneMatch(item -> item.isPassed()));
        assertTrue(precheck.getWarnings().stream()
                .allMatch(item -> item.getMessage().contains("制造需求试算失败")
                        || item.getMessage().contains("预览失败") || item.getMessage().contains("检查失败")));
        assertEquals(1, ((List<?>) precheck.getSemiPreview().get("errors")).size());
        assertFalse((Boolean) precheck.getKitPreview().get("calculationComplete"));
    }

    private InventoryMaterial material(Long materialId, Long categoryId) {
        InventoryMaterial material = new InventoryMaterial();
        material.setMaterialId(materialId);
        material.setCategoryId(categoryId);
        return material;
    }

    private InventoryMaterialCategory category(Long categoryId, String path) {
        InventoryMaterialCategory category = new InventoryMaterialCategory();
        category.setCategoryId(categoryId);
        category.setCategoryPath(path);
        return category;
    }

    @Test
    void precheckBlocksOnHardCheckFailure() {
        when(customerReceiptQuery.existsForOrder(10L)).thenReturn(false);
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(0L);
        when(manufacturingRequirementService.preview(any())).thenReturn(summary(
                BigDecimal.ZERO, List.of()));

        PlanPrecheckVO precheck = service.precheckProductionPlan(10L);

        assertTrue(precheck.isBlocked());
        var receipt = precheck.getHardChecks().stream()
                .filter(item -> "CUSTOMER_RECEIPT".equals(item.getCode())).findFirst().orElseThrow();
        assertFalse(receipt.isPassed());
        assertTrue(precheck.getWarnings().stream().allMatch(item -> item.isPassed()));
    }

    @Test
    void generateRetainsPlanWhenReservationsFailAndCanRetry() {
        when(productionOrderService.createOrder(any())).thenReturn(101L);
        when(inventoryAlertService.checkOrderShortageWithDetail(10L))
                .thenReturn(List.of(Map.of("materialId", 1L)));
        when(planResourceQuery.activeStockReserves(anyList())).thenReturn(Map.of());
        when(planResourceQuery.activeMaterialReserves(anyList())).thenReturn(Map.of());
        when(orderStockReserveService.reserveForOrder(10L))
                .thenThrow(new IllegalStateException("成品预留失败"));
        doThrow(new IllegalStateException("原料占用失败")).when(orderMaterialReserveService).confirmReserve(10L);

        PlanGenerateResultVO result = service.generateProductionPlan(10L, false);

        assertEquals(1, result.getPlanCount());
        assertEquals("FAILED", result.getStockReserveStatus());
        assertEquals("FAILED", result.getMaterialReserveStatus());
        assertTrue(result.getStockReserveError().contains("成品预留失败"));
        assertTrue(result.getMaterialReserveError().contains("原料占用失败"));
        verify(productionOrderService).createOrder(any());
        verify(productionOrderService).updateOrderStatus(101L, 1, "销售订单生成计划，自动提交审批");
        verify(productionOrderService).recordPlanResourceAttempt(eq(10L), contains("成品预留失败"),
                contains("原料占用失败"));

        // 占用失败后计划仍在，可对同一订单重试；再次调用资源服务而不是重建计划。
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(1L);
        PlanResourceDetailVO retry = service.retryPlanResources(10L);
        assertNotNull(retry);
        verify(orderStockReserveService, times(2)).reserveForOrder(10L);
        verify(orderMaterialReserveService, times(2)).confirmReserve(10L);
        verify(productionOrderService, times(1)).createOrder(any());
    }

    @Test
    void duplicateGenerateDoesNotCreateAnotherPlanOrReserveAgain() {
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(2L);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createProductionPlan(10L));

        assertTrue(error.getMessage().contains("已生成过生产计划"));
        verify(productionOrderService, never()).createOrder(any());
        verifyNoInteractions(orderStockReserveService, orderMaterialReserveService,
                inventoryAlertService);
    }

    @Test
    void retryResourceSkipsWhenStockAndMaterialAlreadyOccupied() {
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(1L);
        Map<String, Object> stockRow = new LinkedHashMap<>();
        stockRow.put("reserveType", 1);
        Map<String, Object> materialRow = new LinkedHashMap<>();
        materialRow.put("reserveQuantity", BigDecimal.ONE);
        when(planResourceQuery.activeStockReserves(anyList()))
                .thenReturn(Map.of(10L, List.of(stockRow)));
        when(planResourceQuery.activeMaterialReserves(anyList()))
                .thenReturn(Map.of(10L, List.of(materialRow)));

        PlanResourceDetailVO detail = service.retryPlanResources(10L);

        assertNotNull(detail);
        verify(orderStockReserveService, never()).reserveForOrder(10L);
        verify(orderMaterialReserveService, never()).confirmReserve(10L);
        verify(productionOrderService).recordPlanResourceAttempt(10L, null, null);
        assertEquals("OCCUPIED", detail.getStockReserveStatus());
        assertEquals("OCCUPIED", detail.getMaterialReserveStatus());
    }

    @Test
    void pendingListReturnsConfirmedOrdersFromReadModel() {
        PendingPlanOrderVO row = new PendingPlanOrderVO();
        row.setOrderId(10L);
        row.setOrderNo("SO-10");
        Page<PendingPlanOrderVO> page = new Page<>(1, 20, 1);
        page.setRecords(List.of(row));
        when(pendingPlanQuery.page(1, 20)).thenReturn(page);

        Page<PendingPlanOrderVO> result = service.pagePendingPlanOrders(1, 20);

        assertEquals(1, result.getTotal());
        assertEquals("SO-10", result.getRecords().get(0).getOrderNo());
    }
}
