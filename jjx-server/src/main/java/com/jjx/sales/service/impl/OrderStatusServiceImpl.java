package com.jjx.sales.service.impl;
import com.jjx.engineering.domain.entity.EngineeringRouting;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.common.exception.BusinessException;
import com.jjx.event.EventPublisher;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryMaterialCategory;
import com.jjx.inventory.mapper.InventoryMaterialCategoryMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.util.MaterialClassification;
import com.jjx.production.domain.dto.ProductionOrderCreateDTO;
import com.jjx.production.domain.dto.ProductionOrderQueryDTO;
import com.jjx.production.domain.dto.RequirementPreviewRequest;
import com.jjx.production.domain.vo.ProductRequirementVO;
import com.jjx.production.domain.vo.ProductionOrderVO;
import com.jjx.production.domain.vo.RequirementLineVO;
import com.jjx.production.domain.vo.RequirementSummaryVO;
import com.jjx.production.domain.vo.SemiCoverageRowVO;
import com.jjx.production.query.ProductionPlanPendingQuery;
import com.jjx.production.query.ProductionPlanResourceQuery;
import com.jjx.production.service.ManufacturingRequirementService;
import com.jjx.production.service.PlanResourceStatusResolver;
import com.jjx.production.enums.PlanKitStatusEnum;
import com.jjx.production.enums.PlanReserveStatusEnum;
import com.jjx.production.service.ProductionOrderService;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.product.mapper.EngineeringBomMapper;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.service.WorkSpecBindingService;
import com.jjx.product.mapper.EngineeringRoutingMapper;
import com.jjx.sales.domain.dto.ReviewDTO;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.domain.entity.SalesOrderProduct;
import com.jjx.sales.domain.entity.SalesDelivery;
import com.jjx.sales.domain.entity.SalesDeliveryItem;
import com.jjx.sales.domain.vo.ReviewHistoryVO;
import com.jjx.sales.domain.vo.ProductionPlanVersionCheckVO;
import com.jjx.sales.domain.vo.PlanCheckItemVO;
import com.jjx.sales.domain.vo.PlanPrecheckVO;
import com.jjx.sales.domain.vo.PlanGenerateResultVO;
import com.jjx.sales.domain.vo.ProductionSubmitPrecheckVO;
import com.jjx.sales.domain.vo.ProductionSubmitResultVO;
import com.jjx.sales.enums.SalesOrderProductionSubmitStatusEnum;
import com.jjx.sales.domain.vo.PlanResourceDetailVO;
import com.jjx.sales.domain.vo.PendingPlanOrderVO;
import com.jjx.sales.domain.vo.ReviewStatusVO;
import com.jjx.sales.enums.OperationResultEnum;
import com.jjx.sales.enums.OperationTypeEnum;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.enums.SalesDeliveryStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.mapper.SalesOrderProductMapper;
import com.jjx.sales.mapper.SalesDeliveryMapper;
import com.jjx.sales.mapper.SalesDeliveryItemMapper;
import com.jjx.sales.service.IOrderStatusService;
import com.jjx.system.annotation.Event;
import com.jjx.sales.enums.OperationResultEnum;
import com.jjx.sales.enums.OperationTypeEnum;
import com.jjx.sales.service.ISalesOrderProductService;
import com.jjx.system.annotation.Event;
import com.jjx.system.domain.entity.ReviewFlow;
import com.jjx.system.service.ReviewFlowService;
import com.jjx.system.utils.AttachmentRefUtils;
import com.jjx.system.mapper.SysAttachmentRefMapper;
import com.jjx.system.domain.entity.SysAttachmentRef;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.HashSet;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderStatusServiceImpl implements IOrderStatusService {

    private final OrderMapper salesOrderMapper;
    private final ISalesOrderProductService orderProductService;
    private final ProductionOrderService productionOrderService;
    private final ProductionPlanPendingQuery pendingPlanQuery;
    private final ProductionPlanResourceQuery planResourceQuery;
    private final SalesOrderProductMapper salesOrderProductMapper;
    private final RedisSequenceService redisSequenceService;
    private final EngineeringBomMapper productBomMapper;
    private final ProductMapper productMapper;
    private final EngineeringRoutingMapper productRoutingMapper;
    private final WorkSpecBindingService workSpecBindingService;
    private final EventPublisher eventPublisher;
    private final com.jjx.inventory.service.InventoryAlertService inventoryAlertService;
    private final com.jjx.inventory.service.OrderStockReserveService orderStockReserveService;
    private final com.jjx.inventory.service.OrderMaterialReserveService orderMaterialReserveService;
    private final ReviewFlowService reviewFlowService;
    private final com.jjx.sales.confirmation.OrderConfirmationService orderConfirmationService;
    private final com.jjx.sales.confirmation.CustomerReceiptQuery customerReceiptQuery;
    /** 015：排产前校验的成品/半成品/原料统一取制造需求试算快照，不另写库存算法。 */
    private final ManufacturingRequirementService manufacturingRequirementService;
    private final InventoryMaterialMapper inventoryMaterialMapper;
    private final InventoryMaterialCategoryMapper inventoryMaterialCategoryMapper;
    /** 020：生成计划时核对最新已发布版本确认图与客户回签快照。 */
    private final com.jjx.sales.confirmation.OrderConfirmationImageService confirmationImages;
    /** 002：审核通过派工程任务（产品级 SPEC_PREP / 明细级 DRAWING），订单取消时失效未完成任务。 */
    private final com.jjx.engineering.workitem.EngineeringWorkItemDispatcher engineeringWorkItems;
    private final SysAttachmentRefMapper attachmentRefMapper;
    /** 003：交接新门禁开关（默认 true）；false 时保留旧 017/018 门禁只读分支。 */
    private final com.jjx.system.service.SysConfigService configService;
    private final com.jjx.sales.handover.OrderHandoverService handoverService;
    /** 003：审核通过事件异步落 outbox，由独立 worker 执行后处理。 */
    private final com.jjx.event.outbox.AsyncEventOutboxService asyncEventOutbox;
    private final com.jjx.sales.service.SalesDeliveryWorkflowService deliveryWorkflow;
    /** 提交生产/转工单资源预警（刀模/网版/油墨/菲林），只提醒不阻断（dev-20261217-021）。 */
    private final com.jjx.production.printing.kit.PrintKitService printKitService;
    /** 提交生产油墨准备只读投影，复用计划转工单同一读取（dev-20261217-021 UI 返修）。 */
    private final com.jjx.production.query.ProductionPlanInkReadModel planInkReadModel;
    private final SalesDeliveryMapper salesDeliveryMapper;
    private final SalesDeliveryItemMapper salesDeliveryItemMapper;
    private final com.jjx.quality.service.QualityLotService qualityLotService;
    /** dev-20260921-042：出货检验建批口径（按批量挂 OQC 抽样方案 + 预填检验项目） */
    private final com.jjx.quality.service.QualityOqcService qualityOqcService;
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void submitReview(Long orderId) {
        // 1. 查询订单
        SalesOrder order = salesOrderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }

        if(!orderProductService.isExists(orderId)){
            throw new BusinessException("订单产品不存在");
        }

        // 003：默认新逻辑不再由工程资料阻断提交；开关关闭时保留旧门禁只读分支至 2026-12-31。
        if (newHandoverGates()) handoverService.requireBusinessReady(orderId);
        else orderConfirmationService.requireSubmittable(orderId);

        // 1.5 检查负责人权限（超级管理员除外）
        Long currentUserId = SecurityUtils.getUserId();
        if (order.getSalesManagerId() != null && !order.getSalesManagerId().equals(currentUserId)) {
            if (!SecurityUtils.hasPermission("*:*:*")) {
                throw new BusinessException("只能提交本人负责的订单");
            }
        }

        // 2. 检查状态是否可提交审核
        SalesOrderStatusEnum currentStatus = SalesOrderStatusEnum.getByValue(order.getOrderStatus());
        if (!currentStatus.isSubmittable()) {
            throw new BusinessException("当前状态不可提交审核，当前状态：" + currentStatus.getLabel());
        }

        // 3. 更新状态
        final SalesOrderStatusEnum targetStatus = SalesOrderStatusEnum.PENDING_REVIEW;
        order.setOrderStatus(targetStatus.getValue());


        // 4. 保存
        int result = salesOrderMapper.updateStatusWithCheck(
            orderId, targetStatus.getValue(), currentStatus.getValue()
        );
        if (result == 0) {
            throw new BusinessException("订单状态已被修改，请刷新后重试");
        }
        reviewFlowService.record("sales_order", orderId, "SUBMIT", "提交审核",
                currentStatus.getValue(), targetStatus.getValue(), null, null);

        log.info("订单{}提交审核，操作人：{}", orderId, SecurityUtils.getUsername());
        publishOrderEvent("order.submitted", orderId);
    }
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void startReview(Long orderId) {
        // 1. 查询订单
        SalesOrder order = salesOrderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }

        // 2. 检查状态是否为待审核
        SalesOrderStatusEnum currentStatus = SalesOrderStatusEnum.getByValue(order.getOrderStatus());
        if (currentStatus != SalesOrderStatusEnum.PENDING_REVIEW) {
            throw new BusinessException("只有待审核状态的订单才能开始审核，当前状态：" + currentStatus.getLabel());
        }

        // 3. 更新状态（接口层已校验 sales:order:review，2026-08-18 移除幽灵权限码 order:status:review）
        final SalesOrderStatusEnum targetStatus = SalesOrderStatusEnum.REVIEWING;
        order.setOrderStatus(targetStatus.getValue());

        // 4. 保存
        int result = salesOrderMapper.updateStatusWithCheck(
            orderId, targetStatus.getValue(), currentStatus.getValue()
        );
        if (result == 0) {
            throw new BusinessException("订单状态已被修改，请刷新后重试");
        }
        log.info("订单{}开始审核，审核人：{}", orderId, SecurityUtils.getUsername());
        publishOrderEvent("order.review_started", orderId);
    }

    /** 审核日志补订单号：OperLogAspect 读取后并进 detail.changes（dev-20261029-014）。 */
    private static void markOrderNoForReviewLog(SalesOrder order) {
        var attrs = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attrs instanceof org.springframework.web.context.request.ServletRequestAttributes servlet
                && order != null && order.getOrderNo() != null) {
            servlet.getRequest().setAttribute("jjx.orderReviewOrderNo", order.getOrderNo());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void approveOrder(ReviewDTO reviewDTO) {
        List<Long> refIds = reviewDTO.getAttachmentRefIds();
        validateReviewAttachments(reviewDTO);
        // 1. 查询订单
        SalesOrder order = salesOrderMapper.selectById(reviewDTO.getOrderId());
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        markOrderNoForReviewLog(order);

        // 2. 检查状态是否为审核中
        SalesOrderStatusEnum currentStatus = SalesOrderStatusEnum.getByValue(order.getOrderStatus());
        if (currentStatus != SalesOrderStatusEnum.REVIEWING) {
            throw new BusinessException("只有审核中的订单才能审核通过，当前状态：" + currentStatus.getLabel());
        }

        // 003：缺工程资料不再阻断商务审核，待工程资料由交接页/工作台承接；旧开关保留原门禁。
        if (!newHandoverGates()) orderConfirmationService.requireAuditReady(reviewDTO.getOrderId());

        // 4. 更新状态
        final SalesOrderStatusEnum targetStatus = SalesOrderStatusEnum.APPROVED;
        order.setOrderStatus(targetStatus.getValue());


        // 5. 保存
        int result = salesOrderMapper.updateStatusWithCheck(
            reviewDTO.getOrderId(), targetStatus.getValue(), currentStatus.getValue()
        );
        if (result == 0) {
            throw new BusinessException("订单状态已被修改，请刷新后重试");
        }
        String refJson = refIds == null || refIds.isEmpty() ? null
                : refIds.stream().map(String::valueOf).collect(Collectors.joining(",", "[", "]"));
        reviewFlowService.recordWithRefs("sales_order", reviewDTO.getOrderId(), "APPROVE", "审核通过",
                currentStatus.getValue(), targetStatus.getValue(), reviewDTO.getRemark(), refJson);

        // 7. 审核通过后的联动统一异步化（dev-20261215-003）：
        //    审核事务只落 order.approved 事件与后处理任务事件，具体执行由独立 worker 完成，
        //    请求线程不再做齐套/全局缺料/预留/占用、工程任务、样品单或通知。
        //    dev-20261215-004：本单齐套/成品预留/原料占用统一改到生成计划动作，审核不再入队齐套事件。
        Map<String, Object> eventPayload = orderEventPayload(order, reviewDTO.getOrderId());
        asyncEventOutbox.enqueue(com.jjx.event.outbox.AsyncEventOutboxService.ORDER_APPROVED, "order",
                reviewDTO.getOrderId(), order.getOrderNo(), eventPayload,
                "order.approved:" + reviewDTO.getOrderId());
        asyncEventOutbox.enqueue(com.jjx.event.outbox.AsyncEventOutboxService.ORDER_WORKITEM_DISPATCH, "order",
                reviewDTO.getOrderId(), order.getOrderNo(), eventPayload,
                "order.workitem:" + reviewDTO.getOrderId());
        asyncEventOutbox.enqueue(com.jjx.event.outbox.AsyncEventOutboxService.ORDER_SAMPLE_CREATE, "order",
                reviewDTO.getOrderId(), order.getOrderNo(), eventPayload,
                "order.sample:" + reviewDTO.getOrderId());
        // 全局缺料只标脏，由定时任务合并重算；不再在审核请求内全量遍历在途订单。
        asyncEventOutbox.markGlobalShortageDirty();
        log.info("订单{}审核通过，审核人：{}", reviewDTO.getOrderId(), SecurityUtils.getUsername());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void rejectOrder(ReviewDTO reviewDTO) {
        validateReviewAttachments(reviewDTO);
        // 1. 查询订单
        SalesOrder order = salesOrderMapper.selectById(reviewDTO.getOrderId());
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        markOrderNoForReviewLog(order);

        // 2. 检查状态是否为审核中
        SalesOrderStatusEnum currentStatus = SalesOrderStatusEnum.getByValue(order.getOrderStatus());
        if (currentStatus != SalesOrderStatusEnum.REVIEWING) {
            throw new BusinessException("只有审核中的订单才能审核驳回，当前状态：" + currentStatus.getLabel());
        }


        // 4. 检查驳回原因
        if (reviewDTO.getRemark() == null || reviewDTO.getRemark().trim().isEmpty()) {
            throw new BusinessException("驳回时必须填写驳回原因");
        }

        // 5. 更新状态
        final SalesOrderStatusEnum targetStatus = SalesOrderStatusEnum.REJECTED;
        order.setOrderStatus(targetStatus.getValue());

        // 6. 保存
        int result = salesOrderMapper.updateStatusWithCheck(
            reviewDTO.getOrderId(), targetStatus.getValue(), currentStatus.getValue()
        );
        if (result == 0) {
            throw new BusinessException("订单状态已被修改，请刷新后重试");
        }
        reviewFlowService.recordWithRefs("sales_order", reviewDTO.getOrderId(), "REJECT", "审核驳回",
                currentStatus.getValue(), targetStatus.getValue(), reviewDTO.getRemark(),
                AttachmentRefUtils.toJson(reviewDTO.getAttachmentRefIds()));

        log.info("订单{}审核驳回，审核人：{}，原因：{}",
                 reviewDTO.getOrderId(), SecurityUtils.getUsername(), reviewDTO.getRemark());
        publishOrderEvent("order.rejected", reviewDTO.getOrderId());
    }


    private void validateReviewAttachments(ReviewDTO dto) {
        AttachmentRefUtils.rejectLegacyField(dto.getAttachments(), "请使用附件引用 ID 提交订单审核资料");
        AttachmentRefUtils.assertRefsBelong(attachmentRefMapper, dto.getAttachmentRefIds(),
                "sales_order", dto.getOrderId(), "审核附件引用不属于当前订单");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void resubmit(Long orderId) {
        // 1. 查询订单
        SalesOrder order = salesOrderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }

        // 1.5 检查负责人权限（超级管理员除外）
        Long currentUserId = SecurityUtils.getUserId();
        if (order.getSalesManagerId() != null && !order.getSalesManagerId().equals(currentUserId)) {
            if (!SecurityUtils.hasPermission("*:*:*")) {
                throw new BusinessException("只能重新提交本人负责的订单");
            }
        }

        // 2. 检查状态是否为已驳回
        SalesOrderStatusEnum currentStatus = SalesOrderStatusEnum.getByValue(order.getOrderStatus());
        if (currentStatus != SalesOrderStatusEnum.REJECTED) {
            throw new BusinessException("只有已驳回的订单才能重新提交");
        }

        // 003：驳回重提同样只保留旧分支门禁；新逻辑由商务字段校验负责。
        if (newHandoverGates()) handoverService.requireBusinessReady(orderId);
        else orderConfirmationService.requireSubmittable(orderId);

        // 3. 更新状态
        final SalesOrderStatusEnum targetStatus = SalesOrderStatusEnum.PENDING_REVIEW;
        order.setOrderStatus(targetStatus.getValue());

        // 4. 保存
        int result = salesOrderMapper.updateStatusWithCheck(
            orderId, targetStatus.getValue(), currentStatus.getValue()
        );
        if (result == 0) {
            throw new BusinessException("订单状态已被修改，请刷新后重试");
        }
        reviewFlowService.record("sales_order", orderId, "SUBMIT", "重新提交审核",
                currentStatus.getValue(), targetStatus.getValue(), null, null);

        log.info("订单{}重新提交审核，操作人：{}", orderId, SecurityUtils.getUsername());
        publishOrderEvent("order.resubmitted", orderId);
    }

    /** 003：交接新门禁默认开启；配置为 false 时才执行旧 017/018 门禁。 */
    private boolean newHandoverGates() {
        String value = configService.getValue("sales.order.handover.new-gates");
        return value == null || !"false".equalsIgnoreCase(value.trim());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelOrder(Long orderId, String reason) {
        // 1. 查询订单
        SalesOrder order = salesOrderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }

        // 1.5 检查负责人权限（超级管理员除外）
        Long currentUserId = SecurityUtils.getUserId();
        if (order.getSalesManagerId() != null && !order.getSalesManagerId().equals(currentUserId)) {
            if (!SecurityUtils.hasPermission("*:*:*")) {
                throw new BusinessException("只能取消本人负责的订单");
            }
        }

        // 2. 检查是否可取消
        SalesOrderStatusEnum currentStatus = SalesOrderStatusEnum.getByValue(order.getOrderStatus());
        if (currentStatus.isTerminal()) {
            throw new BusinessException("订单已完成或已取消，无法再次取消");
        }

        // 3. 更新状态
        final SalesOrderStatusEnum targetStatus = SalesOrderStatusEnum.CANCELLED;
        order.setOrderStatus(targetStatus.getValue());

        // 4. 保存
        int result = salesOrderMapper.updateStatusWithCheck(
            orderId, targetStatus.getValue(), currentStatus.getValue()
        );
        if (result == 0) {
            throw new BusinessException("订单状态已被修改，请刷新后重试");
        }

        // 5.1 016：订单取消 → 未完成的工程出图任务置失效（不阻断取消主流程）
        try {
            engineeringWorkItems.invalidateForOrder(orderId, "订单已取消", SecurityUtils.getUsername());
        } catch (Exception e) {
            log.error("订单{}失效工程出图任务异常（不影响取消主流程）: {}", orderId, e.getMessage());
        }

        // 6. 联动取消关联的生产工单（跳过已完成/已取消/已关闭）
        int[] result2 = productionOrderService.cancelBySalesOrderId(orderId);
        int cancelled = result2[0];
        int skipped = result2[1];
        if (cancelled > 0 || skipped > 0) {
            log.info("订单{}取消联动：取消{}个生产工单，跳过{}个", orderId, cancelled, skipped);
        }

        // 7. 释放成品库存预留（DEV-578）：订单取消 → 预留释放
        try {
            orderStockReserveService.releaseByOrder(orderId);
        } catch (Exception e) {
            log.error("订单{}释放成品库存预留异常（不影响取消主流程）: {}", orderId, e.getMessage());
        }
        // 7.1 094：订单取消 → 释放材料预占
        try {
            orderMaterialReserveService.releaseByOrder(orderId, "订单取消释放材料预占");
        } catch (Exception e) {
            log.error("订单{}释放材料预占异常（不影响取消主流程）: {}", orderId, e.getMessage());
        }

        log.info("订单{}已取消，操作人：{}，原因：{}", orderId, SecurityUtils.getUsername(), reason);
        publishOrderEvent("order.cancelled", orderId);
    }

    /** 收集 BOM/工艺路线问题；提交生产/计划审批/转工单阶段仅作提醒（规范版本内资料不再单独阻断）。 */
    private List<String> bomRoutingIssues(List<SalesOrderProduct> products) {
        List<String> issues = new ArrayList<>();
        if (products == null || products.isEmpty()) {
            issues.add("订单产品不存在，无法生成生产计划");
            return issues;
        }
        for (SalesOrderProduct product : products) {
            if (product.getProductId() == null) {
                log.warn("订单产品{}无productId（样品单），跳过BOM检查", product.getProductCode());
                continue;
            }
            long bomCount = productBomMapper.selectCount(
                    new LambdaQueryWrapper<EngineeringBom>()
                            .eq(EngineeringBom::getProductId, product.getProductId())
                            .eq(EngineeringBom::getIsCurrent, 1)
                            .eq(EngineeringBom::getApproveStatus, 3)
            );
            if (bomCount == 0) {
                long draftBomCount = productBomMapper.selectCount(
                        new LambdaQueryWrapper<EngineeringBom>()
                                .eq(EngineeringBom::getProductId, product.getProductId())
                                .eq(EngineeringBom::getIsCurrent, 1)
                );
                if (draftBomCount > 0) {
                    issues.add("产品[" + product.getProductCode() + "] " + product.getProductName() + " 当前BOM尚未审批通过，请先完成BOM审批");
                } else {
                    issues.add("产品[" + product.getProductCode() + "] " + product.getProductName() + " 没有当前生效的BOM，请先配置并审批BOM");
                }
            }
            long routeCount = productRoutingMapper.selectCount(
                    new LambdaQueryWrapper<EngineeringRouting>()
                            .eq(EngineeringRouting::getProductId, product.getProductId())
                            .eq(EngineeringRouting::getIsCurrent, 1)
                            .eq(EngineeringRouting::getApproveStatus, 3)
            );
            if (routeCount == 0) {
                long draftRouteCount = productRoutingMapper.selectCount(
                        new LambdaQueryWrapper<EngineeringRouting>()
                                .eq(EngineeringRouting::getProductId, product.getProductId())
                                .eq(EngineeringRouting::getIsCurrent, 1)
                );
                if (draftRouteCount > 0) {
                    issues.add("产品[" + product.getProductCode() + "] " + product.getProductName() + " 当前工艺路线尚未审批通过，请先完成路线审批");
                } else {
                    issues.add("产品[" + product.getProductCode() + "] " + product.getProductName() + " 没有当前工艺路线，请先配置并审批工艺路线");
                }
            }
        }
        return issues;
    }

    /**
     * 提交生产前检查（dev-20261217-021；UI 返修）：客户回签/订单确认为业务入口前提，
     * 作业规范版本未定版/未发布是唯一资料阻断项，其余资源只提醒。
     */
    @Override
    @Transactional(readOnly = true)
    public ProductionSubmitPrecheckVO precheckProductionSubmit(Long orderId) {
        SalesOrder order = salesOrderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        List<SalesOrderProduct> products = salesOrderProductMapper.selectList(
                new LambdaQueryWrapper<SalesOrderProduct>().eq(SalesOrderProduct::getOrderId, orderId));
        PlanResolution resolution = resolvePlanVersions(orderId, products);
        SalesOrderStatusEnum status = SalesOrderStatusEnum.getByValueSafe(order.getOrderStatus()).orElse(null);
        boolean statusOk = status == SalesOrderStatusEnum.CONFIRMED;
        boolean receiptOk = customerReceiptQuery.existsForOrder(orderId);
        boolean submitted = SalesOrderProductionSubmitStatusEnum.isSubmitted(order.getProductionSubmitStatus())
                || productionOrderService.countActivePlanBySalesOrderId(orderId) > 0;
        List<ProductionPlanVersionCheckVO.Issue> issues = resolution.check().getIssues();
        List<ProductionPlanVersionCheckVO.Issue> noPublished = issues.stream()
                .filter(issue -> "NO_PUBLISHED".equals(issue.getKind())).toList();
        List<ProductionPlanVersionCheckVO.Issue> confirmIssues = issues.stream()
                .filter(issue -> !"NO_PUBLISHED".equals(issue.getKind())).toList();
        boolean versionOk = noPublished.isEmpty();
        String versionMessage = !versionOk
                ? noPublished.stream().map(ProductionPlanVersionCheckVO.Issue::getMessage)
                    .collect(Collectors.joining("；")) + "；请先定版/发布后再提交生产"
                : (!confirmIssues.isEmpty()
                    ? confirmIssues.stream().map(ProductionPlanVersionCheckVO.Issue::getMessage)
                        .collect(Collectors.joining("；")) + "；请在页面内确认按当前已发布版本提交"
                    : "已定版/已发布，将按当前已发布版本锁定");
        List<PlanCheckItemVO> blockers = new ArrayList<>();
        blockers.add(PlanCheckItemVO.builder()
                .code("ORDER_STATUS").label("订单状态").passed(statusOk)
                .message(statusOk ? "订单已确认" : "仅已确认订单可提交生产，当前状态："
                        + (status == null ? String.valueOf(order.getOrderStatus()) : status.getLabel()))
                .build());
        blockers.add(PlanCheckItemVO.builder()
                .code("CUSTOMER_RECEIPT").label("客户回签").passed(receiptOk)
                .message(receiptOk ? "客户回签已确认" : "客户回签确认后才能提交生产")
                .build());
        blockers.add(PlanCheckItemVO.builder()
                .code("WORK_SPEC_VERSION").label("作业规范版本").passed(versionOk)
                .requiresConfirmation(!confirmIssues.isEmpty())
                .message(versionMessage)
                .build());
        Set<String> unverifiedCodes = new LinkedHashSet<>();
        SubmitPrintResources printResources = loadSubmitPrintResources(products);
        unverifiedCodes.addAll(printResources.unverifiedCodes());
        List<PlanCheckItemVO> warnings = buildSubmitWarnings(order, products, printResources, unverifiedCodes);
        return ProductionSubmitPrecheckVO.builder()
                .orderId(orderId)
                .orderNo(order.getOrderNo())
                .customerName(order.getCustomerName())
                .deliveryDate(order.getDeliveryDate())
                .totalQuantity(order.getTotalQuantity())
                .blocked(blockers.stream().anyMatch(item -> !item.isPassed()))
                .requiresConfirmation(!confirmIssues.isEmpty())
                .submitted(submitted)
                .submittedTime(order.getProductionSubmitTime())
                .submittedBy(order.getProductionSubmitBy())
                .blockers(blockers)
                .warnings(warnings)
                .issues(issues)
                .unverifiedCodes(unverifiedCodes)
                .resourcesVerified(printResources.resourcesVerified())
                .resourceChecks(printResources.resourceChecks())
                .resourceWarnings(printResources.resourceWarnings())
                .ink(printResources.ink())
                .build();
    }

    /**
     * 提交生产（dev-20261217-021）：只做销售交接并自动为每个产品生成计划。
     * <p>不做库存预占，不固定最终生产数量；资源只提醒。规范版本未定版/未发布时阻断提交；
     * 存在更新未发布草稿/回签版本不一致时需显式确认后按当前已发布版本锁定。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ProductionSubmitResultVO submitProduction(Long orderId, boolean confirmVersion) {
        SalesOrder order = salesOrderMapper.selectByIdForUpdate(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        List<SalesOrderProduct> products = salesOrderProductMapper.selectList(
                new LambdaQueryWrapper<SalesOrderProduct>().eq(SalesOrderProduct::getOrderId, orderId));
        PlanResolution resolution = resolvePlanVersions(orderId, products);
        SubmitPrintResources printResources = loadSubmitPrintResources(products);
        Set<String> unverifiedCodes = new LinkedHashSet<>(printResources.unverifiedCodes());
        List<PlanCheckItemVO> warnings = buildSubmitWarnings(order, products, printResources, unverifiedCodes);
        List<ProductionPlanVersionCheckVO.Issue> issues = resolution.check().getIssues();
        String operator = SecurityUtils.getUsername();
        if (operator == null || operator.isBlank()) {
            throw new BusinessException("无法记录提交生产操作人");
        }
        // 幂等：已有活动计划时不再重复生成，只补齐提交生产标记并返回（兼容旧流程已生成计划）。
        long activePlans = productionOrderService.countActivePlanBySalesOrderId(orderId);
        if (activePlans > 0) {
            if (salesOrderMapper.markProductionSubmitted(orderId, operator, submitWarningsJson(warnings)) != 1) {
                throw new BusinessException("提交生产状态回写失败，请刷新后重试");
            }
            return ProductionSubmitResultVO.builder()
                    .orderId(orderId).orderNo(order.getOrderNo())
                    .planCount((int) activePlans).alreadySubmitted(true)
                    .submittedBy(operator).submittedTime(LocalDateTime.now())
                    .warnings(warnings).issues(issues)
                    .build();
        }
        SalesOrderStatusEnum status = SalesOrderStatusEnum.getByValueSafe(order.getOrderStatus()).orElse(null);
        if (status != SalesOrderStatusEnum.CONFIRMED || !customerReceiptQuery.existsForOrder(orderId)) {
            throw new BusinessException("客户回签确认后才能提交生产，当前状态："
                    + (status == null ? String.valueOf(order.getOrderStatus()) : status.getLabel()));
        }
        if (!orderProductService.isExists(orderId)) {
            throw new BusinessException("订单产品不存在，无法提交生产");
        }
        List<ProductionPlanVersionCheckVO.Issue> noPublished = issues.stream()
                .filter(issue -> "NO_PUBLISHED".equals(issue.getKind())).toList();
        if (!noPublished.isEmpty()) {
            throw new BusinessException("作业规范版本未定版/未发布，不能提交生产："
                    + noPublished.stream().map(ProductionPlanVersionCheckVO.Issue::getMessage)
                    .collect(Collectors.joining("；")));
        }
        List<ProductionPlanVersionCheckVO.Issue> confirmIssues = issues.stream()
                .filter(issue -> !"NO_PUBLISHED".equals(issue.getKind())).toList();
        if (!confirmIssues.isEmpty() && !confirmVersion) {
            throw new BusinessException("提交生产前发现规范版本需确认："
                    + confirmIssues.stream().map(ProductionPlanVersionCheckVO.Issue::getMessage)
                    .collect(Collectors.joining("；"))
                    + "。请确认按当前已发布版本提交");
        }
        String confirmedAt = null;
        if (!confirmIssues.isEmpty()) {
            confirmedAt = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        }
        int createdCount = 0;
        List<Long> planIds = new ArrayList<>();
        for (SalesOrderProduct product : products) {
            if (product.getProductId() == null) {
                log.warn("订单{}产品{}无productId（样品单），跳过生成计划", orderId, product.getProductCode());
                continue;
            }
            ProductWorkSpecVersion locked = resolution.latestByProduct().get(product.getProductId());
            if (locked == null) {
                throw new BusinessException("产品[" + product.getProductCode() + "] 尚未定版/发布作业规范版本，不能提交生产");
            }
            ProductionOrderCreateDTO createDTO = new ProductionOrderCreateDTO();
            createDTO.setOrderType("PLAN");
            createDTO.setSalesOrderId(orderId);
            createDTO.setSalesOrderNo(order.getOrderNo());
            createDTO.setProductId(product.getProductId());
            createDTO.setProductCode(product.getProductCode());
            createDTO.setProductName(product.getProductName());
            createDTO.setProductSpec("");
            createDTO.setProductUnit(product.getUnit());
            // 计划数量只承接订单需求，不承接任何用料测算；最终生产数量由后续工单用料计算决定。
            createDTO.setPlannedQuantity(BigDecimal.valueOf(product.getQuantity() == null ? 0 : product.getQuantity()));
            createDTO.setPlanStartDate(LocalDate.now());
            if (order.getDeliveryDate() != null) {
                createDTO.setPlanEndDate(order.getDeliveryDate().toInstant()
                        .atZone(ZoneId.systemDefault()).toLocalDate());
            } else {
                createDTO.setPlanEndDate(LocalDate.now().plusDays(7));
            }
            createDTO.setPriority(order.getIsUrgent() != null && order.getIsUrgent() == 1 ? "HIGH" : "MEDIUM");
            String remark = "由销售订单[" + order.getOrderNo() + "]提交生产自动生成";
            if (!confirmIssues.isEmpty()) {
                List<ProductionPlanVersionCheckVO.Issue> productIssues = confirmIssues.stream()
                        .filter(issue -> Objects.equals(issue.getProductId(), product.getProductId())).toList();
                if (!productIssues.isEmpty()) {
                    String reasons = productIssues.stream()
                            .map(issue -> "UNPUBLISHED_NEWER".equals(issue.getKind())
                                    ? "存在更新未发布版本"
                                    : (issue.getMessage() != null && issue.getMessage().contains("确认图")
                                        ? "客户回签确认图不一致" : "客户回签版本不一致"))
                            .distinct().collect(Collectors.joining("、"));
                    remark = remark + "；排产版本确认（" + operator + "，" + confirmedAt + "）：按最新已发布版本 "
                            + locked.getVersionNo() + " 排产，" + reasons;
                }
            }
            Integer matchedImages = resolution.matchedConfirmationImages().get(product.getProductId());
            if (matchedImages != null && matchedImages > 0) {
                remark = remark + "；已核对客户回签确认图一致（规范 " + locked.getVersionNo() + "，"
                        + matchedImages + " 张）";
            }
            createDTO.setRemark(limitRemark(remark));
            createDTO.setWorkSpecVersionId(locked.getId());
            createDTO.setOrderNo(redisSequenceService.generateBusinessNumberByType(
                    "production_plan", "PL", "yyMMdd", 4));
            createDTO.setTraceId(order.getTraceId());
            Product productInfo = productMapper.selectById(product.getProductId());
            if (productInfo != null) {
                createDTO.setBomId(productInfo.getCurrentBomId());
                createDTO.setRoutingId(productInfo.getCurrentRouteId());
            }
            Long planId = productionOrderService.createOrder(createDTO);
            // 自动进入待审批：审批/转工单前仍会再次校验规范版本已发布。
            productionOrderService.updateOrderStatus(planId, 1, "提交生产自动生成计划，待人工审批");
            planIds.add(planId);
            createdCount++;
            log.info("销售订单{}提交生产，生成计划{}，产品：{}，数量：{}，锁定规范版本：{}",
                    orderId, planId, product.getProductName(), createDTO.getPlannedQuantity(),
                    createDTO.getWorkSpecVersionId());
        }
        if (createdCount == 0) {
            throw new BusinessException("订单无可提交生产的产品（均无productId）");
        }
        if (salesOrderMapper.markProductionSubmitted(orderId, operator, submitWarningsJson(warnings)) != 1) {
            throw new BusinessException("提交生产状态回写失败，请刷新后重试");
        }
        log.info("销售订单{}提交生产完成：生成计划{}张，未做库存预占，订单状态不变", orderId, createdCount);
        return ProductionSubmitResultVO.builder()
                .orderId(orderId).orderNo(order.getOrderNo())
                .planCount(createdCount).planIds(planIds)
                .alreadySubmitted(false).submittedBy(operator)
                .submittedTime(LocalDateTime.now()).warnings(warnings).issues(issues)
                .build();
    }

    /** 兼容旧内部调用：统一走提交生产，不再保留独立生成计划及库存预占动作。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void createProductionPlan(Long orderId) {
        submitProduction(orderId, false);
    }

    /** 兼容旧内部调用：统一走提交生产，confirmVersion 语义保持不变。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void createProductionPlan(Long orderId, boolean confirmVersion) {
        submitProduction(orderId, confirmVersion);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PlanGenerateResultVO generateProductionPlan(Long orderId, boolean confirmVersion) {
        ProductionSubmitResultVO result = submitProduction(orderId, confirmVersion);
        return PlanGenerateResultVO.builder()
                .orderId(orderId).orderNo(result.getOrderNo()).planCount(result.getPlanCount())
                .build();
    }

    /** 提交生产预警：BOM/路线（仅提醒）、成品/半成品/物料、刀模/网版/油墨/菲林。 */
    private List<PlanCheckItemVO> buildSubmitWarnings(SalesOrder order, List<SalesOrderProduct> products,
                                                      SubmitPrintResources printResources, Set<String> unverifiedCodes) {
        List<PlanCheckItemVO> warnings = new ArrayList<>();
        List<String> bomIssues = bomRoutingIssues(products);
        warnings.add(PlanCheckItemVO.builder()
                .code("BOM_ROUTING").label("BOM/工艺路线（规范版本内容）")
                .passed(bomIssues.isEmpty())
                .message(bomIssues.isEmpty()
                        ? "BOM/工艺路线均有效（属于规范版本内容）"
                        : String.join("；", bomIssues) + "；仅提醒，不单独阻断")
                .build());
        PlanRequirementSnapshot requirement = buildPlanRequirementSnapshot(order, products);
        if (!requirement.errors().isEmpty()) {
            unverifiedCodes.add("ORDER_KIT");
        }
        warnings.addAll(requirementWarnings(requirement));
        if (printResources.warning() != null) {
            warnings.add(printResources.warning());
        }
        return warnings;
    }

    /** 产品级工程资源/油墨只读预检汇总（网版、菲林、刀模提示与油墨库存读取）。 */
    private SubmitPrintResources loadSubmitPrintResources(List<SalesOrderProduct> products) {
        if (printKitService == null) {
            return new SubmitPrintResources(null, false, List.of(), List.of(), null, Set.of());
        }
        List<String> messages = new ArrayList<>();
        List<Map<String, Object>> resourceChecks = new ArrayList<>();
        List<String> resourceWarnings = new ArrayList<>();
        List<Map<String, Object>> inkChecks = new ArrayList<>();
        Set<String> unverifiedCodes = new LinkedHashSet<>();
        boolean allVerified = true;
        int checkedProducts = 0;
        boolean inkVerified = true;
        String inkMessage = null;
        for (SalesOrderProduct product : products == null ? List.<SalesOrderProduct>of() : products) {
            if (product == null || product.getProductId() == null) continue;
            checkedProducts++;
            String label = "产品[" + (product.getProductCode() == null ? product.getProductId() : product.getProductCode()) + "]";
            try {
                Map<String, Object> precheck = printKitService.productPrecheck(product.getProductId());
                boolean verified = Boolean.TRUE.equals(precheck.get("verified"));
                if (!verified) {
                    allVerified = false;
                    unverifiedCodes.add("PRINT_RESOURCE");
                    Object msg = precheck.get("verificationMessage");
                    messages.add(label + (msg == null ? "网版/菲林需求未核验" : String.valueOf(msg)));
                }
                Object rawItems = precheck.get("items");
                if (rawItems instanceof List<?> items) {
                    for (Object rawItem : items) {
                        if (!(rawItem instanceof Map<?, ?> item)) continue;
                        String type = String.valueOf(item.get("resourceType"));
                        Map<String, Object> copy = new LinkedHashMap<>();
                        item.forEach((key, value) -> copy.put(String.valueOf(key), value));
                        if ("INK".equals(type)) {
                            inkChecks.add(copy);
                        } else if ("SCREEN_PLATE".equals(type) || "FILM_COPY".equals(type)) {
                            copy.put("productCode", product.getProductCode());
                            copy.put("productName", product.getProductName());
                            resourceChecks.add(copy);
                        }
                    }
                }
                Object rawGaps = precheck.get("gaps");
                if (rawGaps instanceof List<?> gaps) {
                    for (Object rawGap : gaps) {
                        if (rawGap instanceof Map<?, ?> gap) {
                            messages.add(label + printGapMessage(gap));
                        }
                    }
                }
                Object rawWarnings = precheck.get("warnings");
                if (rawWarnings instanceof List<?> rows) {
                    for (Object raw : rows) {
                        if (raw != null) {
                            String text = label + raw;
                            messages.add(text);
                            resourceWarnings.add(text);
                        }
                    }
                }
                if (precheck.get("inkVerified") instanceof Boolean verifiedInk && !verifiedInk) {
                    inkVerified = false;
                    Object msg = precheck.get("inkMessage");
                    inkMessage = msg == null ? null : String.valueOf(msg);
                }
            } catch (Exception error) {
                allVerified = false;
                unverifiedCodes.add("PRINT_RESOURCE");
                messages.add(label + "资源预检失败：" + message(error));
                log.warn("订单提交生产资源预检失败 productId={}: {}", product.getProductId(), error.getMessage());
            }
        }
        boolean resourcesVerified = checkedProducts > 0 && allVerified;
        Map<String, Object> ink = null;
        if (planInkReadModel != null) {
            Map<String, Object> kitLike = new LinkedHashMap<>();
            kitLike.put("checks", inkChecks);
            kitLike.put("inkVerified", inkVerified);
            if (inkMessage != null) kitLike.put("inkMessage", inkMessage);
            ink = planInkReadModel.fromKit(kitLike);
        }
        PlanCheckItemVO warning;
        if (messages.isEmpty()) {
            warning = PlanCheckItemVO.builder().code("PRINT_RESOURCE").label("刀模/网版/油墨/菲林")
                    .passed(true).message("刀模/网版/油墨/菲林未发现预警").build();
        } else {
            String text = String.join("；", messages);
            if (text.length() > 800) text = text.substring(0, 800) + "…";
            warning = PlanCheckItemVO.builder().code("PRINT_RESOURCE").label("刀模/网版/油墨/菲林")
                    .passed(false).message(text + "；仅提醒，不阻断").build();
        }
        return new SubmitPrintResources(warning, resourcesVerified, resourceChecks,
                resourceWarnings, ink, unverifiedCodes);
    }

    private static String printGapMessage(Map<?, ?> gap) {
        String type = String.valueOf(gap.get("resourceType"));
        Object name = gap.get("resourceName");
        Object code = gap.get("resourceCode");
        String label = name == null || String.valueOf(name).isBlank()
                ? (code == null ? "" : String.valueOf(code)) : String.valueOf(name);
        return switch (type) {
            case "SCREEN_PLATE" -> "缺可用网版覆盖的样式 " + label;
            case "FILM_COPY" -> "缺可用菲林片 " + label + "（网版不可用时才需补版）";
            case "INK" -> "缺油墨色号 " + (code == null ? label : String.valueOf(code));
            default -> "资源缺口 " + label;
        };
    }

    /** 提交生产预警留存 JSON。 */
    private static String submitWarningsJson(List<PlanCheckItemVO> warnings) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(warnings);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            return "[]";
        }
    }

    /** 成品/半成品/物料/本单齐套提醒（015 统一制造需求快照口径，只提醒）。 */
    private List<PlanCheckItemVO> requirementWarnings(PlanRequirementSnapshot requirement) {
        List<PlanCheckItemVO> warnings = new ArrayList<>();
        boolean calculationOk = requirement.errors().isEmpty();
        int warningShortageCount = requirement.shortageCount();
        boolean kitOk = calculationOk && warningShortageCount == 0;
        String kitMessage = !calculationOk
                ? "本单齐套检查失败：" + String.join("；", requirement.errors())
                : (kitOk ? "本单齐套"
                    : "本单缺料 " + warningShortageCount + " 种物料"
                        + (requirement.noBomCount() > 0 ? "，无BOM产品 " + requirement.noBomCount() + " 个" : ""));
        warnings.add(PlanCheckItemVO.builder()
                .code("ORDER_KIT").label("本单齐套").passed(kitOk).message(kitMessage).build());

        boolean stockOk = calculationOk && requirement.needProduceProducts().isEmpty();
        String stockMessage = !calculationOk
                ? "成品可用性预览失败：" + String.join("；", requirement.errors())
                : (stockOk ? "成品现货可满足"
                    : "成品现货不足，需生产：" + String.join("、", requirement.needProduceProducts()));
        warnings.add(PlanCheckItemVO.builder()
                .code("FINISHED_STOCK").label("成品可用性").passed(stockOk).message(stockMessage).build());

        boolean semiOk = calculationOk && requirement.shortageSemis().isEmpty();
        String semiMessage = !calculationOk
                ? "半成品可用性预览失败：" + String.join("；", requirement.errors())
                : (semiOk
                    ? (requirement.semiRowCount() == 0
                        ? "本单无可抵扣的机种+项目集合半成品库存；剩余需求按制造需求快照展开"
                        : "半成品可用性可满足（机种+项目集合库存已抵扣，按项目材料逐项抵扣）")
                    : "半成品不足（只提示、不阻断）：" + String.join("、", requirement.shortageSemis())
                        + "；已抵扣材料不再展开原料");
        warnings.add(PlanCheckItemVO.builder()
                .code("SEMI_AVAILABILITY").label("半成品可用性").passed(semiOk).message(semiMessage).build());

        boolean materialOk = calculationOk && requirement.shortageMaterials().isEmpty();
        String materialMessage = !calculationOk
                ? "原料可用性预览失败：" + String.join("；", requirement.errors())
                : (materialOk ? "原料库存可满足（含在制/已批准采购）"
                    : "原料缺口 " + requirement.shortageMaterials().size() + " 种："
                        + String.join("、", requirement.shortageMaterials()));
        warnings.add(PlanCheckItemVO.builder()
                .code("MATERIAL_AVAILABILITY").label("原料可用性").passed(materialOk).message(materialMessage).build());
        return warnings;
    }

    @Override
    @Transactional(readOnly = true)
    public ProductionPlanVersionCheckVO checkProductionPlanVersions(Long orderId) {
        SalesOrder order = salesOrderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        List<SalesOrderProduct> products = salesOrderProductMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<SalesOrderProduct>()
                        .eq(SalesOrderProduct::getOrderId, orderId)
        );
        return resolvePlanVersions(orderId, products).check();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<PendingPlanOrderVO> pagePendingPlanOrders(int pageNum, int pageSize) {
        return pendingPlanQuery.page(pageNum, pageSize);
    }

    @Override
    @Transactional(readOnly = true)
    public PlanPrecheckVO precheckProductionPlan(Long orderId) {
        SalesOrder order = salesOrderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        List<SalesOrderProduct> products = salesOrderProductMapper.selectList(
                new LambdaQueryWrapper<SalesOrderProduct>().eq(SalesOrderProduct::getOrderId, orderId));

        List<PlanCheckItemVO> hardChecks = new ArrayList<>();
        SalesOrderStatusEnum currentStatus = SalesOrderStatusEnum.getByValueSafe(order.getOrderStatus()).orElse(null);
        String statusLabel = currentStatus == null ? String.valueOf(order.getOrderStatus()) : currentStatus.getLabel();
        boolean receiptOk = SalesOrderStatusEnum.CONFIRMED.getValue().equals(order.getOrderStatus())
                && customerReceiptQuery.existsForOrder(orderId);
        hardChecks.add(PlanCheckItemVO.builder()
                .code("CUSTOMER_RECEIPT").label("客户回签").passed(receiptOk)
                .message(receiptOk ? "客户回签已确认" : "客户回签确认后才能生成生产计划，当前状态：" + statusLabel)
                .build());

        List<String> bomRoutingIssues = bomRoutingIssues(products);
        boolean bomRoutingOk = bomRoutingIssues.isEmpty();
        hardChecks.add(PlanCheckItemVO.builder()
                .code("BOM_ROUTING").label("BOM/工艺路线").passed(bomRoutingOk)
                .message(bomRoutingOk ? "BOM/工艺路线均有效" : String.join("；", bomRoutingIssues))
                .build());

        PlanResolution resolution = resolvePlanVersions(orderId, products);
        ProductionPlanVersionCheckVO versionCheck = resolution.check();
        List<ProductionPlanVersionCheckVO.Issue> noPublished = versionCheck.getIssues().stream()
                .filter(issue -> "NO_PUBLISHED".equals(issue.getKind())).toList();
        List<ProductionPlanVersionCheckVO.Issue> confirmIssues = versionCheck.getIssues().stream()
                .filter(issue -> !"NO_PUBLISHED".equals(issue.getKind())).toList();
        boolean versionOk = noPublished.isEmpty();
        boolean needsConfirm = versionOk && !confirmIssues.isEmpty();
        String versionMessage = !noPublished.isEmpty()
                ? noPublished.stream().map(ProductionPlanVersionCheckVO.Issue::getMessage).collect(Collectors.joining("；"))
                : (needsConfirm
                    ? confirmIssues.stream().map(ProductionPlanVersionCheckVO.Issue::getMessage)
                        .collect(Collectors.joining("；")) + "；需二次确认后按最新已发布版本排产"
                    : "已锁定最新已发布规范版本");
        hardChecks.add(PlanCheckItemVO.builder()
                .code("WORK_SPEC_VERSION").label("规范版本").passed(versionOk)
                .requiresConfirmation(needsConfirm).message(versionMessage)
                .build());

        long activePlans = productionOrderService.countActivePlanBySalesOrderId(orderId);
        boolean noActivePlan = activePlans == 0;
        hardChecks.add(PlanCheckItemVO.builder()
                .code("NO_ACTIVE_PLAN").label("无未关闭计划").passed(noActivePlan)
                .message(noActivePlan ? "该订单无未关闭生产计划" : "该订单已有 " + activePlans + " 张未关闭生产计划")
                .build());

        List<PlanCheckItemVO> warnings = new ArrayList<>();
        // 015：成品、半成品、原料和本单齐套统一读取同一份制造需求试算结果，避免两套净算数字互相矛盾。
        PlanRequirementSnapshot requirement = buildPlanRequirementSnapshot(order, products);
        boolean calculationOk = requirement.errors().isEmpty();

        int warningShortageCount = requirement.shortageCount();
        boolean kitOk = calculationOk && warningShortageCount == 0;
        String kitMessage = !calculationOk
                ? "本单齐套检查失败：" + String.join("；", requirement.errors())
                : (kitOk ? "本单齐套"
                    : "本单缺料 " + warningShortageCount + " 种物料"
                        + (requirement.noBomCount() > 0 ? "，无BOM产品 " + requirement.noBomCount() + " 个" : ""));
        warnings.add(PlanCheckItemVO.builder()
                .code("ORDER_KIT").label("本单齐套").passed(kitOk).message(kitMessage).build());

        boolean stockOk = calculationOk && requirement.needProduceProducts().isEmpty();
        String stockMessage = !calculationOk
                ? "成品可用性预览失败：" + String.join("；", requirement.errors())
                : (stockOk ? "成品现货可满足"
                    : "成品现货不足，需生产：" + String.join("、", requirement.needProduceProducts()));
        warnings.add(PlanCheckItemVO.builder()
                .code("FINISHED_STOCK").label("成品可用性").passed(stockOk).message(stockMessage).build());

        boolean semiOk = calculationOk && requirement.shortageSemis().isEmpty();
        String semiMessage = !calculationOk
                ? "半成品可用性预览失败：" + String.join("；", requirement.errors())
                : (semiOk
                    ? (requirement.semiRowCount() == 0
                        ? "本单无可抵扣的机种+项目集合半成品库存；剩余需求按制造需求快照展开"
                        : "半成品可用性可满足（机种+项目集合库存已抵扣，按项目材料逐项抵扣）")
                    : "半成品不足（只提示、不阻断）：" + String.join("、", requirement.shortageSemis())
                        + "；已抵扣材料不再展开原料");
        warnings.add(PlanCheckItemVO.builder()
                .code("SEMI_AVAILABILITY").label("半成品可用性").passed(semiOk).message(semiMessage).build());

        boolean materialOk = calculationOk && requirement.shortageMaterials().isEmpty();
        String materialMessage = !calculationOk
                ? "原料可用性预览失败：" + String.join("；", requirement.errors())
                : (materialOk ? "原料库存可满足（含在制/已批准采购）"
                    : "原料缺口 " + requirement.shortageMaterials().size() + " 种："
                        + String.join("、", requirement.shortageMaterials()));
        warnings.add(PlanCheckItemVO.builder()
                .code("MATERIAL_AVAILABILITY").label("原料可用性").passed(materialOk).message(materialMessage).build());

        boolean blocked = hardChecks.stream().anyMatch(item -> !item.isPassed());
        return PlanPrecheckVO.builder()
                .orderId(orderId)
                .orderNo(order.getOrderNo())
                .customerName(order.getCustomerName())
                .deliveryDate(order.getDeliveryDate())
                .totalQuantity(order.getTotalQuantity())
                .blocked(blocked)
                .requiresConfirmation(needsConfirm)
                .hardChecks(hardChecks)
                .warnings(warnings)
                .issues(versionCheck.getIssues())
                .kitPreview(requirement.kitPreview())
                .stockPreview(requirement.stockPreview())
                .materialPreview(requirement.materialPreview())
                .semiPreview(requirement.semiPreview())
                .build();
    }

    /**
     * 015：按订单产品逐行调用制造需求试算（全仓可用、交货日期为需求日期），
     * 由 RequirementSummaryVO/RequirementLineVO 统一生成成品、半成品、原料和齐套数据。
     * 只读、不扣库存、不建工单；半成品库存覆盖的部分已由引擎净算，不会再展开下层原料。
     */
    private PlanRequirementSnapshot buildPlanRequirementSnapshot(SalesOrder order, List<SalesOrderProduct> products) {
        List<Map<String, Object>> productRows = new ArrayList<>();
        List<Map<String, Object>> materialRows = new ArrayList<>();
        List<Map<String, Object>> semiRows = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        List<String> needProduceProducts = new ArrayList<>();
        List<String> shortageMaterials = new ArrayList<>();
        List<String> shortageSemis = new ArrayList<>();
        int shortageCount = 0;
        int coveredCount = 0;
        int stockCoveredCount = 0;
        int noBomCount = 0;
        LocalDate demandDate = order.getDeliveryDate() == null ? LocalDate.now()
                : order.getDeliveryDate().toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        for (SalesOrderProduct product : products == null ? List.<SalesOrderProduct>of() : products) {
            if (product == null || product.getProductId() == null) {
                continue;
            }
            String productCode = product.getProductCode() == null
                    ? "ID:" + product.getProductId() : product.getProductCode();
            int quantity = product.getQuantity() == null ? 0 : product.getQuantity();
            if (quantity <= 0) {
                errors.add("产品[" + productCode + "]需求数量必须大于0，无法试算");
                continue;
            }
            RequirementPreviewRequest request = new RequirementPreviewRequest();
            request.setProductId(product.getProductId());
            request.setQuantity(BigDecimal.valueOf(quantity));
            request.setDemandDate(demandDate);
            // 默认全仓可用，与原有本单齐套口径一致；不按默认仓/指定仓拆算。
            request.setWarehouseId(null);
            RequirementSummaryVO summary;
            try {
                summary = manufacturingRequirementService.preview(request);
                if (summary == null) {
                    throw new IllegalStateException("制造需求试算未返回结果");
                }
            } catch (Exception e) {
                String error = "产品[" + productCode + "]制造需求试算失败：" + message(e);
                errors.add(error);
                log.warn("订单{} {}", order.getOrderId(), error);
                continue;
            }
            ProductRequirementVO productRequirement = summary.getProductRequirement();
            BigDecimal available = productRequirement == null ? BigDecimal.ZERO
                    : nullToZero(productRequirement.getAvailableForDemand());
            BigDecimal needProduce = productRequirement == null ? BigDecimal.valueOf(quantity)
                    : nullToZero(productRequirement.getProductionQtyApprox());
            BigDecimal reserved = productRequirement == null ? BigDecimal.ZERO
                    : nullToZero(productRequirement.getStockReserved());
            Map<String, Object> productRow = new LinkedHashMap<>();
            productRow.put("productId", product.getProductId());
            productRow.put("productCode", product.getProductCode());
            productRow.put("productName", product.getProductName());
            productRow.put("orderQty", quantity);
            productRow.put("productAvailable", available);
            productRow.put("needProduce", needProduce);
            productRow.put("reservedQty", reserved);
            productRow.put("status", needProduce.signum() > 0 ? "to-produce" : "stock-covered");
            productRows.add(productRow);
            if (needProduce.signum() > 0) {
                needProduceProducts.add(productCode);
            } else {
                stockCoveredCount++;
            }

            // dev-20261217-015 返工：半成品按机种+项目集合识别（不再按 SEMI 分类/make 行）；
            // 半成品消耗行由制造需求试算的 semiCoverage 直接给出；按项目材料抵扣，已抵扣材料从下层原料展开中扣除。
            List<SemiCoverageRowVO> semiCoverage = summary.getSemiCoverage();
            BigDecimal semiShortageQty = BigDecimal.ZERO;
            if (semiCoverage != null) {
                for (SemiCoverageRowVO coverage : semiCoverage) {
                    if (coverage == null) {
                        continue;
                    }
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("productId", product.getProductId());
                    row.put("productCode", product.getProductCode());
                    row.put("productName", product.getProductName());
                    row.put("materialId", coverage.getMaterialId());
                    row.put("materialCode", coverage.getMaterialCode());
                    row.put("materialName", coverage.getMaterialName());
                    row.put("unit", coverage.getUnit());
                    row.put("projectIds", coverage.getProjectIds());
                    row.put("projectCodes", coverage.getProjectCodes());
                    row.put("projectNames", coverage.getProjectNames());
                    row.put("kind", coverage.getKind());
                    row.put("demandQty", nullToZero(coverage.getDemandQty()));
                    row.put("stockAvailable", nullToZero(coverage.getStockAvailable()));
                    row.put("allocatedQty", nullToZero(coverage.getAllocatedQty()));
                    row.put("gapQty", nullToZero(coverage.getGapQty()));
                    semiRows.add(row);
                    semiShortageQty = nullToZero(coverage.getGapQty());
                }
                if (semiShortageQty.signum() > 0) {
                    shortageSemis.add(productCode + " 半成品缺口 "
                            + semiShortageQty.stripTrailingZeros().toPlainString());
                    shortageCount++;
                }
            }
            for (RequirementLineVO line : summary.getLines() == null ? List.<RequirementLineVO>of() : summary.getLines()) {
                if (line == null || line.getMaterialId() == null) {
                    continue;
                }
                Map<String, Object> row = materialRow(line, product);
                materialRows.add(row);
                if ("shortage".equals(row.get("status"))) {
                    shortageMaterials.add(line.getMaterialCode() == null
                            ? "物料#" + line.getMaterialId() : line.getMaterialCode());
                    shortageCount++;
                } else if ("covered".equals(row.get("status"))) {
                    coveredCount++;
                }
            }
        }

        List<Map<String, Object>> calculationIssues = new ArrayList<>();
        for (String error : errors) {
            Map<String, Object> issue = new LinkedHashMap<>();
            issue.put("message", error);
            calculationIssues.add(issue);
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("shortageCount", shortageCount);
        summary.put("coveredCount", coveredCount);
        summary.put("stockCoveredCount", stockCoveredCount);
        summary.put("noBomCount", noBomCount);
        Map<String, Object> kitPreview = new LinkedHashMap<>();
        kitPreview.put("orderNo", order.getOrderNo());
        kitPreview.put("productRows", productRows);
        kitPreview.put("materialRows", materialRows);
        kitPreview.put("semiRows", semiRows);
        kitPreview.put("summary", summary);
        kitPreview.put("calculationComplete", errors.isEmpty());
        kitPreview.put("calculationIssues", calculationIssues);
        kitPreview.put("source", "ManufacturingRequirement.preview");
        Map<String, Object> stockPreview = new LinkedHashMap<>();
        stockPreview.put("productRows", productRows);
        stockPreview.put("needProduceProducts", needProduceProducts);
        Map<String, Object> materialPreview = new LinkedHashMap<>();
        materialPreview.put("materialRows", materialRows);
        materialPreview.put("shortageMaterials", shortageMaterials);
        Map<String, Object> semiPreview = new LinkedHashMap<>();
        semiPreview.put("source", "ManufacturingRequirement.preview");
        semiPreview.put("warehouseScope", "ALL");
        semiPreview.put("demandDate", demandDate.toString());
        semiPreview.put("semiRows", semiRows);
        semiPreview.put("shortageCount", shortageSemis.size());
        semiPreview.put("shortageSemis", shortageSemis);
        semiPreview.put("errors", errors);
        return new PlanRequirementSnapshot(kitPreview, stockPreview, materialPreview, semiPreview,
                errors, needProduceProducts, shortageMaterials, shortageSemis,
                shortageCount, semiRows.size(), noBomCount);
    }

    private Map<Long, String> loadMaterialTypes(List<RequirementLineVO> lines) {
        if (lines == null || lines.isEmpty()) {
            return Map.of();
        }
        Set<Long> materialIds = new LinkedHashSet<>();
        for (RequirementLineVO line : lines) {
            if (line != null && line.getMaterialId() != null) {
                materialIds.add(line.getMaterialId());
            }
        }
        if (materialIds.isEmpty()) {
            return Map.of();
        }
        List<InventoryMaterial> materials = inventoryMaterialMapper.selectBatchIds(materialIds);
        if (materials == null || materials.isEmpty()) {
            return Map.of();
        }
        Map<Long, Long> categoryByMaterial = new HashMap<>();
        Set<Long> categoryIds = new LinkedHashSet<>();
        for (InventoryMaterial material : materials) {
            if (material == null || material.getMaterialId() == null || material.getCategoryId() == null) {
                continue;
            }
            categoryByMaterial.put(material.getMaterialId(), material.getCategoryId());
            categoryIds.add(material.getCategoryId());
        }
        if (categoryIds.isEmpty()) {
            return Map.of();
        }
        List<InventoryMaterialCategory> categories = inventoryMaterialCategoryMapper.selectBatchIds(categoryIds);
        Map<Long, String> typeByCategory = new HashMap<>();
        if (categories != null) {
            for (InventoryMaterialCategory category : categories) {
                if (category == null || category.getCategoryId() == null) {
                    continue;
                }
                String type = MaterialClassification.materialTypeOf(
                        Map.<String, Object>of("category_path", category.getCategoryPath() == null
                                ? "" : category.getCategoryPath()));
                if (type != null) {
                    typeByCategory.put(category.getCategoryId(), type);
                }
            }
        }
        Map<Long, String> result = new HashMap<>();
        for (Map.Entry<Long, Long> entry : categoryByMaterial.entrySet()) {
            String type = typeByCategory.get(entry.getValue());
            if (type != null) {
                result.put(entry.getKey(), type);
            }
        }
        return result;
    }

    /** 半成品身份：SEMI 分类，或存在 MATERIAL 产出的制造 BOM，或 BOM 自制行（make）。 */
    private static boolean isSemiLine(RequirementLineVO line, String materialType) {
        return "S".equals(materialType)
                || Boolean.TRUE.equals(line.getMaterialProductionAdapterApplied())
                || Boolean.TRUE.equals(line.getMake());
    }

    private static Map<String, Object> materialRow(RequirementLineVO line, SalesOrderProduct product) {
        BigDecimal demand = nullToZero(line.getLossAppliedQtyApprox());
        BigDecimal available = nullToZero(line.getAvailableForDemand());
        BigDecimal gap = nullToZero(line.getGapQtyApprox());
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("productId", product.getProductId());
        row.put("productCode", product.getProductCode());
        row.put("materialId", line.getMaterialId());
        row.put("materialCode", line.getMaterialCode());
        row.put("materialName", line.getMaterialName());
        row.put("demand", demand);
        row.put("unit", line.getStockUnit());
        row.put("available", available);
        row.put("inTransit", nullToZero(line.getPurchaseSupply()));
        row.put("productionSupply", nullToZero(line.getProductionSupply()));
        row.put("purchaseSupply", nullToZero(line.getPurchaseSupply()));
        row.put("allocatedStock", nullToZero(line.getAllocatedStock()));
        row.put("allocatedProduction", nullToZero(line.getAllocatedProduction()));
        row.put("allocatedPurchase", nullToZero(line.getAllocatedPurchase()));
        row.put("actualGap", gap);
        row.put("status", gap.signum() > 0 ? "shortage"
                : (available.compareTo(demand) < 0 ? "covered" : "ok"));
        return row;
    }

    private static Map<String, Object> semiRow(RequirementLineVO line, SalesOrderProduct product,
                                                String materialType) {
        BigDecimal gap = nullToZero(line.getGapQtyApprox());
        BigDecimal makeGap = nullToZero(line.getMakeGapQtyApprox());
        BigDecimal purchaseGap = nullToZero(line.getPurchaseGapQtyApprox());
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("productId", product.getProductId());
        row.put("productCode", product.getProductCode());
        row.put("productName", product.getProductName());
        row.put("materialId", line.getMaterialId());
        row.put("materialCode", line.getMaterialCode());
        row.put("materialName", line.getMaterialName());
        row.put("unit", line.getStockUnit());
        row.put("demandQty", nullToZero(line.getLossAppliedQtyApprox()));
        row.put("stockAvailable", nullToZero(line.getAvailableForDemand()));
        row.put("stockReserved", nullToZero(line.getStockReserved()));
        row.put("productionSupply", nullToZero(line.getProductionSupply()));
        row.put("purchaseSupply", nullToZero(line.getPurchaseSupply()));
        row.put("plannedPurchaseSupply", nullToZero(line.getPlannedPurchaseSupply()));
        row.put("allocatedStock", nullToZero(line.getAllocatedStock()));
        row.put("allocatedProduction", nullToZero(line.getAllocatedProduction()));
        row.put("allocatedPurchase", nullToZero(line.getAllocatedPurchase()));
        row.put("gapQty", gap);
        row.put("makeGapQty", makeGap);
        row.put("purchaseGapQty", purchaseGap);
        row.put("needProduce", makeGap.signum() > 0);
        row.put("needPurchase", purchaseGap.signum() > 0);
        row.put("materialProduction", Boolean.TRUE.equals(line.getMaterialProductionAdapterApplied()));
        row.put("materialType", materialType);
        return row;
    }

    private static String semiShortageText(RequirementLineVO line) {
        String code = line.getMaterialCode() == null ? "物料#" + line.getMaterialId() : line.getMaterialCode();
        String unit = line.getStockUnit() == null ? "" : line.getStockUnit();
        return code + "（缺口 " + nullToZero(line.getGapQtyApprox()).stripTrailingZeros().toPlainString()
                + unit + "）";
    }

    private static BigDecimal nullToZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private record PlanRequirementSnapshot(Map<String, Object> kitPreview, Map<String, Object> stockPreview,
                                            Map<String, Object> materialPreview, Map<String, Object> semiPreview,
                                            List<String> errors, List<String> needProduceProducts,
                                            List<String> shortageMaterials, List<String> shortageSemis,
                                            int shortageCount, int semiRowCount, int noBomCount) {}

    private record SubmitPrintResources(PlanCheckItemVO warning, boolean resourcesVerified,
                                        List<Map<String, Object>> resourceChecks, List<String> resourceWarnings,
                                        Map<String, Object> ink, Set<String> unverifiedCodes) {}

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PlanResourceDetailVO retryPlanCheck(Long salesOrderId) {
        SalesOrder order = salesOrderMapper.selectByIdForUpdate(salesOrderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        requireActivePlan(salesOrderId);
        Integer shortageCount = null;
        String error = null;
        try {
            List<Map<String, Object>> detail = inventoryAlertService.checkOrderShortageWithDetail(salesOrderId);
            shortageCount = detail == null ? 0 : detail.size();
        } catch (Exception e) {
            error = message(e);
            log.warn("订单{}重试本单齐套检查失败（计划保留）: {}", salesOrderId, error);
        }
        productionOrderService.recordPlanKitCheck(salesOrderId, shortageCount, error);
        return getPlanResourceDetail(salesOrderId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PlanResourceDetailVO retryPlanResources(Long salesOrderId) {
        SalesOrder order = salesOrderMapper.selectByIdForUpdate(salesOrderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        requireActivePlan(salesOrderId);
        attemptReserveResources(salesOrderId);
        return getPlanResourceDetail(salesOrderId);
    }

    private void requireActivePlan(Long salesOrderId) {
        if (productionOrderService.countActivePlanBySalesOrderId(salesOrderId) <= 0) {
            throw new BusinessException("该订单没有未关闭的生产计划");
        }
    }

    private PlanResourceAttemptResult attemptPlanResources(Long orderId) {
        Integer shortageCount = null;
        String kitError = null;
        try {
            List<Map<String, Object>> detail = inventoryAlertService.checkOrderShortageWithDetail(orderId);
            shortageCount = detail == null ? 0 : detail.size();
        } catch (Exception e) {
            kitError = message(e);
            log.warn("订单{}生成计划后本单齐套检查失败（计划保留，可重试）: {}", orderId, kitError);
        }
        productionOrderService.recordPlanKitCheck(orderId, shortageCount, kitError);
        ReserveAttemptResult reserve = attemptReserveResources(orderId);
        return new PlanResourceAttemptResult(shortageCount, kitError,
                reserve.stockError(), reserve.materialError(),
                PlanResourceStatusResolver.kitStatus(shortageCount, kitError).getCode(),
                reserve.stockStatus(), reserve.materialStatus(), reserve.attemptTime());
    }

    private ReserveAttemptResult attemptReserveResources(Long orderId) {
        List<Map<String, Object>> stockRows = loadActiveStock(orderId);
        String stockError = null;
        if (stockRows.isEmpty()) {
            try {
                orderStockReserveService.reserveForOrder(orderId);
            } catch (Exception e) {
                stockError = message(e);
                log.warn("订单{}生成计划后成品预留失败（计划保留，可重试）: {}", orderId, stockError);
            }
        }
        List<Map<String, Object>> materialRows = loadActiveMaterial(orderId);
        String materialError = null;
        if (materialRows.isEmpty()) {
            try {
                orderMaterialReserveService.confirmReserve(orderId);
            } catch (Exception e) {
                materialError = message(e);
                log.warn("订单{}生成计划后原料占用失败（计划保留，可重试）: {}", orderId, materialError);
            }
        }
        productionOrderService.recordPlanResourceAttempt(orderId, stockError, materialError);
        stockRows = loadActiveStock(orderId);
        materialRows = loadActiveMaterial(orderId);
        LocalDateTime attemptTime = LocalDateTime.now();
        return new ReserveAttemptResult(stockError, materialError,
                PlanResourceStatusResolver.stockStatus(stockRows, stockError).getCode(),
                PlanResourceStatusResolver.materialStatus(materialRows, materialError).getCode(),
                attemptTime);
    }

    private List<Map<String, Object>> loadActiveStock(Long salesOrderId) {
        if (planResourceQuery == null) {
            return List.of();
        }
        Map<Long, List<Map<String, Object>>> rows = planResourceQuery.activeStockReserves(List.of(salesOrderId));
        return rows == null ? List.of() : rows.getOrDefault(salesOrderId, List.of());
    }

    private List<Map<String, Object>> loadActiveMaterial(Long salesOrderId) {
        if (planResourceQuery == null) {
            return List.of();
        }
        Map<Long, List<Map<String, Object>>> rows = planResourceQuery.activeMaterialReserves(List.of(salesOrderId));
        return rows == null ? List.of() : rows.getOrDefault(salesOrderId, List.of());
    }

    @Override
    @Transactional(readOnly = true)
    public PlanResourceDetailVO getPlanResourceDetail(Long salesOrderId) {
        SalesOrder order = salesOrderMapper.selectById(salesOrderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        ProductionOrderQueryDTO query = new ProductionOrderQueryDTO();
        query.setSalesOrderId(salesOrderId);
        query.setOrderType("PLAN");
        List<ProductionOrderVO> plans = productionOrderService.queryOrderList(query);
        ProductionOrderVO plan = plans == null || plans.isEmpty() ? null : plans.get(0);
        List<Map<String, Object>> stockRows = loadActiveStock(salesOrderId);
        List<Map<String, Object>> materialRows = loadActiveMaterial(salesOrderId);

        PlanResourceDetailVO detail = new PlanResourceDetailVO();
        detail.setSalesOrderId(salesOrderId);
        detail.setSalesOrderNo(order.getOrderNo());
        detail.setStockReserveItems(stockRows);
        detail.setMaterialReserveItems(materialRows);
        if (plan != null) {
            detail.setKitShortageCount(plan.getKitShortageCount());
            detail.setKitCheckError(plan.getKitCheckError());
            detail.setStockReserveError(plan.getStockReserveError());
            detail.setMaterialReserveError(plan.getMaterialReserveError());
            detail.setResourceAttemptTime(plan.getResourceAttemptTime());
        }
        detail.setKitStatus(PlanResourceStatusResolver.kitStatus(detail.getKitShortageCount(), detail.getKitCheckError()).getCode());
        detail.setStockReserveStatus(PlanResourceStatusResolver.stockStatus(stockRows, detail.getStockReserveError()).getCode());
        detail.setMaterialReserveStatus(PlanResourceStatusResolver.materialStatus(materialRows, detail.getMaterialReserveError()).getCode());
        try {
            detail.setShortagePreview(inventoryAlertService.previewOrderShortage(salesOrderId));
        } catch (Exception e) {
            log.warn("订单{}读取资源明细时齐套预览失败: {}", salesOrderId, message(e));
        }
        return detail;
    }

    private static String message(Throwable error) {
        if (error == null) {
            return "未知错误";
        }
        String value = error.getMessage();
        if (value == null || value.isBlank()) {
            value = error.getClass().getSimpleName();
        }
        return value.length() > 500 ? value.substring(0, 500) : value;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapOf(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOfMaps(Object value) {
        if (value instanceof List<?> rows) {
            List<Map<String, Object>> result = new ArrayList<>();
            for (Object row : rows) {
                if (row instanceof Map<?, ?> map) {
                    result.add((Map<String, Object>) map);
                }
            }
            return result;
        }
        return List.of();
    }

    private static int intOf(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value != null) {
            try {
                return Integer.parseInt(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    private static BigDecimal toDecimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value != null) {
            try {
                return new BigDecimal(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                return BigDecimal.ZERO;
            }
        }
        return BigDecimal.ZERO;
    }

    private record PlanResourceAttemptResult(Integer kitShortageCount, String kitError, String stockError,
            String materialError, String kitStatus, String stockStatus, String materialStatus,
            LocalDateTime attemptTime) {}

    private record ReserveAttemptResult(String stockError, String materialError,
            String stockStatus, String materialStatus, LocalDateTime attemptTime) {}

    private record PlanResolution(ProductionPlanVersionCheckVO check,
                                  Map<Long, ProductWorkSpecVersion> latestByProduct,
                                  Map<Long, Integer> matchedConfirmationImages) {}

    private PlanResolution resolvePlanVersions(Long orderId, List<SalesOrderProduct> products) {
        List<Map<String, Object>> confirmedVersions = customerReceiptQuery.confirmedSpecVersions(orderId);
        List<ProductionPlanVersionCheckVO.Issue> issues = new ArrayList<>();
        Map<Long, ProductWorkSpecVersion> latestByProduct = new HashMap<>();
        Map<Long, Integer> matchedConfirmationImages = new HashMap<>();
        for (SalesOrderProduct product : products) {
            if (product.getProductId() == null) {
                log.warn("订单{}产品{}无productId（样品单），跳过作业规范检查", orderId, product.getProductCode());
                continue;
            }
            ProductWorkSpecVersion latest = workSpecBindingService.latestPublished(product.getProductId());
            String label = "产品[" + product.getProductCode() + "] " + product.getProductName();
            if (latest == null) {
                String message = workSpecBindingService.hasVersions(product.getProductId())
                        ? label + " 作业规范已制定但未发布，请先发布版本"
                        : label + " 尚未制定作业规范，请先在产品作业规范页制定并发布";
                issues.add(issue("NO_PUBLISHED", product, null, null, null, message));
                continue;
            }
            latestByProduct.put(product.getProductId(), latest);
            ProductWorkSpecVersion unpublished = workSpecBindingService.newerUnpublished(product.getProductId(), latest.getId());
            if (unpublished != null) {
                String message = label + " 存在更新的未发布规范版本 " + unpublished.getVersionNo()
                        + "（" + statusLabel(unpublished.getStatus()) + "），按最新已发布版本 "
                        + latest.getVersionNo() + " 排产需确认";
                issues.add(issue("UNPUBLISHED_NEWER", product, latest, unpublished, null, message));
            }
            Map<String, Object> confirmed = findConfirmed(confirmedVersions, product);
            Long confirmedVersionId = confirmed == null ? null : numberOrNull(confirmed.get("versionId"));
            List<Map<String, Object>> signedImages = confirmationImageRows(confirmed);
            boolean imageConsistent = false;
            if (!signedImages.isEmpty() && confirmationImages != null) {
                imageConsistent = sameConfirmationImages(signedImages,
                        confirmationImages.imagesOfVersion(latest.getId()));
            }
            boolean consistent = imageConsistent
                    || (signedImages.isEmpty() && Objects.equals(latest.getId(), confirmedVersionId));
            if (consistent && imageConsistent) matchedConfirmationImages.put(product.getProductId(), signedImages.size());
            if (!consistent) {
                String confirmedVersionNo = confirmed == null ? null : textOrNull(confirmed.get("versionNo"));
                String message;
                if (!signedImages.isEmpty()) {
                    message = label + " 客户回签确认图与最新已发布版本 " + latest.getVersionNo() + " 不一致，需确认";
                } else {
                    message = confirmed == null
                            ? label + " 客户回签未记录确认时的规范版本，按最新已发布版本 "
                            + latest.getVersionNo() + " 排产需确认"
                            : label + " 客户回签确认版本 "
                            + (confirmedVersionNo == null ? ("#" + confirmedVersionId) : confirmedVersionNo)
                            + " 与最新已发布版本 " + latest.getVersionNo() + " 不一致，需确认";
                }
                issues.add(issue("CONFIRMED_VERSION_MISMATCH", product, latest, null, confirmed, message));
            }
        }
        boolean blocked = issues.stream().anyMatch(issue -> "NO_PUBLISHED".equals(issue.getKind()));
        boolean requiresConfirmation = issues.stream().anyMatch(issue -> !"NO_PUBLISHED".equals(issue.getKind()));
        ProductionPlanVersionCheckVO check = ProductionPlanVersionCheckVO.builder()
                .requiresConfirmation(requiresConfirmation)
                .blocked(blocked)
                .issues(issues)
                .build();
        return new PlanResolution(check, latestByProduct, matchedConfirmationImages);
    }

    private static List<Map<String, Object>> confirmationImageRows(Map<String, Object> confirmed) {
        if (confirmed == null) return List.of();
        Object value = confirmed.get("confirmationImages");
        if (!(value instanceof List<?> list)) return List.of();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Object entry : list)
            if (entry instanceof Map<?, ?> map) {
                Map<String, Object> row = new HashMap<>();
                map.forEach((key, item) -> row.put(String.valueOf(key), item));
                rows.add(row);
            }
        return rows;
    }

    private static boolean sameConfirmationImages(List<Map<String, Object>> signed,
                                                  List<com.jjx.sales.confirmation.OrderConfirmationImageService.FileView> published) {
        Set<String> left = new HashSet<>();
        for (Map<String, Object> image : signed) left.add(imageIdentity(numberOrNull(image.get("attachmentId")),
                textOrNull(image.get("sha256"))));
        Set<String> right = new HashSet<>();
        for (var image : published) right.add(imageIdentity(image.attachmentId(), image.sha256()));
        return left.equals(right);
    }

    private static String imageIdentity(Long attachmentId, String sha256) {
        return (attachmentId == null ? 0 : attachmentId) + ":" + (sha256 == null ? "" : sha256.toLowerCase());
    }

    private ProductionPlanVersionCheckVO.Issue issue(String kind, SalesOrderProduct product,
            ProductWorkSpecVersion latest, ProductWorkSpecVersion unpublished, Map<String, Object> confirmed,
            String message) {
        return ProductionPlanVersionCheckVO.Issue.builder()
                .kind(kind)
                .itemId(product.getId())
                .productId(product.getProductId())
                .productCode(product.getProductCode())
                .productName(product.getProductName())
                .latestVersionId(latest == null ? null : latest.getId())
                .latestVersionNo(latest == null ? null : latest.getVersionNo())
                .confirmedVersionId(confirmed == null ? null : numberOrNull(confirmed.get("versionId")))
                .confirmedVersionNo(confirmed == null ? null : textOrNull(confirmed.get("versionNo")))
                .unpublishedVersionId(unpublished == null ? null : unpublished.getId())
                .unpublishedVersionNo(unpublished == null ? null : unpublished.getVersionNo())
                .unpublishedStatus(unpublished == null ? null : unpublished.getStatus())
                .message(message)
                .build();
    }

    private static Map<String, Object> findConfirmed(List<Map<String, Object>> confirmed, SalesOrderProduct product) {
        for (Map<String, Object> row : confirmed) {
            if (product.getId() != null && product.getId().equals(numberOrNull(row.get("itemId")))) {
                return row;
            }
        }
        for (Map<String, Object> row : confirmed) {
            if (row.get("itemId") == null && product.getProductId() != null
                    && product.getProductId().equals(numberOrNull(row.get("productId")))) {
                return row;
            }
        }
        return null;
    }

    private static String statusLabel(String status) {
        if ("DRAFT".equals(status)) return "草稿";
        if ("PENDING".equals(status)) return "待审核";
        return status == null ? "" : status;
    }

    private static Long numberOrNull(Object value) {
        if (value instanceof Number number) return number.longValue();
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String textOrNull(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    private static String limitRemark(String remark) {
        return remark.length() <= 500 ? remark : remark.substring(0, 500);
    }

    @Override
    public ReviewStatusVO getReviewStatus(Long orderId) {
        SalesOrder order = salesOrderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }
        SalesOrderStatusEnum status = SalesOrderStatusEnum.getByValue(order.getOrderStatus());
        List<ReviewFlow> flows = reviewFlowService.listByBiz("sales_order", orderId);
        ReviewFlow latest = flows.isEmpty() ? null : flows.get(flows.size() - 1);
        return ReviewStatusVO.builder()
                .orderId(orderId)
                .orderNo(order.getOrderNo())
                .orderStatus(order.getOrderStatus())
                .orderStatusName(status.getLabel())
                .reviewerId(latest == null ? null : latest.getOperatorId())
                .reviewerName(latest == null ? null : latest.getOperatorName())
                .reviewEndTime(latest == null ? null : latest.getCreateTime())
                .reviewRemark(latest == null ? null : latest.getComment())
                .build();
    }

    @Override
    public List<ReviewHistoryVO> getReviewHistory(Long orderId) {
        return reviewFlowService.listByBiz("sales_order", orderId).stream()
                .map(f -> ReviewHistoryVO.builder()
                        .historyId(f.getFlowId())
                        .actionType(f.getActionCode())
                        .actionName(f.getActionName())
                        .operatorName(f.getOperatorName())
                        .operateTime(f.getCreateTime())
                        .remark(f.getComment())
                        .result(f.getToStatus())
                        .build())
                .toList();
    }




            /**
     * 创建待发货单并生成OQC；此步骤不改变订单状态、不扣库存。
     */
    @Override
    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void shipOrder(Long orderId, SalesDelivery delivery) {
        deliveryWorkflow.createSingle(orderId, delivery);
    }

    /**
     * 订单类事件统一发布（2026-09-21 dev-20260921-013）：
     * 改为手写 payload 并带信封字段 bizNo=订单号（此前 @Event 注解只能带内部编号 orderId，
     * 标题里只能显示「订单【2】」；order.confirmed 甚至没有 bizId/发送人）。
     */
    private void publishOrderEvent(String eventCode, Long orderId) {
        publishOrderEvent(eventCode, orderId, java.util.Map.of());
    }

    /**
     * 带附加 payload 的版本（2026-09-21 dev-20260921-039）：
     * order.delivering 需带 deliveryId/deliveryNo，库存桥接才能按「本次发货明细」出库（分批发货）。
     */
    private void publishOrderEvent(String eventCode, Long orderId, java.util.Map<String, Object> extra) {
        if (orderId == null) {
            return;
        }
        SalesOrder order = salesOrderMapper.selectById(orderId);
        java.util.Map<String, Object> payload = orderEventPayload(order, orderId);
        if (extra != null) {
            extra.forEach((k, v) -> {
                if (v != null) {
                    payload.put(k, v);
                }
            });
        }
        com.jjx.event.EventPublishSupport.fireAfterCommit(eventPublisher, eventCode, payload);
    }

    /** 订单事件载荷（审核通过事件异步落库也复用同一结构）。 */
    private java.util.Map<String, Object> orderEventPayload(SalesOrder order, Long orderId) {
        java.util.Map<String, Object> payload = com.jjx.event.EventPublishSupport.payload(
                "order", orderId, order == null ? null : order.getOrderNo());
        if (order != null) {
            payload.put("customerName", order.getCustomerName());
            payload.put("orderStatus", order.getOrderStatus());
        }
        // 库存桥接（InventoryEventBridge.onSalesDelivery）按 salesOrderId 取订单；
        // 手写 payload 改造（dev-20260921-013）后曾漏掉该键 → 销售发货联动走兜底路径，建不出明细行。
        payload.put("salesOrderId", orderId);
        if (order != null && order.getOrderNo() != null) {
            payload.put("orderNo", order.getOrderNo());
        }
        return payload;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void completeOrder(Long orderId) {
        // 1. 查询订单
        SalesOrder order = salesOrderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在");
        }

        // 2. 校验状态流转（仅已发货可完成）
        SalesOrderStatusEnum currentStatus = SalesOrderStatusEnum.getByValue(order.getOrderStatus());
        if (!currentStatus.canTransitionTo(SalesOrderStatusEnum.COMPLETED)) {
            throw new BusinessException("订单当前状态[" + currentStatus.getLabel() + "]不能直接完成，仅已发货订单可完成");
        }

        // 3. 更新状态
        int result = salesOrderMapper.updateStatusWithCheck(
                orderId, SalesOrderStatusEnum.COMPLETED.getValue(), currentStatus.getValue()
        );
        if (result == 0) {
            throw new BusinessException("订单状态已被修改，请刷新后重试");
        }


        log.info("订单{}完成，操作人：{}", orderId, SecurityUtils.getUsername());
    }

}
