package com.jjx.production.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringBomItem;
import com.jjx.inventory.domain.InventoryOutboundOrder;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.enums.OutboundTypeEnum;
import com.jjx.inventory.mapper.InventoryOutboundOrderMapper;
import com.jjx.product.mapper.EngineeringBomItemMapper;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.production.service.ProductionBomResolver;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.system.annotation.Event;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static com.jjx.production.enums.ProductionStartSkipStatusEnum.*;

import java.time.LocalDateTime;
import java.util.*;
import com.jjx.production.domain.dto.ProductionStartDTO;
import com.jjx.production.domain.vo.ProductionStartPreviewVO;
import com.jjx.production.domain.vo.ProductionStartPreviewVO.Check;
import com.jjx.production.query.ProductionStartRecordStore;
import com.jjx.production.printing.kit.PrintKitGuard;
import com.jjx.production.service.ProductionStartInkGate;

/**
 * 工单开工阶段一事务。
 *
 * <p>独立 Bean 用于确保调用经过 Spring 事务代理；若放回
 * {@link ProductionOrderServiceImpl} 并自调用，{@code @Transactional} 不会生效。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProductionOrderStartTransactionService {

    private final ProductionOrderMapper productionOrderMapper;
    private final com.jjx.product.service.WorkSpecBindingService workSpecBindingService;
    private final OrderMapper salesOrderMapper;
    private final com.jjx.sales.confirmation.CustomerReceiptQuery customerReceiptQuery;
    /** 印刷资源：网版/刀模未通过须先走跳过审核；油墨需求有效处理见 inkGate 硬条件；菲林/样式仍只提醒。用 ObjectProvider 取，避免构造期循环依赖。 */
    private final org.springframework.beans.factory.ObjectProvider<com.jjx.production.printing.kit.PrintKitGuard> printKitGuard;
    /** 2026-09-21（dev-20260921-013）：生产事件改手写 payload（带工单号）。 */
    private final com.jjx.event.EventPublisher eventPublisher;
    private final ProductionStartRecordStore startRecords;
    private final com.jjx.product.mapper.ProductWorkSpecVersionMapper versions;
    private final com.jjx.production.mapper.ProductionStartSkipMapper startSkipMapper;
    private final ProductionBomResolver productionBomResolver;
    private final EngineeringBomItemMapper bomItems;
    private final InventoryOutboundOrderMapper outboundOrders;
    /** 011：油墨需求有效处理硬条件；无油墨需求不适用，不自动创建需求/预占/调墨。 */
    private final ProductionStartInkGate inkGate;

    private static final String PICK_SOURCE_WORK_ORDER = "work_order";
    private static final String PICK_CONDITION_CODE = "PRODUCTION_PICK";
    /** 无效终态：已驳回、已取消、已关闭（作废）的领料单不算已生成。 */
    private static final Set<Integer> INVALID_PICK_STATUSES = Set.of(
            InventoryOrderStatusEnum.REJECTED.getValue(),
            InventoryOrderStatusEnum.CANCELLED.getValue(),
            InventoryOrderStatusEnum.CLOSED.getValue());

    /**
     * 提交工单及销售订单状态。返回 false 表示工单已经处于进行中，属于幂等成功。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public boolean startOrder(Long orderId) { return startOrder(orderId, ProductionStartDTO.empty()); }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public boolean startOrder(Long orderId, ProductionStartDTO command) {
        return startOrderInternal(orderId, command);
    }

    /** 审核通过后在同一事务内自动开工：加入审核事务，开工失败连同审核记录一起回滚。 */
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public boolean startOrderInCurrentTransaction(Long orderId, ProductionStartDTO command) {
        return startOrderInternal(orderId, command);
    }

    private boolean startOrderInternal(Long orderId, ProductionStartDTO command) {
        if (command == null) command = ProductionStartDTO.empty();
        ProductionOrder order = productionOrderMapper.selectForUpdate(orderId);
        if (order == null) {
            throw new BusinessException("生产工单不存在: " + orderId);
        }

        if (ProductionOrderStatusEnum.IN_PROGRESS.getValue().equals(order.getOrderStatus())) {
            log.info("生产工单已处于进行中，按幂等成功处理, ID: {}", orderId);
            return false;
        }
        requireStatus(order);

        // 禁止绕过销售订单客户回签门禁直接开工；独立工单不受销售订单规则影响。
        SalesOrder salesOrder = null;
        if (order.getSalesOrderId() != null) {
            salesOrder = salesOrderMapper.selectByIdForUpdate(order.getSalesOrderId());
            requireReceipt(order, salesOrder);
        }

        workSpecBindingService.requirePublished(order.getProductId(), order.getWorkSpecVersionId());
        // 已生成有效领料单是硬条件，网版/刀模跳过审核不能绕过；无物料需求时不适用。
        requireProductionPick(order);
        // 油墨需求有效处理同为硬条件，跳过审核不能绕过；无油墨需求不适用。
        inkGate.requireEffective(orderId);
        var activeSkips = startSkipMapper.activeForUpdate(orderId);
        if (activeSkips.stream().anyMatch(item -> PENDING.matches(item.getStatus())))
            throw new BusinessException("开工跳过申请待审核，请等待全部审核通过后自动开工");
        // 网版/刀模未通过必须先有已通过的跳过审核；油墨需求已在上方硬校验；菲林/样式仍只提醒。
        var skipGuard = printKitGuard.getIfAvailable();
        if (skipGuard != null) {
            for (var failed : skipGuard.failedForStart(orderId)) {
                if (activeSkips.stream().noneMatch(item -> failed.code().equals(item.getCheckCode())
                        && APPROVED.matches(item.getStatus())))
                    throw new BusinessException(failed.label() + "未通过，需申请跳过并审核通过后才能开工："
                            + failed.message());
            }
        }
        // 菲林/样式等其余资源仍只提醒并记录日志。网版/刀模跳过审核与油墨需求有效处理已在上方硬校验。
        var kitGuard = printKitGuard.getIfAvailable();
        if (kitGuard != null) {
            var resourceWarnings = kitGuard.warningsForStart(orderId);
            if (resourceWarnings != null && !resourceWarnings.isEmpty()) {
                log.warn("生产工单{}开工资源提醒（不阻断）: {}", orderId, String.join("；", resourceWarnings));
            }
        }
        order.setOrderStatus(ProductionOrderStatusEnum.IN_PROGRESS.getValue());
        order.setActualStartTime(LocalDateTime.now());
        if (productionOrderMapper.updateById(order) <= 0) {
            throw new BusinessException("启动生产工单失败");
        }

        // 状态联动：客户已确认 → 生产中；同一事务失败即回滚工单开工。
        updateSalesOrderStatus(order, orderId, salesOrder);
        startRecords.save(order, command);
        startSkipMapper.consumeApproved(orderId, order.getActualStartTime());
        log.info("生产工单开工状态事务提交就绪, ID: {}", orderId);
        // 2026-09-21（dev-20260921-013）：开工事件改手写 payload，bizNo=生产工单号
        // 注意：必须写在 return 之前，否则是 unreachable statement（2026-09-21 dev-20260921-023 修复）
        java.util.Map<String, Object> startPayload = com.jjx.event.EventPublishSupport.payload(
                "production", order.getOrderId(), order.getOrderNo());
        startPayload.put("orderNo", order.getOrderNo());
        startPayload.put("salesOrderNo", order.getSalesOrderNo());
        com.jjx.event.EventPublishSupport.fireAfterCommit(eventPublisher, "production.started", startPayload);
        return true;
    }

    /** 预检不锁定/预占/改状态；确认时仍重新执行下面相同的校验。 */
    @Transactional(readOnly = true)
    public ProductionStartPreviewVO preview(Long orderId) {
        ProductionOrder order = productionOrderMapper.selectById(orderId);
        if (order == null) throw new BusinessException("生产工单不存在: " + orderId);
        List<Check> checks = new ArrayList<>();
        inspect(checks, "ORDER_STATUS", "工单状态", () -> requireStatus(order));
        inspect(checks, "CUSTOMER_RECEIPT", order.getSalesOrderId() == null ? "独立工单" : "客户回签", () -> {
            if (order.getSalesOrderId() != null) requireReceipt(order, salesOrderMapper.selectById(order.getSalesOrderId()));
        });
        inspect(checks, "WORK_SPEC", "已发布的作业规范", () -> workSpecBindingService.requirePublished(order.getProductId(), order.getWorkSpecVersionId()));
        inspect(checks, PICK_CONDITION_CODE, "已生成领料单", () -> requireProductionPick(order));
        inspect(checks, ProductionStartInkGate.CONDITION_CODE, ProductionStartInkGate.CONDITION_LABEL,
                () -> inkGate.requireEffective(orderId));
        List<String> warnings = new ArrayList<>();
        var guard = printKitGuard.getIfAvailable();
        if (guard != null) {
            try { var values = guard.warningsForStart(orderId); if (values != null) warnings.addAll(values); }
            catch (RuntimeException error) { warnings.add("工程资源暂未核验，请另行核实；此项不阻断开工"); }
            List<PrintKitGuard.StartSkipCheck> failures = java.util.Optional
                    .ofNullable(guard.failedForStart(orderId)).orElse(List.of());
            // 网版/刀模已在条件行展示，不再重复放在“不阻断”的准备提醒里。
            if (failures.stream().anyMatch(item -> "SCREEN".equals(item.code())))
                warnings.removeIf(ProductionOrderStartTransactionService::screenWarning);
            if (failures.stream().anyMatch(item -> "DIE".equals(item.code())))
                warnings.removeIf(item -> item.startsWith("刀模 "));
            inspect(checks, "SCREEN", "网版", () -> {
                var failure = failures.stream().filter(item -> "SCREEN".equals(item.code())).findFirst().orElse(null);
                if (failure != null) throw new BusinessException(failure.message());
            });
            inspect(checks, "DIE", "刀模", () -> {
                var failure = failures.stream().filter(item -> "DIE".equals(item.code())).findFirst().orElse(null);
                if (failure != null) throw new BusinessException(failure.message());
            });
        } else {
            inspect(checks, "SCREEN", "网版", () -> {});
            inspect(checks, "DIE", "刀模", () -> {});
        }
        if (startSkipMapper.listByOrder(orderId).stream().anyMatch(item -> item.getConsumedTime() == null
                && PENDING.matches(item.getStatus())))
            checks.add(new Check("SKIP_REVIEW", "跳过审核", false, "跳过申请待审核，全部审核通过后自动开工"));
        var version = order.getWorkSpecVersionId() == null ? null : versions.selectById(order.getWorkSpecVersionId());
        return new ProductionStartPreviewVO(order, version == null ? null : version.getVersionNo(), checks, warnings);
    }
    /**
     * 已生成领料单硬条件：工单存在可领料BOM物料时，必须有生产领料单且未处于取消/驳回/关闭等无效终态。
     * 允许部分领料/部分发料，不要求领料完成；无 BOM 物料或不需领料时视为不适用。
     * 不自动创建领料单，也不允许通过网版/刀模跳过审核绕过。
     */
    private void requireProductionPick(ProductionOrder order) {
        if (!hasProductionPickDemand(order)) return;
        List<InventoryOutboundOrder> picks = outboundOrders.selectList(new LambdaQueryWrapper<InventoryOutboundOrder>()
                .eq(InventoryOutboundOrder::getSourceType, PICK_SOURCE_WORK_ORDER)
                .eq(InventoryOutboundOrder::getSourceId, order.getOrderId())
                .eq(InventoryOutboundOrder::getOutboundType, OutboundTypeEnum.PRODUCTION.getCode()));
        boolean generated = picks != null && picks.stream().anyMatch(item -> item.getOrderStatus() != null
                && !INVALID_PICK_STATUSES.contains(item.getOrderStatus()));
        if (!generated) {
            throw new BusinessException("尚未生成有效的生产领料单，请先生成领料单后再开工");
        }
    }

    /** 按工单绑定BOM判断是否存在需领料物料；无BOM、无明细或无 buy/make 物料时无领料需求。 */
    private boolean hasProductionPickDemand(ProductionOrder order) {
        EngineeringBom bom = productionBomResolver.resolve(order);
        if (bom == null) return false;
        List<EngineeringBomItem> items = bomItems.selectList(new LambdaQueryWrapper<EngineeringBomItem>()
                .eq(EngineeringBomItem::getBomId, bom.getBomId()));
        return items != null && items.stream().anyMatch(item -> item.getMaterialId() != null
                && ("buy".equals(item.getSourceType()) || "make".equals(item.getSourceType())));
    }

    private void inspect(List<Check> checks, String code, String label, Runnable validation) {
        try { validation.run(); checks.add(new Check(code, label, true, "通过")); }
        catch (BusinessException error) { checks.add(new Check(code, label, false, error.getMessage())); }
    }
    private void requireStatus(ProductionOrder order) {
        if (!canStartOrder(order)) throw new BusinessException("工单状态不允许启动，请刷新列表");
    }
    private void requireReceipt(ProductionOrder order, SalesOrder salesOrder) {
        if (salesOrder == null || !customerReceiptQuery.existsForOrder(order.getSalesOrderId())
                || !(SalesOrderStatusEnum.CONFIRMED.getValue().equals(salesOrder.getOrderStatus())
                || SalesOrderStatusEnum.IN_PRODUCTION.getValue().equals(salesOrder.getOrderStatus())))
            throw new BusinessException("销售订单完成客户回签后才能开工");
    }

    private void updateSalesOrderStatus(ProductionOrder order, Long orderId, SalesOrder salesOrder) {
        if (salesOrder == null || SalesOrderStatusEnum.IN_PRODUCTION.getValue().equals(salesOrder.getOrderStatus())) return;
        int updated = salesOrderMapper.updateStatusWithCheck(order.getSalesOrderId(),
                SalesOrderStatusEnum.IN_PRODUCTION.getValue(), SalesOrderStatusEnum.CONFIRMED.getValue());
        if (updated != 1) throw new BusinessException("销售订单状态已变化，工单开工已回滚");
        log.info("工单{}启动，销售订单{} {}→{}", orderId, order.getSalesOrderNo(),
                SalesOrderStatusEnum.CONFIRMED.getLabel(), SalesOrderStatusEnum.IN_PRODUCTION.getLabel());
    }

    private static boolean screenWarning(String warning) {
        return warning.startsWith("规范仍绑定已退役印刷版本")
                || warning.startsWith("新模型规范印刷快照未核验")
                || warning.startsWith("印刷资料不齐（样式口径）")
                || warning.startsWith("印刷资源预检失败")
                || warning.startsWith("工程资源暂未核验");
    }

    private static boolean canStartOrder(ProductionOrder order) {
        Integer status = order.getOrderStatus();
        return ProductionOrderStatusEnum.APPROVED.getValue().equals(status)
                || ProductionOrderStatusEnum.PLANNED.getValue().equals(status);
    }
}
