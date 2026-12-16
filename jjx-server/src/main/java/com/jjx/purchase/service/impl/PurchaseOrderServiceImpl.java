package com.jjx.purchase.service.impl;

import com.jjx.purchase.domain.enums.PurchaseInquiryStatus;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.jjx.common.annotation.ExcelColumn;
import com.jjx.common.constant.LogActions;
import com.jjx.common.core.page.PageResult;
import com.jjx.common.exception.BusinessException;
import com.jjx.event.EventPublisher;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.purchase.converter.PurchaseConverter;
import com.jjx.purchase.domain.dto.*;
import com.jjx.purchase.domain.entity.PurchaseOrder;
import com.jjx.purchase.domain.entity.PurchaseOrderItem;
import com.jjx.common.enums.ApproveStatusEnum;
import com.jjx.purchase.domain.enums.PurchasePaymentStatusEnum;
import com.jjx.purchase.domain.enums.PurchaseExceptionEnum;
import com.jjx.purchase.domain.enums.PurchaseOrderStatusEnum;
import com.jjx.purchase.domain.enums.ReceiptStatusEnum;
import com.jjx.purchase.domain.vo.*;
import com.jjx.purchase.mapper.PurchaseOrderItemMapper;
import com.jjx.purchase.mapper.PurchaseOrderMapper;
import com.jjx.purchase.service.IPurchaseOrderService;
import com.jjx.system.annotation.Event;
import com.jjx.system.utils.SecurityUtils;
import com.jjx.system.service.ReviewFlowService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 采购订单服务实现类
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PurchaseOrderServiceImpl extends ServiceImpl<PurchaseOrderMapper, PurchaseOrder> implements IPurchaseOrderService {

    private final com.jjx.production.service.impl.ManufacturingRequirementAllocationService manufacturingAllocations;
    private final PurchaseOrderMapper orderMapper;
    private final PurchaseOrderItemMapper orderItemMapper;
    private final PurchaseConverter purchaseConverter;
    private final com.jjx.inventory.mapper.InventoryStockItemMapper stockItemMapper;
    private final com.jjx.inventory.mapper.InventoryStockMapper stockMapper;
    private final com.jjx.inventory.mapper.InventoryTransactionMapper transactionMapper;
    private final com.jjx.inventory.mapper.InventoryMaterialMapper materialMapper;
    private final com.jjx.inventory.mapper.InventoryWarehouseMapper warehouseMapper;
    private final com.jjx.inventory.service.InventoryInboundService inboundService;
    private final com.jjx.inventory.service.InventoryStockMutationService stockMutationService;
    private final com.jjx.inventory.service.InventoryItemService inventoryItemService;
    private final com.jjx.inventory.service.InventoryAlertService alertService;
    private final com.jjx.system.service.LogSaveService logSaveService;
    private final com.jjx.system.service.OperLogChangeRecorder changeRecorder;
    private final ReviewFlowService reviewFlowService;
    private final RedisSequenceService redisSequenceService;
    private final EventPublisher eventPublisher;
    private final com.jjx.purchase.service.PurchaseReceiptAttachmentService receiptAttachments;
    private final PurchaseProcessingService processingService;

    /**
     * 采购类事件统一发布（2026-09-21 dev-20260921-013 采购批）：
     * 手写 payload，bizNo 取业务单号/编码（删除类由调用方传入删除前取到的值）。
     */
    private void publishPurchaseOrderEvent(String eventCode, Long id, String knownNo) {
        PurchaseOrder entity = (id == null || knownNo != null) ? null : orderMapper.selectById(id);
        String no = knownNo != null ? knownNo : (entity == null ? null : entity.getOrderNo());
        java.util.Map<String, Object> payload = com.jjx.event.EventPublishSupport.payload(
                "purchase", id, no);
        com.jjx.event.EventPublishSupport.fireAfterCommit(eventPublisher, eventCode, payload);
    }

    @Override
    public PageResult<PurchaseOrderVO> page(PurchaseOrderQueryDTO queryDTO) {
        LambdaQueryWrapper<PurchaseOrder> wrapper = buildQueryWrapper(queryDTO);
        // 排序
        wrapper.orderByDesc(PurchaseOrder::getCreateTime).orderByDesc(PurchaseOrder::getOrderId);
        Page<PurchaseOrder> page = new Page<>(queryDTO.getPageNum(),queryDTO.getPageSize());
        orderMapper.selectPage(page,wrapper);
        List<PurchaseOrderVO> voList = purchaseConverter.toVOList(page.getRecords());

        return PageResult.of(page,voList);
    }

    @Override
    public PurchaseOrderVO selectOrderById(Long orderId) {
        PurchaseOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_FOUND);
        }

        PurchaseOrderVO orderVO = purchaseConverter.toVO(order);

        // 查询订单明细
        List<PurchaseOrderItemVO> itemVOs = selectOrderItemsById(orderId);
        orderVO.setItems(itemVOs);

        return orderVO;
    }

    @Override
    public List<PurchaseOrderItemVO> selectOrderItemList(Long orderId) {
        LambdaQueryWrapper<PurchaseOrderItem> wrapper = Wrappers.lambdaQuery();
        wrapper.eq(PurchaseOrderItem::getOrderId, orderId);
        wrapper.orderByAsc(PurchaseOrderItem::getItemOrder);
        List<PurchaseOrderItem> items = orderItemMapper.selectList(wrapper);
        return toItemVOListWithSupplierMaterialName(items);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int insertOrder(PurchaseOrderDTO orderDTO) {
        // DEV-664：计划单模式（saveAsPlan=true）——跳过供应商/明细强校验，plan_status=1
        boolean isPlan = Boolean.TRUE.equals(orderDTO.getSaveAsPlan());
        // 单号统一后端规则生成：前端漏传/自造一律兜底（2026-09-07 杜绝 PO-时间戳脏单）
        if (!isPlan && (orderDTO.getOrderNo() == null || orderDTO.getOrderNo().trim().isEmpty())) {
            orderDTO.setOrderNo(generateOrderNo());
        }
        if (!isPlan) {
            // 检查订单号是否唯一
            if (checkOrderNoUnique(orderDTO.getOrderNo())) {
                throw new BusinessException(PurchaseExceptionEnum.ORDER_NO_DUPLICATE);
            }

            // 验证供应商信息
            if (orderDTO.getSupplierId() == null || StringUtils.isEmpty(orderDTO.getSupplierName())) {
                throw new BusinessException(PurchaseExceptionEnum.SUPPLIER_INFO_INCOMPLETE);
            }

            // 验证订单明细
            if (orderDTO.getItems() == null || orderDTO.getItems().isEmpty()) {
                throw new BusinessException(PurchaseExceptionEnum.ORDER_ITEMS_EMPTY);
            }
            // 计算订单金额
            calculateOrderAmount(orderDTO);
        }

        // 转换实体
        PurchaseOrder order = purchaseConverter.toEntity(orderDTO);
        if (isPlan) {
            order.setPlanStatus(1);
            // DEV-664：计划单可无供应商，表字段 NOT NULL 用占位/默认值
            if (order.getSupplierId() == null) order.setSupplierId(0L);
            if (StringUtils.isEmpty(order.getSupplierName())) order.setSupplierName("待定供应商");
            if (order.getOrderDate() == null) order.setOrderDate(java.time.LocalDate.now());
            if (order.getExpectedDeliveryDate() == null) {
                order.setExpectedDeliveryDate(java.time.LocalDate.now().plusDays(7));
            }
            if (order.getOrderAmount() == null) order.setOrderAmount(java.math.BigDecimal.ZERO);
            if (order.getOrderTotalAmount() == null) order.setOrderTotalAmount(java.math.BigDecimal.ZERO);
        }

        // 链路追踪（DEV-568）：无上游则生成 UUID，有上游继承（DTO 透传）
        order.setTraceId(orderDTO.getTraceId() != null && !orderDTO.getTraceId().isEmpty()
                ? orderDTO.getTraceId() : UUID.randomUUID().toString().replace("-", ""));

        // 设置默认状态
        if (order.getApprovalStatus() == null) {
            order.setApprovalStatus(ApproveStatusEnum.DRAFT.getValue());
        }
        if (order.getReceiptStatus() == null) {
            order.setReceiptStatus(ReceiptStatusEnum.PENDING.getValue());
        }
        if (order.getPaymentStatus() == null) {
            order.setPaymentStatus(PurchasePaymentStatusEnum.PENDING.getValue());
        }
        if (order.getPaidAmount() == null) {
            order.setPaidAmount(BigDecimal.ZERO);
        }
        if (order.getUrgentFlag() == null) {
            order.setUrgentFlag(false);
        }

        // 保存订单
        int result = orderMapper.insert(order);
        if (result <= 0) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_SAVE_FAILED);
        }

        orderDTO.setOrderId(order.getOrderId());
        // 保存订单明细
        saveOrderItems(order.getOrderId(), orderDTO.getItems());

        // 2026-08-18：写创建日志（带 traceId）——采购单链路出现"创建"节点，
        // 后续审批/收货 @Log 可回退继承 traceId（原源头缺失致采购单流水全空）
        savePurchaseCreateLog(order);

        return result;
    }

    /**
     * 2026-08-18：采购订单创建日志（带 traceId，仿销售订单 saveOrderCreateLog）
     */
    private void savePurchaseCreateLog(PurchaseOrder order) {
        try {
            com.jjx.system.domain.entity.SysOperLog log = new com.jjx.system.domain.entity.SysOperLog();
            log.setOperGroupId(org.slf4j.MDC.get(com.jjx.common.filter.CorrelationIdFilter.MDC_KEY));
            log.setModule("purchase_order");
            log.setBusinessType(1); // 新增
            log.setOperUrl("order.create");
            log.setBizType("purchase_order");
            log.setAction("创建采购订单");
            log.setBizId(String.valueOf(order.getOrderId()));
            log.setTraceId(order.getTraceId());
            log.setBizStatus(PurchaseOrderStatusEnum.getByValue(order.getApprovalStatus()).getLabel());
            log.setOperParam("创建采购订单 " + order.getOrderNo() + "（" + order.getSupplierName() + "）");
            log.setStatus(1);
            log.setCreateTime(java.time.LocalDateTime.now());
            try {
                log.setUsername(com.jjx.system.utils.SecurityUtils.getUsername());
                log.setUserId(com.jjx.system.utils.SecurityUtils.getUserId());
                log.setRealName(com.jjx.system.utils.SecurityUtils.getRealName());
            } catch (Exception ignored) {
            }
            logSaveService.saveOperLog(log);
        } catch (Exception e) {
            log.warn("记录采购订单创建日志失败: {}", e.getMessage());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateOrder(PurchaseOrderDTO orderDTO) {
        manufacturingAllocations.assertSourceEditable(com.jjx.production.enums.ManufacturingRequirementEnums.SupplyType.PURCHASE, orderDTO.getOrderId());
        if (orderDTO.getOrderId() == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_ID_REQUIRED);
        }

        // 检查订单是否存在
        PurchaseOrder existingOrder = orderMapper.selectById(orderDTO.getOrderId());
        if (existingOrder == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_FOUND);
        }

        // 检查订单状态是否允许修改（只有草稿和已拒绝可修改）
        if (!Objects.equals(ApproveStatusEnum.DRAFT.getValue(), existingOrder.getApprovalStatus())
                && !Objects.equals(ApproveStatusEnum.REJECTED.getValue(), existingOrder.getApprovalStatus())) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_EDITABLE);
        }

        if (selectOrderItemEntities(orderDTO.getOrderId()).stream().anyMatch(i ->
                i.getProcessingPlan()!=null && i.getReceivedQuantity()!=null && i.getReceivedQuantity().signum()>0))
            throw new BusinessException("已有加工收货的采购单不能重建明细，请保留原始收货来源");

        // 验证供应商信息
        if (orderDTO.getSupplierId() == null || StringUtils.isEmpty(orderDTO.getSupplierName())) {
            throw new BusinessException(PurchaseExceptionEnum.SUPPLIER_INFO_INCOMPLETE);
        }

        // 验证订单明细
        if (orderDTO.getItems() == null || orderDTO.getItems().isEmpty()) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_ITEMS_EMPTY);
        }
        if (existingOrder.getOrderTax() != null && existingOrder.getOrderTax().signum() > 0
                && orderDTO.getItems().stream().anyMatch(item -> item.getTaxRate() == null))
            throw new BusinessException("历史订单未记录行税率，请确认各行税率后保存");
        // 计算订单金额
        calculateOrderAmount(orderDTO);

        // 转换实体
        PurchaseOrder order = purchaseConverter.toEntity(orderDTO);

        // 更新订单
        int result = orderMapper.updateById(order);
        if (result <= 0) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_UPDATE_FAILED);
        }

        // 2026-09-04：字段级变更流水（改前快照在删明细前取）
        java.util.List<PurchaseOrderItem> oldItems = orderItemMapper.selectList(
                new LambdaQueryWrapper<PurchaseOrderItem>().eq(PurchaseOrderItem::getOrderId, order.getOrderId()));
        java.util.List<String> changes = new java.util.ArrayList<>();
        diffMainFields(changes, existingOrder, orderDTO);
        diffItemFields(changes, oldItems, orderDTO.getItems());

        // 删除原有明细
        LambdaQueryWrapper<PurchaseOrderItem> deleteWrapper = Wrappers.lambdaQuery();
        deleteWrapper.eq(PurchaseOrderItem::getOrderId, order.getOrderId());
        orderItemMapper.delete(deleteWrapper);

        // 保存新的订单明细
        saveOrderItems(order.getOrderId(), orderDTO.getItems());

        // 记录变更日志（同销售订单/询价模式：operParam=人读摘要，detail=changes JSON）
        try {
            String bizStatus = existingOrder.getApprovalStatus() == null ? null
                    : ApproveStatusEnum.getByValue(existingOrder.getApprovalStatus()).getLabel();
            changeRecorder.recordUpdate("采购订单管理", "purchase_order.update", "purchase_order",
                    String.valueOf(order.getOrderId()), existingOrder.getTraceId(), bizStatus,
                    LogActions.PUR_ORDER_EDIT, changes);
        } catch (Exception e) {
            log.warn("记录采购订单修改变更日志失败: orderId={}, err={}", order.getOrderId(), e.getMessage());
        }

        return result;
    }

    /** 主表字段对比（白名单，旧实体 vs 编辑 DTO） */
    private void diffMainFields(java.util.List<String> changes, PurchaseOrder oldOrder, PurchaseOrderDTO dto) {
        changeRecorder.diff(changes, "供应商", oldOrder.getSupplierName(), dto.getSupplierName());
        changeRecorder.diff(changes, "订单类型", oldOrder.getOrderType(), dto.getOrderType());
        changeRecorder.diff(changes, "采购日期",
                changeRecorder.fmtDate(oldOrder.getOrderDate()), changeRecorder.fmtDate(dto.getOrderDate()));
        changeRecorder.diff(changes, "预计到货",
                changeRecorder.fmtDate(oldOrder.getExpectedDeliveryDate()),
                changeRecorder.fmtDate(dto.getExpectedDeliveryDate()));
        changeRecorder.diff(changes, "币种", oldOrder.getCurrency(), dto.getCurrency());
        changeRecorder.diff(changes, "交货方式", oldOrder.getDeliveryMethod(), dto.getDeliveryMethod());
        changeRecorder.diff(changes, "合同号", oldOrder.getContractNo(), dto.getContractNo());
        changeRecorder.diff(changes, "交货地址", oldOrder.getDeliveryAddress(), dto.getDeliveryAddress());
        changeRecorder.diff(changes, "加急", oldOrder.getUrgentFlag(), dto.getUrgentFlag());
        changeRecorder.diff(changes, "加急原因", oldOrder.getUrgentReason(), dto.getUrgentReason());
        changeRecorder.diff(changes, "备注", oldOrder.getRemark(), dto.getRemark());
    }

    /** 明细对比：按 物料ID+规格 匹配，记录 新增/删除/修改（数量/单价/税率） */
    private void diffItemFields(java.util.List<String> changes,
                                java.util.List<PurchaseOrderItem> oldItems,
                                java.util.List<com.jjx.purchase.domain.dto.PurchaseOrderItemDTO> newItems) {
        java.util.List<PurchaseOrderItem> olds = oldItems == null ? java.util.List.of() : oldItems;
        java.util.List<com.jjx.purchase.domain.dto.PurchaseOrderItemDTO> news = newItems == null ? java.util.List.of() : newItems;
        java.util.List<com.jjx.purchase.domain.dto.PurchaseOrderItemDTO> matchedNew = new java.util.ArrayList<>();
        for (PurchaseOrderItem old : olds) {
            String oldKey = itemKey(old.getMaterialId(), old.getMaterialCode(), old.getMaterialSpec());
            com.jjx.purchase.domain.dto.PurchaseOrderItemDTO hit = null;
            for (com.jjx.purchase.domain.dto.PurchaseOrderItemDTO n : news) {
                if (matchedNew.contains(n)) continue;
                String newKey = itemKey(n.getMaterialId(), n.getMaterialCode(), n.getMaterialSpec());
                if (newKey.equals(oldKey)) { hit = n; break; }
            }
            if (hit == null) {
                changes.add("明细删除:" + itemDesc(old.getMaterialName(), old.getMaterialCode()));
            } else {
                matchedNew.add(hit);
                String desc = itemDesc(hit.getMaterialName(), hit.getMaterialCode());
                changeRecorder.diffDecimal(changes, "明细[" + desc + "]数量",
                        old.getQuantity(), hit.getQuantity());
                changeRecorder.diffDecimal(changes, "明细[" + desc + "]单价",
                        old.getUnitPrice(), hit.getUnitPrice());
                // 2026-09-04：补 单位/询价信息（dev-1404 同类排查；taxRate 明细不落库无需比）
                changeRecorder.diff(changes, "明细[" + desc + "]单位", old.getUnit(), hit.getUnit());
                changeRecorder.diff(changes, "明细[" + desc + "]采购单位", old.getPurchaseUnit(), hit.getPurchaseUnit());
                changeRecorder.diff(changes, "明细[" + desc + "]采购数量", old.getPurchaseQuantity(), hit.getPurchaseQuantity());
                changeRecorder.diff(changes, "明细[" + desc + "]片宽", old.getPieceWidthMm(), hit.getPieceWidthMm());
                changeRecorder.diff(changes, "明细[" + desc + "]片长", old.getPieceLengthMm(), hit.getPieceLengthMm());
                changeRecorder.diff(changes, "明细[" + desc + "]税率", old.getTaxRate(), hit.getTaxRate());
                changeRecorder.diff(changes, "明细[" + desc + "]采购说明", old.getPurchaseRemark(), hit.getPurchaseRemark());
                changeRecorder.diff(changes, "明细[" + desc + "]单价含税", old.getPriceTaxInclusive(), hit.getPriceTaxInclusive());
                if (!Objects.equals(old.getProcessingPlan(),hit.getProcessingPlan())) changes.add("明细["+desc+"]加工方案已调整");
                changeRecorder.diff(changes, "明细[" + desc + "]价格单位", old.getPriceUnit(), hit.getPriceUnit());
                changeRecorder.diff(changes, "明细[" + desc + "]卷数", old.getRollCount(), hit.getRollCount());
                changeRecorder.diffDecimal(changes, "明细[" + desc + "]每卷长度(m)", old.getRollLengthM(), hit.getRollLengthM());
                changeRecorder.diffDecimal(changes, "明细[" + desc + "]卷宽(mm)", old.getRollWidthMm(), hit.getRollWidthMm());
                changeRecorder.diff(changes, "明细[" + desc + "]询价信息",
                        old.getInquiryInfo(), hit.getInquiryInfo());
            }
        }
        for (com.jjx.purchase.domain.dto.PurchaseOrderItemDTO n : news) {
            if (!matchedNew.contains(n)) {
                changes.add("明细新增:" + itemDesc(n.getMaterialName(), n.getMaterialCode()));
            }
        }
    }

    private String itemKey(Long materialId, String materialCode, String materialSpec) {
        return (materialId == null ? "" : materialId) + "|" + (materialCode == null ? "" : materialCode)
                + "|" + (materialSpec == null ? "" : materialSpec);
    }

    private String itemDesc(String materialName, String materialCode) {
        return (materialName == null ? "" : materialName) + (materialCode == null || materialCode.isBlank()
                ? "" : "(" + materialCode + ")");
    }

    @Override
    public boolean checkOrderNoUnique(String orderNo) {
        return orderMapper.checkOrderNoUnique(orderNo) > 0;
    }

    @Override
    public int updateOrderStatus(Long orderId, Integer approvalStatus) {
        if (Objects.equals(ApproveStatusEnum.PENDING.getValue(), approvalStatus)
                || Objects.equals(ApproveStatusEnum.APPROVED.getValue(), approvalStatus)) {
            validateReadyOrderItems(selectOrderItemEntities(orderId));
        }
        return orderMapper.updateApprovalStatus(orderId, approvalStatus);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int submitOrder(Long orderId) {
        // 检查订单是否存在
        PurchaseOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_FOUND);
        }

        // 检查订单状态（只有草稿和已拒绝可提交）
        if (!Objects.equals(ApproveStatusEnum.DRAFT.getValue(), order.getApprovalStatus())
                && !Objects.equals(ApproveStatusEnum.REJECTED.getValue(), order.getApprovalStatus())) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_SUBMITTABLE);
        }

        // 检查订单明细
        List<PurchaseOrderItem> items = selectOrderItemEntities(orderId);
        if (items.isEmpty()) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_ITEMS_EMPTY);
        }
        validateReadyOrderItems(items);

        // 更新订单状态为待审批
        Integer fromStatus = order.getApprovalStatus();
        order.setApprovalStatus(ApproveStatusEnum.PENDING.getValue());
        order.setUpdateTime(LocalDateTime.now());

        int result = orderMapper.updateById(order);
        if (result > 0) {
            reviewFlowService.record("purchase_order", orderId, "SUBMIT", "提交审批",
                    fromStatus,
                    ApproveStatusEnum.PENDING.getValue(), null, null);
        }
        if (result > 0) {
            publishPurchaseOrderEvent("purchase.submitted", order.getOrderId(), order.getOrderNo());
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchSubmitOrders(List<Long> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            throw new BusinessException(PurchaseExceptionEnum.BATCH_NO_ORDERS_SELECTED);
        }

        int successCount = 0;
        List<String> failedOrders = new ArrayList<>();

        for (Long orderId : orderIds) {
            try {
                submitOrder(orderId);
                successCount++;
            } catch (BusinessException e) {
                failedOrders.add("订单ID[" + orderId + "]: " + e.getMessage());
                log.warn("批量提交订单失败: orderId={}, reason={}", orderId, e.getMessage());
            }
        }

        if (successCount == 0) {
            throw new BusinessException(PurchaseExceptionEnum.BATCH_SUBMIT_FAILED, PurchaseExceptionEnum.BATCH_SUBMIT_FAILED.getMessage() + ": " + String.join("; ", failedOrders));
        }

        if (!failedOrders.isEmpty()) {
            log.warn("批量提交部分失败: 成功{}个, 失败{}个 - {}", successCount, failedOrders.size(), String.join("; ", failedOrders));
        }

        return successCount;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ApproveStatusEnum approveOrder(PurchaseOrderApprovalDTO dto) {
        // 检查订单是否存在
        PurchaseOrder order = orderMapper.selectById(dto.getOrderId());
        if (order == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_FOUND);
        }

        // 检查订单状态
        if (!Objects.equals(ApproveStatusEnum.PENDING.getValue(), order.getApprovalStatus())) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_APPROVABLE);
        }
        Integer targetStatus = Objects.equals(ApproveStatusEnum.APPROVED.getValue(), dto.getApprovalStatus()) ?ApproveStatusEnum.APPROVED.getValue():
                ApproveStatusEnum.REJECTED.getValue();
        if (Objects.equals(ApproveStatusEnum.APPROVED.getValue(), targetStatus)) {
            validateReadyOrderItems(selectOrderItemEntities(dto.getOrderId()));
        }
        // 更新审批信息
        LambdaUpdateWrapper<PurchaseOrder> updateWrapper = new LambdaUpdateWrapper<>();
        updateWrapper.set(PurchaseOrder::getApprovalStatus, targetStatus)
                .set(PurchaseOrder::getApprovalComment,dto.getApprovalComment())
                .set(PurchaseOrder::getApprovalTime,LocalDateTime.now())
                .set(PurchaseOrder::getApproverName,SecurityUtils.getUsername())
                .set(PurchaseOrder::getApproverId,SecurityUtils.getUserId())
                .eq(PurchaseOrder::getOrderId,dto.getOrderId())
                .eq(PurchaseOrder::getApprovalStatus,order.getApprovalStatus());
        int result = orderMapper.update(updateWrapper);
        if (result > 0) {
            boolean approved = Objects.equals(targetStatus, ApproveStatusEnum.APPROVED.getValue());
            reviewFlowService.record("purchase_order", dto.getOrderId(), approved ? "APPROVE" : "REJECT",
                    approved ? "审批通过" : "审批驳回", order.getApprovalStatus(), targetStatus,
                    dto.getApprovalComment(), null);
        }
        // 返回落库后的真实状态：批准/驳回由入参决定，注解里不能写死，@Log 取 #result.data.label
        publishPurchaseOrderEvent("purchase.approved", order.getOrderId(), order.getOrderNo());
        return result > 0 ? ApproveStatusEnum.getByValue(targetStatus) : null;
    }

    @Override
    public int updateReceiptStatus(Long orderId, Integer receiptStatus) {
        return orderMapper.updateReceiptStatus(orderId, receiptStatus);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int receiveOrderItem(Long orderId, Long itemId, BigDecimal receivedQuantity) {
        // 检查订单是否存在
        PurchaseOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_FOUND);
        }

        if (selectOrderItemEntities(orderId).stream().anyMatch(i -> i.getProcessingPlan()!=null&&!i.getProcessingPlan().isBlank()))
            throw new BusinessException("含加工要求的订单请使用统一收货窗口登记切片及余卷实收");

        // 检查订单状态（已批准或待审批可收货）
        Integer status = order.getApprovalStatus();
        if (!Objects.equals(ApproveStatusEnum.PENDING.getValue(), status)
                && !Objects.equals(ApproveStatusEnum.APPROVED.getValue(), status)) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_RECEIVABLE);
        }

        // 检查明细项
        PurchaseOrderItem item = orderItemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_ITEM_NOT_FOUND);
        }

        if (!Objects.equals(orderId,item.getOrderId())) throw new BusinessException("收货明细不属于当前采购订单");
        if (StringUtils.isNotBlank(item.getMeasurementSnapshot()) || (item.getRollCount()!=null && item.getRollCount()>0
                && item.getRollWidthMm()!=null && item.getRollLengthM()!=null))
            throw new BusinessException("双单位或按卷采购请使用统一收货窗口登记实际交付明细");

        // 030/087超收校验：单次收货>0（防负数/零）且 累计收货≤明细订单数量（防超收）
        if (receivedQuantity == null || receivedQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("收货数量必须大于0");
        }
        BigDecimal newReceivedQuantity = item.getReceivedQuantity() != null ?
                item.getReceivedQuantity().add(receivedQuantity) : receivedQuantity;
        if (newReceivedQuantity.compareTo(item.getQuantity()) > 0) {
            throw new BusinessException(PurchaseExceptionEnum.RECEIVE_QUANTITY_EXCEEDS, PurchaseExceptionEnum.RECEIVE_QUANTITY_EXCEEDS.getMessage()
                    + "（订单数量" + item.getQuantity().stripTrailingZeros().toPlainString()
                    + ", 已收" + (item.getReceivedQuantity() != null ? item.getReceivedQuantity().stripTrailingZeros().toPlainString() : "0")
                    + ", 本次" + receivedQuantity.stripTrailingZeros().toPlainString() + "）");
        }
        item.setReceivedQuantity(newReceivedQuantity);

        // 更新收货状态
        if (newReceivedQuantity.compareTo(item.getQuantity()) >= 0) {
            item.setReceiptStatus(ReceiptStatusEnum.COMPLETED.getValue());
        } else if (newReceivedQuantity.compareTo(BigDecimal.ZERO) > 0) {
            item.setReceiptStatus(ReceiptStatusEnum.PARTIALLY_RECEIVED.getValue());
        }

        // 更新明细项
        int result = orderItemMapper.updateById(item);

        // 检查订单整体收货状态
        updateOrderReceiptStatus(orderId);

        // 采购收货→自动生成入库单（DEV-624）：生成待仓库确认的入库单，仓库确认后才加库存（业务定稿 2026-08-11：收货≠入库）
        // 失败不吞异常：与收货同一事务，保证“收了货必有入库单”的一致性
        inboundService.createInboundRecordFromPurchase(orderId);

        if (result > 0) {
            publishPurchaseOrderEvent("purchase.item_received", order.getOrderId(), order.getOrderNo());
        }
        return result;
    }

    /**
     * 采购到货加库存（DEV-471）：默认入原材料仓，无仓库时建批次库存+汇总+流水
     */
    private void increaseStockFromReceipt(PurchaseOrder order, PurchaseOrderItem item, BigDecimal receivedQuantity) {
        // 默认仓库：物料默认仓库 或 第一个仓库
        Long warehouseId = null;
        Long locationId = null;
        {
            com.jjx.inventory.domain.InventoryMaterial mat = stockItemMapper == null ? null : null;
            // 查物料默认仓库
            try {
                com.jjx.inventory.domain.InventoryMaterial m = materialMapper.selectById(item.getMaterialId());
                if (m != null) {
                    warehouseId = m.getDefaultWarehouseId();
                }
            } catch (Exception ignore) { }
            if (warehouseId == null) {
                // 取第一个仓库
                com.jjx.inventory.domain.InventoryWarehouse wh = warehouseMapper.selectOne(
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.inventory.domain.InventoryWarehouse>()
                                .orderByAsc(com.jjx.inventory.domain.InventoryWarehouse::getWarehouseId)
                                .last("LIMIT 1"));
                if (wh != null) warehouseId = wh.getWarehouseId();
            }
        }
        if (warehouseId == null) {
            throw new BusinessException("无可用仓库，无法入库存");
        }

        // 029定稿：批次号统一规则——库存批次号=来源单据批次号（与入库单明细一致 PO-{orderNo}-{序号}）
        Integer itemSeq = item.getItemOrder() != null ? item.getItemOrder() : 1;
        String batchNo = "PO-" + order.getOrderNo() + "-" + itemSeq;
        // 查找现有同物料批次库存（同仓库同批次）
        com.jjx.inventory.domain.InventoryStockItem existing = stockItemMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.inventory.domain.InventoryStockItem>()
                        .eq(com.jjx.inventory.domain.InventoryStockItem::getMaterialId, item.getMaterialId())
                        .eq(com.jjx.inventory.domain.InventoryStockItem::getWarehouseId, warehouseId)
                        .eq(com.jjx.inventory.domain.InventoryStockItem::getBatchNo, batchNo)
                        .last("LIMIT 1"));
        if (existing == null) {
            existing = new com.jjx.inventory.domain.InventoryStockItem();
            existing.setInventoryItemId(inventoryItemService.ensure(
                    com.jjx.inventory.enums.InventoryItemTypeEnum.MATERIAL,
                    item.getMaterialId(), item.getMaterialCode(), item.getMaterialName(), null, null)
                    .getInventoryItemId());
            existing.setMaterialId(item.getMaterialId());
            existing.setMaterialCode(item.getMaterialCode());
            existing.setMaterialName(item.getMaterialName());
            existing.setWarehouseId(warehouseId);
            existing.setLocationId(locationId);
            existing.setBatchNo(batchNo);
            existing.setQuantity(BigDecimal.ZERO);
            existing.setReservedQuantity(java.math.BigDecimal.ZERO);
            existing.setUnitCost(baseUnitCost(item));
            existing.setStatus(1);
        }
        if (existing.getInventoryItemId() == null) {
            existing.setInventoryItemId(inventoryItemService.ensure(
                    com.jjx.inventory.enums.InventoryItemTypeEnum.MATERIAL,
                    item.getMaterialId(), item.getMaterialCode(), item.getMaterialName(), null, null)
                    .getInventoryItemId());
        }
        com.jjx.inventory.domain.InventoryTransaction tx = new com.jjx.inventory.domain.InventoryTransaction();
        tx.setTransactionType("INBOUND");
        tx.setSourceType("PURCHASE");
        tx.setSourceId(order.getOrderId());
        tx.setSourceNo(order.getOrderNo());
        tx.setUnitCost(baseUnitCost(item));
        tx.setOperatorId(com.jjx.system.utils.SecurityUtils.getUserId());
        tx.setOperatorName(com.jjx.system.utils.SecurityUtils.getUsername());
        tx.setRemark("采购到货入库: " + order.getOrderNo());
        stockMutationService.applyDelta(existing, receivedQuantity, tx);

        log.info("采购到货[{}] 物料[{}] +{} 库存(仓库{})", order.getOrderNo(), item.getMaterialCode(), receivedQuantity, warehouseId);
    }

    @Override
    public int updatePaymentInfo(Long orderId, BigDecimal paidAmount, Integer paymentStatus) {
        publishPurchaseOrderEvent("purchase.payment_updated", orderId, null);
        return orderMapper.updatePaymentInfo(orderId, paidAmount, paymentStatus);
    }

    @Override
    public int updateActualDeliveryDate(Long orderId, LocalDate actualDeliveryDate) {
        return orderMapper.updateActualDeliveryDate(orderId, actualDeliveryDate);
    }

    @Override
    public List<PurchaseOrderVO> selectOrdersBySupplierId(Long supplierId) {
        List<PurchaseOrder> orders = orderMapper.selectOrdersBySupplierId(supplierId);
        return purchaseConverter.toVOList(orders);
    }

    @Override
    public List<PurchaseOrderVO> selectOrdersByStatus(Integer approvalStatus) {
        List<PurchaseOrder> orders = orderMapper.selectOrdersByStatus(approvalStatus);
        return purchaseConverter.toVOList(orders);
    }

    @Override
    public List<PurchaseOrderVO> selectPendingReceiptOrders() {
        List<PurchaseOrder> orders = orderMapper.selectPendingReceiptOrders();
        return purchaseConverter.toVOList(orders);
    }

    @Override
    public List<PurchaseOrderVO> selectInvoiceCandidateOrders() {
        return purchaseConverter.toVOList(orderMapper.selectInvoiceCandidateOrders());
    }

    @Override
    public List<PurchaseOrderVO> selectPendingPaymentOrders() {
        List<PurchaseOrder> orders = orderMapper.selectPendingPaymentOrders(ApproveStatusEnum.APPROVED.getValue(),
                com.jjx.purchase.domain.enums.PurchasePaymentStatusEnum.PENDING.getValue(),
                com.jjx.purchase.domain.enums.PurchasePaymentStatusEnum.PARTIALLY_PAID.getValue());
        return purchaseConverter.toVOList(orders);
    }

    @Override
    public List<PurchaseOrderVO> selectOrdersByDateRange(LocalDate startDate, LocalDate endDate) {
        List<PurchaseOrder> orders = orderMapper.selectOrdersByDateRange(startDate, endDate);
        return purchaseConverter.toVOList(orders);
    }

    @Override
    public String exportOrderList(PurchaseOrderQueryDTO queryDTO) {
        // 查询订单列表
        List<PurchaseOrder> orders = orderMapper.selectList(buildQueryWrapper(queryDTO));
        if (orders.isEmpty()) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_EXPORT_NO_DATA);
        }

        // 转换为导出VO
        List<PurchaseOrderExportVO> exportList = purchaseConverter.toExportVOList(orders);

        // 生成导出文件路径
        String fileName = "采购订单列表_" + LocalDate.now().toString();
        String filePath = generateExportFilePath(fileName);

        // 使用POI生成Excel文件
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("采购订单列表");
            writeExportHeader(sheet, PurchaseOrderExportVO.class);
            writeExportData(sheet, exportList, PurchaseOrderExportVO.class);
            autoSizeColumns(sheet, PurchaseOrderExportVO.class);

            try (FileOutputStream fos = new FileOutputStream(filePath)) {
                workbook.write(fos);
            }
        } catch (Exception e) {
            log.error("导出采购订单列表失败", e);
            throw new BusinessException(PurchaseExceptionEnum.ORDER_EXPORT_FAILED, PurchaseExceptionEnum.ORDER_EXPORT_FAILED.getMessage() + ": " + e.getMessage());
        }

        log.info("导出采购订单列表成功，文件路径: {}", filePath);
        return filePath;
    }

    @Override
    public String exportOrderDetail(Long orderId) {
        // 查询订单
        PurchaseOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_FOUND);
        }

        // 查询订单明细
        LambdaQueryWrapper<PurchaseOrderItem> itemWrapper = Wrappers.lambdaQuery();
        itemWrapper.eq(PurchaseOrderItem::getOrderId, orderId);
        itemWrapper.orderByAsc(PurchaseOrderItem::getItemOrder);
        List<PurchaseOrderItem> items = orderItemMapper.selectList(itemWrapper);

        // 转换为导出VO
        List<PurchaseOrderItemExportVO> exportList = purchaseConverter.toItemExportVOList(items);

        // 设置订单号
        for (PurchaseOrderItemExportVO vo : exportList) {
            vo.setOrderNo(order.getOrderNo());
        }

        // 生成导出文件路径
        String fileName = "采购订单明细_" + order.getOrderNo();
        String filePath = generateExportFilePath(fileName);

        // 使用POI生成Excel文件
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("采购订单明细");
            writeExportHeader(sheet, PurchaseOrderItemExportVO.class);
            writeExportData(sheet, exportList, PurchaseOrderItemExportVO.class);
            autoSizeColumns(sheet, PurchaseOrderItemExportVO.class);

            try (FileOutputStream fos = new FileOutputStream(filePath)) {
                workbook.write(fos);
            }
        } catch (Exception e) {
            log.error("导出采购订单明细失败", e);
            throw new BusinessException(PurchaseExceptionEnum.ORDER_EXPORT_FAILED, PurchaseExceptionEnum.ORDER_EXPORT_FAILED.getMessage() + ": " + e.getMessage());
        }

        log.info("导出采购订单明细成功，文件路径: {}", filePath);
        return filePath;
    }

    @Override
    public Object getOrderStatistics() {
        // 查询所有订单
        List<PurchaseOrder> allOrders = orderMapper.selectList(Wrappers.emptyWrapper());

        // 统计总数
        long totalCount = allOrders.size();

        // 按审批状态统计
        long draftCount = allOrders.stream()
                .filter(o -> Objects.equals(ApproveStatusEnum.DRAFT.getValue(), o.getApprovalStatus()))
                .count();
        long pendingCount = allOrders.stream()
                .filter(o -> Objects.equals(ApproveStatusEnum.PENDING.getValue(), o.getApprovalStatus()))
                .count();
        long approvedCount = allOrders.stream()
                .filter(o -> Objects.equals(ApproveStatusEnum.APPROVED.getValue(), o.getApprovalStatus()))
                .count();
        long rejectedCount = allOrders.stream()
                .filter(o -> Objects.equals(ApproveStatusEnum.REJECTED.getValue(), o.getApprovalStatus()))
                .count();
        long cancelledCount = allOrders.stream()
                .filter(o -> Objects.equals(ApproveStatusEnum.CANCELLED.getValue(), o.getApprovalStatus()))
                .count();

        // 按收货状态统计
        long pendingReceiptCount = allOrders.stream()
                .filter(o -> Objects.equals(ReceiptStatusEnum.PENDING.getValue(), o.getReceiptStatus()))
                .count();
        long partiallyReceivedCount = allOrders.stream()
                .filter(o -> Objects.equals(ReceiptStatusEnum.PARTIALLY_RECEIVED.getValue(), o.getReceiptStatus()))
                .count();
        long completedReceiptCount = allOrders.stream()
                .filter(o -> Objects.equals(ReceiptStatusEnum.COMPLETED.getValue(), o.getReceiptStatus()))
                .count();

        // 按付款状态统计
        long pendingPaymentCount = allOrders.stream()
                .filter(o -> Objects.equals(PurchasePaymentStatusEnum.PENDING.getValue(), o.getPaymentStatus()))
                .count();
        long partiallyPaidCount = allOrders.stream()
                .filter(o -> Objects.equals(PurchasePaymentStatusEnum.PARTIALLY_PAID.getValue(), o.getPaymentStatus()))
                .count();
        long completedPaymentCount = allOrders.stream()
                .filter(o -> Objects.equals(PurchasePaymentStatusEnum.COMPLETED.getValue(), o.getPaymentStatus()))
                .count();

        // 紧急订单统计
        long urgentCount = allOrders.stream()
                .filter(o -> o.getUrgentFlag() != null && o.getUrgentFlag())
                .count();

        // 金额统计
        BigDecimal totalAmount = allOrders.stream()
                .filter(o -> o.getOrderTotalAmount() != null)
                .map(PurchaseOrder::getOrderTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalPaid = allOrders.stream()
                .filter(o -> o.getPaidAmount() != null)
                .map(PurchaseOrder::getPaidAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // 构建统计结果
        return Map.of(
                "totalCount", totalCount,
                "approvalStats", Map.of(
                        "draft", draftCount,
                        "pending", pendingCount,
                        "approved", approvedCount,
                        "rejected", rejectedCount,
                        "cancelled", cancelledCount
                ),
                "receiptStats", Map.of(
                        "pending", pendingReceiptCount,
                        "partiallyReceived", partiallyReceivedCount,
                        "completed", completedReceiptCount
                ),
                "paymentStats", Map.of(
                        "pending", pendingPaymentCount,
                        "partiallyPaid", partiallyPaidCount,
                        "completed", completedPaymentCount
                ),
                "urgentCount", urgentCount,
                "totalAmount", totalAmount,
                "totalPaid", totalPaid,
                "unpaidAmount", totalAmount.subtract(totalPaid)
        );
    }

    @Override
    public String generateOrderNo() {
        // 采购旧实现以数据库最大号递增；首次切换 Redis 时跳过当天已存在的号码。
        for (int i = 0; i < 9999; i++) {
            String orderNo = redisSequenceService.generateBusinessNumberByType(
                    "purchase_order", "PO", "yyMMdd", 3);
            if (orderMapper.checkOrderNoUnique(orderNo) == 0) {
                return orderNo;
            }
        }
        throw new BusinessException("采购订单当日序列号已用尽");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long copyOrder(Long sourceOrderId) {
        // 查询源订单
        PurchaseOrder sourceOrder = orderMapper.selectById(sourceOrderId);
        if (sourceOrder == null) {
            throw new BusinessException(PurchaseExceptionEnum.SOURCE_ORDER_NOT_FOUND);
        }

        // 查询源订单明细
        LambdaQueryWrapper<PurchaseOrderItem> itemWrapper = Wrappers.lambdaQuery();
        itemWrapper.eq(PurchaseOrderItem::getOrderId, sourceOrderId);
        List<PurchaseOrderItem> sourceItems = orderItemMapper.selectList(itemWrapper);

        // 创建新订单
        PurchaseOrder newOrder = new PurchaseOrder();
        newOrder.setOrderNo(generateOrderNo());
        newOrder.setSupplierId(sourceOrder.getSupplierId());
        newOrder.setSupplierName(sourceOrder.getSupplierName());
        newOrder.setOrderType(sourceOrder.getOrderType());
        newOrder.setOrderDate(LocalDate.now());
        newOrder.setExpectedDeliveryDate(sourceOrder.getExpectedDeliveryDate());
        newOrder.setCurrency(sourceOrder.getCurrency());
        newOrder.setOrderAmount(sourceOrder.getOrderAmount());
        newOrder.setOrderTax(sourceOrder.getOrderTax());
        newOrder.setOrderTotalAmount(sourceOrder.getOrderTotalAmount());
        newOrder.setApprovalStatus(ApproveStatusEnum.DRAFT.getValue());
        newOrder.setReceiptStatus(ReceiptStatusEnum.PENDING.getValue());
        newOrder.setPaymentStatus(PurchasePaymentStatusEnum.PENDING.getValue());
        newOrder.setPaidAmount(BigDecimal.ZERO);
        newOrder.setContractNo(sourceOrder.getContractNo());
        newOrder.setDeliveryMethod(sourceOrder.getDeliveryMethod());
        newOrder.setDeliveryAddress(sourceOrder.getDeliveryAddress());
        newOrder.setRemark(sourceOrder.getRemark());
        newOrder.setUrgentFlag(sourceOrder.getUrgentFlag());
        newOrder.setUrgentReason(sourceOrder.getUrgentReason());
        // 链路追踪（DEV-568）：复制订单继承源订单 traceId
        newOrder.setTraceId(sourceOrder.getTraceId() != null && !sourceOrder.getTraceId().isEmpty()
                ? sourceOrder.getTraceId() : UUID.randomUUID().toString().replace("-", ""));

        // 保存新订单
        int result = orderMapper.insert(newOrder);
        if (result <= 0) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_COPY_FAILED);
        }

        // 复制订单明细
        for (PurchaseOrderItem sourceItem : sourceItems) {
            PurchaseOrderItem newItem = new PurchaseOrderItem();
            newItem.setOrderId(newOrder.getOrderId());
            newItem.setMaterialId(sourceItem.getMaterialId());
            newItem.setMaterialCode(sourceItem.getMaterialCode());
            newItem.setMaterialName(sourceItem.getMaterialName());
            newItem.setMaterialSpec(sourceItem.getMaterialSpec());
            newItem.setUnit(sourceItem.getUnit());
            newItem.setPurchaseUnit(sourceItem.getPurchaseUnit());
            newItem.setPriceUnit(sourceItem.getPriceUnit());
            newItem.setRollCount(sourceItem.getRollCount());
            newItem.setRollLengthM(sourceItem.getRollLengthM());
            newItem.setRollWidthMm(sourceItem.getRollWidthMm());
            newItem.setQuantity(sourceItem.getQuantity());
            newItem.setPurchaseQuantity(sourceItem.getPurchaseQuantity());
            newItem.setPieceWidthMm(sourceItem.getPieceWidthMm());
            newItem.setPieceLengthMm(sourceItem.getPieceLengthMm());
            newItem.setPurchaseRemark(sourceItem.getPurchaseRemark());
            newItem.setProcessingPlan(sourceItem.getProcessingPlan());
            newItem.setPriceTaxInclusive(sourceItem.getPriceTaxInclusive());
            newItem.setTaxRate(sourceItem.getTaxRate());
            newItem.setUnitPrice(sourceItem.getUnitPrice());
            newItem.setAmount(sourceItem.getAmount());
            newItem.setReceivedQuantity(BigDecimal.ZERO);
            newItem.setReceiptStatus(ReceiptStatusEnum.PENDING.getValue());
            newItem.setInquiryInfo(sourceItem.getInquiryInfo());
            newItem.setInquiryStatus(sourceItem.getInquiryStatus());
            newItem.setBatchNo(sourceItem.getBatchNo());
            newItem.setProductionDate(sourceItem.getProductionDate());
            newItem.setExpiryDate(sourceItem.getExpiryDate());
            newItem.setInspectionResult(sourceItem.getInspectionResult());
            newItem.setInspectionRemark(sourceItem.getInspectionRemark());
            newItem.setItemOrder(sourceItem.getItemOrder());

            fillSupplierMaterialName(newItem);
            orderItemMapper.insert(newItem);
        }

        return newOrder.getOrderId();
    }

    @Override
    public List<PurchaseOrderItemVO> selectOrderItemsById(Long orderId) {
        LambdaQueryWrapper<PurchaseOrderItem> itemWrapper = Wrappers.lambdaQuery();
        itemWrapper.eq(PurchaseOrderItem::getOrderId, orderId);
        itemWrapper.orderByAsc(PurchaseOrderItem::getItemOrder);
        List<PurchaseOrderItem> items = orderItemMapper.selectList(itemWrapper);
        return toItemVOListWithSupplierMaterialName(items);
    }

    /** 写单时以档案为准，忽略客户端传入的供应商品名。 */
    private void fillSupplierMaterialName(PurchaseOrderItem item) {
        com.jjx.inventory.domain.InventoryMaterial material = item.getMaterialId() == null
                ? null : materialMapper.selectById(item.getMaterialId());
        item.setSupplierMaterialName(material == null ? null : material.getSupplierMaterialName());
    }

    /** 优先读取单据快照；仅缺少快照的旧单批量回退到物料档案。 */
    private List<PurchaseOrderItemVO> toItemVOListWithSupplierMaterialName(List<PurchaseOrderItem> items) {
        List<PurchaseOrderItemVO> itemVOs = purchaseConverter.toItemVOList(items);
        if (itemVOs == null || itemVOs.isEmpty()) {
            return itemVOs;
        }
        // Converter 对该字段有 ignore 配置，在本方法显式承接快照。
        for (int i = 0; i < items.size(); i++) {
            itemVOs.get(i).setSupplierMaterialName(items.get(i).getSupplierMaterialName());
            itemVOs.get(i).setUnit(normalizeUnit(items.get(i).getUnit()));
            if (items.get(i).getAmount() != null)
                itemVOs.get(i).setTaxAmount(com.jjx.purchase.domain.model.PurchaseQuantityPricing.tax(items.get(i).getAmount(), items.get(i).getTaxRate()));
            PurchaseOrderItemDTO pricing = new PurchaseOrderItemDTO();
            org.springframework.beans.BeanUtils.copyProperties(items.get(i), pricing);
            itemVOs.get(i).setEquivalentUnitPrice(equivalentPrice(pricing));
            try {
                calculateItemPricing(pricing);
                itemVOs.get(i).setPurchaseQuantity(pricing.getPurchaseQuantity());
                itemVOs.get(i).setPriceQuantity(pricing.getPriceQuantity());
                itemVOs.get(i).setPurchaseUnit(pricing.getPurchaseUnit());
                itemVOs.get(i).setPriceUnit(pricing.getPriceUnit());
                itemVOs.get(i).setTaxAmount(pricing.getTaxAmount());
                itemVOs.get(i).setQuotedAmount(pricing.getQuotedAmount());
            } catch (BusinessException ex) {
                // 旧单缺换算依据只提示，不改写已保存数量/金额，更不补猜比例。
                itemVOs.get(i).setPricingMessage(ex.getMessage());
            }
        }
        Set<Long> materialIds = itemVOs.stream()
                .filter(item -> item.getSupplierMaterialName() == null || item.getSupplierMaterialName().isBlank())
                .map(PurchaseOrderItemVO::getMaterialId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (materialIds.isEmpty()) {
            return itemVOs;
        }
        Map<Long, String> supplierMaterialNames = materialMapper.selectBatchIds(materialIds).stream()
                .filter(material -> material.getSupplierMaterialName() != null)
                .collect(Collectors.toMap(
                        com.jjx.inventory.domain.InventoryMaterial::getMaterialId,
                        com.jjx.inventory.domain.InventoryMaterial::getSupplierMaterialName,
                        (left, right) -> left));
        itemVOs.stream()
                .filter(item -> item.getSupplierMaterialName() == null || item.getSupplierMaterialName().isBlank())
                .forEach(item -> item.setSupplierMaterialName(supplierMaterialNames.get(item.getMaterialId())));
        return itemVOs;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancelOrder(Long orderId) {
        // 检查订单是否存在
        PurchaseOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_FOUND);
        }

        // 检查订单状态是否允许删除（只有草稿可删除）
        ApproveStatusEnum current = ApproveStatusEnum.getByValue(order.getApprovalStatus());
        if (!current.isCancelable()) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_DELETABLE);
        }
        POrderStatusDTO dto = POrderStatusDTO.builder().orderId(orderId).currentStatus(current.getValue()).targetStatus(ApproveStatusEnum.CANCELLED.getValue()).build();
        updateOrderStatus(dto);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateOrderStatus(POrderStatusDTO dto) {
        if (Objects.equals(ApproveStatusEnum.PENDING.getValue(), dto.getTargetStatus())
                || Objects.equals(ApproveStatusEnum.APPROVED.getValue(), dto.getTargetStatus())) {
            validateReadyOrderItems(selectOrderItemEntities(dto.getOrderId()));
        }
        LambdaUpdateWrapper<PurchaseOrder> updateWrapper = new LambdaUpdateWrapper<>();
        updateWrapper.set(PurchaseOrder::getApprovalStatus,dto.getTargetStatus())
                .eq(PurchaseOrder::getOrderId,dto.getOrderId())
                .eq(PurchaseOrder::getApprovalStatus,dto.getCurrentStatus());
        int updated = orderMapper.update(updateWrapper);
        if (updated == 1 && (Objects.equals(ApproveStatusEnum.CANCELLED.getValue(), dto.getTargetStatus())
                || Objects.equals(ApproveStatusEnum.REJECTED.getValue(), dto.getTargetStatus()))) {
            manufacturingAllocations.invalidateSourceOrder(com.jjx.production.enums.ManufacturingRequirementEnums.SupplyType.PURCHASE,
                    dto.getOrderId(), "来源采购单取消或驳回");
        }
    }

    /** 无写入的预览与订单保存共用唯一金额规则，前端不复制换算算法。 */
    public PurchaseOrderDTO previewPricing(PurchaseOrderDTO dto) {
        if (dto.getItems() == null || dto.getItems().isEmpty() || dto.getItems().size() > 500)
            throw new BusinessException("请提供1至500条采购明细");
        calculateOrderAmount(dto);
        return dto;
    }

    private void normalizePurchaseUnits(PurchaseOrderItemDTO item) {
        var material = item.getMaterialId() == null ? null : materialMapper.selectById(item.getMaterialId());
        var old = item.getItemId()==null?null:orderItemMapper.selectById(item.getItemId());
        if (item.getItemId()!=null && item.getOrderId()!=null && (old==null || !Objects.equals(old.getOrderId(),item.getOrderId())))
            throw new BusinessException("采购明细不属于当前订单");
        boolean storedMaterial=old!=null && Objects.equals(old.getOrderId(),item.getOrderId()) && Objects.equals(old.getMaterialId(),item.getMaterialId());
        String base = storedMaterial && StringUtils.isNotBlank(old.getUnit()) ? old.getUnit() : material == null ? item.getUnit() : StringUtils.defaultIfBlank(material.getUnit(), item.getUnit());
        if (StringUtils.isBlank(base)) return;
        item.setUnit(normalizeUnit(base));
        var frozen = storedMaterial
            ? com.jjx.inventory.service.impl.InventoryMeasurementSnapshotService.read(old.getMeasurementSnapshot()):null;
        var policy = storedMaterial ? frozen==null?null:frozen.policy() : material==null?null:com.jjx.inventory.measurement.MeasurementPolicy.parse(material.getMeasurementPolicyJson());
        item.setMeasurementSnapshot(null); // 不信任客户端注入的历史策略。
        item.setPurchaseUnit(normalizeUnit(StringUtils.defaultIfBlank(item.getPurchaseUnit(), storedMaterial ? StringUtils.defaultIfBlank(old.getPurchaseUnit(),base) : defaultPurchaseUnit(base, policy))));
        item.setPriceUnit(normalizeUnit(StringUtils.defaultIfBlank(item.getPriceUnit(), storedMaterial ? StringUtils.defaultIfBlank(old.getPriceUnit(),base) : policy==null?base:policy.priceUnit())));
        // 卷（ROLL）是采购/交付形态，不是库存单位：库存按米记账时采购单位允许填 ROLL，
        // 用「卷数 × 本次每卷实际长」换算成实物米数，不再把策略置空退回按面积记账的旧路径。
        boolean rollPurchase = policy != null
                && com.jjx.common.util.UnitCodes.ROLL.equals(item.getPurchaseUnit())
                && com.jjx.common.util.UnitCodes.M.equals(policy.physicalUnit());
        if(policy!=null && !rollPurchase && (!java.util.List.of(policy.physicalUnit(),policy.priceUnit()).contains(item.getPurchaseUnit())
                || !java.util.List.of(policy.physicalUnit(),policy.priceUnit()).contains(item.getPriceUnit()))) {
            com.jjx.purchase.domain.model.PurchaseQuantityPricing.validateCombination(base,item.getPurchaseUnit(),item.getPriceUnit());
            policy=null; // 显式供应商旧约定优先，仍走原有已支持路径。
        }
        if(policy!=null && (item.getProcessingPlan()==null || item.getProcessingPlan().isBlank())) {
            policy.validateLedgerUnit(base);
            var extra=item.getMeasurementActual();
            var actual=new com.jjx.inventory.measurement.MeasurementInput(
                extra==null?null:extra.physicalQuantity(),
                item.getRollWidthMm()!=null?item.getRollWidthMm():item.getPieceWidthMm(),item.getPieceLengthMm(),item.getRollLengthM(),
                extra==null?null:extra.unitWeightG(),extra==null?null:extra.grammage(),extra==null?null:extra.actualWeightKg());
            if(frozen!=null) {
                var prior=frozen.result().actual();
                BigDecimal entered=item.getPurchaseQuantity()!=null?item.getPurchaseQuantity():item.getQuantity();
                boolean sameQuantity=entered!=null && entered.compareTo(com.jjx.inventory.measurement.MeasurementCalculator.ledgerQuantity(item.getPurchaseUnit(),frozen.result()))==0;
                actual=new com.jjx.inventory.measurement.MeasurementInput(actual.physicalQuantity()==null && sameQuantity && extra==null?prior.physicalQuantity():actual.physicalQuantity(),
                    actual.widthMm()==null?prior.widthMm():actual.widthMm(),actual.lengthMm()==null?prior.lengthMm():actual.lengthMm(),
                    actual.rollLengthM()==null?prior.rollLengthM():actual.rollLengthM(),actual.unitWeightG()==null?prior.unitWeightG():actual.unitWeightG(),
                    actual.grammage()==null?prior.grammage():actual.grammage(),actual.actualWeightKg()==null && sameQuantity && extra==null?prior.actualWeightKg():actual.actualWeightKg());
            } else actual=com.jjx.inventory.measurement.MaterialMeasurementService.defaults(actual,material);
            var result=com.jjx.inventory.measurement.MeasurementCalculator.convertLedger(policy,actual,item.getPurchaseUnit(),
                item.getPurchaseQuantity()!=null?item.getPurchaseQuantity():item.getQuantity());
            item.setMeasurementSnapshot(com.jjx.inventory.service.impl.InventoryMeasurementSnapshotService.freeze(policy,result));
            item.setMeasurementActual(result.actual());
            if (com.jjx.common.util.UnitCodes.ROLL.equals(policy.physicalUnit())
                    || com.jjx.common.util.UnitCodes.ROLL.equals(item.getPurchaseUnit())) {
                item.setRollWidthMm(result.actual().widthMm());
                item.setRollLengthM(result.actual().rollLengthM());
            } else {
                item.setPieceWidthMm(result.actual().widthMm());
                item.setPieceLengthMm(result.actual().lengthMm());
            }
        }
        if (storedMaterial && policy==null) {
            if(item.getRollWidthMm()==null)item.setRollWidthMm(old.getRollWidthMm());
            if(item.getRollLengthM()==null)item.setRollLengthM(old.getRollLengthM());
            if(item.getPieceWidthMm()==null)item.setPieceWidthMm(old.getPieceWidthMm());
            if(item.getPieceLengthMm()==null)item.setPieceLengthMm(old.getPieceLengthMm());
        } else if (material != null && policy==null) {
            if (item.getRollWidthMm() == null) item.setRollWidthMm(material.getWidthMm());
            if (item.getPieceWidthMm() == null) item.setPieceWidthMm(material.getWidthMm());
            if (item.getPieceLengthMm() == null) item.setPieceLengthMm(material.getLengthMm());
            var units = java.util.Arrays.asList(item.getUnit(), item.getPurchaseUnit(), item.getPriceUnit());
            if (units.contains(com.jjx.common.util.UnitCodes.ROLL)
                    || (units.contains(com.jjx.common.util.UnitCodes.M) && units.contains(com.jjx.common.util.UnitCodes.SQM)))
                matchMaterialDimension(item.getRollWidthMm(), material.getWidthMm(), "宽度");
            if (units.contains(com.jjx.common.util.UnitCodes.SQM)
                    && (units.contains(com.jjx.common.util.UnitCodes.PCS) || units.contains(com.jjx.common.util.UnitCodes.SHEET))) {
                matchMaterialDimension(item.getPieceWidthMm(), material.getWidthMm(), "每片宽度");
                matchMaterialDimension(item.getPieceLengthMm(), material.getLengthMm(), "每片长度");
            }
        }
    }

    private static void matchMaterialDimension(BigDecimal supplied, BigDecimal archive, String label) {
        if (supplied != null && archive != null && archive.signum() > 0 && supplied.compareTo(archive) != 0)
            throw new BusinessException("本单" + label + "与物料规格不一致，请重新选择对应规格物料");
    }

    /** 克/公斤固定重量策略默认按公斤采购；其他既有策略默认采购单位保持实物单位。 */
    private static String defaultPurchaseUnit(String base, com.jjx.inventory.measurement.MeasurementPolicy policy) {
        if (policy == null) return base;
        return policy.mode() == com.jjx.inventory.measurement.MeasurementPolicy.Mode.GRAM_KILOGRAM ? policy.priceUnit() : policy.physicalUnit();
    }
    /** 单位别名统一走 UnitCodes（dev-20261113-003）；本类不再自写别名表。 */
    public static String normalizeUnit(String unit) {
        return com.jjx.common.util.UnitCodes.normalize(unit);
    }

    /** 采购数量/计价数量/金额唯一规则；原入口保留兼容既有调用。 */
    public static void calculateItemPricing(PurchaseOrderItemDTO item) {
        com.jjx.purchase.domain.model.PurchaseQuantityPricing.calculate(item);
    }

    private static BigDecimal equivalentPrice(PurchaseOrderItemDTO item) {
        return com.jjx.purchase.domain.model.PurchaseQuantityPricing.equivalent(item);
    }

    /** 金额/基本单位数量，供收货成本使用；禁止把元/卷直接写为元/㎡或元/m。 */
    public static BigDecimal baseUnitCost(PurchaseOrderItem item) {
        if (item.getAmount() != null && item.getQuantity() != null && item.getQuantity().signum() > 0)
            return item.getAmount().divide(item.getQuantity(), 4, RoundingMode.HALF_UP);
        if (item.getPriceUnit() != null && !Objects.equals(normalizeUnit(item.getPriceUnit()), normalizeUnit(item.getUnit())))
            throw new BusinessException("采购金额或基本单位数量缺失，不能折算收货成本");
        return item.getUnitPrice() == null ? null : item.getUnitPrice().setScale(4, RoundingMode.HALF_UP);
    }

    /**
     * 计算订单金额
     */
    private void calculateOrderAmount(PurchaseOrderDTO orderDTO) {
        BigDecimal orderAmount = BigDecimal.ZERO;
        BigDecimal orderTax = BigDecimal.ZERO;

        for (PurchaseOrderItemDTO itemDTO : orderDTO.getItems()) {
            // 父单ID为本次操作的归属依据，不能依赖客户端是否重复携带行orderId。
            itemDTO.setOrderId(orderDTO.getOrderId());
            // 计算明细项金额
            normalizePurchaseUnits(itemDTO);
            calculateItemPricing(itemDTO);
            if (itemDTO.getProcessingPlan() != null && !itemDTO.getProcessingPlan().isBlank())
                itemDTO.setProcessingPlan(processingService.normalize(itemDTO));
            BigDecimal amount = itemDTO.getAmount();

            // 计算明细项税额
            BigDecimal taxRate = itemDTO.getTaxRate() != null ? itemDTO.getTaxRate() : BigDecimal.ZERO;
            BigDecimal taxAmount = itemDTO.getTaxAmount();
            itemDTO.setTaxRate(taxRate);
            itemDTO.setTaxAmount(taxAmount);

            // 累加订单金额和税额
            orderAmount = orderAmount.add(amount);
            orderTax = orderTax.add(taxAmount);
        }

        // 设置订单金额
        orderDTO.setOrderAmount(orderAmount);
        // 与数据库金额精度一致：行税不提前舍入，单头最终才舍入。
        orderDTO.setOrderTax(orderTax.setScale(2, RoundingMode.HALF_UP));
        orderDTO.setOrderTotalAmount(orderAmount.add(orderTax).setScale(2, RoundingMode.HALF_UP));
    }

    /**
     * 草稿允许零价暂存（采购计划转单等）；提交审批及审批通过前统一校验，
     * 零价明细不可进入审批流。
     */
    private void validateReadyOrderItems(List<PurchaseOrderItem> items){
        validateOrderItemPrices(items);
        for(var item:items)if(item.getProcessingPlan()!=null&&!item.getProcessingPlan().isBlank())processingService.requireTreeBindings(item);
    }

    private static void validateOrderItemPrices(List<PurchaseOrderItem> items) {
        for (PurchaseOrderItem item : items) {
            if (item.getUnitPrice() == null || item.getUnitPrice().compareTo(BigDecimal.ZERO) <= 0) {
                String material = StringUtils.defaultIfBlank(item.getMaterialCode(), "未选择物料");
                throw new BusinessException("物料" + material + "的采购单价必须大于0，请先在编辑页补价后提交");
            }
        }
    }

    private List<PurchaseOrderItem> selectOrderItemEntities(Long orderId) {
        LambdaQueryWrapper<PurchaseOrderItem> itemWrapper = Wrappers.lambdaQuery();
        itemWrapper.eq(PurchaseOrderItem::getOrderId, orderId);
        itemWrapper.orderByAsc(PurchaseOrderItem::getItemOrder);
        return orderItemMapper.selectList(itemWrapper);
    }

    /**
     * 保存订单明细
     */
    private void saveOrderItems(Long orderId, List<PurchaseOrderItemDTO> itemDTOs) {
        // DEV-664：计划单明细可能为空（空计划单），兼容跳过
        if (itemDTOs == null || itemDTOs.isEmpty()) {
            return;
        }
        for (int i = 0; i < itemDTOs.size(); i++) {
            PurchaseOrderItemDTO itemDTO = itemDTOs.get(i);
            if (itemDTO.getPurchaseRemark() != null && itemDTO.getPurchaseRemark().length() > 2000)
                throw new BusinessException("采购说明不能超过2000字符");
            PurchaseOrderItem item = purchaseConverter.toEntity(itemDTO);
            item.setOrderId(orderId);
            item.setItemOrder(i + 1);

            // 设置默认值
            if (item.getReceivedQuantity() == null) {
                item.setReceivedQuantity(BigDecimal.ZERO);
            }
            if (item.getReceiptStatus() == null) {
                item.setReceiptStatus(ReceiptStatusEnum.PENDING.getValue());
            }
            if (item.getInquiryStatus() == null) {
                item.setInquiryStatus(PurchaseInquiryStatus.PENDING.getValue());
            }

            fillSupplierMaterialName(item);
            orderItemMapper.insert(item);
        }
    }

    /**
     * 构建查询条件
     */
    private static LambdaQueryWrapper<PurchaseOrder> buildQueryWrapper(PurchaseOrderQueryDTO queryDTO) {
        LambdaQueryWrapper<PurchaseOrder> wrapper = Wrappers.lambdaQuery();

        if (StringUtils.isNotEmpty(queryDTO.getOrderNo())) {
            wrapper.like(PurchaseOrder::getOrderNo, queryDTO.getOrderNo());
        }
        if (StringUtils.isNotEmpty(queryDTO.getSupplierName())) {
            wrapper.like(PurchaseOrder::getSupplierName, queryDTO.getSupplierName());
        }
        if (queryDTO.getApprovalStatus() != null) {
            wrapper.eq(PurchaseOrder::getApprovalStatus, queryDTO.getApprovalStatus());
        }
        if (queryDTO.getReceiptStatus() != null) {
            wrapper.eq(PurchaseOrder::getReceiptStatus, queryDTO.getReceiptStatus());
        }
        if (queryDTO.getPaymentStatus() != null) {
            wrapper.eq(PurchaseOrder::getPaymentStatus, queryDTO.getPaymentStatus());
        }
        // DEV-664：不传 planStatus 时默认只显示普通订单(0)；计划单走独立Tab（传 planStatus=1）
        if (queryDTO.getPlanStatus() != null) {
            wrapper.eq(PurchaseOrder::getPlanStatus, queryDTO.getPlanStatus());
        } else {
            wrapper.eq(PurchaseOrder::getPlanStatus, 0);
        }

        wrapper.orderByDesc(PurchaseOrder::getCreateTime).orderByDesc(PurchaseOrder::getOrderId);
        return wrapper;
    }

    /**
     * 生成导出文件路径
     */
    private static String generateExportFilePath(String fileName) {
        String exportDir = System.getProperty("java.io.tmpdir") + "/purchase_export/";
        java.io.File dir = new java.io.File(exportDir);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return exportDir + fileName + "_" + System.currentTimeMillis() + ".xlsx";
    }

    /**
     * 写入导出表头
     */
    private static <T> void writeExportHeader(Sheet sheet, Class<T> clazz) {
        Row headerRow = sheet.createRow(0);
        CellStyle headerStyle = createHeaderStyle(sheet.getWorkbook());

        List<Field> fields = getExportFields(clazz);
        for (int i = 0; i < fields.size(); i++) {
            Cell cell = headerRow.createCell(i);
            ExcelColumn annotation = fields.get(i).getAnnotation(ExcelColumn.class);
            cell.setCellValue(annotation.value());
            cell.setCellStyle(headerStyle);
        }
    }

    /**
     * 写入导出数据
     */
    private static <T> void writeExportData(Sheet sheet, List<T> dataList, Class<T> clazz) {
        CellStyle dataStyle = createDataStyle(sheet.getWorkbook());
        List<Field> fields = getExportFields(clazz);

        for (int rowIndex = 0; rowIndex < dataList.size(); rowIndex++) {
            Row row = sheet.createRow(rowIndex + 1);
            T item = dataList.get(rowIndex);

            for (int colIndex = 0; colIndex < fields.size(); colIndex++) {
                Cell cell = row.createCell(colIndex);
                try {
                    Field field = fields.get(colIndex);
                    field.setAccessible(true);
                    Object value = field.get(item);
                    setCellValue(cell, value);
                    cell.setCellStyle(dataStyle);
                } catch (Exception e) {
                    cell.setCellValue("");
                }
            }
        }
    }

    /**
     * 自动调整列宽
     */
    private static <T> void autoSizeColumns(Sheet sheet, Class<T> clazz) {
        List<Field> fields = getExportFields(clazz);
        for (int i = 0; i < fields.size(); i++) {
            sheet.autoSizeColumn(i);
            int width = sheet.getColumnWidth(i);
            if (width < 3000) {
                sheet.setColumnWidth(i, 3000);
            } else if (width > 15000) {
                sheet.setColumnWidth(i, 15000);
            }
        }
    }

    /**
     * 获取导出字段列表（按ExcelColumn注解排序）
     */
    private static <T> List<Field> getExportFields(Class<T> clazz) {
        List<Field> fields = new ArrayList<>();
        for (Field field : clazz.getDeclaredFields()) {
            if (field.isAnnotationPresent(ExcelColumn.class)) {
                fields.add(field);
            }
        }
        fields.sort(Comparator.comparingInt(f -> f.getAnnotation(ExcelColumn.class).order()));
        return fields;
    }

    /**
     * 创建表头样式
     */
    private static CellStyle createHeaderStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        font.setFontHeightInPoints((short) 11);
        style.setFont(font);
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        return style;
    }

    /**
     * 创建数据样式
     */
    private static CellStyle createDataStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
        return style;
    }

    /**
     * 设置单元格值
     */
    private static void setCellValue(Cell cell, Object value) {
        if (value == null) {
            cell.setCellValue("");
        } else if (value instanceof String) {
            cell.setCellValue((String) value);
        } else if (value instanceof Number) {
            cell.setCellValue(((Number) value).doubleValue());
        } else if (value instanceof LocalDate) {
            cell.setCellValue(value.toString());
        } else if (value instanceof LocalDateTime) {
            cell.setCellValue(value.toString());
        } else if (value instanceof Boolean) {
            cell.setCellValue((Boolean) value);
        } else {
            cell.setCellValue(value.toString());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int batchReceiveOrderItems(PurchaseOrderReceiveDTO dto) {
        // 订单ID兜底校验（orderId 由接口路径注入，此处防御 null）
        if (dto == null || dto.getOrderId() == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_ID_REQUIRED);
        }
        // 锁订单并识别同一草稿的重试；附件检查和收货均处于本方法事务内。
        if (receiptAttachments.prepare(dto)) return 0;
        // 检查订单是否存在
        PurchaseOrder order = orderMapper.selectById(dto.getOrderId());
        if (order == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_FOUND);
        }

        // 检查订单状态（已批准或待审批可收货）
        Integer status = order.getApprovalStatus();
        if (!Objects.equals(ApproveStatusEnum.PENDING.getValue(), status)
                && !Objects.equals(ApproveStatusEnum.APPROVED.getValue(), status)) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_RECEIVABLE);
        }

        if (dto.getItems()==null || dto.getItems().isEmpty() || dto.getItems().size()>500)
            throw new BusinessException("请提供1至500条收货明细");
        boolean hasProcessing = selectOrderItemEntities(dto.getOrderId()).stream()
            .anyMatch(i -> i.getProcessingPlan()!=null&&!i.getProcessingPlan().isBlank());
        var receiptLines = new java.util.ArrayList<com.jjx.inventory.domain.InventoryInboundItem>();
        var disposalFacts = new java.util.LinkedHashMap<Long,java.util.List<PurchaseProcessingService.ReceiptFact>>();
        var receivedIds = new java.util.HashSet<Long>();
        int totalCount = 0;
        for (PurchaseOrderReceiveDTO.ReceiveItemDTO itemDTO : dto.getItems()) {
            if (itemDTO==null || itemDTO.getItemId()==null || !receivedIds.add(itemDTO.getItemId()))
                throw new BusinessException("收货明细重复或无效");
            // 检查明细项
            PurchaseOrderItem item = orderItemMapper.selectById(itemDTO.getItemId());
            if (item == null) {
                throw new BusinessException(PurchaseExceptionEnum.ORDER_ITEM_NOT_FOUND, PurchaseExceptionEnum.ORDER_ITEM_NOT_FOUND.getMessage() + ": itemId=" + itemDTO.getItemId());
            }

            if (!dto.getOrderId().equals(item.getOrderId())) {
                throw new BusinessException("收货明细不属于当前采购订单");
            }
            if (item.getProcessingPlan()!=null&&!item.getProcessingPlan().isBlank()) {
                if (!Objects.equals(ApproveStatusEnum.APPROVED.getValue(),order.getApprovalStatus()))
                    throw new BusinessException("加工方案须随采购订单审核通过后才能登记实际交付");
                var preview=processingService.preview(item,itemDTO.getProcessingGroups());
                itemDTO.setReceivedQuantity(preview.receivedQuantity());receiptLines.addAll(preview.items());
                if(!preview.disposals().isEmpty())disposalFacts.put(item.getItemId(),preview.disposals());
            } else {
                if(itemDTO.getProcessingGroups()!=null&&!itemDTO.getProcessingGroups().isEmpty())
                    throw new BusinessException("普通采购行不能提交加工交付");
                if(item.getMeasurementSnapshot()!=null) {
                    receiptLines.addAll(measurementReceipt(item,itemDTO));
                } else {
                if(itemDTO.getReceivedQuantity()==null || itemDTO.getReceivedQuantity().signum()<=0)
                    throw new BusinessException("收货数量必须大于0");
                boolean rollPlanned = item.getRollCount()!=null && item.getRollCount()>0
                        && item.getRollWidthMm()!=null && item.getRollLengthM()!=null;
                if (rollPlanned) {
                    // dev-20261117-026：按卷采购行必须按卷收；卷号为空时按采购单号自动生成。
                    if (itemDTO.getRolls()==null || itemDTO.getRolls().isEmpty())
                        throw new BusinessException("该采购行按卷采购，请录入卷明细");
                    // dev-20261124-003：按物料基本单位累计（M=米，㎡=面积），面积只作派生。
                    BigDecimal rollBaseSum = BigDecimal.ZERO;
                    for (PurchaseOrderReceiveDTO.RollReceiveDTO roll : itemDTO.getRolls()) {
                        if (roll==null || roll.getRollWidthMm()==null || roll.getRollLengthM()==null
                                || roll.getRollWidthMm().signum()<=0 || roll.getRollLengthM().signum()<=0)
                            throw new BusinessException("卷宽、卷长必须大于0");
                        // 卷号留空交给入库单落库时按采购行续号，避免多次收货重复 R1/R2
                        String rollNo = roll.getRollNo()==null || roll.getRollNo().isBlank() ? null : roll.getRollNo().trim();
                        if (rollNo != null && rollNo.length()>64) throw new BusinessException("卷号不能超过64字");
                        BigDecimal area = roll.getRollWidthMm().multiply(roll.getRollLengthM())
                                .divide(BigDecimal.valueOf(1000),4,RoundingMode.HALF_UP);
                        BigDecimal baseQuantity = com.jjx.inventory.service.impl.InventoryRollServiceImpl
                                .baseQuantity(item.getUnit(), roll.getRollLengthM(), area);
                        rollBaseSum = rollBaseSum.add(baseQuantity);
                        var receipt=new com.jjx.inventory.domain.InventoryInboundItem();
                        receipt.setSourcePurchaseItemId(item.getItemId());receipt.setMaterialId(item.getMaterialId());
                        receipt.setMaterialCode(item.getMaterialCode());receipt.setMaterialName(item.getMaterialName());
                        receipt.setSpecification(item.getMaterialSpec());
                        receipt.setUnit(item.getUnit());receipt.setQuantity(baseQuantity);receipt.setUnitPrice(baseUnitCost(item));
                        receipt.setAmount(baseQuantity.multiply(baseUnitCost(item)).setScale(2,RoundingMode.HALF_UP));
                        receipt.setRollNo(rollNo);receipt.setRollWidthMm(roll.getRollWidthMm());receipt.setRollLengthM(roll.getRollLengthM());
                        receiptLines.add(receipt);
                    }
                    if (rollBaseSum.setScale(4, RoundingMode.HALF_UP).compareTo(itemDTO.getReceivedQuantity().setScale(4, RoundingMode.HALF_UP)) != 0)
                        throw new BusinessException("卷合计数量与本次收货数量不一致（按物料基本单位核对）");
                    itemDTO.setReceivedQuantity(rollBaseSum);
                } else {
                    if (itemDTO.getRolls()!=null && !itemDTO.getRolls().isEmpty())
                        throw new BusinessException("该采购行未按卷采购，不能提交卷明细");
                    var receipt=new com.jjx.inventory.domain.InventoryInboundItem();
                    receipt.setSourcePurchaseItemId(item.getItemId());receipt.setMaterialId(item.getMaterialId());
                    receipt.setMaterialCode(item.getMaterialCode());receipt.setMaterialName(item.getMaterialName());
                    receipt.setSpecification(item.getMaterialSpec());
                    receipt.setUnit(item.getUnit());receipt.setQuantity(itemDTO.getReceivedQuantity());receipt.setUnitPrice(baseUnitCost(item));
                    receipt.setAmount(item.getAmount().multiply(itemDTO.getReceivedQuantity()).divide(item.getQuantity(),2,RoundingMode.HALF_UP));
                    receiptLines.add(receipt);
                }
                }
            }
            // 更新收货数量
            BigDecimal newReceivedQuantity = item.getReceivedQuantity() != null ?
                    item.getReceivedQuantity().add(itemDTO.getReceivedQuantity()) : itemDTO.getReceivedQuantity();
            // 2026-08-18：超收校验（对齐 receiveOrderItem，此前批量接口漏校验）
            if (itemDTO.getReceivedQuantity() == null || itemDTO.getReceivedQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException("收货数量必须大于0");
            }
            if (newReceivedQuantity.compareTo(item.getQuantity()) > 0) {
                throw new BusinessException(PurchaseExceptionEnum.RECEIVE_QUANTITY_EXCEEDS, PurchaseExceptionEnum.RECEIVE_QUANTITY_EXCEEDS.getMessage()
                        + "（订单数量" + item.getQuantity().stripTrailingZeros().toPlainString()
                        + ", 已收" + (item.getReceivedQuantity() != null ? item.getReceivedQuantity().stripTrailingZeros().toPlainString() : "0")
                        + ", 本次" + itemDTO.getReceivedQuantity().stripTrailingZeros().toPlainString() + "）");
            }
            item.setReceivedQuantity(newReceivedQuantity);

            // 更新收货状态
            if (newReceivedQuantity.compareTo(item.getQuantity()) >= 0) {
                item.setReceiptStatus(ReceiptStatusEnum.COMPLETED.getValue());
            } else if (newReceivedQuantity.compareTo(BigDecimal.ZERO) > 0) {
                item.setReceiptStatus(ReceiptStatusEnum.PARTIALLY_RECEIVED.getValue());
            }

            orderItemMapper.updateById(item);
            totalCount++;
        }

        // 更新订单整体收货状态
        updateOrderReceiptStatus(dto.getOrderId());

        // 采购收货→自动生成入库单（DEV-624）：生成待仓库确认的入库单，仓库确认后才加库存（业务定稿 2026-08-11：收货≠入库）
        // 失败不吞异常：与收货同一事务，保证“收了货必有入库单”的一致性
        boolean hasRolls = receiptLines.stream().anyMatch(i -> i.getRollWidthMm()!=null && i.getRollLengthM()!=null);
        dto.setDisposalOnly(hasProcessing&&receiptLines.isEmpty()&&!disposalFacts.isEmpty());
        Long receiptInboundId = dto.isDisposalOnly()?null:(hasProcessing||hasRolls||receiptLines.stream().anyMatch(i -> i.getMeasurementSnapshot()!=null))
            ? inboundService.createInboundRecordFromPurchase(dto.getOrderId(),receiptLines)
            : inboundService.createInboundRecordFromPurchase(dto.getOrderId());
        receiptAttachments.recordDisposals(dto,receiptInboundId,disposalFacts);
        receiptAttachments.complete(dto, receiptInboundId);

        // 2026-09-18：事件改为手写 payload 后置发布，把业务单号/供应商带进通知模板
        //（原 @Event 注解只能带内部 id，通知标题只能显示「内部编号」）
        Map<String, Object> payload = new HashMap<>();
        payload.put("bizType", "purchase");
        payload.put("triggerUserId", SecurityUtils.getUserId());
        payload.put("triggerUserName", SecurityUtils.getUsername());
        payload.put("bizId", dto.getOrderId());
        payload.put("orderId", dto.getOrderId());
        payload.put("orderNo", order.getOrderNo());
        payload.put("bizNo", order.getOrderNo());
        payload.put("supplierId", order.getSupplierId());
        payload.put("supplierName", order.getSupplierName());
        payload.put("receiveCount", totalCount);
        publishEventAfterCommit("purchase.received", payload);

        return totalCount;
    }

    /** 收货只读取采购单冻结策略，所有数值来自本次实际交付。 */
    private List<com.jjx.inventory.domain.InventoryInboundItem> measurementReceipt(PurchaseOrderItem item,PurchaseOrderReceiveDTO.ReceiveItemDTO input) {
        var frozen=com.jjx.inventory.service.impl.InventoryMeasurementSnapshotService.read(item.getMeasurementSnapshot());
        var policy=frozen.policy();var prior=frozen.result().actual();
        var facts=new java.util.ArrayList<com.jjx.inventory.measurement.MeasurementInput>();
        // 按卷交付：实物单位是卷(ROLL)时每卷记 1 卷；实物单位是米(M)时每卷记该卷实际米数（面积只做计价）。
        boolean roll=com.jjx.common.util.UnitCodes.ROLL.equals(policy.physicalUnit())
                || com.jjx.common.util.UnitCodes.ROLL.equals(item.getPurchaseUnit());
        if(roll) {
            if(input.getRolls()==null || input.getRolls().isEmpty())throw new BusinessException("该采购行按卷采购，请录入每卷实际卷宽、卷长和适用的净重");
            for(var entry:input.getRolls()) {
                if(entry==null || entry.getRollWidthMm()==null || entry.getRollLengthM()==null) throw new BusinessException("每卷实际宽度与长度不能为空");
                java.math.BigDecimal physical=com.jjx.common.util.UnitCodes.M.equals(policy.physicalUnit())?entry.getRollLengthM():BigDecimal.ONE;
                facts.add(new com.jjx.inventory.measurement.MeasurementInput(physical,entry.getRollWidthMm(),null,entry.getRollLengthM(),prior.unitWeightG(),prior.grammage(),entry.getActualWeightKg()));
            }
        } else {
            if(input.getRolls()!=null&&!input.getRolls().isEmpty())throw new BusinessException("非卷材不能提交卷号明细");
            var actual=input.getMeasurementActual();
            actual=actual==null?new com.jjx.inventory.measurement.MeasurementInput(null,prior.widthMm(),prior.lengthMm(),prior.rollLengthM(),prior.unitWeightG(),prior.grammage(),null):actual;
            var result=com.jjx.inventory.measurement.MeasurementCalculator.convertLedger(policy,actual,item.getUnit(),input.getReceivedQuantity());
            facts.add(result.actual());
        }
        var result=new java.util.ArrayList<com.jjx.inventory.domain.InventoryInboundItem>();
        BigDecimal total=BigDecimal.ZERO;
        for(int n=0;n<facts.size();n++) {
            var measured=com.jjx.inventory.measurement.MeasurementCalculator.calculate(policy,facts.get(n));
            String snapshot=com.jjx.inventory.service.impl.InventoryMeasurementSnapshotService.freeze(policy,measured);
            BigDecimal quantity=com.jjx.inventory.measurement.MeasurementCalculator.ledgerQuantity(item.getUnit(),measured).setScale(4,RoundingMode.HALF_UP);
            if(quantity.signum()<=0)throw new BusinessException("本次收货换算数量必须大于0");
            var line=new com.jjx.inventory.domain.InventoryInboundItem();
            line.setSourcePurchaseItemId(item.getItemId());line.setMaterialId(item.getMaterialId());line.setMaterialCode(item.getMaterialCode());
            line.setMaterialName(item.getMaterialName());line.setSpecification(item.getMaterialSpec());line.setUnit(item.getUnit());line.setQuantity(quantity);
            BigDecimal pricingQty=com.jjx.inventory.measurement.MeasurementCalculator.ledgerQuantity(item.getPriceUnit(),measured);
            BigDecimal originalPriceQty=com.jjx.inventory.measurement.MeasurementCalculator.ledgerQuantity(item.getPriceUnit(),frozen.result());
            BigDecimal amount=item.getAmount().multiply(pricingQty).divide(originalPriceQty,2,RoundingMode.HALF_UP);
            line.setAmount(amount);line.setUnitPrice(amount.divide(quantity,4,RoundingMode.HALF_UP));line.setMeasurementSnapshot(snapshot);
            if(roll) {var entry=input.getRolls().get(n);line.setRollNo(entry.getRollNo());line.setRollWidthMm(entry.getRollWidthMm());line.setRollLengthM(entry.getRollLengthM());}
            result.add(line);total=total.add(quantity);
        }
        if(input.getReceivedQuantity()!=null && input.getReceivedQuantity().setScale(4,RoundingMode.HALF_UP).compareTo(total)!=0)
            throw new BusinessException("实际明细换算合计与本次收货数量不一致");
        input.setReceivedQuantity(total);return result;
    }

    /**
     * 事务提交后发布事件（与 InventoryInboundServiceImpl.publishIqcEventAfterCommit 同一模式）。
     * 事件配置里的通知/待办文案依赖 payload，必须在业务事务真正提交后发布，避免回滚后误发。
     */
    private void publishEventAfterCommit(String eventCode, Map<String, Object> payload) {
        Map<String, Object> payloadSnapshot = new HashMap<>(payload);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    eventPublisher.fire(eventCode, payloadSnapshot);
                }
            });
        } else {
            eventPublisher.fire(eventCode, payloadSnapshot);
        }
    }

    /**
     * 更新订单整体收货状态
     */
    private void updateOrderReceiptStatus(Long orderId) {
        // 查询订单所有明细
        LambdaQueryWrapper<PurchaseOrderItem> wrapper = Wrappers.lambdaQuery();
        wrapper.eq(PurchaseOrderItem::getOrderId, orderId);
        List<PurchaseOrderItem> items = orderItemMapper.selectList(wrapper);

        if (items.isEmpty()) {
            return;
        }

        // 统计收货状态
        long totalItems = items.size();
        long completedItems = items.stream()
                .filter(item -> Objects.equals(ReceiptStatusEnum.COMPLETED.getValue(), item.getReceiptStatus()))
                .count();
        long partiallyReceivedItems = items.stream()
                .filter(item -> Objects.equals(ReceiptStatusEnum.PARTIALLY_RECEIVED.getValue(), item.getReceiptStatus()))
                .count();

        // 更新订单收货状态
        Integer receiptStatus;
        if (completedItems == totalItems) {
            receiptStatus = ReceiptStatusEnum.COMPLETED.getValue();
        } else if (completedItems > 0 || partiallyReceivedItems > 0) {
            receiptStatus = ReceiptStatusEnum.PARTIALLY_RECEIVED.getValue();
        } else {
            receiptStatus = ReceiptStatusEnum.PENDING.getValue();
        }

        orderMapper.updateReceiptStatus(orderId, receiptStatus);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void returnGoods(Long orderId, String reason, Long materialId, Integer quantity) {
        PurchaseOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_FOUND);
        }
        log.info("采购退货: orderId={}, reason={}, materialId={}, quantity={}", orderId, reason, materialId, quantity);

        // 记录退货状态
        order.setRemark("退货: " + reason);
        orderMapper.updateById(order);

        // 退货扣库存（DEV-352 补全）：按 FIFO 扣减 + 写流水
        if (materialId != null && quantity != null && quantity > 0) {
            java.math.BigDecimal remaining = java.math.BigDecimal.valueOf(quantity);
            java.util.List<com.jjx.inventory.domain.InventoryStockItem> fifoItems =
                    stockItemMapper.selectFIFOAvailable(materialId);
            if (fifoItems == null || fifoItems.isEmpty()) {
                throw new BusinessException("物料无可用库存，无法退货");
            }
            for (com.jjx.inventory.domain.InventoryStockItem si : fifoItems) {
                if (remaining.compareTo(java.math.BigDecimal.ZERO) <= 0) break;
                java.math.BigDecimal deductQty = remaining.min(
                        si.getQuantity().subtract(si.getReservedQuantity() == null ? java.math.BigDecimal.ZERO : si.getReservedQuantity()));
                if (deductQty.compareTo(java.math.BigDecimal.ZERO) <= 0) continue;
                com.jjx.inventory.domain.InventoryTransaction tx = new com.jjx.inventory.domain.InventoryTransaction();
                tx.setTransactionType("RETURN");
                tx.setSourceType("purchase_return");
                tx.setSourceId(orderId);
                tx.setSourceNo(order.getOrderNo());
                tx.setOperatorId(com.jjx.system.utils.SecurityUtils.getUserId());
                tx.setOperatorName(com.jjx.system.utils.SecurityUtils.getUsername());
                tx.setRemark("采购退货扣减: " + reason);
                stockMutationService.applyDelta(si, deductQty.negate(), tx);
                remaining = remaining.subtract(deductQty);
            }
            if (remaining.compareTo(java.math.BigDecimal.ZERO) > 0) {
                throw new BusinessException("物料库存不足，缺少: " + remaining);
            }
            log.info("采购退货扣库存完成: materialId={}, qty={}", materialId, quantity);
        }

        log.info("采购退货成功: orderId={}", orderId);
    }


    // ==================== DEV-664 采购计划 ====================

    /**
     * 计划单转正式（计划单体系已弃用，2026-08-18：前端无确认入口，待后续清理或重构）
     *
     * @deprecated 计划单体系（plan_status=1）已弃用
     */
    @Deprecated
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int confirmPlan(Long orderId, Long supplierId, String supplierName) {
        PurchaseOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_NOT_FOUND);
        }
        if (!Objects.equals(1, order.getPlanStatus())) {
            throw new BusinessException("只有计划单可以确认转正式，当前状态: " + order.getPlanStatus());
        }
        // 校验供应商和明细
        if (supplierId == null || StringUtils.isEmpty(supplierName)) {
            throw new BusinessException(PurchaseExceptionEnum.SUPPLIER_INFO_INCOMPLETE);
        }
        List<PurchaseOrderItem> items = orderItemMapper.selectList(
                new LambdaQueryWrapper<PurchaseOrderItem>().eq(PurchaseOrderItem::getOrderId, orderId));
        if (items == null || items.isEmpty()) {
            throw new BusinessException(PurchaseExceptionEnum.ORDER_ITEMS_EMPTY);
        }

        // 转正式：plan_status 1→0，补供应商信息，进入审批流（草稿态，需提交审批）
        order.setPlanStatus(0);
        order.setSupplierId(supplierId);
        order.setSupplierName(supplierName);
        int updated = orderMapper.updateById(order) > 0 ? 1 : 0;

        // DEV-997：计划转正式后，按明细物料回写未处理预警（batchProcessAlert 接线）
        try {
            java.util.List<Long> materialIds = items.stream()
                    .map(PurchaseOrderItem::getMaterialId)
                    .filter(java.util.Objects::nonNull)
                    .distinct()
                    .collect(java.util.stream.Collectors.toList());
            if (!materialIds.isEmpty()) {
                java.util.List<Long> alertIds = alertService.getUnprocessedAlertIdsByMaterials(materialIds);
                if (!alertIds.isEmpty()) {
                    alertService.batchProcessAlert(alertIds, null, order.getOrderNo(), "采购计划确认转正式，关联采购单");
                }
            }
        } catch (Exception e) {
            log.warn("采购计划确认回写预警失败(不影响转正式): {}", e.getMessage());
        }
        return updated;
    }

    @Override
    public List<Map<String, Object>> getPlanSuggestions() {
        // 复用库存预警的采购建议（安全库存 + 订单缺料），算法已按 max_stock 优化
        return alertService.generatePurchaseSuggestions();
    }

    /**
     * 一键从建议生成计划单（计划单体系已弃用，2026-08-18：前端无调用）
     *
     * @deprecated 计划单体系已弃用
     */
    @Deprecated
    @Override
    public java.util.Map<Long, BigDecimal> getInTransitByMaterials(java.util.List<Long> materialIds) {
        // 2026-08-18 P1-B：含草稿(1)/待审批(3)/已批准(4)未收货单，防手动添加物料重复下单
        java.util.Map<Long, BigDecimal> result = new java.util.HashMap<>();
        if (materialIds == null || materialIds.isEmpty()) {
            return result;
        }
        try {
            java.util.Set<Long> want = new java.util.HashSet<>(materialIds);
            java.util.List<java.util.Map<String, Object>> rows = orderItemMapper.selectInTransitByMaterial();
            for (java.util.Map<String, Object> row : rows) {
                Object mid = row.get("material_id");
                Object qty = row.get("in_transit");
                if (mid == null || qty == null) continue;
                Long materialId = ((Number) mid).longValue();
                if (want.contains(materialId)) {
                    result.put(materialId, new BigDecimal(qty.toString()));
                }
            }
        } catch (Exception e) {
            log.warn("查询物料在途采购量失败: {}", e.getMessage());
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createPlanFromSuggestions() {
        // 092定稿：缺料预警/采购建议一键生成采购计划单（物料+数量+建议交期自动带，计划员确认后转正式走审批）
        List<Map<String, Object>> suggestions = alertService.generatePurchaseSuggestions();
        if (suggestions == null || suggestions.isEmpty()) {
            throw new BusinessException("当前无采购建议，无需生成计划单");
        }
        PurchaseOrder plan = new PurchaseOrder();
        plan.setOrderNo(generateOrderNo());
        plan.setOrderType("plan");
        plan.setPlanStatus(1); // 计划单待确认
        plan.setApprovalStatus(ApproveStatusEnum.DRAFT.getValue());
        plan.setReceiptStatus(0);
        plan.setCreateBy(com.jjx.system.utils.SecurityUtils.getUsername());
        orderMapper.insert(plan);
        int sort = 1;
        for (Map<String, Object> s : suggestions) {
            Object mid = s.get("materialId");
            Object qty = s.get("suggestQuantity");
            if (mid == null || qty == null) continue;
            PurchaseOrderItem item = new PurchaseOrderItem();
            item.setOrderId(plan.getOrderId());
            item.setMaterialId(((Number) mid).longValue());
            item.setMaterialCode((String) s.get("materialCode"));
            item.setMaterialName((String) s.get("materialName"));
            item.setQuantity(new BigDecimal(qty.toString()));
            item.setReceiptStatus(0);
            item.setItemOrder(sort++);
            fillSupplierMaterialName(item);
            orderItemMapper.insert(item);
        }
        log.info("缺料预警一键生成采购计划单: planId={}, 明细{}条", plan.getOrderId(), sort - 1);
        return plan.getOrderId();
    }

    /**
     * 从选中预警生成计划单（计划单体系已弃用，2026-08-18：预警页转采购入口已移除）
     *
     * @deprecated 计划单体系已弃用
     */
    @Deprecated
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createPlanFromAlerts(java.util.List<Long> alertIds) {
        // DEV-996：预警页选中/单条预警一键转采购——按选中预警生成计划单（物料+缺口数量自动带），生成后自动回写预警
        if (alertIds == null || alertIds.isEmpty()) {
            throw new BusinessException("请先选择要转采购的预警");
        }
        java.util.List<Map<String, Object>> suggestions = alertService.generatePurchaseSuggestions();
        if (suggestions == null || suggestions.isEmpty()) {
            throw new BusinessException("当前无采购建议，无需生成计划单");
        }
        // 按选中预警ID过滤建议（建议带 sourceAlertId=预警ID）
        java.util.Set<Long> idSet = new java.util.HashSet<>(alertIds);
        java.util.List<Map<String, Object>> filtered = suggestions.stream()
                .filter(s -> s.get("sourceAlertId") != null
                        && idSet.contains(((Number) s.get("sourceAlertId")).longValue()))
                .collect(java.util.stream.Collectors.toList());
        if (filtered.isEmpty()) {
            throw new BusinessException("所选预警无对应采购建议，无法生成计划单（可能已处理或库存已补足）");
        }
        // 建计划单（复用 092 逻辑）
        PurchaseOrder plan = new PurchaseOrder();
        plan.setOrderNo(generateOrderNo());
        plan.setOrderType("plan");
        plan.setPlanStatus(1); // 计划单待确认
        plan.setApprovalStatus(ApproveStatusEnum.DRAFT.getValue());
        plan.setReceiptStatus(0);
        plan.setCreateBy(com.jjx.system.utils.SecurityUtils.getUsername());
        orderMapper.insert(plan);
        int sort = 1;
        for (Map<String, Object> s : filtered) {
            Object mid = s.get("materialId");
            Object qty = s.get("suggestQuantity");
            if (mid == null || qty == null) continue;
            PurchaseOrderItem item = new PurchaseOrderItem();
            item.setOrderId(plan.getOrderId());
            item.setMaterialId(((Number) mid).longValue());
            item.setMaterialCode((String) s.get("materialCode"));
            item.setMaterialName((String) s.get("materialName"));
            item.setQuantity(new BigDecimal(qty.toString()));
            item.setReceiptStatus(0);
            item.setItemOrder(sort++);
            fillSupplierMaterialName(item);
            orderItemMapper.insert(item);
        }
        // 自动回写预警：状态→2 + 关联采购单号（复用 batchProcessAlert）
        try {
            alertService.batchProcessAlert(alertIds, null, plan.getOrderNo(), "预警一键转采购生成采购计划单");
        } catch (Exception e) {
            log.warn("转采购后回写预警失败: {}", e.getMessage());
        }
        log.info("选中预警一键生成采购计划单: planId={}, 明细{}条, alertIds={}", plan.getOrderId(), sort - 1, alertIds);
        return plan.getOrderId();
    }
}
