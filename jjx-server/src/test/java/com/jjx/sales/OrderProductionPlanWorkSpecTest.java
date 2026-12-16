package com.jjx.sales;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringRouting;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.EngineeringBomMapper;
import com.jjx.product.mapper.EngineeringRoutingMapper;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.product.service.WorkSpecBindingService;
import com.jjx.production.domain.dto.ProductionOrderCreateDTO;
import com.jjx.production.service.ProductionOrderService;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.domain.entity.SalesOrderProduct;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.mapper.SalesOrderProductMapper;
import com.jjx.sales.service.ISalesOrderProductService;
import com.jjx.sales.service.impl.OrderStatusServiceImpl;
import com.jjx.sales.confirmation.CustomerReceiptQuery;
import com.jjx.system.utils.SecurityUtils;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 直接调用生成计划入口，验证全部前置检查早于任何计划或订单状态写入。 */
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
    @InjectMocks OrderStatusServiceImpl service;
    SalesOrder order;

    @BeforeEach void setup() {
        for (Class<?> entity : List.of(SalesOrderProduct.class, EngineeringBom.class, EngineeringRouting.class)) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "plan-test"), entity);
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
    }

    private SalesOrderProduct product(Long id) {
        var product = new SalesOrderProduct();
        product.setProductId(id);
        product.setProductCode("P-" + id);
        product.setProductName("产品名称" + id);
        product.setQuantity(2);
        return product;
    }

    @Test void approvedOrderCannotGeneratePlanBeforeCustomerReceipt() {
        order.setOrderStatus(SalesOrderStatusEnum.APPROVED.getValue());
        assertThrows(BusinessException.class, () -> service.createProductionPlan(10L));
        verifyNoInteractions(productionOrderService);
        verify(salesOrderMapper, never()).updateStatusWithCheck(anyLong(), anyInt(), anyInt());
    }

    @Test void confirmedStatusWithoutReceiptCannotBypassGate() {
        when(customerReceiptQuery.existsForOrder(10L)).thenReturn(false);
        assertThrows(BusinessException.class, () -> service.createProductionPlan(10L));
        verifyNoInteractions(productionOrderService);
    }

    private void ready(List<SalesOrderProduct> products) {
        when(salesOrderProductMapper.selectList(any())).thenReturn(products);
        when(productBomMapper.selectCount(any())).thenReturn(1L);
        when(productRoutingMapper.selectCount(any())).thenReturn(1L);
    }

    private void published(Long id) {
        var version = new ProductWorkSpecVersion();
        version.setId(id + 100L);
        version.setProductId(id);
        version.setVersionNo("V" + id + ".0");
        when(versions.selectLatestPublished(id)).thenReturn(version);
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

    private void rejected(String message) {
        BusinessException error = assertThrows(BusinessException.class, () -> service.createProductionPlan(10L));
        assertEquals(message, error.getMessage());
        assertEquals(SalesOrderStatusEnum.CONFIRMED.getValue(), order.getOrderStatus());
        verify(productionOrderService, never()).createOrder(any());
        verify(productionOrderService, never()).updateOrderStatus(anyLong(), anyInt(), anyString());
        verify(salesOrderMapper, never()).updateStatusWithCheck(anyLong(), anyInt(), anyInt());
        verify(salesOrderMapper, never()).updateById(any(SalesOrder.class));
        verifyNoInteractions(redisSequenceService);
    }

    @Test void noVersionRejectsBeforeAnyWrite() {
        ready(List.of(product(1L)));
        when(versions.selectByProductId(1L)).thenReturn(List.of());
        rejected("产品[P-1] 产品名称1 尚未制定作业规范，请先在产品作业规范页制定并发布");
    }

    @Test void draftOnlyRejectsWithPublishInstruction() {
        ready(List.of(product(1L)));
        var draft = new ProductWorkSpecVersion();
        draft.setStatus("DRAFT");
        when(versions.selectByProductId(1L)).thenReturn(List.of(draft));
        rejected("产品[P-1] 产品名称1 作业规范已制定但未发布，请先发布版本");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void secondProductFailureNeverCreatesPartialPlan(boolean draftExists) {
        ready(List.of(product(1L), product(2L)));
        published(1L);
        when(versions.selectByProductId(2L)).thenReturn(draftExists
                ? List.of(new ProductWorkSpecVersion()) : List.of());
        rejected("产品[P-2] 产品名称2 " + (draftExists
                ? "作业规范已制定但未发布，请先发布版本"
                : "尚未制定作业规范，请先在产品作业规范页制定并发布"));
    }

    @Test void publishedProductsCreatePlansWithoutChangingConfirmationStatus() {
        var first = product(1L); // 历史行未绑定也按当前是否存在发布版本判断
        var second = product(2L);
        second.setWorkSpecVersionId(999L);
        ready(List.of(product(null), first, second));
        published(1L);
        published(2L);
        when(customerReceiptQuery.confirmedSpecVersions(10L)).thenReturn(List.of(
                confirmed(1L, 101L, null), confirmed(2L, 102L, null)));
        when(productionOrderService.createOrder(any())).thenReturn(101L, 102L);
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester");
            service.createProductionPlan(10L);
        }
        var plans = ArgumentCaptor.forClass(ProductionOrderCreateDTO.class);
        verify(productionOrderService, times(2)).createOrder(plans.capture());
        assertEquals(List.of(1L, 2L), plans.getAllValues().stream().map(ProductionOrderCreateDTO::getProductId).toList());
        assertTrue(plans.getAllValues().stream().allMatch(plan -> "PLAN".equals(plan.getOrderType())
                && Long.valueOf(10L).equals(plan.getSalesOrderId())));
        assertEquals(List.of(101L, 102L),
                plans.getAllValues().stream().map(ProductionOrderCreateDTO::getWorkSpecVersionId).toList());
        verify(productionOrderService).updateOrderStatus(101L, 1, "销售订单生成计划，自动提交审批");
        verify(productionOrderService).updateOrderStatus(102L, 1, "销售订单生成计划，自动提交审批");
        verify(salesOrderMapper, never()).updateStatusWithCheck(anyLong(), anyInt(), anyInt());
        verify(salesOrderMapper, never()).updateById(any(SalesOrder.class));
        verify(versions, never()).selectByProductId(any());
        verify(versions, never()).selectLatestPublished(isNull());
        assertNull(first.getWorkSpecVersionId());
        assertEquals(999L, second.getWorkSpecVersionId());
    }

    @Test void missingBomKeepsOriginalMessage() {
        when(salesOrderProductMapper.selectList(any())).thenReturn(List.of(product(1L)));
        when(productBomMapper.selectCount(any())).thenReturn(0L);
        rejected("产品[P-1] 产品名称1 没有当前生效的BOM，请先配置并审批BOM");
        verifyNoInteractions(versions, productRoutingMapper);
    }

    @Test void unapprovedBomKeepsOriginalMessage() {
        when(salesOrderProductMapper.selectList(any())).thenReturn(List.of(product(1L)));
        when(productBomMapper.selectCount(any())).thenReturn(0L, 1L);
        rejected("产品[P-1] 产品名称1 当前BOM尚未审批通过，请先完成BOM审批");
        verifyNoInteractions(versions, productRoutingMapper);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void invalidRoutingKeepsOriginalMessage(boolean draftExists) {
        when(salesOrderProductMapper.selectList(any())).thenReturn(List.of(product(1L)));
        when(productBomMapper.selectCount(any())).thenReturn(1L);
        when(productRoutingMapper.selectCount(any())).thenReturn(0L, draftExists ? 1L : 0L);
        rejected("产品[P-1] 产品名称1 " + (draftExists
                ? "当前工艺路线尚未审批通过，请先完成路线审批"
                : "没有当前工艺路线，请先配置并审批工艺路线"));
        verifyNoInteractions(versions);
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
        BusinessException blocked = assertThrows(BusinessException.class,
                () -> service.createProductionPlan(10L));
        assertTrue(blocked.getMessage().contains("更新的未发布规范版本 V2.0"));
        verify(productionOrderService, never()).createOrder(any());

        when(productionOrderService.createOrder(any())).thenReturn(301L);
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("planner");
            service.createProductionPlan(10L, true);
        }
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
        BusinessException blocked = assertThrows(BusinessException.class,
                () -> service.createProductionPlan(10L));
        assertTrue(blocked.getMessage().contains("客户回签确认版本"));
        verify(productionOrderService, never()).createOrder(any());

        when(productionOrderService.createOrder(any())).thenReturn(302L);
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("planner");
            service.createProductionPlan(10L, true);
        }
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
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("planner");
            service.createProductionPlan(10L);
        }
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
        BusinessException blocked = assertThrows(BusinessException.class,
                () -> service.createProductionPlan(10L));
        assertTrue(blocked.getMessage().contains("客户回签确认图"));
        verify(productionOrderService, never()).createOrder(any());

        when(productionOrderService.createOrder(any())).thenReturn(304L);
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("planner");
            service.createProductionPlan(10L, true);
        }
        var plans = ArgumentCaptor.forClass(ProductionOrderCreateDTO.class);
        verify(productionOrderService).createOrder(plans.capture());
        assertEquals(101L, plans.getValue().getWorkSpecVersionId());
        assertTrue(plans.getValue().getRemark().contains("客户回签确认图不一致"));
    }

    @Test void precheckReportsIssuesWithoutWritingPlans() {
        var line = product(1L);
        line.setId(11L);
        when(salesOrderProductMapper.selectList(any())).thenReturn(List.of(line));
        published(1L);
        var pending = new ProductWorkSpecVersion();
        pending.setId(202L); pending.setProductId(1L); pending.setVersionNo("V2.0"); pending.setStatus("PENDING");
        when(versions.selectNewerUnpublished(1L, 101L)).thenReturn(pending);
        when(customerReceiptQuery.confirmedSpecVersions(10L))
                .thenReturn(List.of(confirmed(1L, 99L, 11L)));
        var check = service.checkProductionPlanVersions(10L);
        assertTrue(check.isRequiresConfirmation());
        assertFalse(check.isBlocked());
        assertEquals(2, check.getIssues().size());
        verifyNoInteractions(productionOrderService);
    }

    @Test void allSampleLinesKeepExistingFailureAndSkipSpecQueries() {
        when(salesOrderProductMapper.selectList(any())).thenReturn(List.of(product(null)));
        rejected("订单无可生成计划的产品（均无productId）");
        verifyNoInteractions(versions, productBomMapper, productRoutingMapper);
    }
}
