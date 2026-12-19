package com.jjx.production.service.impl;

import com.jjx.event.EventPublisher;
import com.jjx.production.domain.dto.ConvertPlanToWorkOrdersDTO;
import com.jjx.production.domain.entity.ProductionOperationExecution;
import java.util.Map;
import com.jjx.production.mapper.ProductionOperationExecutionMapper;
import com.jjx.product.mapper.EngineeringRoutingItemMapper;
import com.jjx.engineering.domain.entity.EngineeringRoutingItem;
import java.util.ArrayList;
import java.util.Map;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.jjx.common.core.result.Result;
import com.jjx.common.exception.BusinessException;
import com.jjx.production.domain.converter.ProductionOrderConverter;
import com.jjx.production.domain.dto.ProductionOrderCreateDTO;
import com.jjx.production.domain.dto.ProductionOrderQueryDTO;
import com.jjx.production.domain.dto.ProductionOrderUpdateDTO;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.inventory.domain.InventoryOutboundOrder;
import com.jjx.production.domain.vo.OrderStatisticsVO;
import com.jjx.production.domain.vo.ProductionOrderVO;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.production.enums.ProductionTaskStatus;
import com.jjx.production.enums.QualityInspectionResultEnum;
import com.jjx.production.enums.QualityInspectionTypeEnum;
import com.jjx.production.enums.WorkReportStatusEnum;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.production.service.ProductionOrderService;
import com.jjx.production.service.PlanResourceStatusResolver;
import com.jjx.system.annotation.Event;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.HashMap;

/**
 * 生产工单服务实现类
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProductionOrderServiceImpl extends ServiceImpl<ProductionOrderMapper, ProductionOrder>
        implements ProductionOrderService {

    private final ManufacturingRequirementAllocationService manufacturingAllocations;
    private final ProductionOrderMapper productionOrderMapper;
    private final com.jjx.product.service.WorkSpecBindingService workSpecBindingService;
    private final ProductionOrderConverter productionOrderConverter;
    private final com.jjx.production.service.ProductionBomResolver productionBomResolver;
    private final com.jjx.production.query.ProductionPlanResourceQuery planResourceQuery;
    /** 计划转工单成品/半成品/物料提醒（dev-20261217-021），只读试算不预占。 */
    private final com.jjx.production.service.ManufacturingRequirementService manufacturingRequirementService;
    /** 计划/开工印刷资源提醒（dev-20261217-021），只提醒不阻断。 */
    private final com.jjx.production.printing.kit.PrintKitService printKitService;
    @org.springframework.beans.factory.annotation.Autowired
    private com.jjx.production.query.ProductionPlanInkReadModel planInkReadModel;

    private final ProductionOperationExecutionMapper productionOperationExecutionMapper;
    private final EngineeringRoutingItemMapper productRoutingItemMapper;
    private final EventPublisher eventPublisher;
    private org.springframework.context.ApplicationEventPublisher inkDemandEvents;
    @org.springframework.beans.factory.annotation.Autowired
    public void setInkDemandEvents(org.springframework.context.ApplicationEventPublisher publisher){this.inkDemandEvents=publisher;}
    private void notifyInkDemandCancelled(Long orderId){
        if(inkDemandEvents!=null)inkDemandEvents.publishEvent(new com.jjx.engineering.printing.ink.InkDemandEvents.OrderCancelled(orderId));
    }
    private final com.jjx.inventory.service.InventoryInboundService inventoryInboundService;
    private final com.jjx.inventory.service.InventoryOutboundService inventoryOutboundService;
    private final com.jjx.inventory.service.OrderStockReserveService orderStockReserveService;
    private final com.jjx.inventory.service.OrderMaterialReserveService orderMaterialReserveService;
    private final com.jjx.sales.mapper.OrderMapper salesOrderMapper;
    private final com.jjx.sales.confirmation.CustomerReceiptQuery customerReceiptQuery;
    private final com.jjx.production.service.ProductionTaskService productionTaskService;
    private final ProductionOrderStartTransactionService productionOrderStartTransactionService;
    /** 完工口径（新质检模型）：有效 FQC 检验批汇总 —— dev-20260918-014 */
    private final com.jjx.quality.service.QualityLotService qualityLotService;
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    /** 2026-09-23 dev-20260923-029（单号第 5 批 A 方案）：工单号两套合一，统一走号段。 */
    private final com.jjx.framework.common.RedisSequenceService redisSequenceService;

    /**
     * 完工是否要求成品入库已过账（dev-20260918-024 预留，默认关闭）。
     * 2026-09-18 用户口径：工单完工 = 生产完成 + 成品检验通过；入库暂不设门槛。置 true 即启用。
     */
    private static final boolean REQUIRE_INBOUND_BEFORE_COMPLETE = false;
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createOrder(ProductionOrderCreateDTO createDTO) {
        log.info("创建生产工单: {}", createDTO);

        // 验证工单编码是否已存在
        if (checkOrderCodeExists(createDTO.getOrderNo())) {
            throw new BusinessException("工单编码已存在: " + createDTO.getOrderNo());
        }

        // 验证数据
        validateOrderData(createDTO);

        // 转换为实体
        ProductionOrder order = productionOrderConverter.toEntity(createDTO);
        // 2026-08-11 规范化：orderType 统一大写（PLAN/WORK_ORDER），避免与前端小写混存
        if (order.getOrderType() != null) {
            order.setOrderType(order.getOrderType().toUpperCase());
        }
        // 链路追踪（DEV-568）：无上游 traceId 则生成 UUID
        if (order.getTraceId() == null || order.getTraceId().isEmpty()) {
            order.setTraceId(java.util.UUID.randomUUID().toString().replace("-", ""));
        }
        order.setOrderStatus(ProductionOrderStatusEnum.DRAFT.getValue());
        // 产出身份（dev-20261111-008）：缺省按产品产出，历史行为不变；MATERIAL 必须给产出对象。
        if (order.getOutputType() == null || order.getOutputType().isBlank()) {
            order.setOutputType("PRODUCT");
        }
        order.setOutputType(order.getOutputType().trim().toUpperCase());
        if (order.getOutputId() == null) {
            order.setOutputId(order.getProductId());
        }
        if (!"PRODUCT".equals(order.getOutputType()) && !"MATERIAL".equals(order.getOutputType())) {
            throw new BusinessException("产出身份只能是 PRODUCT 或 MATERIAL：" + order.getOutputType());
        }
        if (order.getOutputId() == null) {
            throw new BusinessException("产出对象不能为空");
        }
        if (order.getWorkSpecVersionId() != null) {
            workSpecBindingService.requirePublished(order.getProductId(), order.getWorkSpecVersionId());
        }
        // 保存到数据库
        boolean success = save(order);
        if (!success) {
            throw new BusinessException("创建生产工单失败");
        }

        log.info("生产工单创建成功, ID: {}", order.getOrderId());
        return order.getOrderId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateOrder(ProductionOrderUpdateDTO updateDTO) {
        log.info("更新生产工单: {}", updateDTO);

        // 检查工单是否存在
        ProductionOrder order = productionOrderMapper.selectForUpdate(updateDTO.getOrderId());
        if (order == null) {
            throw new BusinessException("生产工单不存在: " + updateDTO.getOrderId());
        }

        if ((updateDTO.getPlannedQuantity()!=null && (order.getPlannedQuantity()==null || updateDTO.getPlannedQuantity().compareTo(order.getPlannedQuantity())!=0))
                || (updateDTO.getPlanEndDate()!=null && !java.util.Objects.equals(updateDTO.getPlanEndDate(),order.getPlanEndDate()))
                || (updateDTO.getProductUnit()!=null && !java.util.Objects.equals(updateDTO.getProductUnit(),order.getProductUnit()))
                || (updateDTO.getProductId()!=null && !java.util.Objects.equals(updateDTO.getProductId(),order.getProductId()))
                || (updateDTO.getSalesOrderId()!=null && !java.util.Objects.equals(updateDTO.getSalesOrderId(),order.getSalesOrderId()))) {
            manufacturingAllocations.assertSourceEditable(com.jjx.production.enums.ManufacturingRequirementEnums.SupplyType.PRODUCTION, order.getOrderId());
        }
        ProductionOrder before = new ProductionOrder();
        org.springframework.beans.BeanUtils.copyProperties(order, before);
        updateEntityFromUpdateDTO(order, updateDTO);
        workSpecBindingService.prepareUpdate(before, order);

        // 更新到数据库
        boolean success = updateById(order);
        if (!success) {
            throw new BusinessException("更新生产工单失败");
        }

        log.info("生产工单更新成功, ID: {}", order.getOrderId());
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteOrder(Long orderId) {
        log.info("删除生产工单: {}", orderId);

        // 检查工单是否存在
        ProductionOrder order = getById(orderId);
        if (order == null) {
            throw new BusinessException("生产工单不存在: " + orderId);
        }

        // 检查工单状态，只有特定状态可以删除
        if (!canDeleteOrder(order)) {
            throw new BusinessException("工单状态不允许删除");
        }

        // 删除工单
        boolean success = removeById(orderId);
        if (!success) {
            throw new BusinessException("删除生产工单失败");
        }

        log.info("生产工单删除成功, ID: {}", orderId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean batchDeleteOrder(List<Long> orderIds) {
        log.info("批量删除生产工单: {}", orderIds);

        if (orderIds == null || orderIds.isEmpty()) {
            throw new BusinessException("工单ID列表不能为空");
        }

        // 检查所有工单是否存在且状态允许删除
        for (Long orderId : orderIds) {
            ProductionOrder order = getById(orderId);
            if (order == null) {
                throw new BusinessException("生产工单不存在: " + orderId);
            }
            if (!canDeleteOrder(order)) {
                throw new BusinessException("工单状态不允许删除: " + orderId);
            }
        }

        // 批量删除
        boolean success = removeByIds(orderIds);
        if (!success) {
            throw new BusinessException("批量删除生产工单失败");
        }

        log.info("批量删除生产工单成功, 数量: {}", orderIds.size());
        return true;
    }

    @Override
    public ProductionOrderVO getOrderById(Long orderId) {
        log.debug("根据ID获取生产工单详情: {}", orderId);

        ProductionOrder order = getById(orderId);
        if (order == null) {
            throw new BusinessException("生产工单不存在: " + orderId);
        }

        ProductionOrderVO vo = productionOrderConverter.toVO(order);
        applyAcceptedConcessionCompletion(vo);
        // WP-E-BUG-01：计划剩余可下达 = 动态计算（计划数量 - 有效子工单）
        if (order != null && "PLAN".equals(order.getOrderType())) {
            vo.setRemainingQuantity(planRemainingQuota(order));
        }
        return vo;
    }

    @Override
    public ProductionOrderVO getOrderByCode(String orderCode) {
        log.debug("根据编码获取生产工单详情: {}", orderCode);

        LambdaQueryWrapper<ProductionOrder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ProductionOrder::getOrderNo, orderCode);
        ProductionOrder order = getOne(wrapper);

        if (order == null) {
            throw new BusinessException("生产工单不存在: " + orderCode);
        }

        ProductionOrderVO vo = productionOrderConverter.toVO(order);
        applyAcceptedConcessionCompletion(vo);
        if (order != null && "PLAN".equals(order.getOrderType())) {
            vo.setRemainingQuantity(planRemainingQuota(order));
        }
        return vo;
    }

    @Override
    public List<ProductionOrderVO> queryOrderList(ProductionOrderQueryDTO queryDTO) {
        log.debug("查询生产工单列表: {}", queryDTO);

        LambdaQueryWrapper<ProductionOrder> wrapper = buildQueryWrapper(queryDTO);
        wrapper.orderByDesc(ProductionOrder::getCreateTime);

        List<ProductionOrder> orders = list(wrapper);
        List<ProductionOrderVO> vos = productionOrderConverter.toVOList(orders);
        applyAcceptedConcessionCompletion(vos);
        fillPlanRemainingQuota(vos);
        fillPlanResourceState(vos);
        return vos;
    }

    @Override
    public Page<ProductionOrderVO> queryOrderPage(ProductionOrderQueryDTO queryDTO) {
        log.debug("分页查询生产工单: {}", queryDTO);

        // 构建查询条件
        LambdaQueryWrapper<ProductionOrder> wrapper = buildQueryWrapper(queryDTO);

        // 设置排序
        if (StringUtils.isNotBlank(queryDTO.getOrderBy())) {
            if ("desc".equalsIgnoreCase(queryDTO.getOrderDirection())) {
                wrapper.orderByDesc(getOrderColumn(queryDTO.getOrderBy()));
            } else {
                wrapper.orderByAsc(getOrderColumn(queryDTO.getOrderBy()));
            }
        } else {
            wrapper.orderByDesc(ProductionOrder::getCreateTime);
        }

        // 分页查询
        Page<ProductionOrder> page = new Page<>(queryDTO.getPageNum(), queryDTO.getPageSize());
        Page<ProductionOrder> orderPage = page(page, wrapper);

        // 转换为VO分页
        Page<ProductionOrderVO> voPage = new Page<>(orderPage.getCurrent(), orderPage.getSize(), orderPage.getTotal());
        List<ProductionOrderVO> voList = productionOrderConverter.toVOList(orderPage.getRecords());
        applyAcceptedConcessionCompletion(voList);
        fillPlanRemainingQuota(voList);
        fillLatestMaterialOutbound(voList);
        fillPlanResourceState(voList);
        voPage.setRecords(voList);

        return voPage;
    }

    /**
     * 回填每个工单最近一张生产领料出库单；历史多张领料单请到出库管理打印。
     */
    private void fillLatestMaterialOutbound(List<ProductionOrderVO> vos) {
        List<Long> orderIds = vos.stream()
                .map(ProductionOrderVO::getOrderId)
                .filter(java.util.Objects::nonNull)
                .toList();
        if (orderIds.isEmpty()) {
            return;
        }

        List<InventoryOutboundOrder> outboundOrders = inventoryOutboundService.lambdaQuery()
                .select(InventoryOutboundOrder::getOutboundId,
                        InventoryOutboundOrder::getOutboundNo,
                        InventoryOutboundOrder::getSourceId)
                .eq(InventoryOutboundOrder::getSourceType, "work_order")
                .eq(InventoryOutboundOrder::getOutboundType, "production")
                .in(InventoryOutboundOrder::getSourceId, orderIds)
                .orderByDesc(InventoryOutboundOrder::getOutboundId)
                .list();

        Map<Long, InventoryOutboundOrder> latestByOrderId = new HashMap<>();
        outboundOrders.forEach(outbound ->
                latestByOrderId.putIfAbsent(outbound.getSourceId(), outbound));
        vos.forEach(vo -> {
            InventoryOutboundOrder outbound = latestByOrderId.get(vo.getOrderId());
            if (outbound != null) {
                vo.setMaterialOutboundId(outbound.getOutboundId());
                vo.setMaterialOutboundNo(outbound.getOutboundNo());
            }
        });
    }

    @Override
    public boolean startOrder(Long orderId) { return startOrder(orderId, com.jjx.production.domain.dto.ProductionStartDTO.empty()); }

    @Override
    public com.jjx.production.domain.vo.ProductionStartPreviewVO previewStart(Long orderId) {
        return productionOrderStartTransactionService.preview(orderId);
    }

    @Override
    public boolean startOrder(Long orderId, com.jjx.production.domain.dto.ProductionStartDTO command) {
        log.info("启动生产工单: {}", orderId);

        // 领料单由生产端手工生成，可按需分批或补料；开工不自动领料，也不修改领料状态。
        productionOrderStartTransactionService.startOrder(orderId, command);

        log.info("生产工单启动成功, ID: {}", orderId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean pauseOrder(Long orderId) {
        log.info("暂停生产工单: {}", orderId);

        ProductionOrder order = getById(orderId);
        if (order == null) {
            throw new BusinessException("生产工单不存在: " + orderId);
        }

        // 检查工单状态是否可以暂停
        if (!canPauseOrder(order)) {
            throw new BusinessException("工单状态不允许暂停");
        }

        // 更新状态为暂停
        order.setOrderStatus(ProductionOrderStatusEnum.PAUSED.getValue());

        boolean success = updateById(order);
        if (!success) {
            throw new BusinessException("暂停生产工单失败");
        }

        log.info("生产工单暂停成功, ID: {}", orderId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long retryInbound(Long orderId) {
        log.info("重试完工入库: {}", orderId);
        ProductionOrder order = getById(orderId);
        if (order == null) {
            throw new BusinessException("生产工单不存在: " + orderId);
        }
        // 056定稿：重试→成功→产品库存+→produced_quantity回写→标记清除
        Long inboundId = inventoryInboundService.createFromProduction(orderId);
        if (inboundId == null) {
            // 入库单已存在（幂等返回null）→ 视为已处理，清除标记
            order.setInboundPendingFlag(0);
            order.setInboundPendingReason(null);
            updateById(order);
            log.info("重试入库：入库单已存在（幂等），清除待处理标记 orderId={}", orderId);
            return null;
        }
        // 成功：清除标记
        order.setInboundPendingFlag(0);
        order.setInboundPendingReason(null);
        updateById(order);
        log.info("重试完工入库成功: orderId={}, inboundId={}", orderId, inboundId);
        return inboundId;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean completeOrder(Long orderId) {
        log.info("完成生产工单: {}", orderId);

        ProductionOrder order = getById(orderId);
        if (order == null) {
            throw new BusinessException("生产工单不存在: " + orderId);
        }

        // 053 完工质检门：状态/工序/质检/数量四条件；失败时返回具体缺失 gate。
        validateOrderCompletion(order);

        // 更新状态为已完成
        order.setOrderStatus(ProductionOrderStatusEnum.COMPLETED.getValue());
        order.setActualEndTime(LocalDateTime.now());
        order.setCompletedBy(com.jjx.system.utils.SecurityUtils.getUsername()); // 053完工留痕：谁

        // 完工人工成本以 APPROVED 报工事实为准：先按 execution 汇总 labor_hours，再乘标准工价。
        // 禁止读取 execution.actualLaborHours 投影，避免投影延迟导致成本错误。
        try {
            BigDecimal laborTotal = productionOperationExecutionMapper.calculateApprovedLaborCost(
                    orderId, order.getRoutingId(), WorkReportStatusEnum.APPROVED.getCode());
            laborTotal = laborTotal == null ? BigDecimal.ZERO : laborTotal;
            order.setLaborCost(laborTotal);
            log.info("工单{}完工自动核算人工成本: {}", orderId, laborTotal);
        } catch (Exception e) {
            log.warn("工单人工成本自动核算失败（可手工调整）: {}", e.getMessage());
        }

        boolean success = updateById(order);
        if (!success) {
            throw new BusinessException("完成生产工单失败");
        }

        // P3-C：移除“完工后自动创建 FQC”块（P3-A 死锁源）
        // FQC 创建职责已移到最后有效 Execution 完成时（completeExecution → createFqcForExecution）
        // Order complete 只校验“最新 FQC PASS”存在（validateOrderCompletion ③），不再创建质检单

        // 完工自动生成成品入库单（DEV-579：拍板4 生产完成→自动生成成品入库单，走入库流程）
        try {
            Long inboundId = inventoryInboundService.createFromProduction(orderId);
            if (inboundId != null) {
                log.info("工单[{}] 完工自动生成成品入库单[{}]", order.getOrderNo(), inboundId);
                // 056：入库成功 → 清除待处理标记
                if (order.getInboundPendingFlag() != null && order.getInboundPendingFlag() == 1) {
                    order.setInboundPendingFlag(0);
                    order.setInboundPendingReason(null);
                    updateById(order);
                }
            }
        } catch (Exception e) {
            // 056定稿：入库失败不静默——打【入库待处理】标记（标红），带失败原因，供工单页重试
            log.warn("完工自动生成成品入库单失败（已打入库待处理标记，可重试）: {}", e.getMessage());
            try {
                ProductionOrder mark = new ProductionOrder();
                mark.setOrderId(orderId);
                mark.setInboundPendingFlag(1);
                mark.setInboundPendingReason(e.getMessage() != null ? e.getMessage().substring(0, Math.min(e.getMessage().length(), 500)) : "未知原因");
                productionOrderMapper.updateById(mark);
            } catch (Exception e2) {
                log.warn("打入库待处理标记失败: {}", e2.getMessage());
            }
        }

        // 触发联动事件
        try {
            eventPublisher.fire("production.completed", Map.of(
                    "bizNo", order.getOrderNo(),
                    "orderNo", order.getOrderNo(),
                    "productId", String.valueOf(order.getProductId()),
                    "productName", order.getProductName(),
                    "quantity", order.getCompletedQuantity() != null ? order.getCompletedQuantity().toString() : "0",
                    "orderId", String.valueOf(orderId)
            ));
        } catch (Exception e) {
            log.warn("事件联动失败（不影响主流程）: {}", e.getMessage());
        }

        log.info("生产工单完成成功, ID: {}", orderId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancelOrder(Long orderId) {
        log.info("取消生产工单: {}", orderId);

        ProductionOrder order = getById(orderId);
        if (order == null) {
            throw new BusinessException("生产工单不存在: " + orderId);
        }

        // 检查工单状态是否可以取消
        if (!canCancelOrder(order)) {
            throw new BusinessException("工单状态不允许取消");
        }

        // 取消工单时，已通过 FQC 的合格品仍按 PRODUCT 库存身份办理部分完工入库。
        // 已完工合格品（2026-09-09 口径Y：FQC PASS passQty，见 handleFqcPass）→ 自动部分完工入库，产品库存+
        try {
            BigDecimal finishedQty = order.getFinishedQuantity() != null ? order.getFinishedQuantity() : BigDecimal.ZERO;
            if (finishedQty.compareTo(BigDecimal.ZERO) > 0) {
                Long inboundId = inventoryInboundService.createFromProduction(orderId);
                if (inboundId != null) {
                    log.info("取消工单{}自动部分完工入库[{}]（产品入库，数量={}）", orderId, inboundId, finishedQty);
                }
            }
        } catch (Exception e) {
            log.warn("取消工单部分完工入库失败（不影响取消主流程，可手动重试）: {}", e.getMessage());
        }

        // 更新状态为已取消
        order.setOrderStatus(ProductionOrderStatusEnum.CANCELLED.getValue());

        manufacturingAllocations.invalidateSourceOrder(com.jjx.production.enums.ManufacturingRequirementEnums.SupplyType.PRODUCTION,
                orderId, "来源生产工单取消");
        boolean success = updateById(order);
        if (!success) {
            throw new BusinessException("取消生产工单失败");
        }

        // V1 验收：取消工单释放计划占用（幂等：仅首次从非 CANCELLED → CANCELLED 时释放）
        releasePlanQuotaOnCancel(order);
        // dev-20261215-004：最后一个活动 PLAN 取消/驳回时释放订单级成品预留 + 原料占用
        releasePlanResourcesOnTerminal(order, "生产计划取消释放资源占用");

        notifyInkDemandCancelled(orderId);
        log.info("生产工单取消成功, ID: {}", orderId);
        return true;
    }

    @Override
    public long countActivePlanBySalesOrderId(Long salesOrderId) {
        return productionOrderMapper.selectCount(
                new LambdaQueryWrapper<ProductionOrder>()
                        .eq(ProductionOrder::getSalesOrderId, salesOrderId)
                        .eq(ProductionOrder::getOrderType, "PLAN")
                        .notIn(ProductionOrder::getOrderStatus,
                                ProductionOrderStatusEnum.CLOSED.getValue(),
                                ProductionOrderStatusEnum.CANCELLED.getValue(),
                                ProductionOrderStatusEnum.COMPLETED.getValue(),
                                ProductionOrderStatusEnum.REJECTED.getValue()));
    }

    @Override
    public void recordPlanKitCheck(Long salesOrderId, Integer shortageCount, String error) {
        if (salesOrderId == null) {
            return;
        }
        LambdaUpdateWrapper<ProductionOrder> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(ProductionOrder::getSalesOrderId, salesOrderId)
                .eq(ProductionOrder::getOrderType, "PLAN")
                .notIn(ProductionOrder::getOrderStatus,
                        ProductionOrderStatusEnum.CLOSED.getValue(),
                        ProductionOrderStatusEnum.CANCELLED.getValue(),
                        ProductionOrderStatusEnum.COMPLETED.getValue(),
                        ProductionOrderStatusEnum.REJECTED.getValue())
                .set(ProductionOrder::getKitShortageCount, shortageCount)
                .set(ProductionOrder::getKitCheckError, limitPlanError(error))
                .set(ProductionOrder::getResourceAttemptTime, LocalDateTime.now());
        update(wrapper);
    }

    @Override
    public void recordPlanResourceAttempt(Long salesOrderId, String stockReserveError, String materialReserveError) {
        if (salesOrderId == null) {
            return;
        }
        LambdaUpdateWrapper<ProductionOrder> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(ProductionOrder::getSalesOrderId, salesOrderId)
                .eq(ProductionOrder::getOrderType, "PLAN")
                .notIn(ProductionOrder::getOrderStatus,
                        ProductionOrderStatusEnum.CLOSED.getValue(),
                        ProductionOrderStatusEnum.CANCELLED.getValue(),
                        ProductionOrderStatusEnum.COMPLETED.getValue(),
                        ProductionOrderStatusEnum.REJECTED.getValue())
                .set(ProductionOrder::getStockReserveError, limitPlanError(stockReserveError))
                .set(ProductionOrder::getMaterialReserveError, limitPlanError(materialReserveError))
                .set(ProductionOrder::getResourceAttemptTime, LocalDateTime.now());
        update(wrapper);
    }

    private static String limitPlanError(String error) {
        if (error == null || error.isBlank()) {
            return null;
        }
        return error.length() > 500 ? error.substring(0, 500) : error;
    }

    /** 生产计划列表读取时补资源状态；读模型按订单批量查预留/占用行，不跨聚合 JOIN。 */
    private void fillPlanResourceState(List<ProductionOrderVO> vos) {
        if (planResourceQuery == null || vos == null || vos.isEmpty()) {
            return;
        }
        List<Long> salesOrderIds = vos.stream()
                .filter(vo -> "PLAN".equalsIgnoreCase(vo.getOrderType()))
                .map(ProductionOrderVO::getSalesOrderId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (salesOrderIds.isEmpty()) {
            return;
        }
        Map<Long, List<Map<String, Object>>> stockRows = planResourceQuery.activeStockReserves(salesOrderIds);
        Map<Long, List<Map<String, Object>>> materialRows = planResourceQuery.activeMaterialReserves(salesOrderIds);
        for (ProductionOrderVO vo : vos) {
            if (!"PLAN".equalsIgnoreCase(vo.getOrderType()) || vo.getSalesOrderId() == null) {
                continue;
            }
            var stock = stockRows.getOrDefault(vo.getSalesOrderId(), List.of());
            var material = materialRows.getOrDefault(vo.getSalesOrderId(), List.of());
            vo.setKitStatus(PlanResourceStatusResolver.kitStatus(vo.getKitShortageCount(), vo.getKitCheckError()).getCode());
            vo.setStockReserveStatus(PlanResourceStatusResolver.stockStatus(stock, vo.getStockReserveError()).getCode());
            vo.setMaterialReserveStatus(PlanResourceStatusResolver.materialStatus(material, vo.getMaterialReserveError()).getCode());
        }
    }

    /** 计划取消/驳回后，仅当该销售订单已无活动 PLAN 才释放订单级预留/占用。 */
    private void releasePlanResourcesOnTerminal(ProductionOrder order, String reason) {
        if (order == null || !"PLAN".equals(order.getOrderType()) || order.getSalesOrderId() == null) {
            return;
        }
        if (!ProductionOrderStatusEnum.CANCELLED.getValue().equals(order.getOrderStatus())
                && !ProductionOrderStatusEnum.REJECTED.getValue().equals(order.getOrderStatus())) {
            return;
        }
        if (countActivePlanBySalesOrderId(order.getSalesOrderId()) > 0) {
            return;
        }
        try {
            if (orderStockReserveService != null) {
                orderStockReserveService.releaseByOrder(order.getSalesOrderId());
            }
        } catch (Exception e) {
            log.warn("计划{}取消/驳回释放成品预留失败: {}", order.getOrderId(), e.getMessage());
        }
        try {
            if (orderMaterialReserveService != null) {
                orderMaterialReserveService.releaseByOrder(order.getSalesOrderId(), reason);
            }
        } catch (Exception e) {
            log.warn("计划{}取消/驳回释放原料占用失败: {}", order.getOrderId(), e.getMessage());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int[] cancelBySalesOrderId(Long salesOrderId) {
        List<ProductionOrder> orders = productionOrderMapper.selectList(
                new LambdaQueryWrapper<ProductionOrder>()
                        .eq(ProductionOrder::getSalesOrderId, salesOrderId));
        if (orders == null || orders.isEmpty()) {
            return new int[]{0, 0};
        }

        int cancelled = 0;
        int skipped = 0;
        for (ProductionOrder order : orders) {
            if (canCancelOrder(order)) {
                order.setOrderStatus(ProductionOrderStatusEnum.CANCELLED.getValue());
                if(updateById(order))notifyInkDemandCancelled(order.getOrderId());
                // V1 验收：取消工单释放计划占用（幂等）
                releasePlanQuotaOnCancel(order);
                cancelled++;
                log.info("销售订单{}取消联动：生产工单{}已取消", salesOrderId, order.getOrderId());
            } else {
                skipped++;
                log.info("销售订单{}取消联动：生产工单{}状态[{}]不可取消，跳过",
                        salesOrderId, order.getOrderId(), order.getOrderStatus());
            }
        }
        // 全部工单取消时保留客户回签事实；已回签订单退回已确认，可重新生成计划。
        if (cancelled > 0 && skipped == 0) {
            try {
                com.jjx.sales.domain.entity.SalesOrder salesOrder = salesOrderMapper.selectById(salesOrderId);
                if (salesOrder != null && com.jjx.sales.enums.SalesOrderStatusEnum.IN_PRODUCTION.getValue()
                        .equals(salesOrder.getOrderStatus())) {
                    var targetStatus = customerReceiptQuery.existsForOrder(salesOrderId)
                            ? com.jjx.sales.enums.SalesOrderStatusEnum.CONFIRMED
                            : com.jjx.sales.enums.SalesOrderStatusEnum.APPROVED;
                    int updated = salesOrderMapper.updateStatusWithCheck(
                            salesOrderId, targetStatus.getValue(),
                            com.jjx.sales.enums.SalesOrderStatusEnum.IN_PRODUCTION.getValue());
                    if (updated > 0) {
                        log.info("全部工单已取消，订单{}自动回退：生产中→{}", salesOrderId, targetStatus.getLabel());
                        // 释放成品预留 + 材料预占
                        try {
                            orderStockReserveService.releaseByOrder(salesOrderId);
                        } catch (Exception e) {
                            log.warn("订单回退释放成品预留失败: {}", e.getMessage());
                        }
                        try {
                            orderMaterialReserveService.releaseByOrder(salesOrderId, "全部工单取消，订单回退释放材料预占");
                        } catch (Exception e) {
                            log.warn("订单回退释放材料预占失败: {}", e.getMessage());
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("订单回退联动失败（不影响工单取消）: {}", e.getMessage());
            }
        }
        return new int[]{cancelled, skipped};
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean closeOrder(Long orderId) {
        log.info("关闭生产工单: {}", orderId);

        ProductionOrder order = getById(orderId);
        if (order == null) {
            throw new BusinessException("生产工单不存在: " + orderId);
        }

        // 检查工单状态是否可以关闭
        if (!canCloseOrder(order)) {
            throw new BusinessException("工单状态不允许关闭");
        }

        // 更新状态为已关闭
        order.setOrderStatus(ProductionOrderStatusEnum.CLOSED.getValue());

        boolean success = updateById(order);
        if (!success) {
            throw new BusinessException("关闭生产工单失败");
        }

        log.info("生产工单关闭成功, ID: {}", orderId);
        return true;
    }

    @Override
    public boolean checkOrderCodeExists(String orderCode) {
        LambdaQueryWrapper<ProductionOrder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ProductionOrder::getOrderNo, orderCode);
        return count(wrapper) > 0;
    }

    @Override
    public List<ProductionOrderVO> getOrdersByProductId(Long productId) {
        log.debug("根据产品ID查询生产工单: {}", productId);

        LambdaQueryWrapper<ProductionOrder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ProductionOrder::getProductId, productId)
                .orderByDesc(ProductionOrder::getCreateTime);

        List<ProductionOrder> orders = list(wrapper);
        List<ProductionOrderVO> vos = productionOrderConverter.toVOList(orders);
        applyAcceptedConcessionCompletion(vos);
        fillPlanRemainingQuota(vos);
        return vos;
    }

    @Override
    public List<ProductionOrderVO> getOrdersByRoutingId(Long routingId) {
        log.debug("根据工艺路线ID查询生产工单: {}", routingId);

        LambdaQueryWrapper<ProductionOrder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ProductionOrder::getRoutingId, routingId)
                .orderByDesc(ProductionOrder::getCreateTime);

        List<ProductionOrder> orders = list(wrapper);
        List<ProductionOrderVO> vos = productionOrderConverter.toVOList(orders);
        applyAcceptedConcessionCompletion(vos);
        fillPlanRemainingQuota(vos);
        return vos;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long copyOrder(Long sourceOrderId, String targetOrderCode, String targetOrderName) {
        log.info("复制生产工单: 源ID={}, 目标编码={}, 目标名称={}", sourceOrderId, targetOrderCode, targetOrderName);

        // 检查源工单是否存在
        ProductionOrder sourceOrder = getById(sourceOrderId);
        if (sourceOrder == null) {
            throw new BusinessException("源生产工单不存在: " + sourceOrderId);
        }

        // 检查目标工单编码是否已存在
        if (checkOrderCodeExists(targetOrderCode)) {
            throw new BusinessException("目标工单编码已存在: " + targetOrderCode);
        }

        // 复制工单
        ProductionOrder targetOrder = copyEntity(sourceOrder);
        targetOrder.setOrderId(null);
        targetOrder.setOrderNo(targetOrderCode);
        targetOrder.setProductName(targetOrderName);
        targetOrder.setOrderStatus(ProductionOrderStatusEnum.DRAFT.getValue()); // 新工单状态为草稿
        targetOrder.setCreateTime(null);
        targetOrder.setUpdateTime(null);
        targetOrder.setActualStartTime(null);
        targetOrder.setActualEndTime(null);

        // 保存新工单
        boolean success = save(targetOrder);
        if (!success) {
            throw new BusinessException("复制生产工单失败");
        }

        log.info("生产工单复制成功, 新工单ID: {}", targetOrder.getOrderId());
        return targetOrder.getOrderId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result importOrderData(List<ProductionOrderCreateDTO> importData) {
        log.info("导入生产工单数据, 数量: {}", importData.size());

        if (importData == null || importData.isEmpty()) {
            return Result.error("导入数据不能为空");
        }

        int successCount = 0;
        int failCount = 0;
        List<String> failMessages = new java.util.ArrayList<>();

        for (int i = 0; i < importData.size(); i++) {
            ProductionOrderCreateDTO dto = importData.get(i);
            try {
                // 检查工单编码是否已存在
//                if (checkOrderCodeExists(dto.getOrderNo())) {
//                    throw new ServiceException("工单编码已存在: " + dto.getOrderNo());
//                }

                // 验证数据
                validateOrderData(dto);

                // 转换为实体并保存
                ProductionOrder order = productionOrderConverter.toEntity(dto);
                order.setOrderStatus(ProductionOrderStatusEnum.DRAFT.getValue());
                if (order.getWorkSpecVersionId() != null) {
                    workSpecBindingService.requirePublished(order.getProductId(), order.getWorkSpecVersionId());
                }
                save(order);

                successCount++;
            } catch (Exception e) {
                failCount++;
                String message = String.format("第%d行导入失败: %s", i + 1, e.getMessage());
                failMessages.add(message);
                log.error(message, e);
            }
        }

        String resultMessage = String.format("导入完成: 成功%d条, 失败%d条", successCount, failCount);
        log.info(resultMessage);

        if (failCount > 0) {
            // 创建一个包含失败消息的Map作为data
            java.util.Map<String, Object> resultData = new java.util.HashMap<>();
            resultData.put("successCount", successCount);
            resultData.put("failCount", failCount);
            resultData.put("failMessages", failMessages);
            Result<Object> result = Result.error(resultMessage);
            result.setData(resultData);
            return result;
        } else {
            return Result.success(resultMessage);
        }
    }

    @Override
    public List<ProductionOrderVO> exportOrderData(ProductionOrderQueryDTO queryDTO) {
        log.debug("导出生产工单数据: {}", queryDTO);

        LambdaQueryWrapper<ProductionOrder> wrapper = buildQueryWrapper(queryDTO);
        wrapper.orderByDesc(ProductionOrder::getCreateTime);

        List<ProductionOrder> orders = list(wrapper);
        List<ProductionOrderVO> vos = productionOrderConverter.toVOList(orders);
        applyAcceptedConcessionCompletion(vos);
        fillPlanRemainingQuota(vos);
        return vos;
    }

    @Override
    public OrderStatisticsVO getOrderStatistics(ProductionOrderQueryDTO queryDTO) {
        log.debug("获取生产工单统计信息: {}", queryDTO);

        // 构建查询条件
        LambdaQueryWrapper<ProductionOrder> wrapper = buildQueryWrapper(queryDTO);

        // 获取统计数据
        long totalCount = count(wrapper);

        // 按状态统计
        wrapper = buildQueryWrapper(queryDTO);
        wrapper.eq(ProductionOrder::getOrderStatus, ProductionOrderStatusEnum.DRAFT.getValue());
        long draftCount = count(wrapper);

        wrapper = buildQueryWrapper(queryDTO);
        wrapper.eq(ProductionOrder::getOrderStatus, ProductionOrderStatusEnum.PENDING_APPROVAL.getValue());
        long pendingApprovalCount = count(wrapper);

        wrapper = buildQueryWrapper(queryDTO);
        wrapper.eq(ProductionOrder::getOrderStatus, ProductionOrderStatusEnum.APPROVED.getValue());
        long approvedCount = count(wrapper);

        wrapper = buildQueryWrapper(queryDTO);
        wrapper.eq(ProductionOrder::getOrderStatus, ProductionOrderStatusEnum.PLANNED.getValue());
        long scheduledCount = count(wrapper);

        wrapper = buildQueryWrapper(queryDTO);
        wrapper.eq(ProductionOrder::getOrderStatus, ProductionOrderStatusEnum.IN_PROGRESS.getValue());
        long inProgressCount = count(wrapper);

        wrapper = buildQueryWrapper(queryDTO);
        wrapper.eq(ProductionOrder::getOrderStatus, ProductionOrderStatusEnum.COMPLETED.getValue());
        long completedCount = count(wrapper);

        wrapper = buildQueryWrapper(queryDTO);
        wrapper.eq(ProductionOrder::getOrderStatus, ProductionOrderStatusEnum.CANCELLED.getValue());
        long cancelledCount = count(wrapper);

        // 构建统计结果
        OrderStatisticsVO orderStatistics = new OrderStatisticsVO();
        orderStatistics.setTotalCount(totalCount);
        orderStatistics.setDraftCount(draftCount);
        orderStatistics.setPendingApprovalCount(pendingApprovalCount);
        orderStatistics.setApprovedCount(approvedCount);
        orderStatistics.setScheduledCount(scheduledCount);
        orderStatistics.setInProgressCount(inProgressCount);
        orderStatistics.setCompletedCount(completedCount);
        orderStatistics.setCancelledCount(cancelledCount);
        return orderStatistics;
    }

    // ============ 私有方法 ============

    /**
     * 构建查询条件
     */
    private static LambdaQueryWrapper<ProductionOrder> buildQueryWrapper(ProductionOrderQueryDTO queryDTO) {
        LambdaQueryWrapper<ProductionOrder> wrapper = new LambdaQueryWrapper<>();

        if (StringUtils.isNotBlank(queryDTO.getOrderNo())) {
            wrapper.like(ProductionOrder::getOrderNo, queryDTO.getOrderNo());
        }
        if (StringUtils.isNotBlank(queryDTO.getProductName())) {
            wrapper.like(ProductionOrder::getProductName, queryDTO.getProductName());
        }
        if (queryDTO.getProductId() != null) {
            wrapper.eq(ProductionOrder::getProductId, queryDTO.getProductId());
        }
        if (queryDTO.getRoutingId() != null) {
            wrapper.eq(ProductionOrder::getRoutingId, queryDTO.getRoutingId());
        }
        if (queryDTO.getOrderStatus() != null) {
            wrapper.eq(ProductionOrder::getOrderStatus, queryDTO.getOrderStatus());
        }
        if (queryDTO.getOrderStatuses() != null && !queryDTO.getOrderStatuses().isEmpty()) {
            wrapper.in(ProductionOrder::getOrderStatus, queryDTO.getOrderStatuses());
        }
        if (Boolean.TRUE.equals(queryDTO.getMyAssigned())) {
            wrapper.exists("SELECT 1 FROM production_task t "
                    + "JOIN production_operation_execution e ON e.execution_id = t.execution_id "
                    + "WHERE e.order_id = production_order.order_id "
                    + "AND t.assignee_id = {0} AND t.status <> {1}", SecurityUtils.getUserId(),
                    ProductionTaskStatus.CANCELLED.getCode());
        }
        // 2026-08-11 修复：orderType=all 表示"全部"，不得作为过滤值（否则全部视图永远查不到数据）
        if (StringUtils.isNotBlank(queryDTO.getOrderType()) && !"all".equalsIgnoreCase(queryDTO.getOrderType())) {
            wrapper.eq(ProductionOrder::getOrderType, queryDTO.getOrderType());
        }

        return wrapper;
    }

    /**
     * 获取排序字段
     */
    private static com.baomidou.mybatisplus.core.toolkit.support.SFunction<ProductionOrder, ?> getOrderColumn(String orderBy) {
        switch (orderBy) {
            case "orderNo":
                return ProductionOrder::getOrderNo;
            case "productName":
                return ProductionOrder::getProductName;
            case "productId":
                return ProductionOrder::getProductId;
            case "orderStatus":
                return ProductionOrder::getOrderStatus;
            case "createTime":
                return ProductionOrder::getCreateTime;
            case "updateTime":
                return ProductionOrder::getUpdateTime;
            default:
                return ProductionOrder::getCreateTime;
        }
    }

    /**
     * 验证工单数据
     */
    private static void validateOrderData(ProductionOrderCreateDTO createDTO) {
//        if (StringUtils.isBlank(createDTO.getOrderNo())) {
//            throw new ServiceException("工单编码不能为空");
//        }
        if (StringUtils.isBlank(createDTO.getProductName())) {
            throw new BusinessException("产品名称不能为空");
        }
        if (createDTO.getProductId() == null) {
            throw new BusinessException("产品ID不能为空");
        }
        if (createDTO.getPlannedQuantity() == null || createDTO.getPlannedQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("计划数量必须大于0");
        }
    }

    /**
     * 检查工单是否可以删除
     */
    private static boolean canDeleteOrder(ProductionOrder order) {
        // 只有草稿和已取消状态的工单可以删除
        Integer status = order.getOrderStatus();
        return ProductionOrderStatusEnum.DRAFT.getValue().equals(status) || ProductionOrderStatusEnum.CANCELLED.getValue().equals(status);
    }

    /**
     * 检查工单是否可以暂停
     */
    private static boolean canPauseOrder(ProductionOrder order) {
        // 只有进行中状态的工单可以暂停
        return ProductionOrderStatusEnum.IN_PROGRESS.getValue().equals(order.getOrderStatus());
    }

    /**
     * 完工数量达标口径（A 案，dev-20260930-027）：合格累计 + 让步放行（客户已确认）≥ 计划。
     * 让步件客户已接受 → 不算缺口（与 2026-09-29 拍板的缺口口径「计划 − 良品 − 让步」同源）。
     * 报废件不算（永远补不上），计划为空由调用方 fail-closed 拦。
     */
    static boolean meetsCompletionQuantity(java.math.BigDecimal qualifiedTotal,
                                           java.math.BigDecimal concessionTotal,
                                           java.math.BigDecimal plannedQuantity) {
        java.math.BigDecimal qualified = qualifiedTotal == null ? java.math.BigDecimal.ZERO : qualifiedTotal;
        java.math.BigDecimal concession = concessionTotal == null ? java.math.BigDecimal.ZERO : concessionTotal;
        java.math.BigDecimal planned = plannedQuantity == null ? java.math.BigDecimal.ZERO : plannedQuantity;
        return qualified.add(concession).compareTo(planned) >= 0;
    }

    /**
     * 完工质检门（053定稿）：工单完工必须过质检门
     * ① 工单状态=进行中
     * ② 全部工序已完成（执行状态=COMPLETED/SKIPPED）
     * ③ 完工检验通过（dev-20260918-014：有效 FQC 检验批 quality_lot —— 无待检、无未处置不良）
     * ④ 成品完工数量达标（dev-20260930-027：合格累计 + 让步放行 ≥ 计划数量，与缺口口径同源）
     * 任一不满足拒绝完工；调用方拿失败原因提示用户
     */
    private void validateOrderCompletion(ProductionOrder order) {
        List<String> blockers = new ArrayList<>();
        // ① 状态=进行中
        if (!ProductionOrderStatusEnum.IN_PROGRESS.getValue().equals(order.getOrderStatus())) {
            log.warn("完工质检门[1/4]失败：工单{}状态不是进行中", order.getOrderId());
            ProductionOrderStatusEnum currentStatus = ProductionOrderStatusEnum.getByValue(order.getOrderStatus());
            blockers.add("工单状态须为进行中，当前为"
                    + (currentStatus == null ? String.valueOf(order.getOrderStatus()) : currentStatus.getLabel()));
        }
        // ② 全部工序已完成
        try {
            Long pendingCount = productionOperationExecutionMapper.selectCount(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.production.domain.entity.ProductionOperationExecution>()
                            .eq(com.jjx.production.domain.entity.ProductionOperationExecution::getOrderId, order.getOrderId())
                            .notIn(com.jjx.production.domain.entity.ProductionOperationExecution::getExecutionStatus,
                                    com.jjx.production.enums.ExecutionStatusEnum.COMPLETED.getValue(),
                                    com.jjx.production.enums.ExecutionStatusEnum.SKIPPED.getValue()));
            if (pendingCount != null && pendingCount > 0) {
                log.warn("完工质检门[2/4]失败：工单{}还有{}道工序未完成", order.getOrderId(), pendingCount);
                blockers.add("还有" + pendingCount + "道工序未完成（须为已完成或已跳过）");
            }
        } catch (Exception e) {
            log.error("完工质检门[2/4]查询工序失败", e);
            throw new BusinessException("完工校验失败：无法读取工序完成状态，请稍后重试");
        }
        // ③ 完工检验通过（dev-20260918-014：改读新质检模型 quality_lot 检验批，去旧表 production_quality_inspection 依赖）
        //    口径 = 有效 FQC 批（无后继复检版本）：无待检、无未处置不良
        com.jjx.quality.dto.FqcCompletionSummary fqcSummary;
        try {
            fqcSummary = qualityLotService.summarizeEffectiveFqc(order.getOrderId());
        } catch (Exception e) {
            log.error("完工质检门[3/4]查询质检失败", e);
            throw new BusinessException("完工校验失败：无法读取完工检验结果，请稍后重试");
        }
        if (!fqcSummary.isHasLot()) {
            blockers.add("尚未生成完工检验（FQC 检验批）");
        }
        if (fqcSummary.getPendingCount() > 0) {
            blockers.add("还有" + fqcSummary.getPendingCount() + "张完工检验（FQC）待检");
        }
        if (fqcSummary.getUndisposedFailQuantity().compareTo(java.math.BigDecimal.ZERO) > 0) {
            blockers.add("还有" + fqcSummary.getUndisposedFailQuantity().stripTrailingZeros().toPlainString()
                    + "件完工检验不良未处置");
        }
        // ④ 成品完工数量达标：口径 = 成品检验合格累计 + 让步放行（客户已确认）≥ 计划数量
        //    dev-20260930-027（A 案）：与 2026-09-29 已拍板的缺口口径对齐（缺口 = 计划 − 良品 − 让步）；
        //    让步件客户已接受、不再算缺口，旧的「只认合格」口径会把这类工单永远卡在完工门上。
        if (order.getPlannedQuantity() == null
                || !meetsCompletionQuantity(fqcSummary.getQualifiedTotal(), fqcSummary.getConcessionTotal(),
                        order.getPlannedQuantity())) {
            log.warn("完工质检门[4/4]失败：工单{}成品合格+让步放行未达计划", order.getOrderId());
            blockers.add("成品检验合格累计（" + fqcSummary.getQualifiedTotal().stripTrailingZeros().toPlainString()
                    + "）+ 让步放行（" + fqcSummary.getConcessionTotal().stripTrailingZeros().toPlainString()
                    + "）未达计划数量（" + (order.getPlannedQuantity() == null ? "0"
                    : order.getPlannedQuantity().stripTrailingZeros().toPlainString()) + "）");
        }
        // ⑤（预留·默认关闭，dev-20260918-024）成品入库过账后才允许完工。
        //    需要时把 REQUIRE_INBOUND_BEFORE_COMPLETE 置 true 即启用（需仓库确认流程就绪）。
        // 2026-09-23（022 口径巡检）：状态白名单 (5,6,7,10,11) 已天然排除「已取消(9)」与「红冲单未确认(1)」；
        // 红冲单被仓库确认后变 10，其明细 posted_quantity 为负数 → 会把入库量冲减回去（符合口径，勿再额外过滤）。
        if (REQUIRE_INBOUND_BEFORE_COMPLETE) {
            java.math.BigDecimal posted = java.math.BigDecimal.ZERO;
            try {
                java.math.BigDecimal v = jdbcTemplate.queryForObject(
                        "SELECT COALESCE(SUM(i.posted_quantity),0) FROM inventory_inbound_order o "
                                + "JOIN inventory_inbound_item i ON i.inbound_id = o.inbound_id "
                                + "WHERE o.source_type='PRODUCTION' AND o.source_id=? "
                                + "AND o.order_status IN (5,6,7,10,11)",
                        java.math.BigDecimal.class, order.getOrderId());
                posted = v == null ? java.math.BigDecimal.ZERO : v;
            } catch (Exception e) {
                log.warn("完工门禁[5]查询成品入库过账失败: {}", e.getMessage());
            }
            if (order.getPlannedQuantity() != null && posted.compareTo(order.getPlannedQuantity()) < 0) {
                blockers.add("成品入库过账数量（" + posted.stripTrailingZeros().toPlainString()
                        + "）未达计划数量（" + order.getPlannedQuantity().stripTrailingZeros().toPlainString() + "）");
            }
        }
        if (!blockers.isEmpty()) {
            throw new BusinessException("完工校验不通过：" + String.join("；", blockers));
        }
    }

    /**
     * 检查工单是否可以取消
     */
    private static boolean canCancelOrder(ProductionOrder order) {
        // 草稿、待审批、已批准、已计划、待开始、进行中、已暂停状态的工单可以取消
        Integer status = order.getOrderStatus();
        return ProductionOrderStatusEnum.DRAFT.getValue().equals(status) ||
               ProductionOrderStatusEnum.PENDING_APPROVAL.getValue().equals(status) ||
               ProductionOrderStatusEnum.APPROVED.getValue().equals(status) ||
               ProductionOrderStatusEnum.PLANNED.getValue().equals(status) ||
               ProductionOrderStatusEnum.PENDING_START.getValue().equals(status) ||
               ProductionOrderStatusEnum.IN_PROGRESS.getValue().equals(status) ||
               ProductionOrderStatusEnum.PAUSED.getValue().equals(status);
    }

    /**
     * V1 验收：取消工单释放计划占用（只处理真正 CANCELLED 的生产工单）
     * <p>
     * 规则：
     * - 仅 WORK_ORDER 且有父计划（parentOrderId）时处理
     * - 回补父计划 remaining_quantity（可下达数量）+= 工单计划数量
     * - 幂等：仅当工单当前状态为 CANCELLED 且父计划非空时才回补；
     *   重复 cancel 同一工单（状态已 CANCELLED）不二次释放（调用方保证只在首次转换时调用，此处再兜底判断）
     * - 并发：回补上限 = planned_quantity（不允许超过原计划数量）
     * - 不复活旧工单/旧 Execution；不删除任何历史事实
     */
    private void releasePlanQuotaOnCancel(ProductionOrder cancelledWorkOrder) {
        if (cancelledWorkOrder == null
                || !"WORK_ORDER".equals(cancelledWorkOrder.getOrderType())
                || cancelledWorkOrder.getParentOrderId() == null) {
            return;
        }
        // 兜底幂等：只有真正 CANCELLED 状态才释放
        if (!ProductionOrderStatusEnum.CANCELLED.getValue().equals(cancelledWorkOrder.getOrderStatus())) {
            return;
        }
        BigDecimal qty = cancelledWorkOrder.getPlannedQuantity();
        if (qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        try {
            ProductionOrder plan = getById(cancelledWorkOrder.getParentOrderId());
            if (plan == null || !"PLAN".equals(plan.getOrderType())) {
                return;
            }
            BigDecimal planned = plan.getPlannedQuantity() != null ? plan.getPlannedQuantity() : BigDecimal.ZERO;
            BigDecimal currentRemaining = plan.getRemainingQuantity() != null ? plan.getRemainingQuantity() : planned;
            // 回补上限 = 原计划数量（并发安全：不允许超过）
            BigDecimal restored = currentRemaining.add(qty);
            if (restored.compareTo(planned) > 0) {
                restored = planned;
            }
            plan.setRemainingQuantity(restored);
            Long salesOrderId = plan.getSalesOrderId() != null
                    ? plan.getSalesOrderId() : cancelledWorkOrder.getSalesOrderId();
            com.jjx.sales.domain.entity.SalesOrder salesOrder = salesOrderId == null
                    ? null : salesOrderMapper.selectById(salesOrderId);
            boolean salesOrderCancelled = salesOrder != null
                    && com.jjx.sales.enums.SalesOrderStatusEnum.CANCELLED.getValue()
                    .equals(salesOrder.getOrderStatus());
            // 已取消销售订单只回补历史计划额度，不得把父计划重新激活成可下达。
            if (!salesOrderCancelled) {
                plan.setOrderStatus(ProductionOrderStatusEnum.APPROVED.getValue());
            }
            updateById(plan);
            log.info("取消工单{}释放计划占用：计划{} 可下达数量 {} -> {}",
                    cancelledWorkOrder.getOrderId(), plan.getOrderNo(),
                    currentRemaining.stripTrailingZeros().toPlainString(),
                    restored.stripTrailingZeros().toPlainString());
        } catch (Exception e) {
            log.warn("取消工单释放计划占用失败（不影响取消主流程）: {}", e.getMessage());
        }
    }

    /**
     * 检查工单是否可以关闭
     */
    private static boolean canCloseOrder(ProductionOrder order) {
        // 只有已完成和已取消状态的工单可以关闭
        Integer status = order.getOrderStatus();
        return ProductionOrderStatusEnum.COMPLETED.getValue().equals(status) || ProductionOrderStatusEnum.CANCELLED.getValue().equals(status);
    }

    /**
     * 从UpdateDTO更新实体
     */
    private static void updateEntityFromUpdateDTO(ProductionOrder order, ProductionOrderUpdateDTO updateDTO) {

        if (updateDTO.getSalesOrderId() != null) {
            order.setSalesOrderId(updateDTO.getSalesOrderId());
        }
        if (updateDTO.getSalesOrderNo() != null) {
            order.setSalesOrderNo(updateDTO.getSalesOrderNo());
        }
        if (updateDTO.getWorkSpecVersionId() != null) {
            order.setWorkSpecVersionId(updateDTO.getWorkSpecVersionId());
        }
        if (updateDTO.getProductId() != null) {
            order.setProductId(updateDTO.getProductId());
        }
        if (updateDTO.getProductCode() != null) {
            order.setProductCode(updateDTO.getProductCode());
        }
        if (updateDTO.getProductName() != null) {
            order.setProductName(updateDTO.getProductName());
        }
        if (updateDTO.getProductSpec() != null) {
            order.setProductSpec(updateDTO.getProductSpec());
        }
        if (updateDTO.getProductUnit() != null) {
            order.setProductUnit(updateDTO.getProductUnit());
        }
        if (updateDTO.getRoutingId() != null) {
            order.setRoutingId(updateDTO.getRoutingId());
        }
        if (updateDTO.getRoutingCode() != null) {
            order.setRoutingCode(updateDTO.getRoutingCode());
        }
        if (updateDTO.getPlannedQuantity() != null) {
            order.setPlannedQuantity(updateDTO.getPlannedQuantity());
        }
        if (updateDTO.getPlanStartDate() != null) {
            order.setPlanStartDate(updateDTO.getPlanStartDate());
        }
        if (updateDTO.getPlanEndDate() != null) {
            order.setPlanEndDate(updateDTO.getPlanEndDate());
        }
        if (updateDTO.getOrderStatus() != null) {
            order.setOrderStatus(updateDTO.getOrderStatus());
        }
        if (updateDTO.getApprovalStatus() != null) {
            order.setApprovalStatus(updateDTO.getApprovalStatus());
        }
        if (updateDTO.getApproverId() != null) {
            order.setApproverId(updateDTO.getApproverId());
        }
        if (updateDTO.getApproverName() != null) {
            order.setApproverName(updateDTO.getApproverName());
        }

        if (updateDTO.getApprovalRemark() != null) {
            order.setApprovalRemark(updateDTO.getApprovalRemark());
        }
        if (updateDTO.getPriority() != null) {
            order.setPriority(updateDTO.getPriority());
        }
        if (updateDTO.getDepartmentId() != null) {
            order.setDepartmentId(updateDTO.getDepartmentId());
        }
        if (updateDTO.getDepartmentName() != null) {
            order.setDepartmentName(updateDTO.getDepartmentName());
        }
        if (updateDTO.getMaterialCost() != null) {
            order.setMaterialCost(updateDTO.getMaterialCost());
        }
        if (updateDTO.getLaborCost() != null) {
            order.setLaborCost(updateDTO.getLaborCost());
        }
        if (updateDTO.getTotalCost() != null) {
            order.setTotalCost(updateDTO.getTotalCost());
        }
        if (updateDTO.getRemark() != null) {
            order.setRemark(updateDTO.getRemark());
        }
        order.setUpdateTime(LocalDateTime.now());
    }

    /**
     * 复制实体
     */
    private static ProductionOrder copyEntity(ProductionOrder source) {
        ProductionOrder target = new ProductionOrder();

        target.setOrderNo(source.getOrderNo());
        target.setOrderType(source.getOrderType());
        target.setParentOrderId(source.getParentOrderId());
        target.setSalesOrderId(source.getSalesOrderId());
        target.setSalesOrderNo(source.getSalesOrderNo());
        target.setProductId(source.getProductId());
        target.setProductCode(source.getProductCode());
        target.setProductName(source.getProductName());
        target.setProductSpec(source.getProductSpec());
        target.setProductUnit(source.getProductUnit());
        target.setRoutingId(source.getRoutingId());
        target.setRoutingCode(source.getRoutingCode());
        target.setPlannedQuantity(source.getPlannedQuantity());
        target.setPlanStartDate(source.getPlanStartDate());
        target.setPlanEndDate(source.getPlanEndDate());
        target.setOrderStatus(source.getOrderStatus());
        target.setApprovalStatus(source.getApprovalStatus());
        target.setPriority(source.getPriority());
        target.setDepartmentId(source.getDepartmentId());
        target.setDepartmentName(source.getDepartmentName());
        target.setRemark(source.getRemark());

        return target;
    }

    /**
     * 计划转工单前检查（dev-20261217-021）。
     * <p>阻断：计划类型/状态、客户回签与订单已确认、剩余可下达数量、产品身份、作业规范版本已发布；
     * BOM/工艺路线、成品/半成品/物料、刀模/网版/油墨/菲林只提醒。</p>
     */
    @Override
    @Transactional(readOnly = true)
    public com.jjx.production.domain.vo.ProductionPlanConvertCheckVO precheckConvertPlan(Long planId) {
        ProductionOrder plan = getById(planId);
        if (plan == null) {
            throw new BusinessException("生产计划不存在: " + planId);
        }
        var unverifiedCodes=new java.util.HashSet<String>();
        Map<String,Object> kitResult=null;
        List<com.jjx.sales.domain.vo.PlanCheckItemVO> blockers = new ArrayList<>();
        List<com.jjx.sales.domain.vo.PlanCheckItemVO> warnings = new ArrayList<>();
        blockers.add(item("PLAN_TYPE", "订单类型", "PLAN".equals(plan.getOrderType()),
                "PLAN".equals(plan.getOrderType()) ? "生产计划" : "订单不是生产计划类型：" + plan.getOrderNo()));
        boolean approved = ProductionOrderStatusEnum.APPROVED.getValue().equals(plan.getOrderStatus());
        blockers.add(item("PLAN_STATUS", "计划审批", approved,
                approved ? "计划已审批通过" : "仅已审批通过的生产计划可转为工单，当前状态: "
                        + (plan.getOrderStatus() == null ? "未知" : plan.getOrderStatus())));
        blockers.add(item("PLAN_PRODUCT", "产品一致", plan.getProductId() != null,
                plan.getProductId() != null ? "计划已关联产品" : "计划未关联产品，无法转工单"));
        BigDecimal remaining = planRemainingQuota(plan);
        blockers.add(item("REMAINING_QUANTITY", "剩余可下达数量", remaining.compareTo(BigDecimal.ZERO) > 0,
                remaining.compareTo(BigDecimal.ZERO) > 0
                        ? "剩余可下达 " + remaining.stripTrailingZeros().toPlainString()
                        : "计划已无可下达数量"));
        if (plan.getSalesOrderId() != null) {
            var salesOrder = salesOrderMapper.selectById(plan.getSalesOrderId());
            var status = salesOrder == null ? null
                    : com.jjx.sales.enums.SalesOrderStatusEnum.getByValueSafe(salesOrder.getOrderStatus()).orElse(null);
            boolean confirmed = status != null && (status == com.jjx.sales.enums.SalesOrderStatusEnum.CONFIRMED
                    || status == com.jjx.sales.enums.SalesOrderStatusEnum.IN_PRODUCTION)
                    && customerReceiptQuery.existsForOrder(plan.getSalesOrderId());
            blockers.add(item("CUSTOMER_RECEIPT", "客户回签/订单已确认", confirmed,
                    confirmed ? "客户回签已确认" : "客户回签确认后才能转工单，当前状态："
                            + (status == null ? "未知" : status.getLabel())));
        }
        String specMessage;
        boolean specOk = false;
        try {
            workSpecBindingService.requirePublished(plan.getProductId(), plan.getWorkSpecVersionId());
            specOk = true;
            specMessage = "已锁定已发布作业规范版本";
        } catch (BusinessException error) {
            specMessage = error.getMessage();
        }
        blockers.add(item("WORK_SPEC_VERSION", "作业规范版本", specOk, specMessage));

        boolean bomOk = true;
        String bomMessage = "BOM/工艺路线可用（作业规范版本内容）";
        try {
            if (plan.getBomId() == null && plan.getRoutingId() == null) {
                bomOk = false;
                bomMessage = "计划未关联BOM/工艺路线（仅提醒，不阻断）";
            } else if (plan.getBomId() != null) {
                productionBomResolver.resolve(plan);
            }
        } catch (BusinessException error) {
            unverifiedCodes.add("BOM_ROUTING");
            bomOk = false;
            bomMessage = error.getMessage() + "（仅提醒，不阻断）";
        }
        warnings.add(item("BOM_ROUTING", "BOM/工艺路线", bomOk, bomMessage));

        if (manufacturingRequirementService != null && plan.getProductId() != null
                && plan.getPlannedQuantity() != null && plan.getPlannedQuantity().compareTo(BigDecimal.ZERO) > 0) {
            try {
                var request = new com.jjx.production.domain.dto.RequirementPreviewRequest();
                request.setProductId(plan.getProductId());
                request.setBomId(plan.getBomId());
                request.setQuantity(plan.getPlannedQuantity());
                request.setDemandDate(plan.getPlanEndDate() == null ? LocalDate.now() : plan.getPlanEndDate());
                request.setWarehouseId(null);
                var summary = manufacturingRequirementService.preview(request);
                if (summary != null) {
                    var productReq = summary.getProductRequirement();
                    BigDecimal needProduce = productReq == null ? plan.getPlannedQuantity() : productReq.getProductionQtyApprox();
                    boolean finishedOk = needProduce == null || needProduce.compareTo(BigDecimal.ZERO) <= 0;
                    warnings.add(item("FINISHED_STOCK", "成品可用性", finishedOk,
                            finishedOk ? "成品现货可满足" : "成品现货不足，需生产（仅提醒，不阻断）"));
                    BigDecimal semiGap = BigDecimal.ZERO;
                    List<String> semiCodes = new ArrayList<>();
                    if (summary.getSemiCoverage() != null && !summary.getSemiCoverage().isEmpty()) {
                        BigDecimal semiDemand = summary.getSemiDemandQuantity();
                        BigDecimal semiCovered = summary.getSemiCoveredQuantity();
                        if (semiDemand != null && semiCovered != null) {
                            semiGap = semiDemand.subtract(semiCovered).max(BigDecimal.ZERO);
                        } else {
                            // 兼容旧快照：没有汇总字段时以每行组合后剩余为准
                            for (var coverage : summary.getSemiCoverage()) {
                                if (coverage != null && coverage.getGapQty() != null
                                        && coverage.getGapQty().compareTo(semiGap) > 0) {
                                    semiGap = coverage.getGapQty();
                                }
                            }
                        }
                        for (var coverage : summary.getSemiCoverage()) {
                            if (coverage != null && coverage.getMaterialCode() != null) {
                                semiCodes.add(coverage.getMaterialCode());
                            }
                        }
                    }
                    warnings.add(item("SEMI_AVAILABILITY", "半成品可用性",
                            semiGap.compareTo(BigDecimal.ZERO) <= 0,
                            semiGap.compareTo(BigDecimal.ZERO) <= 0 ? "半成品可用性满足（按项目材料逐项抵扣）"
                                    : "半成品缺口：" + String.join("、", semiCodes) + "（仅提醒，不阻断；已覆盖部分不展开下层原料）"));
                    List<String> shortage = new ArrayList<>();
                    if (summary.getLines() != null) {
                        for (var line : summary.getLines()) {
                            if (line != null && line.getGapQtyApprox() != null
                                    && line.getGapQtyApprox().compareTo(BigDecimal.ZERO) > 0) {
                                shortage.add(line.getMaterialCode() == null
                                        ? ("物料#" + line.getMaterialId()) : line.getMaterialCode());
                            }
                        }
                    }
                    warnings.add(item("MATERIAL_AVAILABILITY", "原料可用性", shortage.isEmpty(),
                            shortage.isEmpty() ? "原料库存可满足（含在制/已批准采购）"
                                    : "原料缺口 " + shortage.size() + " 种：" + String.join("、", shortage)
                                    + "（按BOM展开净算；仅提醒，不阻断）"));
                    warnings.add(item("ORDER_KIT", "本单齐套", shortage.isEmpty() && semiGap.compareTo(BigDecimal.ZERO) <= 0,
                            shortage.isEmpty() && semiGap.compareTo(BigDecimal.ZERO) <= 0 ? "本单齐套"
                                    : "本单存在成本/半成品/原料缺口（仅提醒，不阻断）"));
                }
            } catch (Exception error) {
                unverifiedCodes.add("ORDER_KIT");
                warnings.add(item("ORDER_KIT", "本单齐套", false,
                        "制造需求试算失败：" + error.getMessage() + "（仅提醒，不阻断）"));
            }
        }
        if (printKitService != null) {
            List<String> messages = new ArrayList<>();
            try {
                Map<String, Object> kit = printKitService.orderKit(plan.getOrderId());
                kitResult=kit;
                if (!Boolean.TRUE.equals(kit.get("verified"))) {
                    Object msg = kit.get("verificationMessage");
                    messages.add(msg == null ? "印刷资料未核验" : String.valueOf(msg));
                }
                Object rawGaps = kit.get("gaps");
                if (rawGaps instanceof List<?> gaps) {
                    for (Object raw : gaps) {
                        if (raw instanceof Map<?, ?> gap) {
                            messages.add(printGapMessage(gap));
                        }
                    }
                }
                Object rawWarnings = kit.get("warnings");
                if (rawWarnings instanceof List<?> rows) {
                    for (Object raw : rows) {
                        if (raw != null) messages.add(String.valueOf(raw));
                    }
                }
            } catch (Exception error) {
                unverifiedCodes.add("PRINT_RESOURCE");
                messages.add("印刷资源预检失败：" + error.getMessage());
            }
            warnings.add(item("PRINT_RESOURCE", "刀模/网版/油墨/菲林", messages.isEmpty(),
                    messages.isEmpty() ? "刀模/网版/油墨/菲林未发现预警"
                            : String.join("；", messages) + "（仅提醒，不阻断）"));
        }
        var result = com.jjx.production.domain.vo.ProductionPlanConvertCheckVO.builder()
                .planId(plan.getOrderId()).planNo(plan.getOrderNo()).salesOrderId(plan.getSalesOrderId())
                .blocked(blockers.stream().anyMatch(item -> !item.isPassed()))
                .blockers(blockers).warnings(warnings).build();
        result.setUnverifiedCodes(unverifiedCodes);
        result.setResourcesVerified(kitResult!=null && Boolean.TRUE.equals(kitResult.get("verified")));
        if (kitResult!=null) {
            if (kitResult.get("checks") instanceof List<?> checks) result.setResourceChecks(checks.stream()
                    .filter(Map.class::isInstance).map(row -> new java.util.LinkedHashMap<String,Object>((Map<String,Object>)row)).map(row -> (Map<String,Object>)row).toList());
            if (kitResult.get("warnings") instanceof List<?> rows) result.setResourceWarnings(rows.stream().map(String::valueOf).toList());
        }
        result.setInk(kitResult==null || planInkReadModel==null
                ? com.jjx.production.query.ProductionPlanInkReadModel.unknown("油墨需求未核验，请重试") : planInkReadModel.fromKit(kitResult));
        return result;
    }

    private static com.jjx.sales.domain.vo.PlanCheckItemVO item(String code, String label,
                                                                 boolean passed, String message) {
        return com.jjx.sales.domain.vo.PlanCheckItemVO.builder()
                .code(code).label(label).passed(passed).message(message).build();
    }

    private static String printGapMessage(Map<?, ?> gap) {
        String type = String.valueOf(gap.get("resourceType"));
        Object name = gap.get("resourceName");
        Object code = gap.get("resourceCode");
        String label = name == null || String.valueOf(name).isBlank()
                ? (code == null ? "" : String.valueOf(code)) : String.valueOf(name);
        return switch (type) {
            case "SCREEN_PLATE" -> "缺可用网版覆盖的样式 " + label;
            case "FILM_COPY" -> "缺可用菲林片 " + label;
            case "INK" -> "缺油墨色号 " + (code == null ? label : String.valueOf(code));
            default -> "资源缺口 " + label;
        };
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<Long> convertPlanToWorkOrders(ConvertPlanToWorkOrdersDTO dto) {
        log.info("计划转工单: planId={}, count={}", dto.getPlanId(), dto.getWorkOrders().size());

        // 校验计划是否存在
        ProductionOrder plan = getById(dto.getPlanId());
        if (plan == null) {
            throw new BusinessException("生产计划不存在: " + dto.getPlanId());
        }
        if (!"PLAN".equals(plan.getOrderType())) {
            throw new BusinessException("订单不是生产计划类型，无法转换: " + plan.getOrderNo());
        }
        // 039⑤：仅已批准计划可转（2026-08-11 统一：审批动作只维护 orderStatus，2=已批准）
        if (plan.getOrderStatus() == null || plan.getOrderStatus() != 2) {
            throw new BusinessException("仅已审批通过的生产计划可转为工单，当前状态: " + (plan.getOrderStatus() == null ? "未知" : plan.getOrderStatus()));
        }
        // 021：客户回签/订单已确认仍为业务前置（关联销售订单时）。
        if (plan.getSalesOrderId() != null) {
            var salesOrder = salesOrderMapper.selectById(plan.getSalesOrderId());
            var orderStatus = salesOrder == null ? null
                    : com.jjx.sales.enums.SalesOrderStatusEnum.getByValueSafe(salesOrder.getOrderStatus()).orElse(null);
            boolean receiptOk = orderStatus != null
                    && (orderStatus == com.jjx.sales.enums.SalesOrderStatusEnum.CONFIRMED
                        || orderStatus == com.jjx.sales.enums.SalesOrderStatusEnum.IN_PRODUCTION)
                    && customerReceiptQuery.existsForOrder(plan.getSalesOrderId());
            if (!receiptOk) {
                throw new BusinessException("客户回签确认后才能转为工单，当前状态："
                        + (orderStatus == null ? "未知" : orderStatus.getLabel()));
            }
        }
        // WP-E-BUG-01：可下达数量 = 计划数量 - 已成功下达的有效子工单数量（动态计算，不信任持久化 remaining_quantity）
        // 有效子工单 = WORK_ORDER 且非 CANCELLED（取消的工单不占额度，释放后重新可下达）
        // 持久化 remaining_quantity 仅作为历史兼容回退（脏数据不再影响判定）
        BigDecimal plannedQty = plan.getPlannedQuantity() != null ? plan.getPlannedQuantity() : BigDecimal.ZERO;
        BigDecimal issuedQty = sumEffectiveWorkOrderQuantity(plan.getOrderId());
        BigDecimal availableQty = plannedQty.subtract(issuedQty);
        if (availableQty.compareTo(BigDecimal.ZERO) < 0) {
            availableQty = BigDecimal.ZERO;
        }
        BigDecimal sumQty = BigDecimal.ZERO;
        for (ConvertPlanToWorkOrdersDTO.WorkOrderItem item : dto.getWorkOrders()) {
            if (item.getPlannedQuantity() != null) {
                sumQty = sumQty.add(item.getPlannedQuantity());
            }
        }
        if (sumQty.compareTo(availableQty) > 0) {
            throw new BusinessException("子工单数量合计" + sumQty.stripTrailingZeros().toPlainString()
                    + "超过计划剩余可下达数量" + availableQty.stripTrailingZeros().toPlainString() + "，请调整");
        }
        if (sumQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("转工单数量必须大于 0");
        }
        // 021：BOM/工艺路线属于作业规范版本内容，不再单独作为阻断项；仅记录预警。
        if (plan.getBomId() != null) {
            try {
                productionBomResolver.resolve(plan);
            } catch (BusinessException error) {
                log.warn("计划{} BOM 校验提示（不阻断转工单）: {}", plan.getOrderNo(), error.getMessage());
            }
        }
        Long planWorkSpecVersionId = plan.getWorkSpecVersionId();
        if (planWorkSpecVersionId == null) {
            throw new BusinessException("计划尚未锁定作业规范版本，不能转工单");
        }
        // 021：作业规范版本已发布是唯一资料阻断项，在创建任何工单前先校验。
        workSpecBindingService.requirePublished(plan.getProductId(), planWorkSpecVersionId);
        for (ConvertPlanToWorkOrdersDTO.WorkOrderItem item : dto.getWorkOrders()) {
            if (item.getPlannedQuantity() == null || item.getPlannedQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException("拆分数量必须大于 0");
            }
            if (!java.util.Objects.equals(plan.getProductId(), item.getProductId())) {
                throw new BusinessException("工单产品必须与来源计划一致，不能继承其他产品的BOM和工艺路线");
            }
            if (item.getWorkSpecVersionId() != null
                    && !java.util.Objects.equals(planWorkSpecVersionId, item.getWorkSpecVersionId())) {
                throw new BusinessException("工单必须继承计划锁定的作业规范版本，不能另选版本");
            }
        }

        // dev-20261215-004：原料占用统一在生成计划动作尝试，转工单不再重复 confirmReserve。
        List<Long> createdOrderIds = new ArrayList<>();

        for (ConvertPlanToWorkOrdersDTO.WorkOrderItem item : dto.getWorkOrders()) {

            // 生成工单编号（V1 修复：基于该计划历史所有子工单最大后缀+1，不复用已取消/完成/关闭的编号）
            String workOrderNo = generateWorkOrderNo(plan);

            // 创建工单
            ProductionOrder workOrder = new ProductionOrder();
            workOrder.setOrderNo(workOrderNo);
            workOrder.setOrderType("WORK_ORDER");
            workOrder.setParentOrderId(plan.getOrderId());
            // 2026-08-18：继承计划 traceId（原缺失导致工单/领料单链路断）
            workOrder.setTraceId(plan.getTraceId());
            workOrder.setSalesOrderId(plan.getSalesOrderId());
            workOrder.setSalesOrderNo(plan.getSalesOrderNo());
            workOrder.setProductId(item.getProductId());
            workOrder.setProductCode(item.getProductCode());
            workOrder.setProductName(item.getProductName());
            workOrder.setProductSpec(plan.getProductSpec());
            workOrder.setProductUnit(plan.getProductUnit());
            workOrder.setPlannedQuantity(item.getPlannedQuantity());
            workOrder.setCompletedQuantity(BigDecimal.ZERO);
            workOrder.setRemainingQuantity(item.getPlannedQuantity());
            workOrder.setPlanStartDate(item.getPlanStartDate());
            workOrder.setPlanEndDate(item.getPlanEndDate());
            workOrder.setOrderStatus(ProductionOrderStatusEnum.PLANNED.getValue()); // 2026-08-11：计划转工单=排期确定，直接已计划，可启动
            workOrder.setPriority(item.getPriority() != null ? item.getPriority() : "MEDIUM");
            workOrder.setDepartmentId(plan.getDepartmentId());
            workOrder.setDepartmentName(plan.getDepartmentName());
            workOrder.setRemark(item.getRemark());
            // 继承计划指定的 BOM 版本和工艺路线；产品切换当前版本不改变本工单。
            workOrder.setBomId(plan.getBomId());
            workOrder.setRoutingId(plan.getRoutingId());
            workOrder.setRoutingCode(plan.getRoutingCode());

            // 计划转工单继承计划锁定的版本，不在下达阶段重新取最新发布版本。
            workOrder.setWorkSpecVersionId(workSpecBindingService.bindOnIssue(
                    workOrder.getProductId(), planWorkSpecVersionId));
            save(workOrder);
            createdOrderIds.add(workOrder.getOrderId());

            // 生成工序执行记录（基于工艺路线）
            generateOperationExecutions(workOrder.getOrderId(), plan.getRoutingId(),
                    workOrder.getPlannedQuantity(), item.getPlanStartDate(), item.getPlanEndDate());

            log.info("工单已生成: {} (计划: {})", workOrderNo, plan.getOrderNo());
        }

        // V1 验收：转出成功 → 扣减计划剩余可下达数量（不再置 CLOSED，保留计划可再次转工单）
        BigDecimal newRemaining = availableQty.subtract(sumQty);
        plan.setRemainingQuantity(newRemaining);
        // 计划数量扣减后为 0 时置 CLOSED（语义：已全部下达），取消回补时自动恢复可转
        if (newRemaining.compareTo(BigDecimal.ZERO) <= 0) {
            plan.setOrderStatus(ProductionOrderStatusEnum.CLOSED.getValue());
        } else {
            plan.setOrderStatus(ProductionOrderStatusEnum.APPROVED.getValue());
        }
        updateById(plan);

        return createdOrderIds;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateOrderStatus(Long orderId, Integer newStatus, String remark) {
        log.info("更新订单状态: orderId={}, newStatus={}", orderId, newStatus);

        // V1 Release Fix：禁止通过通用状态修改直接进入 COMPLETED（防绕过 FQC gate）
        // 订单正式完成只能走 completeOrder（含工序完成/FQC PASS/完工数量/入库链完整业务 gate）
        if (ProductionOrderStatusEnum.COMPLETED.getValue().equals(newStatus)) {
            throw new BusinessException("请使用生产订单完成操作完成工单（完工需通过工序完成/完工质检/数量校验）");
        }

        ProductionOrder order = productionOrderMapper.selectForUpdate(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在: " + orderId);
        }

        // 状态流转校验
        validateStatusTransition(order.getOrderStatus(), newStatus);
        // 021：计划审批前必须已锁定并发布作业规范版本（资料不齐允许计划存在，但不得审批）。
        if ("PLAN".equals(order.getOrderType())
                && ProductionOrderStatusEnum.APPROVED.getValue().equals(newStatus)) {
            workSpecBindingService.requirePublished(order.getProductId(), order.getWorkSpecVersionId());
        }

        Integer oldStatus = order.getOrderStatus();
        ProductionOrder before = new ProductionOrder();
        org.springframework.beans.BeanUtils.copyProperties(order, before);
        order.setOrderStatus(newStatus);
        workSpecBindingService.prepareUpdate(before, order);
        if (remark != null) {
            order.setRemark(remark);
        }

        // 如果启动了，记录实际开始时间
        if (ProductionOrderStatusEnum.IN_PROGRESS.getValue().equals(newStatus) && order.getActualStartTime() == null) {
            order.setActualStartTime(LocalDateTime.now());
        }
        // V1 Release Fix：COMPLETED 分支已不可达（上面拦截），完成时间由 completeOrder 维护

        boolean updated = updateById(order);
        if (updated && java.util.Set.of(ProductionOrderStatusEnum.CANCELLED.getValue(),ProductionOrderStatusEnum.CLOSED.getValue(),
                ProductionOrderStatusEnum.REJECTED.getValue(),ProductionOrderStatusEnum.OVERDUE.getValue()).contains(newStatus)) {
            manufacturingAllocations.invalidateSourceOrder(com.jjx.production.enums.ManufacturingRequirementEnums.SupplyType.PRODUCTION,orderId,"来源工单取消/驳回/关闭/超期");
        }

        // dev-20261215-004：原料占用统一在生成计划动作尝试；计划审批/转工单不再自动 confirmReserve。
        // 计划取消/驳回（仅最后一个活动 PLAN 消失时）释放订单级成品预留 + 原料占用。
        if (updated && "PLAN".equals(order.getOrderType())
                && (ProductionOrderStatusEnum.CANCELLED.getValue().equals(newStatus)
                    || ProductionOrderStatusEnum.REJECTED.getValue().equals(newStatus))
                && !newStatus.equals(oldStatus)) {
            releasePlanResourcesOnTerminal(order,
                    ProductionOrderStatusEnum.CANCELLED.getValue().equals(newStatus)
                            ? "生产计划取消释放资源占用" : "生产计划驳回释放资源占用");
        }

        // V1 验收：通过通用状态更新取消工单 → 释放计划占用（幂等：仅首次从非 CANCELLED → CANCELLED）
        if (updated && ProductionOrderStatusEnum.CANCELLED.getValue().equals(newStatus)
                && !ProductionOrderStatusEnum.CANCELLED.getValue().equals(oldStatus)) {
            releasePlanQuotaOnCancel(order);
            notifyInkDemandCancelled(orderId);
        }
        return updated;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean batchUpdateOrderStatus(List<Long> orderIds, Integer newStatus, String remark) {
        log.info("批量更新订单状态: count={}, newStatus={}", orderIds.size(), newStatus);
        for (Long orderId : orderIds) {
            updateOrderStatus(orderId, newStatus, remark);
        }
        return true;
    }

    /**
     * WP-E-BUG-01：汇总计划下已成功下达的有效子工单数量
     * 有效 = WORK_ORDER 且非 CANCELLED（含 PLANNED/进行中/已完成等）；取消工单不占额度
     */
    private BigDecimal sumEffectiveWorkOrderQuantity(Long planId) {
        if (planId == null) return BigDecimal.ZERO;
        try {
            List<ProductionOrder> children = productionOrderMapper.selectList(
                    new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<ProductionOrder>()
                            .select("planned_quantity")
                            .eq("parent_order_id", planId)
                            .ne("order_status", ProductionOrderStatusEnum.CANCELLED.getValue()));
            BigDecimal sum = BigDecimal.ZERO;
            if (children != null) {
                for (ProductionOrder c : children) {
                    if (c.getPlannedQuantity() != null) {
                        sum = sum.add(c.getPlannedQuantity());
                    }
                }
            }
            return sum;
        } catch (Exception e) {
            log.warn("汇总计划子工单数量失败 planId={}: {}", planId, e.getMessage());
            return BigDecimal.ZERO;
        }
    }

    /**
     * WP-E-BUG-01：计划剩余可下达数量（动态）＝ 计划数量 - 已下达有效子工单数量
     * 供查询 VO 展示；与 convertPlanToWorkOrders 判定口径一致
     */
    private BigDecimal planRemainingQuota(ProductionOrder plan) {
        if (plan == null) return BigDecimal.ZERO;
        BigDecimal planned = plan.getPlannedQuantity() != null ? plan.getPlannedQuantity() : BigDecimal.ZERO;
        BigDecimal issued = sumEffectiveWorkOrderQuantity(plan.getOrderId());
        BigDecimal remaining = planned.subtract(issued);
        return remaining.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : remaining;
    }

    /** WP-E-BUG-01：批量填充 PLAN 行剩余可下达（动态口径） */
    private void fillPlanRemainingQuota(List<ProductionOrderVO> vos) {
        if (vos == null) return;
        for (ProductionOrderVO vo : vos) {
            if ("PLAN".equals(vo.getOrderType())) {
                ProductionOrder plan = getById(vo.getOrderId());
                if (plan != null) {
                    vo.setRemainingQuantity(planRemainingQuota(plan));
                }
            }
        }
    }

    /** Project customer-accepted concession into work-order completion without changing the ledger row. */
    private void applyAcceptedConcessionCompletion(List<ProductionOrderVO> vos) {
        if (vos == null) return;
        for (ProductionOrderVO vo : vos) {
            applyAcceptedConcessionCompletion(vo);
        }
    }

    private void applyAcceptedConcessionCompletion(ProductionOrderVO vo) {
        if (vo == null || vo.getOrderId() == null || !"WORK_ORDER".equals(vo.getOrderType())) return;
        com.jjx.quality.dto.FqcCompletionSummary fqc = qualityLotService.summarizeEffectiveFqc(vo.getOrderId());
        BigDecimal completed = OrderCompletionStageResolver.completedQuantity(
                vo.getCompletedQuantity(), fqc.getQualifiedTotal(), fqc.getConcessionTotal());
        if (vo.getCompletedQuantity() != null && completed.compareTo(vo.getCompletedQuantity()) <= 0) return;

        vo.setCompletedQuantity(completed);
        BigDecimal planned = vo.getPlannedQuantity();
        if (planned != null) {
            vo.setRemainingQuantity(planned.subtract(completed).max(BigDecimal.ZERO));
            if (planned.signum() > 0) {
                vo.setCompletionPercentage(completed.divide(planned, 4, java.math.RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100)));
            }
        }
    }

    /**
     * 生成工单编号: WO-{计划编号}-{序号}
     */
    /**
     * 生成工单编号（dev-20260923-029 单号第 5 批 A 方案：两套工单号合一）。
     *
     * <p>不再走 {@code WO-<计划号>-NN} 派生路径（原「订单流转」路线），统一调用号段服务
     * {@code biz_no_rule.production_order}（前缀 WO + yyMMdd + 3 位日流水，形如 {@code WO260923001}），
     * 与「转量产」路径同一格式、同一计数器，不会撞号。</p>
     *
     * <p>历史：旧派生实现 = 查该计划全部子单取最大后缀 + 1（V1 修复）；已停用，存量老号不追改。</p>
     */
    private String generateWorkOrderNo(ProductionOrder plan) {
        return redisSequenceService.generateBusinessNumberByType("production_order", "WO", "yyMMdd", 3);
    }

    /**
     * 根据工艺路线生成工序执行记录
     */
    private void generateOperationExecutions(Long orderId, Long routingId, java.math.BigDecimal orderPlannedQuantity,
                                              LocalDate planStartDate, LocalDate planEndDate) {
        if (routingId == null) {
            log.warn("工单 {} 未指定工艺路线，跳过工序生成", orderId);
            return;
        }

        // 查询工艺路线下的所有工序
        // dev-20260929-027：process_order 是「组内序号」（历史档案按 面板/上线/下线 分组各自从 1），
        // 工序先后必须按 (workflow_seq, process_order) 排；execution 自己的 process_order 仍是整单连续序号（见下方 i + 1）。
        List<EngineeringRoutingItem> routingItems = productRoutingItemMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<EngineeringRoutingItem>()
                        .eq(EngineeringRoutingItem::getRoutingId, routingId)
                        .orderByAsc(EngineeringRoutingItem::getWorkflowSeq)
                        .orderByAsc(EngineeringRoutingItem::getProcessOrder)
        );

        if (routingItems.isEmpty()) {
            log.warn("工艺路线 {} 下没有工序，跳过工序生成", routingId);
            return;
        }

        // 2026-09-05 父子结构：父行 = 工序（1 父行 → 1 execution）；子行 = 组合作业项（合并进 jobs 快照）
        // 兼容：纯平铺旧数据（无任何子行）回退按行生成
        boolean hasChildRows = routingItems.stream().anyMatch(i -> i.getParentId() != null);
        java.util.List<EngineeringRoutingItem> opRows = hasChildRows
                ? routingItems.stream().filter(i -> i.getParentId() == null)
                .collect(java.util.stream.Collectors.toList())
                : routingItems;
        if (opRows.isEmpty()) {
            log.warn("工艺路线 {} 只有子行无父行（数据异常），跳过工序生成", routingId);
            return;
        }
        java.util.Map<Long, java.util.List<EngineeringRoutingItem>> jobMap = hasChildRows
                ? routingItems.stream().filter(i -> i.getParentId() != null)
                .collect(java.util.stream.Collectors.groupingBy(EngineeringRoutingItem::getParentId))
                : java.util.Collections.emptyMap();

        long daySpan = planStartDate != null && planEndDate != null ?
                java.time.temporal.ChronoUnit.DAYS.between(planStartDate, planEndDate) : 0;
        long totalSteps = opRows.size();
        long daysPerStep = totalSteps > 0 ? Math.max(1, daySpan / totalSteps) : 1;

        for (int i = 0; i < opRows.size(); i++) {
            EngineeringRoutingItem item = opRows.get(i);

            ProductionOperationExecution execution = new ProductionOperationExecution();
            execution.setOrderId(orderId);
            execution.setProcessId(item.getProcessId());
            // 2026-08-12：印刷等自定义工序透传 大类/名称/计划参数（生产侧接入）
            execution.setMajorCategory(item.getMajorCategory() != null ? item.getMajorCategory() : "ASSEMBLY");
            execution.setProcessName(item.getProcessName());
            // P10：记录对应路线明细行，供开工时核对工单固定印刷要求
            execution.setRoutingItemId(item.getItemId());
            // 组合工序：父行 params 保留，子作业合并为 jobs 快照（2026-09-05）
            java.util.List<EngineeringRoutingItem> jobs = jobMap.get(item.getItemId());
            String params = item.getCustomProcessParams();
            if (jobs != null && !jobs.isEmpty()) {
                cn.hutool.json.JSONObject merged = new cn.hutool.json.JSONObject();
                if (params != null && !params.isBlank()) {
                    try {
                        merged = new cn.hutool.json.JSONObject(params);
                    } catch (Exception ignored) {
                        // 非法 JSON 忽略，用空对象重建
                    }
                }
                cn.hutool.json.JSONArray jobArr = new cn.hutool.json.JSONArray();
                for (EngineeringRoutingItem j : jobs) {
                    cn.hutool.json.JSONObject jo = new cn.hutool.json.JSONObject();
                    jo.set("processId", j.getProcessId());
                    jo.set("name", j.getProcessName());
                    if (j.getCustomLaborHours() != null) {
                        jo.set("laborHours", j.getCustomLaborHours());
                    }
                    if (j.getCustomMachineHours() != null) {
                        jo.set("machineHours", j.getCustomMachineHours());
                    }
                    if (j.getCustomProcessParams() != null) {
                        jo.set("params", j.getCustomProcessParams());
                    }
                    jobArr.add(jo);
                }
                merged.set("jobs", jobArr);
                params = merged.toString();
            }
            execution.setCustomProcessParams(params);
            // 工单工序序号 = 整单连续序号（组内序号只用于工艺路线明细展示；报工「前道已完成」判定依赖整单递增）
            execution.setProcessOrder(i + 1);

            // WP-E2E-BUG-01 修复：转工单生成的所有 Execution 一律 PENDING/待执行
            // 转工单不得自动启动首道工序；只有正式"开始"动作（startExecution）才能进入 EXECUTING
            execution.setExecutionStatus(com.jjx.production.enums.ExecutionStatusEnum.PENDING.getValue());

            // 按工序分配时间
            if (planStartDate != null && planEndDate != null) {
                LocalDate stepStart = planStartDate.plusDays(i * daysPerStep);
                LocalDate stepEnd = i == opRows.size() - 1 ?
                        planEndDate : planStartDate.plusDays((i + 1) * daysPerStep - 1);
                execution.setPlannedStartTime(stepStart.atStartOfDay());
                execution.setPlannedEndTime(stepEnd.atTime(23, 59, 59));
            }

            // V1 Bug#1 修复：工序计划数量默认继承订单计划数量（当前无工序级独立数量模型）
            // input_quantity 即“工序计划数量”语义（前端“计划数量”列直接显示）
            if (orderPlannedQuantity != null) {
                execution.setInputQuantity(orderPlannedQuantity);
            } else {
                execution.setInputQuantity(java.math.BigDecimal.ZERO);
            }

            execution.setActualLaborHours(BigDecimal.ZERO);
            execution.setActualMachineHours(BigDecimal.ZERO);

            productionOperationExecutionMapper.insert(execution);

            // 统一生产任务模型：计划转工单生成 Execution 时，同事务初始化唯一 First Task。
            // createFirstTask 由 uk_exec_first 保证重复调用幂等。
            productionTaskService.createFirstTask(execution.getExecutionId(), execution.getInputQuantity());
        }

        log.info("已为工单 {} 生成 {} 个工序执行记录", orderId, opRows.size());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateOrderPlanDate(Long orderId, String planStartDate, String planEndDate) {
        ProductionOrder order = baseMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("订单不存在: " + orderId);
        }
        if (planStartDate != null && !planStartDate.isEmpty()) {
            order.setPlanStartDate(LocalDate.parse(planStartDate));
        }
        if (planEndDate != null && !planEndDate.isEmpty()) {
            if(!java.util.Objects.equals(LocalDate.parse(planEndDate),order.getPlanEndDate()))manufacturingAllocations.assertSourceEditable(
                    com.jjx.production.enums.ManufacturingRequirementEnums.SupplyType.PRODUCTION,orderId);

            order.setPlanEndDate(LocalDate.parse(planEndDate));
        }
        return baseMapper.updateById(order) > 0;
    }

    /**
     * 校验状态流转是否合法
     */
    private void validateStatusTransition(Integer currentStatus, Integer newStatus) {
        if (currentStatus.equals(newStatus)) return;

        int cs = currentStatus;
        int ns = newStatus;

        if (cs == 0) { // DRAFT
            if (ns != 1 && ns != 9) throw new BusinessException("草稿状态只能转为待审批或已取消");
        } else if (cs == 1) { // PENDING_APPROVAL
            if (ns != 2 && ns != 3 && ns != 9) throw new BusinessException("待审批状态只能转为已审批、已驳回或已取消");
        } else if (cs == 2) { // APPROVED
            if (ns != 6 && ns != 9) throw new BusinessException("已审批状态只能转为进行中或已取消");
        } else if (cs == 4) { // PLANNED
            if (ns != 6 && ns != 9) throw new BusinessException("已计划状态只能转为进行中或已取消");
        } else if (cs == 5) { // PENDING_START
            if (ns != 6 && ns != 9) throw new BusinessException("待开始状态只能转为进行中或已取消");
        } else if (cs == 6) { // IN_PROGRESS
            if (ns != 8 && ns != 7 && ns != 9) throw new BusinessException("进行中状态只能转为已完成、已暂停或已取消");
        } else if (cs == 7) { // PAUSED
            if (ns != 6 && ns != 9) throw new BusinessException("已暂停状态只能转为进行中或已取消");
        } else if (cs == 8) { // COMPLETED
            if (ns != 10) throw new BusinessException("已完成状态只能转为已关闭");
        } else {
            throw new BusinessException("不支持的状态流转: " + currentStatus + " -> " + newStatus);
        }
    }
}
