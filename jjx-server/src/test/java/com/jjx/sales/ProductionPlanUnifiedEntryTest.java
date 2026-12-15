package com.jjx.sales;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.common.exception.BusinessException;
import com.jjx.event.EventPublisher;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringRouting;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.inventory.service.InventoryAlertService;
import com.jjx.inventory.service.OrderMaterialReserveService;
import com.jjx.inventory.service.OrderStockReserveService;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.EngineeringBomMapper;
import com.jjx.product.mapper.EngineeringRoutingMapper;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.product.service.WorkSpecBindingService;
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
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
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

    private Map<String, Object> preview(int shortageCount) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("shortageCount", shortageCount);
        summary.put("coveredCount", 0);
        summary.put("stockCoveredCount", 0);
        summary.put("noBomCount", 0);
        Map<String, Object> productRow = new LinkedHashMap<>();
        productRow.put("productId", 1L);
        productRow.put("productCode", "P-1");
        productRow.put("productName", "产品1");
        productRow.put("needProduce", BigDecimal.ONE);
        productRow.put("status", "to-produce");
        List<Map<String, Object>> materialRows = new ArrayList<>();
        if (shortageCount > 0) {
            Map<String, Object> materialRow = new LinkedHashMap<>();
            materialRow.put("materialId", 1L);
            materialRow.put("materialCode", "M-1");
            materialRow.put("materialName", "原料1");
            materialRow.put("status", "shortage");
            materialRow.put("actualGap", BigDecimal.ONE);
            materialRows.add(materialRow);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summary);
        result.put("productRows", List.of(productRow));
        result.put("materialRows", materialRows);
        result.put("calculationComplete", true);
        return result;
    }

    @Test
    void precheckShowsShortageWarningsWithoutBlocking() {
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(0L);
        when(inventoryAlertService.previewOrderShortage(10L)).thenReturn(preview(1));

        PlanPrecheckVO precheck = service.precheckProductionPlan(10L);

        assertFalse(precheck.isBlocked());
        assertEquals(4, precheck.getHardChecks().size());
        assertTrue(precheck.getHardChecks().stream().allMatch(item -> item.isPassed()));
        assertFalse(precheck.isRequiresConfirmation());
        assertEquals(List.of("ORDER_KIT", "FINISHED_STOCK", "MATERIAL_AVAILABILITY"),
                precheck.getWarnings().stream().map(item -> item.getCode()).toList());
        assertTrue(precheck.getWarnings().stream().allMatch(item -> !item.isPassed()));
        assertEquals(1, ((Map<?, ?>) precheck.getKitPreview().get("summary")).get("shortageCount"));
    }

    @Test
    void precheckBlocksOnHardCheckFailure() {
        when(customerReceiptQuery.existsForOrder(10L)).thenReturn(false);
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(0L);
        when(inventoryAlertService.previewOrderShortage(10L)).thenReturn(preview(0));

        PlanPrecheckVO precheck = service.precheckProductionPlan(10L);

        assertTrue(precheck.isBlocked());
        var receipt = precheck.getHardChecks().stream()
                .filter(item -> "CUSTOMER_RECEIPT".equals(item.getCode())).findFirst().orElseThrow();
        assertFalse(receipt.isPassed());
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
