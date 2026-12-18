package com.jjx.sales;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringRouting;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryMaterialCategory;
import com.jjx.inventory.mapper.InventoryMaterialCategoryMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.EngineeringBomMapper;
import com.jjx.product.mapper.EngineeringRoutingMapper;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.product.service.WorkSpecBindingService;
import com.jjx.production.domain.dto.ProductionOrderCreateDTO;
import com.jjx.production.service.ProductionOrderService;
import com.jjx.sales.confirmation.CustomerReceiptQuery;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.domain.entity.SalesOrderProduct;
import com.jjx.sales.domain.vo.ProductionSubmitPrecheckVO;
import com.jjx.sales.domain.vo.ProductionSubmitResultVO;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.mapper.SalesOrderProductMapper;
import com.jjx.sales.service.ISalesOrderProductService;
import com.jjx.sales.service.impl.OrderStatusServiceImpl;
import com.jjx.system.utils.SecurityUtils;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 提交生产主流程（dev-20261217-021）：回签入口、资源只提醒、自动计划、版本二次确认。 */
@ExtendWith(MockitoExtension.class)
class OrderProductionPlanWorkSpecTest {
    @Mock OrderMapper salesOrderMapper;
    @Mock ISalesOrderProductService orderProductService;
    @Mock SalesOrderProductMapper salesOrderProductMapper;
    @Mock ProductionOrderService productionOrderService;
    @Mock EngineeringBomMapper productBomMapper;
    @Mock EngineeringRoutingMapper productRoutingMapper;
    @Mock ProductMapper productMapper;
    @Mock ProductWorkSpecVersionMapper versions;
    @Mock RedisSequenceService redisSequenceService;
    @Mock CustomerReceiptQuery customerReceiptQuery;
    @Mock com.jjx.sales.confirmation.OrderConfirmationImageService confirmationImages;
    @Mock InventoryMaterialMapper inventoryMaterialMapper;
    @Mock InventoryMaterialCategoryMapper inventoryMaterialCategoryMapper;
    @Mock com.jjx.production.printing.kit.PrintKitService printKitService;
    @Mock com.jjx.production.query.ProductionPlanInkReadModel planInkReadModel;
    @InjectMocks OrderStatusServiceImpl service;
    SalesOrder order;

    @BeforeEach void setup() {
        for (Class<?> entity : List.of(SalesOrderProduct.class, EngineeringBom.class, EngineeringRouting.class)) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "submit-test"), entity);
        }
        ReflectionTestUtils.setField(service, "workSpecBindingService", new WorkSpecBindingService(versions));
        order = new SalesOrder();
        order.setOrderId(10L);
        order.setOrderNo("SO-10");
        order.setOrderStatus(SalesOrderStatusEnum.CONFIRMED.getValue());
        lenient().when(salesOrderMapper.selectByIdForUpdate(10L)).thenReturn(order);
        lenient().when(salesOrderMapper.selectById(10L)).thenReturn(order);
        lenient().when(customerReceiptQuery.existsForOrder(10L)).thenReturn(true);
        lenient().when(customerReceiptQuery.confirmedSpecVersions(10L)).thenReturn(List.of());
        lenient().when(orderProductService.isExists(10L)).thenReturn(true);
        lenient().when(salesOrderMapper.markProductionSubmitted(anyLong(), anyString(), anyString())).thenReturn(1);
        lenient().when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(0L);
        lenient().when(inventoryMaterialMapper.selectBatchIds(anyCollection())).thenReturn(List.of());
        lenient().when(inventoryMaterialCategoryMapper.selectBatchIds(anyCollection())).thenReturn(List.of());
        lenient().when(printKitService.productPrecheck(anyLong())).thenReturn(Map.of(
                "verified", true, "items", List.of(), "gaps", List.of(), "warnings", List.of(),
                "inkVerified", true));
        lenient().when(planInkReadModel.fromKit(anyMap())).thenReturn(Map.of(
                "verified", true, "required", false, "rows", List.of()));
    }

    private SalesOrderProduct product(Long id) {
        var product = new SalesOrderProduct();
        product.setProductId(id);
        product.setProductCode("P-" + id);
        product.setProductName("产品名称" + id);
        product.setQuantity(2);
        return product;
    }

    private void ready(List<SalesOrderProduct> products) {
        when(salesOrderProductMapper.selectList(any())).thenReturn(products);
    }

    private void published(Long id) {
        var version = new ProductWorkSpecVersion();
        version.setId(id + 100L);
        version.setProductId(id);
        version.setVersionNo("V" + id + ".0");
        version.setStatus("PUBLISHED");
        lenient().when(versions.selectLatestPublished(id)).thenReturn(version);
    }

    private Map<String, Object> confirmed(Long productId, Long versionId, Long itemId) {
        var row = new java.util.HashMap<String, Object>();
        row.put("productId", productId);
        row.put("versionId", versionId);
        row.put("versionNo", "V" + productId + ".0");
        if (itemId != null) row.put("itemId", itemId);
        return row;
    }

    private Map<String, Object> confirmedImages(Long productId, Long versionId, Long itemId, String sha256) {
        var row = confirmed(productId, versionId, itemId);
        row.put("confirmationImages", List.of(Map.of(
                "attachmentId", 501L, "fileName", "cfm.png", "documentType", "ENG_CFM",
                "sha256", sha256, "version", "V1")));
        return row;
    }

    private com.jjx.sales.confirmation.OrderConfirmationImageService.FileView publishedCfm(String sha256) {
        return new com.jjx.sales.confirmation.OrderConfirmationImageService.FileView(
                501L, "cfm.png", "ENG_CFM", sha256, "V1");
    }

    private ProductionSubmitResultVO submit(boolean confirmVersion, String operator) {
        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn(operator);
            return service.submitProduction(10L, confirmVersion);
        }
    }

    @Test void approvedOrderCannotSubmitBeforeCustomerReceipt() {
        order.setOrderStatus(SalesOrderStatusEnum.APPROVED.getValue());
        assertThrows(BusinessException.class, () -> submit(false, "tester"));
        verify(productionOrderService, never()).createOrder(any());
        verify(salesOrderMapper, never()).markProductionSubmitted(anyLong(), anyString(), anyString());
    }

    @Test void confirmedStatusWithoutReceiptCannotSubmit() {
        when(customerReceiptQuery.existsForOrder(10L)).thenReturn(false);
        assertThrows(BusinessException.class, () -> submit(false, "tester"));
        verify(productionOrderService, never()).createOrder(any());
    }

    @Test void missingPublishedVersionBlocksSubmitAsUniqueBlocker() {
        ready(List.of(product(1L)));
        BusinessException error = assertThrows(BusinessException.class, () -> submit(false, "tester"));
        assertTrue(error.getMessage().contains("作业规范版本未定版/未发布"));
        verify(productionOrderService, never()).createOrder(any());
        verify(salesOrderMapper, never()).markProductionSubmitted(anyLong(), anyString(), anyString());
        verifyNoInteractions(inventoryMaterialMapper);
    }

    @Test void publishedProductsCreatePlansAndMarkSubmitted() {
        var first = product(1L);
        var second = product(2L);
        second.setWorkSpecVersionId(999L);
        ready(List.of(product(null), first, second));
        published(1L);
        published(2L);
        when(customerReceiptQuery.confirmedSpecVersions(10L)).thenReturn(List.of(
                confirmed(1L, 101L, null), confirmed(2L, 102L, null)));
        when(productionOrderService.createOrder(any())).thenReturn(101L, 102L);
        var result = submit(false, "tester");
        assertEquals(2, result.getPlanCount());
        var plans = ArgumentCaptor.forClass(ProductionOrderCreateDTO.class);
        verify(productionOrderService, times(2)).createOrder(plans.capture());
        assertEquals(List.of(1L, 2L), plans.getAllValues().stream().map(ProductionOrderCreateDTO::getProductId).toList());
        assertTrue(plans.getAllValues().stream().allMatch(plan -> "PLAN".equals(plan.getOrderType())
                && Long.valueOf(10L).equals(plan.getSalesOrderId())));
        assertEquals(List.of(101L, 102L),
                plans.getAllValues().stream().map(ProductionOrderCreateDTO::getWorkSpecVersionId).toList());
        verify(productionOrderService).updateOrderStatus(101L, 1, "提交生产自动生成计划，待人工审批");
        verify(productionOrderService).updateOrderStatus(102L, 1, "提交生产自动生成计划，待人工审批");
        verify(salesOrderMapper, never()).updateStatusWithCheck(anyLong(), anyInt(), anyInt());
        verify(salesOrderMapper, never()).updateById(any(SalesOrder.class));
        assertNull(first.getWorkSpecVersionId());
        assertEquals(999L, second.getWorkSpecVersionId());
    }

    @Test void missingBomAndRoutingDoNotBlockSubmit() {
        ready(List.of(product(1L)));
        published(1L);
        when(customerReceiptQuery.confirmedSpecVersions(10L))
                .thenReturn(List.of(confirmed(1L, 101L, null)));
        when(productBomMapper.selectCount(any())).thenReturn(0L);
        when(productRoutingMapper.selectCount(any())).thenReturn(0L);
        when(productionOrderService.createOrder(any())).thenReturn(301L);
        var result = submit(false, "tester");
        assertEquals(1, result.getPlanCount());
        assertTrue(result.getWarnings().stream().anyMatch(item -> "BOM_ROUTING".equals(item.getCode()) && !item.isPassed()));
    }

    @Test void newerUnpublishedVersionBlocksByDefaultAndCanConfirmWithAudit() {
        var line = product(1L);
        line.setId(11L);
        ready(List.of(line));
        published(1L);
        var draft = new ProductWorkSpecVersion();
        draft.setId(201L); draft.setProductId(1L); draft.setVersionNo("V2.0"); draft.setStatus("DRAFT");
        when(versions.selectNewerUnpublished(1L, 101L)).thenReturn(draft);
        when(customerReceiptQuery.confirmedSpecVersions(10L))
                .thenReturn(List.of(confirmed(1L, 101L, 11L)));
        BusinessException blocked = assertThrows(BusinessException.class, () -> submit(false, "tester"));
        assertTrue(blocked.getMessage().contains("更新的未发布规范版本 V2.0"));
        verify(productionOrderService, never()).createOrder(any());

        when(productionOrderService.createOrder(any())).thenReturn(301L);
        submit(true, "planner");
        var plans = ArgumentCaptor.forClass(ProductionOrderCreateDTO.class);
        verify(productionOrderService).createOrder(plans.capture());
        assertEquals(101L, plans.getValue().getWorkSpecVersionId());
        assertTrue(plans.getValue().getRemark().contains("排产版本确认（planner，"));
        assertTrue(plans.getValue().getRemark().contains("存在更新未发布版本"));
    }

    @Test void confirmedVersionMismatchBlocksByDefaultAndCanConfirmWithAudit() {
        var line = product(1L);
        line.setId(11L);
        ready(List.of(line));
        published(1L);
        when(customerReceiptQuery.confirmedSpecVersions(10L))
                .thenReturn(List.of(confirmed(1L, 99L, 11L)));
        BusinessException blocked = assertThrows(BusinessException.class, () -> submit(false, "tester"));
        assertTrue(blocked.getMessage().contains("客户回签确认版本"));
        verify(productionOrderService, never()).createOrder(any());

        when(productionOrderService.createOrder(any())).thenReturn(302L);
        submit(true, "planner");
        var plans = ArgumentCaptor.forClass(ProductionOrderCreateDTO.class);
        verify(productionOrderService).createOrder(plans.capture());
        assertEquals(101L, plans.getValue().getWorkSpecVersionId());
        assertTrue(plans.getValue().getRemark().contains("排产版本确认（planner，"));
        assertTrue(plans.getValue().getRemark().contains("客户回签版本不一致"));
    }

    @Test void matchedSignedConfirmationImagesAllowPlanAndAreRecorded() {
        var line = product(1L);
        line.setId(11L);
        ready(List.of(line));
        published(1L);
        when(customerReceiptQuery.confirmedSpecVersions(10L))
                .thenReturn(List.of(confirmedImages(1L, 101L, 11L, "a".repeat(64))));
        when(confirmationImages.imagesOfVersion(101L)).thenReturn(List.of(publishedCfm("a".repeat(64))));
        when(productionOrderService.createOrder(any())).thenReturn(303L);
        submit(false, "planner");
        var plans = ArgumentCaptor.forClass(ProductionOrderCreateDTO.class);
        verify(productionOrderService).createOrder(plans.capture());
        assertEquals(101L, plans.getValue().getWorkSpecVersionId());
        assertTrue(plans.getValue().getRemark().contains("已核对客户回签确认图一致"));
    }

    @Test void mismatchedSignedConfirmationImagesNeedExplicitConfirmation() {
        var line = product(1L);
        line.setId(11L);
        ready(List.of(line));
        published(1L);
        when(customerReceiptQuery.confirmedSpecVersions(10L))
                .thenReturn(List.of(confirmedImages(1L, 101L, 11L, "a".repeat(64))));
        when(confirmationImages.imagesOfVersion(101L)).thenReturn(List.of(publishedCfm("b".repeat(64))));
        BusinessException blocked = assertThrows(BusinessException.class, () -> submit(false, "planner"));
        assertTrue(blocked.getMessage().contains("客户回签确认图"));
        verify(productionOrderService, never()).createOrder(any());

        when(productionOrderService.createOrder(any())).thenReturn(304L);
        submit(true, "planner");
        var plans = ArgumentCaptor.forClass(ProductionOrderCreateDTO.class);
        verify(productionOrderService).createOrder(plans.capture());
        assertEquals(101L, plans.getValue().getWorkSpecVersionId());
        assertTrue(plans.getValue().getRemark().contains("客户回签确认图不一致"));
    }

    @Test void repeatSubmitIsIdempotentAndDoesNotCreateAnotherPlan() {
        ready(List.of(product(1L)));
        published(1L);
        when(productionOrderService.countActivePlanBySalesOrderId(10L)).thenReturn(1L);
        var result = submit(false, "tester");
        assertTrue(result.isAlreadySubmitted());
        assertEquals(1, result.getPlanCount());
        verify(productionOrderService, never()).createOrder(any());
        verify(salesOrderMapper).markProductionSubmitted(eq(10L), eq("tester"), anyString());
    }

    @Test void precheckReportsCustomerReceiptAndSpecVersionBlockersWithoutWriting() {
        var line = product(1L);
        ready(List.of(line));
        when(customerReceiptQuery.existsForOrder(10L)).thenReturn(false);
        ProductionSubmitPrecheckVO check = service.precheckProductionSubmit(10L);
        assertTrue(check.isBlocked());
        assertFalse(check.isSubmitted());
        assertTrue(check.getBlockers().stream().anyMatch(item -> "CUSTOMER_RECEIPT".equals(item.getCode()) && !item.isPassed()));
        assertTrue(check.getBlockers().stream().anyMatch(item -> "WORK_SPEC_VERSION".equals(item.getCode()) && !item.isPassed()));
        assertTrue(check.getBlockers().stream().anyMatch(item -> "ORDER_STATUS".equals(item.getCode()) && item.isPassed()));
        verify(productionOrderService, never()).createOrder(any());
        verify(salesOrderMapper, never()).markProductionSubmitted(anyLong(), anyString(), anyString());
    }

    @Test void precheckWithPublishedVersionShowsDraftInlineConfirmationAndStructuredResources() {
        var line = product(1L);
        line.setId(11L);
        ready(List.of(line));
        published(1L);
        var draft = new ProductWorkSpecVersion();
        draft.setId(201L); draft.setProductId(1L); draft.setVersionNo("V2.0"); draft.setStatus("DRAFT");
        when(versions.selectNewerUnpublished(1L, 101L)).thenReturn(draft);
        when(customerReceiptQuery.confirmedSpecVersions(10L))
                .thenReturn(List.of(confirmed(1L, 101L, 11L)));
        when(printKitService.productPrecheck(1L)).thenReturn(Map.of(
                "verified", true,
                "items", List.of(
                        Map.of("resourceType", "SCREEN_PLATE", "resourceName", "样式一", "gap", 0),
                        Map.of("resourceType", "FILM_COPY", "resourceName", "样式一", "gap", 0, "coveredByScreen", true),
                        Map.of("resourceType", "INK", "resourceCode", "RED", "processName", "印刷", "gap", 0)),
                "gaps", List.of(),
                "warnings", List.of("刀模 D1 仍在借"),
                "inkVerified", true));
        when(planInkReadModel.fromKit(anyMap())).thenReturn(Map.of(
                "verified", true, "required", true,
                "rows", List.of(Map.of("colorNo", "RED", "availableGrams", 100))));
        ProductionSubmitPrecheckVO check = service.precheckProductionSubmit(10L);
        assertFalse(check.isBlocked());
        assertTrue(check.isRequiresConfirmation());
        assertTrue(check.getBlockers().stream().anyMatch(item ->
                "WORK_SPEC_VERSION".equals(item.getCode()) && item.isPassed() && item.isRequiresConfirmation()));
        assertEquals(2, check.getResourceChecks().size());
        assertTrue(check.getResourceChecks().stream().anyMatch(row ->
                "SCREEN_PLATE".equals(row.get("resourceType")) && "P-1".equals(row.get("productCode"))));
        assertTrue(check.getResourceWarnings().stream().anyMatch(row -> row.contains("刀模 D1")));
        assertEquals(true, ((Map<?, ?>) check.getInk()).get("verified"));
        verify(printKitService).productPrecheck(1L);
        verify(planInkReadModel).fromKit(anyMap());
    }

    @Test void allSampleLinesKeepExistingFailureAndSkipSpecQueries() {
        ready(List.of(product(null)));
        BusinessException error = assertThrows(BusinessException.class, () -> submit(false, "tester"));
        assertTrue(error.getMessage().contains("订单无可提交生产的产品"));
        verifyNoInteractions(versions);
    }
}
