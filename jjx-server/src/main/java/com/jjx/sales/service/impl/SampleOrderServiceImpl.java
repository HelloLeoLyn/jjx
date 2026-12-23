package com.jjx.sales.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.sales.domain.dto.SalesOrderProductDTO;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.domain.entity.SalesSampleOrder;
import com.jjx.sales.domain.entity.SalesQuotation;
import com.jjx.sales.domain.entity.SalesSampleProcess;
import com.jjx.sales.domain.entity.SalesSampleBom;
import com.jjx.sales.domain.entity.SalesSampleTransfer;
import com.jjx.sales.enums.SalesOrderTypeEnum;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.enums.SalesSampleCraftType;
import com.jjx.sales.enums.SampleOrderStatusEnum;
import com.jjx.sales.enums.SampleProcessStatusEnum;
import com.jjx.sales.enums.SampleRoundResultEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.mapper.QuotationMapper;
import com.jjx.sales.mapper.SalesSampleRoundMapper;
import com.jjx.sales.mapper.SalesSampleProcessMapper;
import com.jjx.sales.mapper.SalesSampleBomMapper;
import com.jjx.sales.service.ISampleOrderService;
import com.jjx.sales.service.ISalesOrderProductService;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringBomItem;
import com.jjx.engineering.domain.entity.EngineeringRouting;
import com.jjx.product.domain.vo.EngineeringRoutingItemVO;
import com.jjx.product.domain.vo.EngineeringRoutingVO;
import com.jjx.sales.domain.vo.SampleProductPlanVO;
import com.jjx.engineering.printing.ink.ColorCode;
import com.jjx.system.annotation.Event;
import com.jjx.system.domain.entity.SysDictItem;
import com.jjx.system.domain.entity.SysOperLog;
import com.jjx.system.mapper.SysDictItemMapper;
import com.jjx.system.service.LogSaveService;
import com.jjx.system.service.OperLogChangeRecorder;
import com.jjx.system.utils.SecurityUtils;

import cn.hutool.db.sql.Order;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.common.core.page.PageResult;
import com.jjx.sales.domain.dto.SampleOrderQueryDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 样品单服务实现类
 * 独立于标准订单的样品单生命周期管理
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SampleOrderServiceImpl implements ISampleOrderService {

    /**
     * 自身代理：类内部循环调用 createSample 等带 @Event/@Transactional 的方法时必须走代理，
     * 否则自调用绕过 AOP，事件（通知/任务）不发布（2026-09-21 修复：报价转样品单拆分路径）
     */
    @Autowired
    @Lazy
    private ISampleOrderService self;

    private final com.jjx.inventory.service.impl.InventoryAlertServiceImpl inventoryAlertService;
    private final OrderMapper orderMapper;
    private final com.jjx.sales.mapper.SalesSampleOrderMapper sampleOrderMapper;
    /** 2026-09-21（dev-20260921-013）：sample.transferred 改手写 payload 用。 */
    private final com.jjx.event.EventPublisher eventPublisher;
    /** 打样油墨需求生命周期：轮次结束/作废时同步关闭并释放预占。 */
    private org.springframework.context.ApplicationEventPublisher inkDemandEvents;
    @org.springframework.beans.factory.annotation.Autowired
    public void setInkDemandEvents(org.springframework.context.ApplicationEventPublisher publisher){this.inkDemandEvents=publisher;}
    private void notifyInkSampleClosed(Long orderId,Integer roundNo,String reason){if(inkDemandEvents!=null)inkDemandEvents.publishEvent(new com.jjx.engineering.printing.ink.InkDemandEvents.SampleClosed(orderId,roundNo,reason));}
    private final QuotationMapper quotationMapper;
    private final com.jjx.sales.mapper.SalesQuotationItemMapper quotationItemMapper;
    private final com.jjx.sales.mapper.SalesInquiryMapper inquiryMapper;
    private final com.jjx.product.mapper.ProductMapper productMapper;
    private final com.jjx.product.service.ProductCustomerValidator productCustomerValidator;
    private final com.jjx.sales.mapper.SalesSampleTransferMapper sampleTransferMapper;
    private final com.jjx.sales.mapper.SalesOrderProductMapper orderProductMapper;
    private final com.jjx.system.mapper.SysTaskMapper sysTaskMapper;
    private final RedisSequenceService redisSequenceService;
    private final ISalesOrderProductService orderProductService;
    private final com.jjx.sales.service.IOrderService orderService;
    private final SalesSampleRoundMapper sampleRoundMapper;
    @org.springframework.beans.factory.annotation.Autowired
    private com.jjx.sales.sampleengineering.SamplePlanSourceQuery samplePlanSourceQuery;
    @org.springframework.beans.factory.annotation.Autowired
    private com.jjx.sales.sampleengineering.SampleDieBindingService sampleDieBindings;
    private final com.jjx.system.service.AttachmentEvidenceService attachmentEvidence;
    private final SalesSampleProcessMapper sampleProcessMapper;
    private final SysDictItemMapper sysDictItemMapper;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    private final SalesSampleBomMapper sampleBomMapper;
    private final com.jjx.inventory.mapper.InventoryOutboundOrderMapper sampleOutboundOrderMapper;
    private final com.jjx.inventory.mapper.InventoryOutboundItemMapper sampleOutboundItemMapper;
    private final com.jjx.system.service.ISysAttachmentService attachmentService;
    /** 附件引用落定（dev-20261017-002）：随单附件在保存事务内经 create() 建引用/草稿行转正。 */
    private final com.jjx.system.service.AttachmentRefService attachmentRefService;
    private final com.jjx.product.service.IEngineeringBomService bomService;
    private final com.jjx.product.service.IEngineeringRoutingService routingService;
    private final com.jjx.product.service.IProductService productService;
    private final com.jjx.product.mapper.EngineeringBomItemMapper bomItemMapper;
    private final com.jjx.inventory.mapper.InventoryMaterialMapper inventoryMaterialMapper;
    private final com.jjx.engineering.mapper.RoutingItemMapper routingItemMapper;
    private final com.jjx.product.mapper.ProductStandardProcessMapper standardProcessMapper;
    private final com.jjx.product.mapper.EngineeringFilmMapper engineeringFilmMapper;
    private final LogSaveService logSaveService;
    private final OperLogChangeRecorder changeRecorder;
    private final com.jjx.sales.mapper.CustomerMapper customerMapper;
    @Autowired private com.jjx.engineering.printing.screen.ScreenService screenService;
    @Autowired private com.jjx.engineering.printing.film.FilmEngineeringService filmBindings;
    /** 打样标准入口独立样式绑定（dev-20261215-015）：保存时捕获，执行时只读快照。 */
    @Autowired private com.jjx.engineering.printing.film.FilmStyleBindingService filmStyleBindings;
    @Autowired private com.jjx.engineering.printing.film.FilmEngineeringQuery filmQuery;
    /** 审核流水（dev-20261018-021）：审核/退回意见写 review_flow，不再覆盖 sales_order.remark。 */
    private final com.jjx.system.service.ReviewFlowService reviewFlowService;

    private static final String SOURCE_QUOTATION = "QUOTATION";
    private static final String SOURCE_SALES_ORDER = "SALES_ORDER";
    private static final String SOURCE_SAMPLE_ORDER = "SAMPLE_ORDER";
    /** 确认方式缺省值（dev-20261106-009）：渠道字段未单列前先记录为“客户确认”。 */
    private static final String DEFAULT_SAMPLE_CONFIRM_METHOD = "客户确认";

    private static final List<Integer> ACTIVE_ORDER_SAMPLE_STATUSES = List.of(
            SampleOrderStatusEnum.CREATED.getValue(), SampleOrderStatusEnum.REQUEST.getValue(),
            SampleOrderStatusEnum.ENGINEERING.getValue(), SampleOrderStatusEnum.SAMPLE_READY.getValue(),
            SampleOrderStatusEnum.SAMPLE_SENT.getValue(), SampleOrderStatusEnum.REJECTED.getValue(),
            SampleOrderStatusEnum.CONFIRMED.getValue(), SampleOrderStatusEnum.TRANSFERRED.getValue());

    private SalesOrder requireSampleSourceOrder(Long orderId) {
        // 打样创建不再锁来源订单（dev-20261215-003），防重由来源明细有效唯一键承担。
        SalesOrder source = orderId == null ? null : orderMapper.selectById(orderId);
        if (source == null || !SalesOrderTypeEnum.STANDARD.getCode().equals(source.getOrderType()))
            throw new BusinessException("来源销售订单不存在");
        return source;
    }

    /** 允许发起打样的订单状态：未结束订单（含生产中补打样），已发货/已完成/已取消禁止。 */
    private static final Set<Integer> SAMPLEABLE_ORDER_STATUSES = java.util.Arrays.stream(
                    new SalesOrderStatusEnum[]{SalesOrderStatusEnum.DRAFT, SalesOrderStatusEnum.PENDING_REVIEW,
                            SalesOrderStatusEnum.REVIEWING, SalesOrderStatusEnum.APPROVED, SalesOrderStatusEnum.REJECTED,
                            SalesOrderStatusEnum.CONFIRMED, SalesOrderStatusEnum.IN_PRODUCTION})
            .map(SalesOrderStatusEnum::getValue).collect(Collectors.toUnmodifiableSet());

    /**
     * 打样来源订单状态闸门（dev-20261018-039）：预填、批量建单、旧单产品来源建单共用。
     * 未知/空状态不猜作允许，明确拒绝并提示核查。
     */
    private void requireSampleableOrderStatus(SalesOrder source) {
        Integer status = source.getOrderStatus();
        var resolved = SalesOrderStatusEnum.getByValueSafe(status);
        if (resolved.isPresent() && SAMPLEABLE_ORDER_STATUSES.contains(status)) {
            return;
        }
        String label = resolved.map(SalesOrderStatusEnum::getLabel).orElse("未知");
        throw new BusinessException("订单[" + source.getOrderNo() + "]当前状态为[" + label
                + "]，不可发起打样" + (resolved.isPresent() ? "" : "，请核查订单状态后再试"));
    }

    private List<com.jjx.sales.domain.vo.SalesOrderSampleOptionsVO.ActiveSample> activeOrderSamples(
            SalesOrder source, Long productId, String productCode) {
        boolean lock = org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()
                && !org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly();
        return sampleOrderMapper.selectActiveOrderSamples(SOURCE_SALES_ORDER, source.getOrderNo(), source.getCustomerId(),
                productId, productCode, SalesOrderTypeEnum.SAMPLE.getCode(), ACTIVE_ORDER_SAMPLE_STATUSES, lock);
    }

    private String sampleSourceVersion(SalesOrder source, List<com.jjx.sales.domain.vo.SalesOrderProductVO> items) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", source.getOrderId()); data.put("orderNo", source.getOrderNo());
        data.put("customerId", source.getCustomerId()); data.put("customerName", source.getCustomerName());
        data.put("contactPerson", source.getContactPerson()); data.put("contactPhone", source.getContactPhone());
        data.put("updated", source.getUpdateTime()); data.put("deliveryDate", source.getDeliveryDate());
        data.put("items", items.stream().sorted(java.util.Comparator.comparing(com.jjx.sales.domain.vo.SalesOrderProductVO::getId)).toList());
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(objectMapper.writeValueAsBytes(data)));
        } catch (java.security.NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("无法生成订单打样版本", e);
        }
    }

    @Override
    public com.jjx.sales.domain.vo.SalesOrderSampleOptionsVO getSalesOrderSampleOptions(Long sourceOrderId) {
        SalesOrder source = requireSampleSourceOrder(sourceOrderId);
        requireSampleableOrderStatus(source);
        var items = orderProductService.getListByOrderId(sourceOrderId);
        var result = new com.jjx.sales.domain.vo.SalesOrderSampleOptionsVO();
        result.setOrderId(sourceOrderId); result.setOrderNo(source.getOrderNo()); result.setCustomerId(source.getCustomerId());
        result.setCustomerName(source.getCustomerName()); result.setContactPerson(source.getContactPerson()); result.setContactPhone(source.getContactPhone());
        if (source.getDeliveryDate() != null) result.setDeliveryDate(source.getDeliveryDate().toInstant().atZone(ZoneId.systemDefault()).toLocalDate().toString());
        result.setSourceVersion(sampleSourceVersion(source, items));
        result.setItems(items.stream().map(row -> {
            var item = new com.jjx.sales.domain.vo.SalesOrderSampleOptionsVO.Item();
            item.setItemId(row.getId()); item.setProductId(row.getProductId()); item.setProductCode(row.getProductCode());
            item.setProductName(row.getProductName()); item.setOrderQuantity(row.getQuantity()); item.setUnit(row.getUnit());
            item.setRemark(row.getLineRemark() != null ? row.getLineRemark() : row.getRemark());
            item.setActiveSamples(activeOrderSamples(source, row.getProductId(), row.getProductCode()));
            return item;
        }).toList());
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<SalesOrder> createBatchFromSalesOrder(Long sourceOrderId, com.jjx.sales.domain.dto.SalesOrderBatchSampleDTO dto) {
        // dev-20261215-003：不再对来源订单 FOR UPDATE，避免审核后置任务与订单/打样互相等锁；
        // 重复建单由 sales_sample_order 的来源明细有效唯一键与已有样品单检查防重。
        SalesOrder source = requireSampleSourceOrder(sourceOrderId);
        // 重读当前状态：弹窗打开后订单变终态也必须拒绝（dev-20261018-039）
        requireSampleableOrderStatus(source);
        if (dto == null || dto.getItems() == null || dto.getItems().isEmpty()) throw new BusinessException("请至少勾选一个打样产品");
        var sourceItems = orderProductService.getListByOrderId(sourceOrderId);
        if (!sampleSourceVersion(source, sourceItems).equals(dto.getSourceVersion())) throw new BusinessException("原订单资料已变化，请刷新后重新勾选打样产品");
        Map<Long, com.jjx.sales.domain.vo.SalesOrderProductVO> byId = sourceItems.stream().collect(Collectors.toMap(
                com.jjx.sales.domain.vo.SalesOrderProductVO::getId, row -> row));
        Set<Long> itemIds = new LinkedHashSet<>(); Set<Long> productIds = new LinkedHashSet<>(); Set<String> codes = new LinkedHashSet<>();
        // 所有行先校验，随后仍在同一来源订单锁和同一事务中逐产品建单。
        for (var requested : dto.getItems()) {
            var row = requested == null ? null : byId.get(requested.getItemId());
            if (row == null) throw new BusinessException("选中的产品明细不属于来源销售订单，请刷新后重试");
            String code = row.getProductCode() == null ? "" : row.getProductCode().trim();
            if (!itemIds.add(row.getId()) || row.getProductId() != null && !productIds.add(row.getProductId())
                    || !codes.add(code.toUpperCase(java.util.Locale.ROOT))) throw new BusinessException("产品[" + code + "]不能重复勾选");
            if (code.isEmpty()) throw new BusinessException("来源订单产品编码为空，请先完善订单");
            try {
                if (requested.getQuantity() == null || requested.getQuantity().intValueExact() <= 0) throw new ArithmeticException();
            } catch (ArithmeticException e) { throw new BusinessException("产品[" + code + "]的打样数量必须为正整数且不超过2147483647"); }
            if (!activeOrderSamples(source, row.getProductId(), code).isEmpty()) throw new BusinessException("产品[" + code + "]已有进行中的样品单，请打开现有样品单");
            if (row.getProductId() != null) productCustomerValidator.validateBelongsToCustomer(row.getProductId(), source.getCustomerId());
        }
        List<SalesOrder> created = new ArrayList<>();
        for (var requested : dto.getItems()) {
            var row = byId.get(requested.getItemId());
            var sample = new com.jjx.sales.domain.dto.SampleOrderCreateDTO();
            sample.setCustomerId(source.getCustomerId()); sample.setSourceType(SOURCE_SALES_ORDER); sample.setSourceNo(source.getOrderNo());
            sample.setContactPerson(source.getContactPerson()); sample.setContactPhone(source.getContactPhone());
            sample.setDeliveryDate(dto.getDeliveryDate() == null ? null : dto.getDeliveryDate().toString());
            sample.setTechRequirement(dto.getTechRequirement()); sample.setRemark(requested.getRemark());
            var item = new com.jjx.sales.domain.dto.SampleOrderCreateDTO.Item();
            item.setProductId(row.getProductId()); item.setProductCode(row.getProductCode()); item.setProductName(row.getProductName());
            item.setSpecification(row.getSpecification()); item.setCustomerMaterialNo(row.getCustomerMaterialNo());
            item.setUnit(row.getUnit()); item.setQuantity(requested.getQuantity().intValueExact());
            item.setSourceItemId(row.getId()); sample.setItems(List.of(item));
            try {
                SalesOrder saved = self.createSample(sample);
                SalesOrder current = orderMapper.selectById(saved.getOrderId());
                if (current == null || !java.util.Objects.equals(current.getTotalQuantity(), item.getQuantity())
                        || !java.util.Objects.equals(current.getSampleQty(), item.getQuantity())) throw new BusinessException("样品数量同步失败");
                created.add(current);
            } catch (RuntimeException e) {
                throw new BusinessException("产品[" + row.getProductCode() + "]创建失败，整批未保存：" + e.getMessage());
            }
        }
        return created;
    }

    /** 样品订单公共主表落库后同步一对一扩展记录。 */
    private void upsertSampleOrderProfile(SalesOrder order) {
        upsertSampleOrderProfile(order, null);
    }

    private void upsertSampleOrderProfile(SalesOrder order, Long sourceItemId) {
        if (order == null || order.getOrderId() == null
                || !SalesOrderTypeEnum.SAMPLE.getCode().equals(order.getOrderType())) {
            return;
        }
        SalesSampleOrder profile = sampleOrderMapper.selectByOrderId(order.getOrderId());
        if (profile == null) {
            profile = new SalesSampleOrder();
            profile.setOrderId(order.getOrderId());
        }
        if (order.getSourceType() != null) profile.setSourceType(order.getSourceType());
        if (order.getSourceNo() != null) profile.setSourceNo(order.getSourceNo());
        if (sourceItemId != null) profile.setSourceItemId(sourceItemId);
        profile.setSampleStatus(order.getSampleStatus());
        profile.setSampleRound(order.getSampleRound());
        profile.setSampleQty(order.getSampleQty());
        profile.setEngineeringNote(order.getEngineeringNote());
        profile.setEngineeringAcceptor(order.getEngineeringAcceptor());
        profile.setEngineeringAcceptTime(order.getEngineeringAcceptTime());
        profile.setRejectReason(order.getRejectReason());
        profile.setCurrentProcess(order.getCurrentProcess());
        profile.setSampleCost(order.getSampleCost());
        profile.setSampleWorkHours(order.getSampleWorkHours());
        profile.setSampleTrackingNo(order.getSampleTrackingNo());
        profile.setSampleSendDate(order.getSampleSendDate());
        profile.setSampleConfirmDate(order.getSampleConfirmDate());
        profile.setConfirmBy(order.getConfirmBy());
        profile.setConfirmMethod(order.getConfirmMethod());
        profile.setConfirmTime(order.getConfirmTime());
        profile.setConfirmSentTime(order.getConfirmSentTime());
        profile.setSampleClientName(order.getSampleClientName());
        profile.setConvertedOrderId(order.getConvertedOrderId());
        profile.setConvertOrderTime(order.getConvertOrderTime());
        profile.setFormalVersion(order.getFormalVersion());
        profile.setLastTransferTime(order.getLastTransferTime());
        if (profile.getSampleOrderId() == null) sampleOrderMapper.insert(profile);
        else sampleOrderMapper.updateById(profile);
    }

    /** 读取样品扩展信息并回填到领域对象，供逐步切换查询链路使用。 */
    private SalesOrder loadSampleOrder(Long orderId) {
        SalesOrder order = orderMapper.selectById(orderId);
        if (order == null || !SalesOrderTypeEnum.SAMPLE.getCode().equals(order.getOrderType())) return order;
        SalesSampleOrder p = sampleOrderMapper.selectByOrderId(orderId);
        if (p == null) return order;
        order.setSourceType(p.getSourceType()); order.setSourceNo(p.getSourceNo());
        order.setSampleStatus(p.getSampleStatus()); order.setSampleRound(p.getSampleRound());
        order.setSampleQty(p.getSampleQty()); order.setEngineeringNote(p.getEngineeringNote());
        order.setEngineeringAcceptor(p.getEngineeringAcceptor()); order.setEngineeringAcceptTime(p.getEngineeringAcceptTime());
        order.setRejectReason(p.getRejectReason()); order.setCurrentProcess(p.getCurrentProcess());
        order.setSampleCost(p.getSampleCost()); order.setSampleWorkHours(p.getSampleWorkHours());
        order.setSampleTrackingNo(p.getSampleTrackingNo()); order.setSampleSendDate(p.getSampleSendDate());
        order.setSampleConfirmDate(p.getSampleConfirmDate()); order.setConfirmBy(p.getConfirmBy());
        order.setConfirmMethod(p.getConfirmMethod()); order.setConfirmTime(p.getConfirmTime());
        order.setConfirmSentTime(p.getConfirmSentTime()); order.setSampleClientName(p.getSampleClientName());
        order.setConvertedOrderId(p.getConvertedOrderId()); order.setConvertOrderTime(p.getConvertOrderTime());
        order.setFormalVersion(p.getFormalVersion()); order.setLastTransferTime(p.getLastTransferTime());
        order.setSampleProductId(p.getProductId()); order.setSampleProductCode(p.getProductCode());
        order.setSampleProductName(p.getProductName()); order.setSampleProductSpecification(p.getProductSpecification());
        return order;
    }

    // ============ 状态更新辅助 ============

    /**
     * 安全更新样品单状态（带旧状态校验防并发）
     */
    private void safeTransition(Long orderId, SampleOrderStatusEnum from, SampleOrderStatusEnum to, String actionDesc) {
        int affected = orderMapper.updateSampleStatus(orderId, from.getValue(), to.getValue());
        if (affected == 0) {
            SalesOrder current = orderMapper.selectById(orderId);
            String statusName = current != null && current.getSampleStatus() != null
                    ? SampleOrderStatusEnum.getByValueSafe(current.getSampleStatus()).map(SampleOrderStatusEnum::getLabel).orElse("未知")
                    : "未知";
            throw new BusinessException(String.format("样品单状态已变更(当前:%s)，无法%s，请刷新后重试", statusName, actionDesc));
        }
        log.info("样品单[{}] 状态 {} → {}", orderId, from.getLabel(), to.getLabel());
    }

    /**
     * 接单时保证当前轮次存在轮次快照（dev-20261106-009）。
     * 同轮重复接单不重复插入；插入失败抛异常，随接单事务一起回滚，不留孤立轮次行。
     */
    private void ensureRoundSnapshot(Long orderId, int roundNo) {
        List<com.jjx.sales.domain.entity.SalesSampleRound> rounds = sampleRoundMapper.selectByOrderId(orderId);
        if (rounds != null) {
            for (com.jjx.sales.domain.entity.SalesSampleRound row : rounds) {
                if (row != null && Integer.valueOf(roundNo).equals(row.getRoundNo())) {
                    return;
                }
            }
        }
        com.jjx.sales.domain.entity.SalesSampleRound round = new com.jjx.sales.domain.entity.SalesSampleRound();
        round.setOrderId(orderId);
        round.setRoundNo(roundNo);
        round.setResult("pending");
        if (sampleRoundMapper.insert(round) != 1) {
            throw new BusinessException("接单时创建轮次快照失败");
        }
    }

    /**
     * 客户确认时落确认方式（dev-20261106-009）。
     * 口径：请求值 > 扩展行已有值 > 既定默认值；只写本次确认，历史空值不做批量订正。
     */
    private void persistConfirmMethod(Long orderId, String clientName, String requestedMethod) {
        SalesSampleOrder profile = sampleOrderMapper.selectByOrderId(orderId);
        boolean existing = profile != null && profile.getSampleOrderId() != null;
        if (profile == null) {
            profile = new SalesSampleOrder();
            profile.setOrderId(orderId);
        }
        String resolved = requestedMethod != null && !requestedMethod.isBlank()
                ? requestedMethod.trim()
                : (profile.getConfirmMethod() != null && !profile.getConfirmMethod().isBlank()
                        ? profile.getConfirmMethod().trim() : DEFAULT_SAMPLE_CONFIRM_METHOD);
        profile.setConfirmMethod(resolved);
        profile.setConfirmTime(LocalDateTime.now());
        if (clientName != null && !clientName.isBlank()) {
            profile.setConfirmBy(clientName.trim());
        }
        if (existing) {
            sampleOrderMapper.updateById(profile);
        } else {
            sampleOrderMapper.insert(profile);
        }
    }

    // ============ 核心业务流程 ============

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<SalesOrder> createSplitFromQuotation(Long quotationId, Integer sampleQty, String remark,
                                                      String deliveryDate, String contactPerson,
                                                      String contactPhone, String techRequirement) {
        SalesQuotation quotation = quotationMapper.selectById(quotationId);
        if (quotation == null || quotation.getDeleted() == 1) throw new BusinessException("报价单不存在");
        List<com.jjx.sales.domain.entity.SalesQuotationItem> sourceItems = quotationItemMapper.selectList(
                Wrappers.<com.jjx.sales.domain.entity.SalesQuotationItem>lambdaQuery()
                        .eq(com.jjx.sales.domain.entity.SalesQuotationItem::getQuotationId, quotationId));
        if (sourceItems == null || sourceItems.isEmpty()) throw new BusinessException("报价单没有产品明细");
        List<SalesOrder> result = new ArrayList<>();
        for (int i = 0; i < sourceItems.size(); i++) {
            com.jjx.sales.domain.entity.SalesQuotationItem source = sourceItems.get(i);
            com.jjx.sales.domain.dto.SampleOrderCreateDTO dto = new com.jjx.sales.domain.dto.SampleOrderCreateDTO();
            dto.setCustomerId(quotation.getCustomerId());
            if (i == 0) {
                dto.setSourceType(SOURCE_QUOTATION);
                dto.setSourceNo(quotation.getQuotationNo());
            }
            dto.setDeliveryDate(deliveryDate); dto.setContactPerson(contactPerson);
            dto.setContactPhone(contactPhone); dto.setTechRequirement(techRequirement); dto.setRemark(remark);
            com.jjx.sales.domain.dto.SampleOrderCreateDTO.Item item = new com.jjx.sales.domain.dto.SampleOrderCreateDTO.Item();
            item.setProductId(source.getProductId()); item.setProductCode(source.getProductCode());
            item.setProductName(source.getProductName()); item.setQuantity(sampleQty != null ? sampleQty : source.getQuantity());
            item.setUnit(source.getUnit());
            dto.setItems(List.of(item));
            // 走自身代理调用：保证 createSample 上的 @Event("sample.created") 生效（自调用会被 AOP 绕过）
            SalesOrder sample = self.createSample(dto);
            if (i > 0) {
                SalesSampleOrder profile = sampleOrderMapper.selectByOrderId(sample.getOrderId());
                profile.setSourceType(SOURCE_QUOTATION);
                profile.setSourceNo(quotation.getQuotationNo());
                sampleOrderMapper.updateById(profile);
                sample.setSourceType(SOURCE_QUOTATION);
                sample.setSourceNo(quotation.getQuotationNo());
            }
            result.add(sample);
        }
        return result;
    }

    @Override
    @Event(value = "sample.created", bizId = "#result.orderId", bizType = "'sample'",
            params = {"bizNo=#result.orderNo", "orderNo=#result.orderNo"})
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder createFromQuotation(Long quotationId, Integer sampleQty, String remark,
                                          String deliveryDate, String contactPerson, String contactPhone, String techRequirement) {
        SalesQuotation quotation = quotationMapper.selectById(quotationId);
        if (quotation == null || quotation.getDeleted() == 1) {
            throw new BusinessException("报价单不存在");
        }

        // 防重复转换：已完成(9)的报价单不可再转样品
        if (quotation.getQuotationStatus() != null
                && quotation.getQuotationStatus() == com.jjx.sales.enums.QuotationStatus.COMPLETED.getValue()) {
            throw new BusinessException("报价单已完成，不可重复转样品单");
        }
        // 只有客户已确认(2)的报价单可转样品单（8-03 规则）
        if (quotation.getQuotationStatus() == null
                || quotation.getQuotationStatus() != com.jjx.sales.enums.QuotationStatus.ACCEPTED.getValue()) {
            throw new BusinessException("只有客户已确认的报价单可以转为样品单");
        }

        // 生成订单编号
        String orderNo = redisSequenceService.generateBusinessNumberByType("sample_order", "SP", "yyMMdd", 3);

        SalesOrder order = new SalesOrder();
        order.setOrderNo(orderNo);
        order.setSourceType(SOURCE_QUOTATION);
        order.setSourceNo(quotation.getQuotationNo());
        order.setCustomerId(quotation.getCustomerId());
        order.setCustomerName(quotation.getCustomerName());
        com.jjx.sales.domain.entity.SalesCustomer quotationCustomer =
                customerMapper.selectById(quotation.getCustomerId());
        order.setCustomerShortName(quotationCustomer == null ? null : quotationCustomer.getCustomerShortName());
        // 联系人/电话：创建时传入则覆盖报价单默认值
        order.setContactPerson(contactPerson != null && !contactPerson.isEmpty()
                ? contactPerson : quotation.getContactPerson());
        order.setContactPhone(contactPhone != null && !contactPhone.isEmpty()
                ? contactPhone : quotation.getContactPhone());
        order.setOrderDate(new Date());
        order.setOrderType(SalesOrderTypeEnum.SAMPLE.getCode());
        order.setSampleStatus(SampleOrderStatusEnum.CREATED.getValue());
        order.setSampleRound(1);
        // DEV-1111：打样数量前端传入优先；未传时按报价单明细数量求和默认（与 total_quantity 口径一致），无明细兜底 1
        if (sampleQty == null) {
            java.util.List<com.jjx.sales.domain.entity.SalesQuotationItem> qItems = quotationItemMapper.selectList(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesQuotationItem>()
                            .eq(com.jjx.sales.domain.entity.SalesQuotationItem::getQuotationId, quotationId));
            int sum = 0;
            if (qItems != null) {
                for (com.jjx.sales.domain.entity.SalesQuotationItem it : qItems) {
                    sum += it.getQuantity() != null ? it.getQuantity() : 0;
                }
            }
            sampleQty = sum > 0 ? sum : 1;
        }
        order.setSampleQty(sampleQty);
        order.setCurrency(quotation.getCurrency());
        order.setExchangeRate(quotation.getExchangeRate());
        order.setSalesManagerId(quotation.getSalesPersonId());
        order.setSalesManagerName(quotation.getSalesPersonName());
        order.setRemark(remark);
        // DEV-806：total_quantity 不再用打样数量 sampleQty，明细复制后按明细求和
        order.setTotalQuantity(0);
        order.setTotalAmount(quotation.getTotalAmount());
        order.setFinalAmount(quotation.getFinalAmount());
        // 期望交样日期：创建时传入优先，否则继承报价单有效期
        if (deliveryDate != null && !deliveryDate.isEmpty()) {
            try {
                order.setDeliveryDate(Date.from(java.time.LocalDate.parse(deliveryDate)
                        .atStartOfDay(ZoneId.systemDefault()).toInstant()));
            } catch (Exception e) {
                log.warn("解析期望交样日期失败: {}", deliveryDate);
            }
        } else if (quotation.getValidUntil() != null) {
            order.setDeliveryDate(Date.from(quotation.getValidUntil().atStartOfDay(ZoneId.systemDefault()).toInstant()));
        }
        // 技术要求（工程打样要求）写入工程备注，打样工作台/转量产可继承
        if (techRequirement != null && !techRequirement.isEmpty()) {
            order.setEngineeringNote(techRequirement);
        }
        // 继承报价单链路追踪ID（同一业务链路）
        order.setTraceId(quotation.getTraceId());

        orderMapper.insert(order);
        upsertSampleOrderProfile(order);
        log.info("从报价单[{}]创建样品单[{}] orderId={}", quotation.getQuotationNo(), orderNo, order.getOrderId());

        // 复制报价单明细到样品单（产品资料转移/转量产依赖明细，源头修复）
        copyQuotationItemsToOrder(quotationId, order.getOrderId());
        // DEV-806：统一打样聚合口径——total_quantity 按明细求和
        updateTotalQuantityByItems(order.getOrderId());

        // 报价单状态更新：已确认(2) → 已完成(9)（报价已转化为样品打样，不可重复转），并回写转换结果（DEV-594，与转订单对齐）
        try {
            SalesQuotation update = new SalesQuotation();
            update.setQuotationId(quotationId);
            update.setQuotationStatus(com.jjx.sales.enums.QuotationStatus.COMPLETED.getValue());
            update.setConvertedOrderId(order.getOrderId());
            update.setConvertTime(LocalDateTime.now());
            quotationMapper.updateById(update);
            log.info("报价单[{}] 转样品后状态 → 已完成(9)，样品单ID={}", quotation.getQuotationNo(), order.getOrderId());
        } catch (Exception e) {
            log.warn("更新报价单状态失败: {}", e.getMessage());
        }

        return order;
    }

    /**
     * 复制样品单（DEV-1114）：任意状态均可复制（含打样中/已确认/客户退回等，
     * 2026-09-15 按 B 口径放宽，不再限制终态），一键生成新草稿单（CREATED），复制明细，
     * 双向写操作日志（对齐 copyOrder）
     */
    @Override
    @Event(value = "sample.created", bizId = "#result.orderId", bizType = "'sample'",
            params = {"bizNo=#result.orderNo", "orderNo=#result.orderNo"})
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder copySampleOrder(Long orderId) {
        SalesOrder source = orderMapper.selectById(orderId);
        if (source == null) {
            throw new BusinessException("样品单不存在");
        }
        if (!SalesOrderTypeEnum.SAMPLE.getCode().equals(source.getOrderType())) {
            throw new BusinessException("该单据不是样品单，不可复制");
        }
        // 任意状态均可复制（2026-09-15 放宽：不再限制终态，B 口径）

        // 生成新样品单号
        String orderNo = redisSequenceService.generateBusinessNumberByType("sample_order", "SP", "yyMMdd", 3);

        SalesOrder copy = new SalesOrder();
        copy.setOrderNo(orderNo);
        copy.setSourceType(SOURCE_SAMPLE_ORDER);
        copy.setSourceNo(source.getOrderNo());
        copy.setCustomerId(source.getCustomerId());
        copy.setCustomerName(source.getCustomerName());
        copy.setCustomerShortName(source.getCustomerShortName());
        copy.setContactPerson(source.getContactPerson());
        copy.setContactPhone(source.getContactPhone());
        copy.setOrderDate(new Date());
        copy.setDeliveryDate(source.getDeliveryDate());
        copy.setOrderType(SalesOrderTypeEnum.SAMPLE.getCode());
        copy.setSampleStatus(SampleOrderStatusEnum.CREATED.getValue());
        copy.setSampleRound(1);
        copy.setSampleQty(0);
        // 技术要求（工程打样要求）继承原单，新单可继续传承
        copy.setEngineeringNote(source.getEngineeringNote());
        copy.setCurrency(source.getCurrency());
        copy.setExchangeRate(source.getExchangeRate());
        // 销售负责人：复制人（当前登录用户），与 createSample 一致
        try {
            copy.setSalesManagerId(SecurityUtils.getUserId());
            copy.setSalesManagerName(SecurityUtils.getDisplayName());
        } catch (Exception ignored) {
        }
        copy.setRemark("复制自样品单[" + source.getOrderNo() + "]"
                + (source.getRemark() != null ? "\n" + source.getRemark() : ""));
        copy.setTotalQuantity(0);
        copy.setTotalAmount(source.getTotalAmount());
        copy.setFinalAmount(source.getFinalAmount());
        // 独立链路追踪（不复用原单链路）
        copy.setTraceId(java.util.UUID.randomUUID().toString().replace("-", ""));

        orderMapper.insert(copy);
        upsertSampleOrderProfile(copy);
        log.info("复制样品单[{}]生成新样品单[{}] orderId={}", source.getOrderNo(), orderNo, copy.getOrderId());

        // 复制产品明细（全字段）
        java.util.List<com.jjx.sales.domain.vo.SalesOrderProductVO> items =
                orderProductService.getListByOrderId(orderId);
        if (items != null && !items.isEmpty()) {
            java.util.List<com.jjx.sales.domain.dto.SalesOrderProductDTO> dtos = new java.util.ArrayList<>();
            for (com.jjx.sales.domain.vo.SalesOrderProductVO it : items) {
                com.jjx.sales.domain.dto.SalesOrderProductDTO dto = new com.jjx.sales.domain.dto.SalesOrderProductDTO();
                dto.setOrderId(copy.getOrderId());
                dto.setProductId(it.getProductId());
                dto.setProductCode(it.getProductCode());
                dto.setProductName(it.getProductName());
                dto.setQuantity(it.getQuantity());
                dto.setUnit(it.getUnit());
                dto.setUnitPrice(it.getUnitPrice());
                dto.setAmount(it.getAmount());
                dto.setSpecification(it.getSpecification());
                dto.setCustomerMaterialNo(it.getCustomerMaterialNo());
                dto.setLineRemark(it.getLineRemark());
                dto.setRemark(it.getRemark());
                dtos.add(dto);
            }
            orderProductService.batchAdd(dtos);
        }

        // DEV-806 口径：total_quantity 按明细求和，sample_qty 同步
        updateTotalQuantityByItems(copy.getOrderId());
        try {
            int sum = 0;
            for (com.jjx.sales.domain.vo.SalesOrderProductVO v : orderProductService.getListByOrderId(copy.getOrderId())) {
                sum += v.getQuantity() != null ? v.getQuantity() : 0;
            }
            SalesOrder u = new SalesOrder();
            u.setOrderId(copy.getOrderId());
            u.setSampleQty(sum);
            orderMapper.updateById(u);
        } catch (Exception e) {
            log.warn("同步 sample_qty 失败: {}", e.getMessage());
        }

        // 双向操作日志：新单一条（带新单 traceId）+ 原单一条（带原单 traceId），双向可查
        try {
            SysOperLog newLog = new SysOperLog();
            newLog.setModule("样品单管理");
            newLog.setBusinessType(1); // 新增
            newLog.setOperUrl("/sales/sample-order/copy/" + orderId);
            newLog.setBizType("sample");
            newLog.setBizId(String.valueOf(copy.getOrderId()));
            newLog.setTraceId(copy.getTraceId());
            newLog.setBizStatus(InventoryOrderStatusEnum.APPROVED.getLabel()); // 新单草稿
            newLog.setStatus(1);
            newLog.setOperParam("{\"action\":\"copy\",\"sourceOrderNo\":\"" + source.getOrderNo() + "\"}");
            newLog.setCreateTime(LocalDateTime.now());
            try {
                newLog.setUserId(SecurityUtils.getUserId());
                newLog.setUsername(SecurityUtils.getUsername());
                newLog.setRealName(SecurityUtils.getRealName());
            } catch (Exception ignored) {
            }
            logSaveService.saveOperLog(newLog);
        } catch (Exception e) {
            log.warn("记录新单复制日志失败: {}", e.getMessage());
        }
        try {
            SysOperLog operLog = new SysOperLog();
            operLog.setModule("样品单管理");
            operLog.setBusinessType(2); // 修改
            operLog.setOperUrl("/sales/sample-order/copy/" + orderId);
            operLog.setBizType("sample");
            operLog.setBizId(String.valueOf(orderId));
            operLog.setTraceId(source.getTraceId());
            operLog.setBizStatus(InventoryOrderStatusEnum.getByValue(source.getOrderStatus()).getLabel());
            operLog.setStatus(1);
            operLog.setOperParam("{\"action\":\"copy\",\"newOrderNo\":\"" + copy.getOrderNo()
                    + "\",\"newOrderId\":" + copy.getOrderId() + "}");
            operLog.setCreateTime(LocalDateTime.now());
            try {
                operLog.setUserId(SecurityUtils.getUserId());
                operLog.setUsername(SecurityUtils.getUsername());
                operLog.setRealName(SecurityUtils.getRealName());
            } catch (Exception ignored) {
            }
            logSaveService.saveOperLog(operLog);
        } catch (Exception e) {
            log.warn("记录原单复制日志失败: {}", e.getMessage());
        }

        log.info("样品单[{}]复制成功，生成新样品单[{}](orderId={})", source.getOrderNo(), copy.getOrderNo(), copy.getOrderId());
        return copy;
    }

    /**
     * 更新样品单（驳回后编辑：仅 CREATED 状态可编辑；明细事务内全量替换；锁定单号/来源报价/状态/审核工程字段）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder updateSampleOrder(Long orderId, com.jjx.sales.domain.dto.SampleOrderUpdateDTO dto) {
        if (orderId == null) {
            throw new BusinessException("样品单ID不能为空");
        }
        if (dto == null || dto.getCustomerId() == null) {
            throw new BusinessException("客户不能为空");
        }
        SalesOrder order = orderMapper.selectById(orderId);
        if (order == null || (order.getDeleted() != null && order.getDeleted() == 1)) {
            throw new BusinessException("样品单不存在");
        }
        // 仅 CREATED(1) 可编辑（后端强校验，其他状态一律禁止）
        if (!SampleOrderStatusEnum.CREATED.getValue().equals(order.getSampleStatus())) {
            String name = SampleOrderStatusEnum.getByValueSafe(order.getSampleStatus())
                    .map(SampleOrderStatusEnum::getLabel).orElse("未知");
            throw new BusinessException("仅样品需求已创建状态可编辑，当前状态[" + name + "]");
        }
        java.util.List<com.jjx.sales.domain.vo.SalesOrderProductVO> oldItems =
                orderProductService.getListByOrderId(orderId);
        // 客户校验
        com.jjx.sales.domain.entity.SalesCustomer customer = customerMapper.selectById(dto.getCustomerId());
        if (customer == null) {
            throw new BusinessException("客户不存在");
        }
        // 一单一成品：编辑与新增使用相同数量约束，写库前拦截多产品。
        java.util.List<com.jjx.sales.domain.dto.SampleOrderUpdateDTO.Item> items = dto.getItems();
        validateSingleSampleProduct(items);
        for (com.jjx.sales.domain.dto.SampleOrderUpdateDTO.Item it : items) {
            validateSampleQuantity(it.getQuantity());
            if (it.getProductId() != null) {
                productCustomerValidator.validateBelongsToCustomer(it.getProductId(), dto.getCustomerId());
            }
        }

        // 头信息白名单更新（锁定：样品单号/来源报价单关联/状态/审核及工程字段/创建信息）
        SalesOrder upd = new SalesOrder();
        upd.setOrderId(orderId);
        upd.setCustomerId(customer.getCustomerId());
        upd.setCustomerName(customer.getCustomerName());
        upd.setCustomerShortName(customer.getCustomerShortName());
        upd.setContactPerson(dto.getContactPerson());
        upd.setContactPhone(dto.getContactPhone());
        upd.setRemark(dto.getRemark());
        if (dto.getDeliveryDate() != null && !dto.getDeliveryDate().isEmpty()) {
            try {
                upd.setDeliveryDate(Date.from(java.time.LocalDate.parse(dto.getDeliveryDate())
                        .atStartOfDay(ZoneId.systemDefault()).toInstant()));
            } catch (Exception e) {
                log.warn("解析期望交样日期失败: {}", dto.getDeliveryDate());
            }
        } else {
            upd.setDeliveryDate(null);
        }
        // 技术要求写入工程备注（与创建一致，传承打样工作台）
        upd.setEngineeringNote(dto.getTechRequirement() != null && !dto.getTechRequirement().isEmpty()
                ? dto.getTechRequirement() : null);

        List<String> changes = new ArrayList<>();
        diffSampleOrderMainFields(changes, order, upd);
        diffSampleOrderItems(changes, oldItems, items);
        orderMapper.updateById(upd);

        // 产品明细：事务内全量替换（删旧插新）
        orderProductService.deleteByOrderId(orderId);
        java.util.List<com.jjx.sales.domain.dto.SalesOrderProductDTO> addList = new java.util.ArrayList<>();
        for (com.jjx.sales.domain.dto.SampleOrderUpdateDTO.Item it : items) {
            com.jjx.sales.domain.dto.SalesOrderProductDTO d = new com.jjx.sales.domain.dto.SalesOrderProductDTO();
            d.setOrderId(orderId);
            d.setProductId(it.getProductId());
            d.setProductCode(it.getProductCode());
            d.setProductName(it.getProductName());
            d.setQuantity(it.getQuantity());
            d.setUnit(it.getUnit() != null ? it.getUnit() : "PCS");
            d.setUnitPrice(java.math.BigDecimal.ZERO);
            d.setAmount(java.math.BigDecimal.ZERO);
            addList.add(d);
        }
        orderProductService.batchAdd(addList);
        syncSampleProductProfile(orderId);

        // DEV-806：total_quantity = 明细求和；sample_qty 同步（与创建/复制一致）
        updateTotalQuantityByItems(orderId);
        try {
            int sum = 0;
            for (com.jjx.sales.domain.vo.SalesOrderProductVO v : orderProductService.getListByOrderId(orderId)) {
                sum += v.getQuantity() != null ? v.getQuantity() : 0;
            }
            SalesOrder u = new SalesOrder();
            u.setOrderId(orderId);
            u.setSampleQty(sum);
            orderMapper.updateById(u);
        } catch (Exception e) {
            log.warn("同步 sample_qty 失败: {}", e.getMessage());
        }

        // 随单附件落定（dev-20261017-002）：同事务内建引用/草稿行转正，任一条失败整单回滚
        bindSampleAttachments(orderId, customer.getCustomerId(), dto.getAttachments());

        log.info("样品单[{}] 编辑保存 orderId={}，客户={}，明细{}条", order.getOrderNo(), orderId, customer.getCustomerName(), items.size());
        SalesOrder result = orderMapper.selectById(orderId);
        result.setDetailMessage(changes.isEmpty() ? null : changeRecorder.toDetailJson(changes));
        return result;
    }

    /**
     * 样品单随单附件落定（dev-20261017-002；归属校验对齐订单侧口径 dev-20261018-023）：
     * 保存单据 = 建引用 + 草稿行转正（原子）；转正唯一入口 {@link com.jjx.system.service.AttachmentRefService#create}，
     * 本方法不写第二套 SQL。归属 = 样品单 + 产品（一单一成品）：
     * 1）传 productId：必须属于本单明细且属于本单客户；与 productCode 不一致直接拒绝（整单回滚）；
     * 2）只传 productCode：命中本单明细编码则落产品；未知编码静默降为整单附件（productId/productCode 均空）；
     * 3）都不传：整单附件（两字段均空）。
     * 缺 attachmentId / documentType 抛业务异常 ⇒ 整单回滚（禁 try-catch 吞掉）。
     */
    private void bindSampleAttachments(
            Long orderId,
            Long customerId,
            java.util.List<com.jjx.sales.domain.dto.SampleOrderCreateDTO.SampleAttachmentDTO> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return;
        }
        for (int i = 0; i < attachments.size(); i++) {
            com.jjx.sales.domain.dto.SampleOrderCreateDTO.SampleAttachmentDTO attachment = attachments.get(i);
            if (attachment == null) {
                throw new BusinessException("attachments[" + i + "] 不能为空，必须提供 attachmentId 和 documentType");
            }
            if (attachment.getAttachmentId() == null) {
                throw new BusinessException("attachments[" + i + "].attachmentId 不能为空");
            }
            if (attachment.getDocumentType() == null || attachment.getDocumentType().isBlank()) {
                throw new BusinessException("attachments[" + i + "].documentType 不能为空");
            }
        }
        // 本单明细（此时明细已保存，productId 已建档/回填）
        java.util.Map<Long, com.jjx.sales.domain.vo.SalesOrderProductVO> itemById = new java.util.LinkedHashMap<>();
        java.util.Map<String, com.jjx.sales.domain.vo.SalesOrderProductVO> itemByCode = new java.util.LinkedHashMap<>();
        java.util.List<com.jjx.sales.domain.vo.SalesOrderProductVO> rows = orderProductService.getListByOrderId(orderId);
        if (rows != null) {
            for (com.jjx.sales.domain.vo.SalesOrderProductVO row : rows) {
                if (row.getProductId() != null) itemById.putIfAbsent(row.getProductId(), row);
                if (row.getProductCode() != null && !row.getProductCode().isBlank()) {
                    itemByCode.putIfAbsent(row.getProductCode().trim(), row);
                }
            }
        }
        // 先全量校验/解析，再统一落库：任何一条校验失败时不会产生已写入的引用（配合事务整单回滚）
        java.util.List<com.jjx.system.domain.dto.AttachmentRefDTO> refs = new java.util.ArrayList<>();
        int sortOrder = 0;
        for (int i = 0; i < attachments.size(); i++) {
            com.jjx.sales.domain.dto.SampleOrderCreateDTO.SampleAttachmentDTO attachment = attachments.get(i);
            String productCode = attachment.getProductCode() == null ? null : attachment.getProductCode().trim();
            if (productCode != null && productCode.isEmpty()) {
                productCode = null;
            }
            Long productId = attachment.getProductId();
            if (productId != null) {
                com.jjx.sales.domain.vo.SalesOrderProductVO item = itemById.get(productId);
                if (item == null) {
                    throw new BusinessException("第" + (i + 1) + "条附件：产品不属于本样品单（productId=" + productId + "）");
                }
                com.jjx.product.domain.entity.Product product = productMapper.selectById(productId);
                if (product == null) {
                    throw new BusinessException("第" + (i + 1) + "条附件：产品不存在（productId=" + productId + "）");
                }
                if (customerId != null && product.getCustomerId() != null
                        && !customerId.equals(product.getCustomerId())) {
                    throw new BusinessException("第" + (i + 1) + "条附件：产品不属于本单客户（productId=" + productId + "）");
                }
                String itemCode = item.getProductCode() == null ? null : item.getProductCode().trim();
                if (productCode != null && !productCode.equals(itemCode)) {
                    throw new BusinessException("第" + (i + 1) + "条附件：产品ID与编码不一致（ID=" + productId
                            + "，传入编码=" + productCode + "，本单编码=" + itemCode + "）");
                }
                productCode = itemCode;
            } else if (productCode != null) {
                com.jjx.sales.domain.vo.SalesOrderProductVO item = itemByCode.get(productCode);
                if (item != null && item.getProductId() != null) {
                    productId = item.getProductId();
                } else {
                    // 未知编码：按整单附件处理（不报错，也不落未归属的编码）
                    productCode = null;
                }
            }
            com.jjx.system.domain.dto.AttachmentRefDTO ref = new com.jjx.system.domain.dto.AttachmentRefDTO();
            ref.setAttachmentId(attachment.getAttachmentId());
            ref.setSourceType("sample");
            ref.setSourceId(orderId);
            ref.setProductId(productId);
            ref.setProductCode(productCode);
            ref.setDocumentType(attachment.getDocumentType().trim());
            ref.setSortOrder(sortOrder++);
            refs.add(ref);
        }
        for (com.jjx.system.domain.dto.AttachmentRefDTO ref : refs) {
            attachmentRefService.create(ref);
        }
    }

    /** 样品单主表可编辑字段白名单对比。 */
    private void diffSampleOrderMainFields(List<String> changes, SalesOrder oldOrder, SalesOrder newOrder) {
        if (!java.util.Objects.equals(oldOrder.getCustomerId(), newOrder.getCustomerId())
                || !java.util.Objects.equals(oldOrder.getCustomerName(), newOrder.getCustomerName())) {
            changes.add("客户:" + changeRecorder.fmt(oldOrder.getCustomerName()) + "→"
                    + changeRecorder.fmt(newOrder.getCustomerName()));
        }
        changeRecorder.diff(changes, "交期", changeRecorder.fmtDate(oldOrder.getDeliveryDate()),
                changeRecorder.fmtDate(newOrder.getDeliveryDate()));
        changeRecorder.diff(changes, "联系人", oldOrder.getContactPerson(), newOrder.getContactPerson());
        changeRecorder.diff(changes, "联系电话", oldOrder.getContactPhone(), newOrder.getContactPhone());
        changeRecorder.diff(changes, "技术要求", oldOrder.getEngineeringNote(), newOrder.getEngineeringNote());
        changeRecorder.diff(changes, "备注", oldOrder.getRemark(), newOrder.getRemark());
    }

    /** 全量替换明细只记录摘要，避免逐行字段变更噪音。 */
    private void diffSampleOrderItems(List<String> changes,
                                      List<com.jjx.sales.domain.vo.SalesOrderProductVO> oldItems,
                                      List<com.jjx.sales.domain.dto.SampleOrderUpdateDTO.Item> newItems) {
        List<com.jjx.sales.domain.vo.SalesOrderProductVO> safeOld =
                oldItems == null ? java.util.Collections.emptyList() : oldItems;
        changeRecorder.diff(changes, "明细行数", safeOld.size(), newItems.size());

        int oldTotal = safeOld.stream().map(com.jjx.sales.domain.vo.SalesOrderProductVO::getQuantity)
                .filter(java.util.Objects::nonNull).mapToInt(Integer::intValue).sum();
        int newTotal = newItems.stream().map(com.jjx.sales.domain.dto.SampleOrderUpdateDTO.Item::getQuantity)
                .filter(java.util.Objects::nonNull).mapToInt(Integer::intValue).sum();
        changeRecorder.diff(changes, "明细总数量", oldTotal, newTotal);

        java.util.Map<String, String> oldProducts = new java.util.LinkedHashMap<>();
        for (com.jjx.sales.domain.vo.SalesOrderProductVO item : safeOld) {
            oldProducts.putIfAbsent(item.getProductCode(), productSummary(item.getProductName(), item.getProductCode()));
        }
        java.util.Map<String, String> newProducts = new java.util.LinkedHashMap<>();
        for (com.jjx.sales.domain.dto.SampleOrderUpdateDTO.Item item : newItems) {
            newProducts.putIfAbsent(item.getProductCode(), productSummary(item.getProductName(), item.getProductCode()));
        }
        for (java.util.Map.Entry<String, String> entry : newProducts.entrySet()) {
            if (!oldProducts.containsKey(entry.getKey())) {
                changes.add("新增产品:" + entry.getValue());
            }
        }
        for (java.util.Map.Entry<String, String> entry : oldProducts.entrySet()) {
            if (!newProducts.containsKey(entry.getKey())) {
                changes.add("移除产品:" + entry.getValue());
            }
        }
    }

    private String productSummary(String productName, String productCode) {
        return changeRecorder.fmt(productName) + "(" + changeRecorder.fmt(productCode) + ")";
    }

    @Override
    @Event(value = "sample.created", bizId = "#result.orderId", bizType = "'sample'",
            params = {"bizNo=#result.orderNo", "orderNo=#result.orderNo"})
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder createSample(com.jjx.sales.domain.dto.SampleOrderCreateDTO dto) {
        if (dto == null || dto.getCustomerId() == null) {
            throw new BusinessException("客户不能为空");
        }
        if (dto.getItems() != null && !dto.getItems().isEmpty()) {
            validateSingleSampleProduct(dto.getItems());
            validateSampleQuantity(dto.getItems().get(0).getQuantity());
        } else if (!SOURCE_QUOTATION.equals(dto.getSourceType())) {
            throw new BusinessException("请选择一个打样产品");
        }
        com.jjx.sales.domain.entity.SalesCustomer customer = customerMapper.selectById(dto.getCustomerId());
        if (customer == null) {
            throw new BusinessException("客户不存在");
        }

        String sourceType = org.springframework.util.StringUtils.hasText(dto.getSourceType())
                ? dto.getSourceType().trim() : null;
        String sourceNo = org.springframework.util.StringUtils.hasText(dto.getSourceNo())
                ? dto.getSourceNo().trim() : null;
        if ((sourceType == null) != (sourceNo == null)) {
            throw new BusinessException("来源类型和来源单号必须同时填写");
        }
        if (sourceNo != null && sourceNo.length() > 80) {
            throw new BusinessException("来源单号不能超过80字符");
        }
        SalesQuotation quotation = null;
        SalesOrder sourceSalesOrder = null;
        Long sourceItemId = null;
        if (SOURCE_QUOTATION.equals(sourceType)) {
            quotation = findQuotationByNo(sourceNo);
            if (quotation == null || quotation.getDeleted() == 1) {
                throw new BusinessException("报价单不存在");
            }
            if (!dto.getCustomerId().equals(quotation.getCustomerId())) {
                throw new BusinessException("来源报价单不属于当前客户");
            }
            if (quotation.getQuotationStatus() != null
                    && quotation.getQuotationStatus() == com.jjx.sales.enums.QuotationStatus.COMPLETED.getValue()) {
                throw new BusinessException("报价单已完成，不可重复转样品单");
            }
            if (quotation.getQuotationStatus() == null
                    || quotation.getQuotationStatus() != com.jjx.sales.enums.QuotationStatus.ACCEPTED.getValue()) {
                throw new BusinessException("只有客户已确认的报价单可以转为样品单");
            }
        } else if (SOURCE_SALES_ORDER.equals(sourceType)) {
            SalesOrder sourceOrder = orderMapper.selectOne(Wrappers.<SalesOrder>lambdaQuery()
                    .eq(SalesOrder::getOrderNo, sourceNo).eq(SalesOrder::getDeleted, 0));
            if (sourceOrder == null || !SalesOrderTypeEnum.STANDARD.getCode().equals(sourceOrder.getOrderType())) {
                throw new BusinessException("来源销售订单不存在");
            }
            // 旧单产品来源建单兜底：终态/未知状态一律拒绝（dev-20261018-039）
            requireSampleableOrderStatus(sourceOrder);
            if (!dto.getCustomerId().equals(sourceOrder.getCustomerId())) {
                throw new BusinessException("来源销售订单不属于当前客户");
            }
            if (dto.getItems() == null || dto.getItems().isEmpty()) {
                throw new BusinessException("请选择来源订单中的打样产品");
            }
            com.jjx.sales.domain.dto.SampleOrderCreateDTO.Item item = dto.getItems().get(0);
            List<com.jjx.sales.domain.vo.SalesOrderProductVO> sourceItems =
                    orderProductService.getListByOrderId(sourceOrder.getOrderId());
            var matched = sourceItems == null ? null : sourceItems.stream()
                    .filter(sourceItem -> item.getSourceItemId() != null
                            ? item.getSourceItemId().equals(sourceItem.getId())
                            : (item.getProductId() != null
                                    ? item.getProductId().equals(sourceItem.getProductId())
                                    : (item.getProductCode() != null && item.getProductCode().equals(sourceItem.getProductCode()))))
                    .findFirst().orElse(null);
            if (matched == null || (item.getSourceItemId() != null && item.getProductId() != null
                    && matched.getProductId() != null && !item.getProductId().equals(matched.getProductId()))) {
                throw new BusinessException("打样产品不属于来源销售订单");
            }
            if (!activeOrderSamples(sourceOrder, item.getProductId(), item.getProductCode()).isEmpty()) {
                throw new BusinessException("该订单产品已有进行中的样品单，请打开现有样品单");
            }
            sourceItemId = matched.getId();
            sourceSalesOrder = sourceOrder;
        } else if (sourceType != null) {
            throw new BusinessException("不支持的样品单来源类型");
        }

        // 生成样品单号
        String orderNo = redisSequenceService.generateBusinessNumberByType("sample_order", "SP", "yyMMdd", 3);

        SalesOrder order = new SalesOrder();
        order.setOrderNo(orderNo);
        order.setSourceType(sourceType);
        order.setSourceNo(sourceNo);
        order.setCustomerId(customer.getCustomerId());
        order.setCustomerName(customer.getCustomerName());
        order.setCustomerShortName(customer.getCustomerShortName());
        // 联系人/电话：前端传入 > 报价单 > 客户档案
        order.setContactPerson(dto.getContactPerson() != null && !dto.getContactPerson().isEmpty()
                ? dto.getContactPerson()
                : (quotation != null && quotation.getContactPerson() != null ? quotation.getContactPerson() : customer.getContactPerson()));
        order.setContactPhone(dto.getContactPhone() != null && !dto.getContactPhone().isEmpty()
                ? dto.getContactPhone()
                : (quotation != null && quotation.getContactPhone() != null ? quotation.getContactPhone() : customer.getContactPhone()));
        if (sourceSalesOrder != null) {
            order.setContactPerson(sourceSalesOrder.getContactPerson());
            order.setContactPhone(sourceSalesOrder.getContactPhone());
        }
        order.setOrderDate(new Date());
        order.setOrderType(SalesOrderTypeEnum.SAMPLE.getCode());
        order.setSampleStatus(SampleOrderStatusEnum.CREATED.getValue());
        order.setSampleRound(1);
        order.setCurrency(quotation != null ? quotation.getCurrency() : sourceSalesOrder != null ? sourceSalesOrder.getCurrency() : "CNY");
        order.setExchangeRate(quotation != null ? quotation.getExchangeRate() : sourceSalesOrder != null ? sourceSalesOrder.getExchangeRate() : java.math.BigDecimal.ONE);
        if (sourceSalesOrder != null) order.setDeliveryAddress(sourceSalesOrder.getDeliveryAddress());
        try {
            order.setSalesManagerId(SecurityUtils.getUserId());
            order.setSalesManagerName(SecurityUtils.getDisplayName());
        } catch (Exception ignored) {
        }
        order.setRemark(dto.getRemark());
        order.setTotalQuantity(0);
        order.setTotalAmount(quotation != null ? quotation.getTotalAmount() : null);
        order.setFinalAmount(quotation != null ? quotation.getFinalAmount() : null);
        // 期望交样日期：前端传入 > 报价单有效期
        if (dto.getDeliveryDate() != null && !dto.getDeliveryDate().isEmpty()) {
            try {
                order.setDeliveryDate(Date.from(java.time.LocalDate.parse(dto.getDeliveryDate())
                        .atStartOfDay(ZoneId.systemDefault()).toInstant()));
            } catch (Exception e) {
                log.warn("解析期望交样日期失败: {}", dto.getDeliveryDate());
            }
        } else if (quotation != null && quotation.getValidUntil() != null) {
            order.setDeliveryDate(Date.from(quotation.getValidUntil().atStartOfDay(ZoneId.systemDefault()).toInstant()));
        }
        // 技术要求写入工程备注（传承打样工作台/转量产）
        if (dto.getTechRequirement() != null && !dto.getTechRequirement().isEmpty()) {
            order.setEngineeringNote(dto.getTechRequirement());
        }
        // 链路：带报价单继承报价单 trace_id，否则新建独立链路
        order.setTraceId(quotation != null && quotation.getTraceId() != null ? quotation.getTraceId()
                : sourceSalesOrder != null && sourceSalesOrder.getTraceId() != null ? sourceSalesOrder.getTraceId()
                : java.util.UUID.randomUUID().toString().replace("-", ""));

        orderMapper.insert(order);
        upsertSampleOrderProfile(order, sourceItemId);
        log.info("新增样品单[{}] orderId={}，客户={}", orderNo, order.getOrderId(), customer.getCustomerName());

        // 明细：前端传 items 优先；带报价单且无 items 时从报价单复制
        java.util.List<com.jjx.sales.domain.dto.SampleOrderCreateDTO.Item> items = dto.getItems();
        if (items != null && !items.isEmpty()) {
            java.util.List<com.jjx.sales.domain.dto.SalesOrderProductDTO> addList = new java.util.ArrayList<>();
            for (com.jjx.sales.domain.dto.SampleOrderCreateDTO.Item it : items) {
                if (it.getProductId() == null && it.getProductDraft() != null) {
                    // 行内新建产品：与订单/报价共用同一草稿整理与建档入口（dev-20261216-035）。
                    com.jjx.product.domain.dto.ProductDTO draft = com.jjx.product.service.ProductDraftFactory.fromForm(
                            dto.getCustomerId(), it.getProductDraft(), it.getProductCode(), it.getProductName(),
                            it.getUnit(), it.getSerialNo(), it.getPanelType(), it.getPanelFeature(),
                            it.getCircuitType(), it.getCircuitFeature());
                    productService.allocateOrderDraftSerials(dto.getCustomerId(), java.util.List.of(draft));
                    Long pid = productService.addProduct(draft);
                    if (pid == null) throw new BusinessException("打样产品建档失败：" + it.getProductCode());
                    it.setProductId(pid);
                    it.setProductCode(draft.getProductCode());
                    com.jjx.product.domain.entity.Product product = productCustomerValidator.validateBelongsToCustomer(pid, dto.getCustomerId());
                    if (product != null) {
                        if (org.apache.commons.lang3.StringUtils.isNotBlank(product.getProductName())) {
                            it.setProductName(product.getProductName());
                        }
                        if (it.getSpecification() == null) it.setSpecification(product.getSpecJson());
                        if (it.getCustomerMaterialNo() == null) it.setCustomerMaterialNo(product.getCustomerMaterialNo());
                    }
                } else if (it.getProductId() == null && it.getProductCode() != null && !it.getProductCode().isBlank()) {
                    // 现场新建的打样产品：productId 为空时随单自动建档草稿产品（同询价/报价口径，dev-20261014-011）
                    Long pid = productService.ensureDraftProduct(it.getProductCode().trim(), it.getProductName(),
                            it.getUnit(), "sample", dto.getCustomerId(), it.getSerialNo(), it.getPanelType(),
                            it.getPanelFeature(), it.getCircuitType(), it.getCircuitFeature());
                    it.setProductId(pid);
                }
                if (it.getProductId() != null) {
                    productCustomerValidator.validateBelongsToCustomer(it.getProductId(), dto.getCustomerId());
                }
                com.jjx.sales.domain.dto.SalesOrderProductDTO d = new com.jjx.sales.domain.dto.SalesOrderProductDTO();
                d.setOrderId(order.getOrderId());
                d.setProductId(it.getProductId());
                d.setProductCode(it.getProductCode());
                d.setProductName(it.getProductName());
                d.setSpecification(it.getSpecification());
                d.setCustomerMaterialNo(it.getCustomerMaterialNo());
                d.setQuantity(it.getQuantity());
                d.setUnit(it.getUnit() != null ? it.getUnit() : "PCS");
                d.setUnitPrice(java.math.BigDecimal.ZERO);
                d.setAmount(java.math.BigDecimal.ZERO);
                addList.add(d);
            }
            orderProductService.batchAdd(addList);
            syncSampleProductProfile(order.getOrderId());
        } else if (quotation != null) {
            copyQuotationItemsToOrder(quotation.getQuotationId(), order.getOrderId());
        }
        // DEV-806：total_quantity = 明细求和；sample_qty 同步
        updateTotalQuantityByItems(order.getOrderId());
        try {
            int sum = 0;
            for (com.jjx.sales.domain.vo.SalesOrderProductVO v : orderProductService.getListByOrderId(order.getOrderId())) {
                sum += v.getQuantity() != null ? v.getQuantity() : 0;
            }
            SalesOrder u = new SalesOrder();
            u.setOrderId(order.getOrderId());
            u.setSampleQty(sum);
            orderMapper.updateById(u);
        } catch (Exception e) {
            log.warn("同步 sample_qty 失败: {}", e.getMessage());
        }

        // 带报价单：状态已确认(2)→已完成(9) + 回写 convertedOrderId
        if (quotation != null) {
            try {
                SalesQuotation update = new SalesQuotation();
                update.setQuotationId(quotation.getQuotationId());
                update.setQuotationStatus(com.jjx.sales.enums.QuotationStatus.COMPLETED.getValue());
                update.setConvertedOrderId(order.getOrderId());
                update.setConvertTime(LocalDateTime.now());
                quotationMapper.updateById(update);
                log.info("报价单[{}] 转样品后状态 → 已完成(9)，样品单ID={}", quotation.getQuotationNo(), order.getOrderId());
            } catch (Exception e) {
                log.warn("更新报价单状态失败: {}", e.getMessage());
            }
        }

        // 随单附件落定（dev-20261017-002）：同事务内建引用/草稿行转正，任一条失败整单回滚
        bindSampleAttachments(order.getOrderId(), dto.getCustomerId(), dto.getAttachments());

        return order;
    }

    /**
     * 写样品单审核/退回流水（dev-20261018-021）：biz_type='sample'，轮次对齐 sales_order.sample_round。
     * 审核意见只进 review_flow.comment，sales_order.remark 保持业务备注不变。
     */
    private void recordSampleReview(Long orderId, String action, String actionName,
                                    Integer fromStatus, Integer toStatus, String comment, int roundNo,
                                    java.util.List<Long> attachmentRefIds) {
        com.jjx.system.domain.entity.ReviewFlow flow = reviewFlowService.recordWithRefs(
                "sample", orderId, action, actionName, fromStatus, toStatus, comment,
                com.jjx.system.utils.AttachmentRefUtils.toJson(attachmentRefIds));
        if (flow != null && (flow.getRoundNo() == null || !flow.getRoundNo().equals(roundNo))) {
            flow.setRoundNo(roundNo);
            reviewFlowService.updateById(flow);
        }
    }

    private void validateSingleSampleProduct(List<?> items) {
        if (items == null || items.isEmpty()) {
            throw new BusinessException("请选择一个打样产品");
        }
        if (items.size() != 1) {
            throw new BusinessException("样品单只能关联一个产品，请按产品分别创建样品单");
        }
        if (items.get(0) == null) {
            throw new BusinessException("打样产品不能为空");
        }
    }

    private void validateSampleQuantity(Integer quantity) {
        if (quantity == null || quantity <= 0) {
            throw new BusinessException("打样数量必须大于0");
        }
    }

    @Override
    @Event(value = "sample.submitted", bizId = "#orderId", bizType = "'sample'",
            params = {"bizNo=#result.orderNo", "orderNo=#result.orderNo"})
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder submitRequest(Long orderId) {
        safeTransition(orderId,
                SampleOrderStatusEnum.CREATED,
                SampleOrderStatusEnum.REQUEST,
                "提交申请");
        return orderMapper.selectById(orderId);
    }

    @Override
    @Event(value = "sample.approved", bizId = "#orderId", bizType = "'sample'")
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder approveReview(Long orderId, String remark, java.util.List<Long> attachmentRefIds) {
        safeTransition(orderId,
                SampleOrderStatusEnum.REQUEST,
                SampleOrderStatusEnum.ENGINEERING,
                "审核通过");

        SalesOrder current = orderMapper.selectById(orderId);
        // dev-20261018-021：审核意见只进 review_flow（biz_type=sample），不再覆盖业务备注
        recordSampleReview(orderId, "APPROVE", "审核通过",
                SampleOrderStatusEnum.REQUEST.getValue(),
                SampleOrderStatusEnum.ENGINEERING.getValue(),
                remark,
                current != null && current.getSampleRound() != null ? current.getSampleRound() : 1,
                attachmentRefIds);

        log.info("样品单[{}] 审核通过，进入工程打样阶段", orderId);
        return orderMapper.selectById(orderId);
    }

    @Override
    @Event(value = "sample.rejected", bizId = "#orderId", bizType = "'sample'")
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder rejectReview(Long orderId, String remark, java.util.List<Long> attachmentRefIds) {
        // 审核驳回：回到创建状态(1)，销售可改单后重新提交（语义与客户退回9区分）
        safeTransition(orderId,
                SampleOrderStatusEnum.REQUEST,
                SampleOrderStatusEnum.CREATED,
                "审核驳回");
        // dev-20261018-021：驳回原因只进 review_flow，不再覆盖/加前缀改写业务备注
        SalesOrder current = orderMapper.selectById(orderId);
        recordSampleReview(orderId, "REJECT", "审核驳回",
                SampleOrderStatusEnum.REQUEST.getValue(),
                SampleOrderStatusEnum.CREATED.getValue(),
                remark,
                current != null && current.getSampleRound() != null ? current.getSampleRound() : 1,
                attachmentRefIds);
        return orderMapper.selectById(orderId);
    }

    @Override
    @Event(value = "sample.started", bizId = "#orderId", bizType = "'sample'", params = {"bizNo = #result.orderNo", "orderNo = #result.orderNo"})
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder startEngineering(Long orderId, String engineeringNote) {
        // 只有 ENGINEERING 状态能设置工程备注
        SalesOrder order = orderMapper.selectById(orderId);
        if (order == null || order.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }
        if (!SampleOrderStatusEnum.ENGINEERING.getValue().equals(order.getSampleStatus())) {
            throw new BusinessException("当前状态不可进行工程接单操作");
        }

        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        update.setEngineeringNote(engineeringNote);
        orderMapper.updateById(update);

        log.info("样品单[{}] 工程接单，工程备注已记录", orderId);
        return orderMapper.selectById(orderId);
    }

    @Override
    @Event(value = "sample.ready", bizId = "#orderId", bizType = "'sample'",
            params = {"bizNo=#result.orderNo", "orderNo=#result.orderNo",
                      "productName=#result.sampleProductName",
                      "productCode=#result.sampleProductCode"})
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder markSampleReady(Long orderId, Integer sampleQty) {
        // 前置校验（DEV-491）：① 必须已工程接单
        SalesOrder current = orderMapper.selectById(orderId);
        if (current == null || current.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }
        if (current.getEngineeringAcceptor() == null || current.getEngineeringAcceptor().isEmpty()) {
            throw new BusinessException("请先工程接单，再进行样品完成");
        }
        // ② 当前轮次至少 1 条工序记录（DEV-500 轮次语义对齐）
        Integer roundNo = current.getSampleRound() != null ? current.getSampleRound() : 1;
        java.util.List<com.jjx.sales.domain.entity.SalesSampleProcess> roundProcs =
                sampleProcessesWithLabels(sampleProcessMapper.selectByOrderAndRound(orderId, roundNo));
        if (roundProcs == null || roundProcs.isEmpty()) {
            throw new BusinessException("当前轮次(Round" + roundNo + ")无工序记录，请先录入工序再标记完成");
        }
        // ③ 当前轮次全部工序必须已完成（dev-1788002406240 强制校验，防工序未完成即标记成功）
        java.util.List<String> unfinished = new java.util.ArrayList<>();
        for (com.jjx.sales.domain.entity.SalesSampleProcess p : roundProcs) {
            if (p.getStatus() == null || p.getStatus() != 2) {
                unfinished.add(p.getProcessName() != null ? p.getProcessName() : "#" + p.getProcessId());
            }
        }
        if (!unfinished.isEmpty()) {
            throw new BusinessException("工序未全部完成，无法标记样品成功：[" + String.join("、", unfinished)
                    + "]，请先完成全部工序（已" + (roundProcs.size() - unfinished.size()) + "/" + roundProcs.size() + "）");
        }

        safeTransition(orderId,
                SampleOrderStatusEnum.ENGINEERING,
                SampleOrderStatusEnum.SAMPLE_READY,
                "标记样品完成");

        if (sampleQty != null) {
            SalesOrder update = new SalesOrder();
            update.setOrderId(orderId);
            update.setSampleQty(sampleQty);
            orderMapper.updateById(update);
        }

        // 归档本轮快照（工艺参数 + 图纸附件 + BOM + 工序，DEV-456 补全）
        try {
            SalesOrder full = orderMapper.selectById(orderId);
            com.jjx.sales.domain.entity.SalesSampleRound round = new com.jjx.sales.domain.entity.SalesSampleRound();
            round.setOrderId(orderId);
            round.setRoundNo(full.getSampleRound() != null ? full.getSampleRound() : 1);
            round.setEngineeringNote(full.getEngineeringNote());
            round.setResult(SampleRoundResultEnum.PENDING.getValue());
            round.setCreateTime(java.time.LocalDateTime.now());

            // 固定本单已绑定的图纸引用，不从整条 trace 链抓取附件。
            round.setAttachmentRefIds(attachmentEvidence.snapshotSampleDrawings(orderId));

            // 归档复用结构化BOM的唯一推导规则，组合材料不会因共享JSON翻倍。
            var processRows=sampleProcessMapper.selectByOrderAndRound(orderId,round.getRoundNo());
            var archiveBom=new ArrayList<>(deriveProcessMaterialBom(orderId,round.getRoundNo(),processRows));
            archiveBom.addAll(listSampleBom(orderId).stream().filter(row->java.util.Objects.equals(row.getRoundNo(),round.getRoundNo())).toList());
            var materialSnapshot=new ArrayList<Map<String,Object>>();
            for (var bom:archiveBom) {
                var material=new LinkedHashMap<String,Object>();
                material.put("bomId",bom.getBomId()); material.put("process",bom.getLayerName());
                if (isProcessMaterialBom(bom)) material.put("sourceProcessId",Long.valueOf(bom.getRemark().substring(PROCESS_MATERIAL_BOM.length())));
                material.put("name",bom.getMaterialName());material.put("spec",bom.getSpecification());material.put("qty",bom.getQuantity());
                material.put("unit",bom.getUnit());material.put("materialId",bom.getMaterialId());material.put("materialCode",bom.getMaterialCode());
                material.put("projectIds",parseSampleProjects(bom.getProjectIds()));material.put("moduleQty",bom.getModuleQty());
                material.put("baseQty",bom.getBaseQty());material.put("split",bom.getSplit());materialSnapshot.add(material);
            }
            round.setBomSnapshot(objectMapper.writeValueAsString(materialSnapshot));

            // ③ 工序记录快照（仅当前轮次——selectByOrderId 会把旧轮次工序一并烤入，见 2026-09-04 round2 快照=5 条实据）
            try {
                java.util.List<com.jjx.sales.domain.entity.SalesSampleProcess> procs =
                        sampleProcessesWithLabels(sampleProcessMapper.selectByOrderAndRound(orderId, round.getRoundNo()));
                if (procs != null && !procs.isEmpty()) {
                    round.setProcessSnapshot(objectMapper.writeValueAsString(procs));
                }
            } catch (Exception pe) {
                throw new BusinessException("归档工序快照失败：" + pe.getMessage());
            }

            var currentRounds = sampleRoundMapper.selectByOrderId(orderId).stream()
                    .filter(value -> java.util.Objects.equals(value.getRoundNo(),round.getRoundNo())).toList();
            if (currentRounds.size() > 1) throw new BusinessException("本轮存在多条历史归档，请先核实，不能猜测方案身份");
            if (!currentRounds.isEmpty()) {
                if (SampleRoundResultEnum.CONFIRMED.getValue().equals(currentRounds.getFirst().getResult()))
                    throw new BusinessException("已确认轮次快照不可覆盖");
                round.setRoundId(currentRounds.getFirst().getRoundId());
                if (sampleRoundMapper.updateById(round) != 1) throw new BusinessException("更新轮次快照失败");
            } else if (sampleRoundMapper.insert(round) != 1) throw new BusinessException("保存样品图纸快照失败");
            log.info("样品单[{}] 归档轮次快照 round={} (附件{}个/BOM{}条/工序{}条)",
                    orderId, round.getRoundNo(),
                    round.getAttachmentRefIds() != null ? "有" : "无",
                    round.getBomSnapshot() != null ? "有" : "无",
                    round.getProcessSnapshot() != null ? "有" : "无");
        } catch (Exception e) {
            throw new BusinessException("归档样品轮次快照失败：" + e.getMessage());
        }

        notifyInkSampleClosed(orderId, roundNo, "打样轮次完成，自动关闭未使用预占");
        log.info("样品单[{}] 样品制作完成，待送样", orderId);
        // 2026-09-21：返回值改用 loadSampleOrder —— 它会把扩展表的产品名称/编码回填进来。
        // sampleProductName/sampleProductCode 是 @TableField(exist=false) 字段（见 SalesOrder），
        // selectById 取不到，会一直是 null，事件模板里的 {productName}/{productCode} 就会原样显示。
        return loadSampleOrder(orderId);
    }

    @Override
    @Event(value = "sample.sent", bizId = "#orderId", bizType = "'sample'")
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder sendSample(Long orderId, String trackingNo) {
        safeTransition(orderId,
                SampleOrderStatusEnum.SAMPLE_READY,
                SampleOrderStatusEnum.SAMPLE_SENT,
                "送样");

        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        update.setSampleTrackingNo(trackingNo);
        update.setSampleSendDate(new Date());
        orderMapper.updateById(update);

        log.info("样品单[{}] 已送样，快递单号:{}", orderId, trackingNo);
        return orderMapper.selectById(orderId);
    }

    @Override
    @Event(value = "sample.confirmed", bizId = "#orderId", bizType = "'sample'",
            params = {"bizNo=#result.orderNo"})
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder confirmSample(Long orderId, String clientName) {
        return confirmSample(orderId, clientName, null);
    }

    /**
     * 客户确认样品（dev-20261106-009）：确认方式必须有值。
     *
     * <p>取值口径：请求带来的 confirmMethod 优先；否则沿用该样品单扩展行已有值；
     * 两者都空时写入既定默认值 {@link #DEFAULT_SAMPLE_CONFIRM_METHOD}（当前渠道字段尚未单列，
     * 先记录为“客户确认”，后续接入渠道枚举再细化）。历史遗留空值不做批量订正。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder confirmSample(Long orderId, String clientName, String confirmMethod) {
        // 先锁主单再读取扩展状态，重复确认不覆盖确认时间/确认人，也不重复关联。
        SalesOrder locked = orderMapper.selectByIdForUpdate(orderId);
        if (locked == null || !SalesOrderTypeEnum.SAMPLE.getCode().equals(locked.getOrderType()))
            throw new BusinessException("样品单不存在");
        SalesOrder current = orderMapper.selectById(orderId);
        if (current == null) throw new BusinessException("样品单不存在");
        if (SampleOrderStatusEnum.TRANSFERRED.getValue().equals(current.getSampleStatus())) return current;
        if (SampleOrderStatusEnum.CONFIRMED.getValue().equals(current.getSampleStatus()))
            return autoReturnToSource(current);
        safeTransition(orderId,
                SampleOrderStatusEnum.SAMPLE_SENT,
                SampleOrderStatusEnum.CONFIRMED,
                "客户确认样品");

        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        update.setSampleClientName(clientName);
        update.setSampleConfirmDate(new Date());
        orderMapper.updateById(update);

        var rounds = sampleRoundMapper.selectByOrderId(orderId).stream()
                .filter(value -> java.util.Objects.equals(value.getRoundNo(),current.getSampleRound() == null ? 1 : current.getSampleRound()))
                .toList();
        if (rounds.size() != 1) throw new BusinessException("当前轮次缺少唯一归档方案，不能确认");
        var confirmed = rounds.getFirst();
        readRoundProcesses(confirmed);
        readRoundMaterials(confirmed);
        confirmed.setResult(SampleRoundResultEnum.CONFIRMED.getValue());
        if (sampleRoundMapper.updateById(confirmed) != 1) throw new BusinessException("确认轮次方案失败");

        persistConfirmMethod(orderId, clientName, confirmMethod);

        log.info("样品单[{}] 客户[{}]已确认样品OK", orderId, clientName);
        return autoReturnToSource(orderMapper.selectById(orderId));
    }

    /** 关联使用保存点：失败只撤销关联，客户确认及轮次结果仍提交。 */
    private SalesOrder autoReturnToSource(SalesOrder sample) {
        if (!SOURCE_SALES_ORDER.equals(sample.getSourceType())) return sample;
        org.springframework.transaction.TransactionStatus tx = null;
        Object savepoint = null;
        try {
            if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
                tx = org.springframework.transaction.interceptor.TransactionAspectSupport.currentTransactionStatus();
                savepoint = tx.createSavepoint();
            }
            returnSampleToSource(sample);
            return orderMapper.selectById(sample.getOrderId());
        } catch (Exception e) {
            if (savepoint != null) tx.rollbackToSavepoint(savepoint);
            log.warn("样品单[{}]客户确认已保存，自动关联原订单失败，待手动重试", sample.getOrderId(), e);
            SalesOrder result = orderMapper.selectById(sample.getOrderId());
            // 响应提示不覆盖单据原备注；列表上的客户确认状态保留手动重试入口。
            result.setRemark("客户确认已保存，自动关联原订单失败：" + e.getMessage() + "；请使用「关联回原订单」重试");
            return result;
        } finally {
            if (savepoint != null) tx.releaseSavepoint(savepoint);
        }
    }

    @Override
    @Event(value = "sample.rejected_by_customer", bizId = "#orderId", bizType = "'sample'")
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder rejectSample(Long orderId, String rejectReason, java.util.List<Long> attachmentRefIds) {
        SalesOrder current = orderMapper.selectById(orderId);
        if (current == null || current.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }

        // 只能从 SAMPLE_SENT 退回（已送样的状态下退回）
        SampleOrderStatusEnum currentStatus = SampleOrderStatusEnum.getByValueSafe(current.getSampleStatus())
                .orElseThrow(() -> new BusinessException("当前状态不可退回"));

        if (currentStatus != SampleOrderStatusEnum.SAMPLE_SENT) {
            throw new BusinessException("当前状态不可退回，仅已送样待确认的样品可退回");
        }

        orderMapper.updateSampleStatus(orderId, SampleOrderStatusEnum.SAMPLE_SENT.getValue(),
                SampleOrderStatusEnum.REJECTED.getValue());

        // 退回轮次+1，并退回工程阶段
        int rejectedRound = current.getSampleRound() != null ? current.getSampleRound() : 1;
        int nextRound = rejectedRound + 1;
        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        update.setSampleRound(nextRound);
        // dev-20261018-021：退回原因只进 review_flow（记录被退回的轮次），不覆盖业务备注
        orderMapper.updateById(update);
        recordSampleReview(orderId, "CUSTOMER_REJECT", "客户退回",
                SampleOrderStatusEnum.SAMPLE_SENT.getValue(),
                SampleOrderStatusEnum.REJECTED.getValue(),
                rejectReason, rejectedRound, attachmentRefIds);

        // 更新本轮快照结果：rejected + 退回原因
        try {
            List<com.jjx.sales.domain.entity.SalesSampleRound> rounds = sampleRoundMapper.selectByOrderId(orderId);
            if (!rounds.isEmpty()) {
                com.jjx.sales.domain.entity.SalesSampleRound latest = rounds.get(rounds.size() - 1);
                if ("pending".equals(latest.getResult())) {
                    latest.setResult("rejected");
                    latest.setRejectReason(rejectReason);
                    sampleRoundMapper.updateById(latest);
                }
            }
        } catch (Exception e) {
            log.warn("更新轮次快照结果失败: {}", e.getMessage());
        }

        notifyInkSampleClosed(orderId, rejectedRound, "客户退回，轮次结束自动关闭未使用预占");
        log.info("样品单[{}] 客户退回(Round{})，退回原因:{}", orderId, nextRound, rejectReason);
        return orderMapper.selectById(orderId);
    }

    // ==================== 组合工序父子结构（2026-09-05 Leo 定稿 逻辑2） ====================

    /** 转标准行数据载体：group_id 非空且同组多行 = 组合工序；否则独立工序（父行直接带作业） */
    private static class RoutingRowData {
        Long sampleProcessId;
        Long artworkVersionId;
        Long filmId;
        String filmStyleJson;
        Long defaultPlateId;
        String printRequirements;
        Long processId;
        String majorCategory;
        String processName;
        java.math.BigDecimal laborHours;
        java.math.BigDecimal machineHours;
        String processParams;
        String description;
        String workInstruction;
        String remark;
        String processCategory;
        Long groupId;
        String groupName;
        Integer groupOrder;
        Integer indexNumber;

        RoutingRowData(Long processId, String majorCategory, String processName,
                       java.math.BigDecimal laborHours, java.math.BigDecimal machineHours,
                       String processParams, String description, String workInstruction, String remark, String processCategory,
                       Long groupId, String groupName, Integer groupOrder, Integer indexNumber) {
            this.processId = processId;
            this.majorCategory = majorCategory;
            this.processName = processName;
            this.laborHours = laborHours;
            this.machineHours = machineHours;
            this.processParams = processParams;
            this.description = description;
            this.workInstruction = workInstruction;
            this.remark = remark;
            this.processCategory = processCategory;
            this.groupId = groupId;
            this.groupName = groupName;
            this.groupOrder = groupOrder;
            this.indexNumber = indexNumber;
        }
    }

    /**
     * 按组合分组写入工艺明细（父子结构，2026-09-05）：
     * - 独立行（groupId=null）：父行直接带作业（process_id/参数/工时），无子行
     * - 组合（同 groupId 多行）：父行=壳（process_id 空、名=作业连接名如"冲孔+面板"、工时=组内和），作业项全部落子行(parent_id)
     * 返回父行数（=工序数）；子行 process_order 置空、group 字段置空
     */
    private int insertRoutingRowsGrouped(Long routingId, java.util.List<RoutingRowData> rows) {
        if (rows == null || rows.isEmpty()) {
            return 0;
        }
        java.util.LinkedHashMap<Long, java.util.List<RoutingRowData>> groups = new java.util.LinkedHashMap<>();
        long soloSeq = java.lang.Long.MIN_VALUE;
        for (RoutingRowData r : rows) {
            Long key = r.groupId != null ? r.groupId : soloSeq++;
            groups.computeIfAbsent(key, k -> new java.util.ArrayList<>()).add(r);
        }
        int step = 1;
        for (java.util.List<RoutingRowData> g : groups.values()) {
            boolean combo = g.get(0).groupId != null && g.size() > 1;
            RoutingRowData first = g.get(0);
            java.math.BigDecimal labor = g.stream().map(x -> x.laborHours).filter(java.util.Objects::nonNull)
                    .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
            java.math.BigDecimal machine = g.stream().map(x -> x.machineHours).filter(java.util.Objects::nonNull)
                    .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
            String opName = combo
                    ? g.stream().map(x -> x.processName).filter(java.util.Objects::nonNull)
                    .collect(java.util.stream.Collectors.joining("+"))
                    : first.processName;
            routingItemMapper.insertItem(routingId,
                    combo ? null : first.processId,
                    first.majorCategory != null ? first.majorCategory : "ASSEMBLY",
                    opName,
                    step++,
                    labor, machine,
                    combo ? null : first.processParams,
                    combo ? null : first.description,
                    combo ? null : first.workInstruction,
                    first.remark,
                    first.processCategory,
                    // 2026-09-05 组合语义由父子行表达，group_* 字段退役不再落库
                    null, null, null,
                    combo ? null : first.indexNumber,
                    null);
            if (combo) {
                Long parentId = routingItemMapper.selectLastInsertId();
                for (RoutingRowData j : g) {
                    // 子行 process_order 置空（列已允许 NULL；组合语义由 parent_id 表达）
                    routingItemMapper.insertItem(routingId, j.processId,
                            j.majorCategory != null ? j.majorCategory : "ASSEMBLY",
                            j.processName, null, j.laborHours, j.machineHours, j.processParams,
                            j.description, j.workInstruction, null, j.processCategory, null, null, null, j.indexNumber, parentId);
                }
            }
        }
        return step - 1;
    }

    /** 消费P08公开写入口，成员只带计划，不复制打样实际用版。 */
    private Long createTransferredRouting(EngineeringRouting header,List<RoutingRowData> rows, List<Map<String,Long>> mappings) {
        var dto=new com.jjx.product.domain.dto.EngineeringRoutingDTO();
        cn.hutool.core.bean.BeanUtil.copyProperties(header,dto);
        var groups=new LinkedHashMap<Long,List<RoutingRowData>>();
        long solo=Long.MIN_VALUE;
        for (var row:rows) groups.computeIfAbsent(row.groupId==null ? solo++ : row.groupId,key->new ArrayList<>()).add(row);
        var items=new ArrayList<com.jjx.product.domain.dto.EngineeringRoutingItemDTO>();
        for (var group:groups.values()) {
            var first=group.getFirst();
            var parent=toTransferredRoutingItem(first);
            if (group.size()>1) {
                parent.setProcessId(null);parent.setMajorCategory("ASSEMBLY");
                parent.setProcessName(group.stream().map(row->row.processName).collect(Collectors.joining("+")));
                parent.setArtworkVersionId(null);parent.setFilmId(null);parent.setFilmStyleJson(null);parent.setDefaultPlateId(null);parent.setPrintRequirements(null);parent.setCustomProcessParams(null);
                parent.setChildren(group.stream().map(this::toTransferredRoutingItem).toList());
            }
            items.add(parent);
        }
        dto.setItems(items);
        var created = routingService.createRouting(dto);
        // P08 inserts each parent and its children in request order. Its read API sorts by
        // workflow category; restore insertion order within each level before pairing IDs.
        var byId = java.util.Comparator.comparing(com.jjx.product.domain.vo.EngineeringRoutingItemVO::getItemId);
        var parents = created.getItems().stream().sorted(byId).toList();
        if (parents.size() != groups.size()) throw new BusinessException("路线返回的工序数量与确认方案不一致");
        var parentIterator = parents.iterator();
        for (var group : groups.values()) {
            var parent = parentIterator.next();
            var jobs = parent.getChildren() == null || parent.getChildren().isEmpty()
                    ? List.of(parent) : parent.getChildren().stream().sorted(byId).toList();
            if (jobs.size() != group.size()) throw new BusinessException("路线返回的作业项与确认方案不一致");
            for (int i=0; i<jobs.size(); i++) {
                var source = group.get(i);
                var job = jobs.get(i);
                if (source.sampleProcessId == null || !java.util.Objects.equals(source.artworkVersionId,job.getArtworkVersionId())
                        || !java.util.Objects.equals(source.filmId,job.getFilmId()) || !sameSampleJson(source.filmStyleJson,job.getFilmStyleJson())
                        || !java.util.Objects.equals(source.processId,job.getProcessId())
                        || (source.processId == null && !java.util.Objects.equals(source.processName,job.getProcessName())))
                    throw new BusinessException("无法核对打样来源与路线作业项");
                mappings.add(Map.of("sampleProcessId",source.sampleProcessId,"routingItemId",job.getItemId(),
                        "routingId",created.getRoutingId(),"productId",header.getProductId()));
            }
        }
        return created.getRoutingId();
    }

    private com.jjx.product.domain.dto.EngineeringRoutingItemDTO toTransferredRoutingItem(RoutingRowData row) {
        var dto=new com.jjx.product.domain.dto.EngineeringRoutingItemDTO();
        dto.setProcessId(row.processId);dto.setMajorCategory(row.majorCategory);dto.setProcessName(row.processName);
        dto.setCustomLaborHours(row.laborHours);dto.setCustomMachineHours(row.machineHours);dto.setCustomProcessParams(row.processParams);
        dto.setDescription(row.description);dto.setWorkInstruction(row.workInstruction);dto.setRemark(row.remark);
        dto.setProcessCategory(row.processCategory);dto.setIndexNumber(row.indexNumber);
        dto.setFilmId(row.filmId);dto.setFilmStyleJson(row.filmStyleJson);dto.setArtworkVersionId(row.artworkVersionId);dto.setDefaultPlateId(row.defaultPlateId);dto.setPrintRequirements(row.printRequirements);
        return dto;
    }

    /**
     * 退回后重新打样（REJECTED → ENGINEERING，轮次已+1）
     */
    @Override
    @Event(value = "sample.restarted", bizId = "#orderId", bizType = "'sample'",
            params = {"bizNo=#result.orderNo"})
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder restartEngineering(Long orderId) {
        SalesOrder current = orderMapper.selectById(orderId);
        if (current == null || current.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }

        // 只有客户退回(9)状态可以重新打样
        if (!SampleOrderStatusEnum.REJECTED.getValue().equals(current.getSampleStatus())) {
            String name = SampleOrderStatusEnum.getByValueSafe(current.getSampleStatus())
                    .map(SampleOrderStatusEnum::getLabel).orElse("未知");
            throw new BusinessException("当前状态[" + name + "]不可重新打样，仅客户退回状态可重新打样");
        }

        int affected = orderMapper.updateSampleStatus(orderId, SampleOrderStatusEnum.REJECTED.getValue(),
                SampleOrderStatusEnum.ENGINEERING.getValue());
        if (affected == 0) {
            throw new BusinessException("样品单状态已变更，无法重新打样，请刷新后重试");
        }

        log.info("样品单[{}] 重新打样(Round{})，回到工程打样阶段", current.getOrderNo(),
                current.getSampleRound() != null ? current.getSampleRound() : 1);
        return orderMapper.selectById(orderId);
    }

    /**
     * 工程接单确认
     */
    @Override
    @Event(value = "sample.accepted", bizId = "#orderId", bizType = "'sample'", params = {"bizNo = #result.orderNo", "orderNo = #result.orderNo"})
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder acceptEngineering(Long orderId) {
        SalesOrder current = orderMapper.selectById(orderId);
        if (current == null || current.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }
        // 新模型（2026-08-27 以前端为准）：待打样(2)可直接接单，接单后进入打样中(3)；
        // 兼容历史已打样中(3)但未接单的数据，也允许补录接单
        Integer status = current.getSampleStatus();
        if (!SampleOrderStatusEnum.REQUEST.getValue().equals(status)
                && !SampleOrderStatusEnum.ENGINEERING.getValue().equals(status)) {
            throw new BusinessException("当前状态不可接单，仅待打样/工程打样中状态可接单");
        }

        String acceptorName = SecurityUtils.getRealName();
        if (acceptorName == null || acceptorName.isBlank()) {
            acceptorName = SecurityUtils.getUsername();
        }
        if (acceptorName == null || acceptorName.isBlank()) {
            throw new BusinessException("无法获取当前登录用户，接单失败");
        }

        // 后端登录态是接单人身份的唯一可信来源；条件更新避免并发接单互相覆盖。
        int affected = orderMapper.acceptEngineering(orderId,
                SampleOrderStatusEnum.REQUEST.getValue(),
                SampleOrderStatusEnum.ENGINEERING.getValue(),
                acceptorName);
        if (affected == 0) {
            throw new BusinessException("该样品单已被其他人员接单或状态已变更，请刷新后查看");
        }

        // dev-20261106-009：当前轮次若无轮次快照则补建一条；同轮重复接单不重复插入。
        int currentRound = current.getSampleRound() == null ? 1 : current.getSampleRound();
        ensureRoundSnapshot(orderId, currentRound);

        log.info("样品单[{}] 工程接单: {}（状态 {} → 打样中）", current.getOrderNo(), acceptorName, status);
        SalesOrder accepted = orderMapper.selectById(orderId);
        boolean missingBom = sampleBomMapper.selectCount(new LambdaQueryWrapper<SalesSampleBom>()
                .eq(SalesSampleBom::getOrderId, orderId)
                .eq(SalesSampleBom::getRoundNo, java.util.Objects.requireNonNullElse(current.getSampleRound(), 1))) == 0;
        if (missingBom) accepted.getParams().put("sampleBomNotice", "尚未编制打样 BOM");
        return accepted;
    }

    /**
     * 工程拒单（回退到待审核，销售可改单重提）
     */
    @Override
    @Event(value = "sample.rejected_by_engineering", bizId = "#orderId", bizType = "'sample'", params = {"bizNo = #result.orderNo", "orderNo = #result.orderNo"})
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder rejectEngineering(Long orderId, String rejectReason) {
        SalesOrder current = orderMapper.selectById(orderId);
        if (current == null || current.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }
        if (!SampleOrderStatusEnum.ENGINEERING.getValue().equals(current.getSampleStatus())) {
            throw new BusinessException("当前状态不可拒单，仅工程打样中状态可拒单");
        }
        if (rejectReason == null || rejectReason.trim().isEmpty()) {
            throw new BusinessException("拒单原因不能为空");
        }

        int affected = orderMapper.rejectEngineering(orderId,
                SampleOrderStatusEnum.ENGINEERING.getValue(),
                SampleOrderStatusEnum.REQUEST.getValue());
        if (affected == 0) {
            throw new BusinessException("样品单状态已变更，无法拒单，请刷新后重试");
        }

        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        update.setRejectReason(rejectReason);
        orderMapper.updateById(update);

        log.info("样品单[{}] 工程拒单: {}", current.getOrderNo(), rejectReason);
        return orderMapper.selectById(orderId);
    }

    /**
     * 更新打样当前工序
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder updateSampleProcess(Long orderId, String process, String materials, String processNote, Integer durationMinutes) {
        SalesOrder current = orderMapper.selectById(orderId);
        if (current == null || current.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }
        if (!SampleOrderStatusEnum.ENGINEERING.getValue().equals(current.getSampleStatus())
                && !SampleOrderStatusEnum.SAMPLE_READY.getValue().equals(current.getSampleStatus())
                && !SampleOrderStatusEnum.SAMPLE_SENT.getValue().equals(current.getSampleStatus())) {
            throw new BusinessException("当前状态不可更新工序进度");
        }

        // 记录工序历史（追加，不覆盖）— 工序单元化：材料+工艺说明+耗时
        SalesSampleProcess record = new SalesSampleProcess();
        record.setOrderId(orderId);
        record.setRoundNo(current.getSampleRound() != null ? current.getSampleRound() : 1);
        record.setProcessName(process);
        record.setMaterials(materials);
        record.setProcessNote(processNote);
        record.setOperator(SecurityUtils.getUsername());
        record.setStartTime(LocalDateTime.now());
        record.setDurationMinutes(durationMinutes);
        record.setRemark("工序进度更新");
        sampleProcessMapper.insert(record);

        // 更新当前工序字段（用于列表展示当前进度）
        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        update.setCurrentProcess(process);
        orderMapper.updateById(update);

        log.info("样品单[{}] 更新当前工序: {} (已记录历史)", current.getOrderNo(), process);
        return orderMapper.selectById(orderId);
    }

    private List<SalesSampleProcess> sampleProcessesWithLabels(List<SalesSampleProcess> rows) {
        if(filmQuery==null || rows==null || rows.isEmpty())return rows;
        var labels=filmQuery.plateLabels(rows.stream().map(SalesSampleProcess::getDefaultPlateId).toList());
        for(var item:rows){var label=labels.get(item.getDefaultPlateId());if(label!=null){item.setDefaultPlateNo((String)label.get("plateNo"));item.setDefaultFrameNo((String)label.get("frameNo"));}}
        return rows;
    }

    /**
     * 查询打样工序历史
     */
    @Override
    @Transactional(readOnly = true)
    public List<SalesSampleProcess> listSampleProcesses(Long orderId) {
        return sampleProcessesWithLabels(sampleProcessMapper.selectByOrderId(orderId));
    }

    /**
     * 按轮次查询打样工序（DEV-500）
     */
    @Override
    @Transactional(readOnly = true)
    public List<SalesSampleProcess> listSampleProcesses(Long orderId, Integer roundNo) {
        if (roundNo == null) {
            return sampleProcessesWithLabels(sampleProcessMapper.selectByOrderId(orderId));
        }
        return sampleProcessesWithLabels(sampleProcessMapper.selectByOrderAndRound(orderId, roundNo));
    }

    /**
     * 打样工作台「复制打样方案 → 成品方案」只读带出（dev-20261012-012）。
     * 从该样品单产品的「当前已批准且现行」BOM + 工艺路线带出工序行（含材料），
     * 直接产出打样工序行形状（SalesSampleProcess）的临时列表，不落库、不自动继承。
     */
    @Override
    @Transactional(readOnly = true)
    public SampleProductPlanVO getProductPlan(Long orderId) {
        SampleProductPlanVO vo = new SampleProductPlanVO();
        vo.setRows(new ArrayList<>());
        vo.setProcessCount(0);
        vo.setMaterialCount(0);
        vo.setUnlinkedMaterials(new ArrayList<>());

        SalesSampleOrder profile = sampleOrderMapper.selectByOrderId(orderId);
        Long pid = profile != null ? profile.getProductId() : null;
        if (pid == null) {
            List<com.jjx.sales.domain.entity.SalesOrderProduct> prods = orderProductMapper.selectList(
                    new LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesOrderProduct>()
                            .eq(com.jjx.sales.domain.entity.SalesOrderProduct::getOrderId, orderId));
            if (!prods.isEmpty()) pid = prods.get(0).getProductId();
        }
        if (profile != null) {
            vo.setProductId(pid);
            vo.setProductCode(profile.getProductCode());
            vo.setProductName(profile.getProductName());
        }
        if (pid == null) {
            vo.setEligible(false);
            vo.setReason("该样品单产品未建档，无法带出成品方案");
            return vo;
        }

        return samplePlanSourceQuery.productPlan(pid, orderId,
                profile != null && profile.getSampleRound() != null ? profile.getSampleRound() : 1);
    }

    /** 拼接非空片段（空格分隔），全空返回 null */
    private static String joinNonEmpty(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.isBlank()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(p.trim());
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /**
     * 保存打样工序计划（方案A：多选作业项目形成计划，整单覆盖当前轮次）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<SalesSampleProcess> saveProcessPlan(Long orderId, com.jjx.sales.dto.save.SampleProcessPlanDTO dto) {
        lockSamplePlanResources(orderId,dto);
        SalesOrder current = lockCurrentSample(orderId);
        if (current == null || current.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }
        if (!SampleOrderStatusEnum.ENGINEERING.getValue().equals(current.getSampleStatus())
                && !SampleOrderStatusEnum.SAMPLE_READY.getValue().equals(current.getSampleStatus())
                && !SampleOrderStatusEnum.SAMPLE_SENT.getValue().equals(current.getSampleStatus())
                && !SampleOrderStatusEnum.CONFIRMED.getValue().equals(current.getSampleStatus())
                && !SampleOrderStatusEnum.TRANSFERRED.getValue().equals(current.getSampleStatus())) {
            throw new BusinessException("当前状态不可保存工序计划");
        }
        Integer roundNo = dto.getRoundNo() != null ? dto.getRoundNo()
                : (current.getSampleRound() != null ? current.getSampleRound() : 1);

        int currentRound = current.getSampleRound() != null ? current.getSampleRound() : 1;
        if (!roundNo.equals(currentRound)) {
            throw new BusinessException("历史轮次只读，不能保存打样方案");
        }
        if (dto.getEngineeringNote() != null) {
            if (dto.getEngineeringNote().length() > 2000) {
                throw new BusinessException("工程备注不能超过2000字");
            }
            if (!SampleOrderStatusEnum.ENGINEERING.getValue().equals(current.getSampleStatus())
                    && !java.util.Objects.equals(dto.getEngineeringNote(), current.getEngineeringNote())) {
                throw new BusinessException("当前状态不可修改工程备注");
            }
            SalesOrder noteUpdate = new SalesOrder();
            noteUpdate.setOrderId(orderId);
            noteUpdate.setEngineeringNote(dto.getEngineeringNote());
            orderMapper.updateById(noteUpdate);
        }

        // 未传计划表示只改备注/独立材料，不删除工序或重建已有执行记录。
        if (dto.getItems() != null) {
            // 覆盖式保存：删除该轮次旧计划后整单重插
            LambdaQueryWrapper<SalesSampleProcess> planWrapper = new LambdaQueryWrapper<SalesSampleProcess>()
                    .eq(SalesSampleProcess::getOrderId, orderId)
                    .eq(SalesSampleProcess::getRoundNo, roundNo);
            List<SalesSampleProcess> oldPlan = sampleProcessMapper.selectList(planWrapper.last("FOR UPDATE"));
            validateSamplePlanEdits(dto.getItems(), oldPlan);
            var lockedIds = lockedSamplePlanIds(oldPlan);
            Map<Long, SalesSampleProcess> oldProcessMap = oldPlan.stream()
                    .filter(process -> process.getProcessId() != null)
                    .collect(Collectors.toMap(SalesSampleProcess::getProcessId, process -> process));
            java.util.Set<Long> keptIds = new java.util.HashSet<>();
            for (var item : dto.getItems()) {
                if (item.getProcessId() != null && (!oldProcessMap.containsKey(item.getProcessId()) || !keptIds.add(item.getProcessId())))
                    throw new BusinessException("工序行不属于当前轮次或重复，请刷新方案");
                if(item.getFilmId()!=null && !unchangedExecutedBinding(item,oldProcessMap.get(item.getProcessId()))) {
                    var snapshot=filmBindings.capture(item.getFilmId(),item.getFilmStyleJson(),item.getPrintRequirements());item.setFilmStyleJson(snapshot.toString());
                    item.setArtworkVersionId(null);item.setPrintRequirements(filmBindings.requirements(snapshot,item.getPrintRequirements()));
                } else if(item.getFilmId()==null && !unchangedExecutedBinding(item,oldProcessMap.get(item.getProcessId()))
                        && hasStandalonePrintStyle(item.getMajorCategory(),item.getFilmStyleJson())) {
                    captureStandaloneStyle(item);
                }
                if (item.getPrintRequirements() != null) screenService.validateRequirements(item.getPrintRequirements());
                if (item.getFilmId()==null && item.getDefaultPlateId() != null && item.getArtworkVersionId() == null)
                    throw new BusinessException("建议网版必须关联图案版本");
            }
            for (var item : dto.getItems()) {
                var old = oldProcessMap.get(item.getProcessId());
                if (!lockedIds.contains(item.getProcessId())) {
                    if (item.getDieBindingJson() != null || (old != null && old.getDieBindingJson() != null))
                        item.setDieBindingJson(sampleDieBindings.plan(item.getDieBindingJson(), old == null ? null : old.getDieBindingJson(), samplePlanProductId(current)));
                    item.setMaterials(validateMaterialDies(item.getMaterials(), old == null ? null : old.getMaterials(), item.getMaterials()!=null && item.getMaterials().contains("dieBinding") ? samplePlanProductId(current) : null));
                }
            }
            // 未执行的旧绑定已在持有单头锁前拒绝；已执行行保持原冻结记录。
            for (SalesSampleProcess old : oldPlan) {
                if (!keptIds.contains(old.getProcessId())) {
                    if (hasSampleExecution(old)) throw new BusinessException("已执行工序不能删除，请保留本轮执行历史");
                    sampleProcessMapper.deleteById(old.getProcessId());
                }
            }

            int order = 1;
            for (com.jjx.sales.dto.save.SampleProcessPlanDTO.Item item : dto.getItems()) {
                if (item.getProcessName() == null || item.getProcessName().isEmpty()) {
                    continue;
                }
                SalesSampleProcess original = oldProcessMap.get(item.getProcessId());
                if (original != null && lockedIds.contains(original.getProcessId())) {
                    if (item.getProcessOrder() == null || item.getProcessOrder() <= 0) order++;
                    continue; // 已执行行原样保留，不重写操作者、材料或执行事实。
                }
                SalesSampleProcess record = new SalesSampleProcess();
                record.setOrderId(orderId);
                record.setRoundNo(roundNo);
                record.setProcessName(item.getProcessName());
                record.setStdProcessId(item.getStdProcessId());
                // 一级大类（dev-20260811-009）：缺省按标准工序归属 ASSEMBLY，印刷工序传 PRINT
                record.setMajorCategory(item.getMajorCategory() != null ? item.getMajorCategory() : "ASSEMBLY");
                // 定制工艺参数 JSON（dev-20260811-009）：印刷 {printName,colorNo,inkNo,screenNo}
                record.setCustomProcessParams(item.getCustomProcessParams());
                record.setDieBindingJson(item.getDieBindingJson());
                record.setArtworkVersionId(item.getArtworkVersionId());
                record.setFilmId(item.getFilmId());record.setFilmStyleJson(item.getFilmStyleJson());
                record.setDefaultPlateId(item.getDefaultPlateId());
                record.setPrintRequirements(item.getPrintRequirements() == null || item.getPrintRequirements().isBlank()
                        ? null : item.getPrintRequirements());
                // 下标（DEV-777）：index_number 前端直传；has_index 按 std_process_id 关联标准工序取
                record.setIndexNumber(item.getIndexNumber());
                if (item.getStdProcessId() != null) {
                    try {
                        com.jjx.product.domain.entity.ProductStandardProcess stdProc =
                                standardProcessMapper.selectById(item.getStdProcessId());
                        record.setHasIndex(stdProc != null && stdProc.getHasIndex() != null ? stdProc.getHasIndex() : 0);
                    } catch (Exception ignored) {
                        record.setHasIndex(0);
                    }
                } else {
                    record.setHasIndex(0);
                }
                // 卡片组合：同一卡片多个作业项目传相同 processOrder（缺省按列表顺序）
                record.setProcessOrder(item.getProcessOrder() != null && item.getProcessOrder() > 0
                        ? item.getProcessOrder() : order++);
                // 卡片项目结构（卡片级主结构）
                record.setProcessCategory(item.getProcessCategory());
                record.setStatus(SampleProcessStatusEnum.PENDING.getValue());
                SalesSampleProcess oldProcess = item.getProcessId() != null
                        ? oldProcessMap.get(item.getProcessId()) : null;
                if (oldProcess != null) {
                    record.setProcessId(oldProcess.getProcessId());
                    record.setStatus(oldProcess.getStatus());
                    record.setActualPlateId(oldProcess.getActualPlateId());
                    record.setExecutionSnapshot(oldProcess.getExecutionSnapshot());
                    record.setStartTime(oldProcess.getStartTime());
                    record.setEndTime(oldProcess.getEndTime());
                    record.setDurationMinutes(oldProcess.getDurationMinutes());
                }
                record.setMaterials(normalizeSampleMaterials(item.getMaterials()));
                record.setProcessNote(item.getProcessNote());
                record.setOperator(oldProcess == null ? SecurityUtils.getUsername() : oldProcess.getOperator());
                record.setRemark(item.getRemark());
                if (record.getProcessId() == null) sampleProcessMapper.insert(record);
                else sampleProcessMapper.updateById(record);
            }
        }

        if (dto.getStandaloneMaterials() != null) {
            saveSampleBom(orderId, roundNo, dto.getStandaloneMaterials());
        }

        saveSamplePlanSource(orderId, roundNo, current, dto);

        // 同步当前工序字段：优先进行中，其次第一个待做，全完成则最后一道
        List<SalesSampleProcess> plan = sampleProcessesWithLabels(sampleProcessMapper.selectByOrderAndRound(orderId, roundNo));
        if (dto.getItems() != null) {
            syncCurrentProcess(orderId, plan);
            syncProcessMaterialBom(orderId, roundNo, plan);
        }

        log.info("样品单[{}] 保存打样工序计划: Round{} 共{}道", orderId, roundNo, plan.size());
        return plan;
    }

    private Long samplePlanProductId(SalesOrder order) {
        var profile = sampleOrderMapper.selectByOrderId(order.getOrderId());
        return profile != null && profile.getProductId() != null ? profile.getProductId() : null;
    }

    private com.fasterxml.jackson.databind.node.ObjectNode sampleSourceMetadata(String raw) {
        if (raw == null || raw.isBlank()) return objectMapper.createObjectNode();
        try { var value = objectMapper.readTree(raw); if (value.isObject()) return (com.fasterxml.jackson.databind.node.ObjectNode)value; }
        catch (Exception ex) { throw new BusinessException("方案来源记录无法读取，请核对轮次资料"); }
        throw new BusinessException("方案来源记录格式无效");
    }

    private String validateMaterialDies(String raw, String previous, Long productId) {
        if (raw == null || !raw.contains("dieBinding")) return raw;
        try {
            var rows = objectMapper.readTree(raw); var old = previous == null ? objectMapper.createArrayNode() : objectMapper.readTree(previous);
            if (!rows.isArray()) throw new BusinessException("材料格式无效");
            for (int i=0;i<rows.size();i++) {
                var row=rows.get(i); if (!row.hasNonNull("dieBinding")) continue;
                var prior=old.isArray() && i<old.size() ? old.get(i).get("dieBinding") : null;
                String captured=sampleDieBindings.plan(row.get("dieBinding").toString(), prior==null ? null : prior.toString(), productId);
                if (captured == null) ((com.fasterxml.jackson.databind.node.ObjectNode)row).putNull("dieBinding");
                else ((com.fasterxml.jackson.databind.node.ObjectNode)row).set("dieBinding", objectMapper.readTree(captured));
            }
            return rows.toString();
        } catch (BusinessException ex) { throw ex; } catch (Exception ex) { throw new BusinessException("材料刀模关联格式无效"); }
    }

    private void saveSamplePlanSource(Long orderId, int roundNo, SalesOrder current, com.jjx.sales.dto.save.SampleProcessPlanDTO dto) {
        if (dto.getSources()==null && dto.getStandaloneDieBindings()==null) return;
        ensureRoundSnapshot(orderId, roundNo);
        var round=sampleRoundMapper.selectByOrderId(orderId).stream().filter(r -> Integer.valueOf(roundNo).equals(r.getRoundNo())).findFirst()
                .orElseThrow(() -> new BusinessException("当前轮次不存在"));
        var metadata=sampleSourceMetadata(round.getPlanSourceJson());
        if (dto.getSources()!=null) {
            if (!dto.getSources().isArray() || dto.getSources().size()>100) throw new BusinessException("方案来源格式无效或过多");
            var sources=objectMapper.createArrayNode(); var keys=new java.util.HashSet<String>();
            for (var request : dto.getSources()) {
                String key=request.path("sourceKey").asText();
                if (key.isBlank() || key.length()>100 || !keys.add(key)) throw new BusinessException("方案来源标识无效或重复");
                com.fasterxml.jackson.databind.JsonNode existing=null;
                for (var old : metadata.path("sources")) if (key.equals(old.path("sourceKey").asText())) existing=old;
                if (existing!=null) { sources.add(existing.deepCopy()); continue; }
                com.fasterxml.jackson.databind.node.ObjectNode captured;
                if ("PRODUCT".equals(request.path("type").asText())) {
                    Long productId=samplePlanProductId(current);
                    if (productId==null || request.path("productId").asLong()!=productId) throw new BusinessException("成品方案来源不属于本单产品");
                    captured=samplePlanSourceQuery.source(productId,request.path("workSpecVersionId").asLong());
                } else if ("SAMPLE".equals(request.path("type").asText())) {
                    long from=request.path("orderId").asLong(); int number=request.path("roundNo").asInt();
                    var sourceRound=sampleRoundMapper.selectByOrderId(from).stream().filter(r -> Integer.valueOf(number).equals(r.getRoundNo())).findFirst()
                            .orElseThrow(() -> new BusinessException("来源样品轮次不存在"));
                    captured=objectMapper.createObjectNode(); captured.put("type","SAMPLE"); captured.put("orderId",from); captured.put("roundNo",number);
                    captured.set("upstreamSources",sampleSourceMetadata(sourceRound.getPlanSourceJson()).path("sources").deepCopy());
                } else throw new BusinessException("不支持的方案来源");
                captured.put("sourceKey",key); captured.put("importedAt",LocalDateTime.now().toString()); captured.put("importedBy",SecurityUtils.getUsername()); sources.add(captured);
            }
            boolean executed=sampleProcessMapper.selectByOrderAndRound(orderId,roundNo).stream().anyMatch(this::hasSampleExecution);
            if (executed) for (var old : metadata.path("sources")) if (!keys.contains(old.path("sourceKey").asText()))
                throw new BusinessException("已执行轮次不能覆盖方案来源，请追加或新建轮次");
            metadata.set("sources",sources);
        }
        if (dto.getStandaloneDieBindings()!=null) {
            if (dto.getStandaloneMaterials()==null || dto.getStandaloneMaterials().size()!=dto.getStandaloneDieBindings().size()) throw new BusinessException("BOM刀模关联与材料行不一致");
            var bindings=objectMapper.createObjectNode(); var prior=metadata.path("materialDies");
            for (int i=0;i<dto.getStandaloneMaterials().size();i++) {
                var row=dto.getStandaloneMaterials().get(i); String id=String.valueOf(row.getBomId());
                var old=prior.get(id); String raw=dto.getStandaloneDieBindings().get(i);
                if (raw==null && old==null) continue;
                String ref=sampleDieBindings.plan(raw,old==null ? null : old.toString(),samplePlanProductId(current));
                if (ref!=null) bindings.set(id,sampleDieBindings.parse(ref));
            }
            metadata.set("materialDies",bindings);
        }
        var update=new com.jjx.sales.domain.entity.SalesSampleRound(); update.setRoundId(round.getRoundId()); update.setPlanSourceJson(metadata.toString()); sampleRoundMapper.updateById(update);
    }

    /** 整单保存只编制待做工序；执行信息只能经执行接口追加。 */
    private void validateSamplePlanEdits(List<com.jjx.sales.dto.save.SampleProcessPlanDTO.Item> items,
            List<SalesSampleProcess> oldPlan) {
        var oldById = oldPlan.stream().filter(row -> row.getProcessId() != null)
                .collect(Collectors.toMap(SalesSampleProcess::getProcessId, row -> row));
        var kept = new java.util.HashSet<Long>();
        var lockedIds = lockedSamplePlanIds(oldPlan);
        var lockedAssemblyOrders = oldPlan.stream().filter(row -> lockedIds.contains(row.getProcessId()) && !"PRINT".equals(row.getMajorCategory()))
                .map(SalesSampleProcess::getProcessOrder).collect(Collectors.toSet());
        int fallbackOrder = 1;
        for (var item : items) {
            if (item == null) throw new BusinessException("工序行不能为空");
            var old = oldById.get(item.getProcessId());
            if (item.getProcessId() != null && (old == null || !kept.add(item.getProcessId())))
                throw new BusinessException("工序行不属于当前轮次或重复，请刷新方案");
            Integer persistedStatus = old == null || old.getStatus() == null
                    ? SampleProcessStatusEnum.PENDING.getValue() : old.getStatus();
            if (item.getStatus() != null && !persistedStatus.equals(item.getStatus()))
                throw new BusinessException("工序状态已变化，请刷新；状态只能通过执行入口推进");
            if (item.getProcessName() == null || item.getProcessName().isBlank()) {
                if (old != null) throw new BusinessException("已有工序名称不能为空");
                continue;
            }
            Integer order = item.getProcessOrder() != null && item.getProcessOrder() > 0
                    ? item.getProcessOrder() : fallbackOrder++;
            if (!"PRINT".equals(item.getMajorCategory()) && lockedAssemblyOrders.contains(order)
                    && (old == null || !lockedIds.contains(old.getProcessId())))
                throw new BusinessException("已执行组合卡片不能追加或移入子工序，请新建轮次");
            for (var anchor : oldPlan) {
                if (!lockedIds.contains(anchor.getProcessId()) || anchor.getProcessOrder() == null) continue;
                if (old == null && order <= anchor.getProcessOrder())
                    throw new BusinessException("不能在已执行工序之前插入新工序，请新建轮次");
                if (old != null && !lockedIds.contains(old.getProcessId()) && old.getProcessOrder() != null
                        && Integer.compare(old.getProcessOrder(), anchor.getProcessOrder()) != Integer.compare(order, anchor.getProcessOrder()))
                    throw new BusinessException("待做工序不能跨越已执行工序调整顺序");
            }
            if (old == null || !lockedIds.contains(old.getProcessId())) continue;
            // 缺省字段的历史行允许原样带回；有值时必须与执行时计划一致。
            boolean sameOrder = java.util.Objects.equals(old.getProcessOrder(), item.getProcessOrder())
                    || java.util.Objects.equals(old.getProcessOrder(), order);
            if (!sameOrder
                    || !java.util.Objects.equals(old.getProcessName(), item.getProcessName())
                    || !java.util.Objects.equals(old.getStdProcessId(), item.getStdProcessId())
                    || !java.util.Objects.equals(old.getIndexNumber(), item.getIndexNumber())
                    || !sameSampleText(old.getMajorCategory() == null ? "ASSEMBLY" : old.getMajorCategory(),
                            item.getMajorCategory() == null ? "ASSEMBLY" : item.getMajorCategory())
                    || !sameSampleText(old.getProcessCategory(), item.getProcessCategory())
                    || !sameSampleText(old.getProcessNote(), item.getProcessNote())
                    || !sameSampleText(old.getRemark(), item.getRemark())
                    || !sameSampleJson(old.getCustomProcessParams(), item.getCustomProcessParams())
                    || !sameSampleJson(old.getDieBindingJson(), item.getDieBindingJson())
                    || !sameSampleMaterials(old.getMaterials(), item.getMaterials())
                    || !java.util.Objects.equals(old.getFilmId(), item.getFilmId())
                    || !sameSampleJson(old.getFilmStyleJson(), item.getFilmStyleJson())
                    || !java.util.Objects.equals(old.getArtworkVersionId(), item.getArtworkVersionId())
                    || !java.util.Objects.equals(old.getDefaultPlateId(), item.getDefaultPlateId())
                    || !sameSampleJson(old.getPrintRequirements(), item.getPrintRequirements()))
                throw new BusinessException("已执行工序的名称、顺序、材料及工艺计划不可改写，请刷新或新建轮次");
        }
        for (var old : oldPlan) {
            if (lockedIds.contains(old.getProcessId()) && !kept.contains(old.getProcessId()))
                throw new BusinessException("已执行工序不能删除，请保留本轮执行历史");
        }
    }

    /** 组装卡片按顺序分组，任一成员执行后保留整组编制值；印刷每行独立。 */
    private java.util.Set<Long> lockedSamplePlanIds(List<SalesSampleProcess> plan) {
        var executedOrders = plan.stream().filter(row -> !"PRINT".equals(row.getMajorCategory()) && hasSampleExecution(row))
                .map(SalesSampleProcess::getProcessOrder).collect(Collectors.toSet());
        return plan.stream().filter(row -> hasSampleExecution(row)
                        || (!"PRINT".equals(row.getMajorCategory()) && executedOrders.contains(row.getProcessOrder())))
                .map(SalesSampleProcess::getProcessId).collect(Collectors.toSet());
    }

    private boolean sameSampleText(String left, String right) {
        return java.util.Objects.equals(left == null ? "" : left, right == null ? "" : right);
    }

    private boolean sameSampleMaterials(String left, String right) {
        if (java.util.Objects.equals(left, right)) return true;
        String a = normalizeSampleMaterials(left), b = normalizeSampleMaterials(right);
        return sameSampleJson(a == null ? "[]" : a, b == null ? "[]" : b);
    }

    private boolean hasSampleExecution(SalesSampleProcess row) {
        return row.getActualPlateId() != null || row.getExecutionSnapshot() != null || row.getStartTime() != null
                || row.getEndTime() != null || (row.getStatus() != null && !SampleProcessStatusEnum.PENDING.getValue().equals(row.getStatus()));
    }

    /** 资源锁先于单头锁，与执行及洗版保持版本→框→版→单据/工序顺序。 */
    private void lockSamplePlanResources(Long orderId,com.jjx.sales.dto.save.SampleProcessPlanDTO dto) {
        if (dto.getItems()==null) return;
        var old=sampleProcessMapper.selectList(new LambdaQueryWrapper<SalesSampleProcess>()
                .eq(SalesSampleProcess::getOrderId,orderId)).stream().filter(row->row.getProcessId()!=null)
                .collect(Collectors.toMap(SalesSampleProcess::getProcessId,row->row));
        var pending=dto.getItems().stream().filter(row->!unchangedExecutedBinding(row,old.get(row.getProcessId()))).toList();
        if(pending.stream().anyMatch(row->row.getFilmId()==null && (row.getArtworkVersionId()!=null || row.getDefaultPlateId()!=null)))
            throw new BusinessException("旧印刷绑定仅供历史查看，请在打样印刷行选择菲林档案与样式后保存");
        for (var row:pending) {
            if (row.getFilmId()!=null) {
                var snapshot=filmBindings.capture(row.getFilmId(),row.getFilmStyleJson(),row.getPrintRequirements());row.setFilmStyleJson(snapshot.toString());
                row.setArtworkVersionId(null);row.setPrintRequirements(filmBindings.requirements(snapshot,row.getPrintRequirements()));
                if(row.getDefaultPlateId()!=null)screenService.requireUsableFilmPlate(row.getDefaultPlateId(),snapshot.toString(),row.getPrintRequirements());
            } else if (hasStandalonePrintStyle(row.getMajorCategory(),row.getFilmStyleJson())) {
                captureStandaloneStyle(row);
            }
        }
    }

    private boolean unchangedExecutedBinding(com.jjx.sales.dto.save.SampleProcessPlanDTO.Item row,SalesSampleProcess old) {
        return old!=null && hasSampleExecution(old) && java.util.Objects.equals(row.getFilmId(),old.getFilmId())
                && sameSampleJson(row.getFilmStyleJson(),old.getFilmStyleJson()) && java.util.Objects.equals(row.getArtworkVersionId(),old.getArtworkVersionId())
                && java.util.Objects.equals(row.getDefaultPlateId(),old.getDefaultPlateId()) && sameSampleJson(row.getPrintRequirements(),old.getPrintRequirements());
    }

    /** 标准入口只选样式、不关联档案时，由同一套样式快照规则承接保存/执行。 */
    private boolean hasStandalonePrintStyle(String majorCategory, String filmStyleJson) {
        return "PRINT".equals(majorCategory) && filmStyleBindings != null
                && filmStyleBindings.isStandalone(filmStyleJson);
    }

    private void captureStandaloneStyle(com.jjx.sales.dto.save.SampleProcessPlanDTO.Item row) {
        var snapshot = filmStyleBindings.capture(row.getFilmStyleJson(), row.getPrintRequirements());
        row.setFilmStyleJson(snapshot.toString());
        row.setArtworkVersionId(null);
        row.setPrintRequirements(filmBindings.requirements(snapshot, row.getPrintRequirements()));
    }

    private boolean sameSampleJson(String left,String right) {
        if (java.util.Objects.equals(left,right)) return true;
        try { return objectMapper.readTree(left==null || left.isBlank() ? "{}" : left)
                .equals(objectMapper.readTree(right==null || right.isBlank() ? "{}" : right)); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { return java.util.Objects.equals(left,right); }
    }

    private SalesOrder lockCurrentSample(Long orderId) {
        if (orderMapper.selectByIdForUpdate(orderId)==null) throw new BusinessException("样品单不存在");
        var current=sampleProcessMapper.lockSampleProfile(orderId);
        if (current==null) throw new BusinessException("样品扩展资料不存在");
        return current;
    }

    /** 首次实际执行捕获身份与当时参数，后续洗版或默认版本变化不改写。 */
    private void captureSamplePrintingExecution(SalesSampleProcess record, SalesOrder order,
            com.jjx.sales.dto.save.SampleProcessItemStatusDTO dto) {
        if (record.getActualPlateId() != null) {
            if (dto.getActualPlateId() != null && !record.getActualPlateId().equals(dto.getActualPlateId()))
                throw new BusinessException("已执行工序不能覆盖实际网版，请新建轮次");
            return;
        }
        if (dto.getActualPlateId() == null) throw new BusinessException("印刷执行须选择实际实体网版");
        com.fasterxml.jackson.databind.node.ObjectNode binding;
        if (record.getFilmId() != null) {
            binding = filmBindings.frozen(record.getFilmId(), record.getFilmStyleJson());
            screenService.requireUsableFilmPlate(dto.getActualPlateId(), binding.toString(), record.getPrintRequirements());
        } else if (hasStandalonePrintStyle(record.getMajorCategory(), record.getFilmStyleJson())) {
            binding = filmStyleBindings.frozen(record.getFilmStyleJson());
            screenService.requireUsableFilmPlate(dto.getActualPlateId(), binding.toString(), record.getPrintRequirements());
        } else {
            throw new BusinessException("请先在打样印刷行选择菲林档案与样式，再选择实际网版执行");
        }
        screenService.requireAvailableForUse(dto.getActualPlateId(), null, record.getProcessId());
        var snapshot = new LinkedHashMap<String,Object>(sampleProcessMapper.executionPlate(dto.getActualPlateId()));
        if (record.getFilmId() != null) snapshot.put("filmId", record.getFilmId());
        snapshot.put("filmStyleJson", binding);
        snapshot.put("actualPlateId", dto.getActualPlateId());
        snapshot.put("processId", record.getProcessId());
        snapshot.put("roundNo", record.getRoundNo());
        snapshot.put("requirements", screenService.validateRequirements(record.getPrintRequirements()));
        snapshot.put("operator", SecurityUtils.getUsername());
        snapshot.put("executedAt", LocalDateTime.now().toString());
        try { record.setExecutionSnapshot(objectMapper.writeValueAsString(snapshot)); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("无法保存印刷执行快照"); }
        record.setActualPlateId(dto.getActualPlateId());
    }

    /**
     * 推进打样工序状态（方案A：逐项开始/完成）
     */
    @Override
    @Transactional
    public SalesSampleProcess updateProcessItemStatus(Long orderId, Long processId, com.jjx.sales.dto.save.SampleProcessItemStatusDTO dto) {
        SalesSampleProcess record = sampleProcessMapper.selectById(processId);
        if (record == null || !orderId.equals(record.getOrderId())) {
            throw new BusinessException("工序记录不存在");
        }
        SalesOrder current = orderMapper.selectById(orderId);
        if (current == null || current.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }

        Integer status = dto.getStatus() != null ? dto.getStatus() : SampleProcessStatusEnum.COMPLETED.getValue();
        if (java.util.Arrays.stream(SampleProcessStatusEnum.values()).noneMatch(value -> value.getValue().equals(status))) {
            throw new BusinessException("无效的工序状态");
        }
        if ("PRINT".equals(record.getMajorCategory()) || record.getActualPlateId()!=null) {
            Long observedFilm=record.getFilmId();String observedStyles=record.getFilmStyleJson();
            Long observedVersion=record.getArtworkVersionId();
            String observedRequirements=record.getPrintRequirements();
            if (observedFilm==null && !hasSampleExecution(record)
                    && !hasStandalonePrintStyle(record.getMajorCategory(), observedStyles))
                throw new BusinessException("请先在打样印刷行选择菲林档案与样式");
            if (record.getActualPlateId()==null) captureSamplePrintingExecution(record,current,dto);
            current=lockCurrentSample(orderId);
            record = sampleProcessMapper.selectForUpdate(processId);
            if (record == null || !orderId.equals(record.getOrderId())
                    || !java.util.Objects.equals(record.getRoundNo(),current.getSampleRound() == null ? 1 : current.getSampleRound()))
                throw new BusinessException("历史轮次只读，不能执行");
            if (!java.util.Objects.equals(observedFilm,record.getFilmId()) || !sameSampleJson(observedStyles,record.getFilmStyleJson())
                    || !java.util.Objects.equals(observedVersion,record.getArtworkVersionId())
                    || !java.util.Objects.equals(observedRequirements,record.getPrintRequirements()) || !"PRINT".equals(record.getMajorCategory()))
                throw new BusinessException("工序计划已变化，请刷新后执行");
            if (!java.util.Set.of(SampleOrderStatusEnum.ENGINEERING.getValue(),SampleOrderStatusEnum.SAMPLE_READY.getValue())
                    .contains(current.getSampleStatus())) throw new BusinessException("当前样品状态不能执行印刷");
            if (SampleProcessStatusEnum.COMPLETED.getValue().equals(record.getStatus())) {
                if (!SampleProcessStatusEnum.COMPLETED.getValue().equals(status)
                        || (dto.getActualPlateId() != null && !dto.getActualPlateId().equals(record.getActualPlateId()))
                        || (dto.getProcessNote() != null && !sameSampleText(record.getProcessNote(), dto.getProcessNote()))
                        || (dto.getMaterials() != null && !sameSampleMaterials(record.getMaterials(), dto.getMaterials()))
                        || (dto.getDurationMinutes() != null && !java.util.Objects.equals(record.getDurationMinutes(), dto.getDurationMinutes())))
                    throw new BusinessException("已完成印刷工序不可改写");
                return record;
            }
            if (SampleProcessStatusEnum.PENDING.getValue().equals(status)) throw new BusinessException("印刷执行不可回退为待做");
            captureSamplePrintingExecution(record,current,dto);
            if (java.util.Objects.equals(status,record.getStatus())) return record;
        } else {
            current = lockCurrentSample(orderId);
            record = sampleProcessMapper.selectForUpdate(processId);
            if (record == null || !orderId.equals(record.getOrderId())
                    || !java.util.Objects.equals(record.getRoundNo(), current.getSampleRound() == null ? 1 : current.getSampleRound()))
                throw new BusinessException("历史轮次只读，不能执行");
            if ("PRINT".equals(record.getMajorCategory()))
                throw new BusinessException("工序计划已变化，请刷新后执行");
            if (!java.util.Set.of(SampleOrderStatusEnum.ENGINEERING.getValue(), SampleOrderStatusEnum.SAMPLE_READY.getValue())
                    .contains(current.getSampleStatus())) throw new BusinessException("当前样品状态不能执行工序");
            if (SampleProcessStatusEnum.PENDING.getValue().equals(status))
                throw new BusinessException("工序执行不可回退为待做");
            if (SampleProcessStatusEnum.COMPLETED.getValue().equals(record.getStatus())) {
                if (!SampleProcessStatusEnum.COMPLETED.getValue().equals(status)
                        || (dto.getProcessNote() != null && !sameSampleText(record.getProcessNote(), dto.getProcessNote()))
                        || (dto.getMaterials() != null && !sameSampleMaterials(record.getMaterials(), dto.getMaterials()))
                        || (dto.getDurationMinutes() != null && !java.util.Objects.equals(record.getDurationMinutes(), dto.getDurationMinutes())))
                    throw new BusinessException("已完成工序不可改写");
                if (dto.getActualDieBindingJson() != null) sampleDieBindings.execution(record.getDieBindingJson(), dto.getActualDieBindingJson(), samplePlanProductId(current), record.getExecutionSnapshot(), SecurityUtils.getUsername());
                return record;
            }
            if (dto.getActualPlateId() != null) throw new BusinessException("组装工序不能绑定实际印刷网版");
            if (record.getDieBindingJson() != null || dto.getActualDieBindingJson() != null || record.getExecutionSnapshot() != null)
                record.setExecutionSnapshot(sampleDieBindings.execution(record.getDieBindingJson(), dto.getActualDieBindingJson(),
                    samplePlanProductId(current), record.getExecutionSnapshot(), SecurityUtils.getUsername()));
        }

        if (SampleProcessStatusEnum.IN_PROGRESS.getValue().equals(status) && record.getStartTime() == null) {
            record.setStartTime(LocalDateTime.now());
        }
        if (SampleProcessStatusEnum.COMPLETED.getValue().equals(status)) {
            LocalDateTime endTime = LocalDateTime.now();
            record.setEndTime(endTime);
            if (dto.getDurationMinutes() != null) {
                record.setDurationMinutes(dto.getDurationMinutes());
            } else if (record.getStartTime() != null && record.getDurationMinutes() == null) {
                long mins = java.time.Duration.between(record.getStartTime(), endTime).toMinutes();
                record.setDurationMinutes((int) Math.max(1, mins));
            }
        }
        record.setStatus(status);
        if (dto.getProcessNote() != null) {
            record.setProcessNote(dto.getProcessNote());
        }
        if (dto.getMaterials() != null) {
            record.setMaterials(dto.getMaterials());
        }
        record.setOperator(SecurityUtils.getUsername());
        record.setRemark("工序状态推进");
        sampleProcessMapper.updateById(record);

        // 完成后同步当前工序：指向下一个待做工序
        if (SampleProcessStatusEnum.COMPLETED.getValue().equals(status)) {
            List<SalesSampleProcess> plan = sampleProcessMapper.selectByOrderAndRound(orderId, record.getRoundNo());
            syncCurrentProcess(orderId, plan);
        }
        return sampleProcessMapper.selectById(processId);
    }

    /**
     * 同步当前工序字段：优先进行中，其次第一个待做，全完成则最后一道
     */
    private void syncCurrentProcess(Long orderId, List<SalesSampleProcess> plan) {
        String current = null;
        if (plan != null && !plan.isEmpty()) {
            current = plan.stream()
                    .filter(p -> p.getStatus() != null && p.getStatus() == 1)
                    .min(java.util.Comparator.comparing(p -> p.getProcessOrder() != null ? p.getProcessOrder() : 0))
                    .map(SalesSampleProcess::getProcessName)
                    .orElseGet(() -> plan.stream()
                            .filter(p -> p.getStatus() == null || p.getStatus() == 0)
                            .min(java.util.Comparator.comparing(p -> p.getProcessOrder() != null ? p.getProcessOrder() : 0))
                            .map(SalesSampleProcess::getProcessName)
                            .orElseGet(() -> plan.stream()
                                    .max(java.util.Comparator.comparing(p -> p.getProcessOrder() != null ? p.getProcessOrder() : 0))
                                    .map(SalesSampleProcess::getProcessName)
                                    .orElse(null)));
        }
        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        update.setCurrentProcess(current);
        orderMapper.updateById(update);
    }

    /**
     * 打样汇总（DEV-454 增强）：总工时 + 材料成本估算（自动计算，不手填）
     */
    @Override
    @Transactional(readOnly = true)
    public java.util.Map<String, Object> getSampleSummary(Long orderId) {
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        java.util.List<SalesSampleProcess> processes = sampleProcessesWithLabels(sampleProcessMapper.selectByOrderId(orderId));

        // 总工时（各工序 durationMinutes 之和，分钟→小时）
        int totalMinutes = 0;
        java.util.Map<String, java.util.Map<String, Object>> materialAgg = new java.util.LinkedHashMap<>();
        for (SalesSampleProcess sp : processes) {
            if (sp.getDurationMinutes() != null) totalMinutes += sp.getDurationMinutes();
            if (sp.getMaterials() == null || sp.getMaterials().isEmpty()) continue;
            try {
                java.util.List<java.util.Map<String, Object>> mats =
                        new com.fasterxml.jackson.databind.ObjectMapper().readValue(sp.getMaterials(),
                                new com.fasterxml.jackson.core.type.TypeReference<java.util.List<java.util.Map<String, Object>>>() {});
                for (java.util.Map<String, Object> m : mats) {
                    String name = m.get("name") != null ? m.get("name").toString() : null;
                    if (name == null) continue;
                    String key = name + "|" + (m.get("spec") != null ? m.get("spec") : "");
                    java.util.Map<String, Object> agg = materialAgg.get(key);
                    if (agg == null) {
                        agg = new java.util.LinkedHashMap<>();
                        agg.put("name", name);
                        agg.put("spec", m.get("spec"));
                        agg.put("unit", m.get("unit") != null ? m.get("unit") : "PCS");
                        agg.put("qty", java.math.BigDecimal.ZERO);
                        // 匹配物料标准价
                        try {
                            com.jjx.inventory.domain.InventoryMaterial mat = inventoryMaterialMapper.selectOne(
                                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.inventory.domain.InventoryMaterial>()
                                            .eq(com.jjx.inventory.domain.InventoryMaterial::getMaterialName, name)
                                            .last("LIMIT 1"));
                            if (mat != null && mat.getStandardPrice() != null) {
                                agg.put("unitPrice", mat.getStandardPrice());
                            }
                        } catch (Exception me) { /* ignore */ }
                        materialAgg.put(key, agg);
                    }
                    if (m.get("qty") != null) {
                        try {
                            java.math.BigDecimal qty = (java.math.BigDecimal) agg.get("qty");
                            agg.put("qty", qty.add(new java.math.BigDecimal(m.get("qty").toString())));
                        } catch (Exception qe) { /* ignore */ }
                    }
                }
            } catch (Exception pe) {
                log.warn("解析工序材料失败: {}", pe.getMessage());
            }
        }

        // 材料成本估算
        java.math.BigDecimal materialCost = java.math.BigDecimal.ZERO;
        for (java.util.Map<String, Object> agg : materialAgg.values()) {
            if (agg.get("unitPrice") != null && agg.get("qty") != null) {
                try {
                    materialCost = materialCost.add(
                            ((java.math.BigDecimal) agg.get("qty")).multiply((java.math.BigDecimal) agg.get("unitPrice")));
                } catch (Exception e) { /* ignore */ }
            }
        }

        result.put("totalMinutes", totalMinutes);
        result.put("totalHours", java.math.BigDecimal.valueOf(totalMinutes).divide(java.math.BigDecimal.valueOf(60), 2, java.math.RoundingMode.HALF_UP));
        result.put("materialCount", materialAgg.size());
        result.put("materials", new java.util.ArrayList<>(materialAgg.values()));
        result.put("materialCost", materialCost.setScale(2, java.math.RoundingMode.HALF_UP));
        result.put("processCount", processes.size());
        return result;
    }

    /**
     * 查询独立打样BOM材料；工序材料已从工序JSON读取，排除其结构化同步行。
     */
    @Override
    @Transactional(readOnly = true)
    public List<SalesSampleBom> listSampleBom(Long orderId) {
        return sampleBomMapper.selectByOrderId(orderId).stream()
                .filter(row -> !isProcessMaterialBom(row)).collect(Collectors.toList());
    }

    /**
     * 保存打样BOM物料（覆盖当前轮次：先删后插，保持结构化一致）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<SalesSampleBom> saveSampleBom(Long orderId, Integer roundNo, List<SalesSampleBom> items) {
        SalesOrder current = lockCurrentSample(orderId);
        if (items == null) {
            throw new BusinessException("物料清单参数不能为空");
        }

        int round = roundNo != null ? roundNo : (current.getSampleRound() != null ? current.getSampleRound() : 1);
        if (round != (current.getSampleRound() == null ? 1 : current.getSampleRound()))
            throw new BusinessException("历史轮次只读，不能保存材料");
        if (!java.util.Set.of(SampleOrderStatusEnum.ENGINEERING.getValue(), SampleOrderStatusEnum.SAMPLE_READY.getValue(),
                SampleOrderStatusEnum.SAMPLE_SENT.getValue(), SampleOrderStatusEnum.CONFIRMED.getValue(), SampleOrderStatusEnum.TRANSFERRED.getValue())
                .contains(current.getSampleStatus())) throw new BusinessException("当前状态不可保存材料");
        List<SalesSampleBom> remaining = listSampleBom(orderId).stream()
                .filter(row -> java.util.Objects.equals(row.getRoundNo(), round) && !isProcessMaterialBom(row))
                .collect(Collectors.toCollection(ArrayList::new));

        String username = SecurityUtils.getUsername();
        for (SalesSampleBom item : items) {
            if (item.getMaterialName() == null || item.getMaterialName().isBlank()) {
                throw new BusinessException("物料名称必填");
            }
            if (item.getLayerName() == null) item.setLayerName("");
            java.math.BigDecimal[] quantities = SampleMaterialQuantity.normalize(item.getBaseQty(), item.getModuleQty(), item.getQuantity());
            item.setBaseQty(quantities[0]);
            item.setModuleQty(quantities[1]);
            item.setSplit(normalizeSampleSplit(item.getSplit()));
            item.setQuantity(quantities[2]);
            parseSampleProjects(item.getProjectIds());
            if (isProcessMaterialBom(item)) throw new BusinessException("工序材料请通过打样方案维护");
            if (item.getUnit() == null) item.setUnit("PCS");
            SalesSampleBom unchanged = remaining.stream().filter(row -> sampleBomValues(row).equals(sampleBomValues(item))).findFirst().orElse(null);
            if (unchanged != null) {
                item.setBomId(unchanged.getBomId());
                remaining.remove(unchanged);
                continue;
            }
            item.setBomId(null);
            item.setOrderId(orderId);
            item.setRoundNo(round);
            item.setCreateBy(username);
            if (item.getQuantity() == null) item.setQuantity(java.math.BigDecimal.ONE);
            if (item.getUnit() == null) item.setUnit("PCS");
            sampleBomMapper.insert(item);
        }
        for (SalesSampleBom removed : remaining) sampleBomMapper.deleteById(removed.getBomId());
        refreshSampleShortageAfterCommit(orderId);
        log.info("样品单[{}] 保存打样BOM {} 条 (round={})", orderId, items.size(), round);
        return listSampleBom(orderId);
    }

    // remark 前缀标记同步行；projectIds 继续只存标准工序ID，不能用它判断独立材料。
    private static final String PROCESS_MATERIAL_BOM = "sample-process-material:";

    private boolean isProcessMaterialBom(SalesSampleBom row) {
        return row.getRemark() != null && row.getRemark().startsWith(PROCESS_MATERIAL_BOM);
    }

    /** 工序JSON是编辑/打印镜像，领料与成本继续只读结构化BOM；同事务覆盖同步行。 */
    private void syncProcessMaterialBom(Long orderId, Integer round, List<SalesSampleProcess> plan) {
        for (SalesSampleBom old : sampleBomMapper.selectByOrderId(orderId)) {
            if (round.equals(old.getRoundNo()) && isProcessMaterialBom(old)) sampleBomMapper.deleteById(old.getBomId());
        }
        for (SalesSampleBom bom : deriveProcessMaterialBom(orderId,round,plan)) {
            bom.setCreateBy(SecurityUtils.getUsername());sampleBomMapper.insert(bom);
        }
        refreshSampleShortageAfterCommit(orderId);
    }

    private List<SalesSampleBom> deriveProcessMaterialBom(Long orderId,Integer round,List<SalesSampleProcess> plan) {
        var out=new ArrayList<SalesSampleBom>();
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (SalesSampleProcess process : plan) {
            if (process.getMaterials() == null || process.getMaterials().isBlank()) continue;
            try {
                var rows = mapper.readValue(process.getMaterials(), new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {});
                String ownerKey = mapper.readTree(process.getCustomProcessParams() == null ? "{}" : process.getCustomProcessParams())
                        .path("sampleUic").path("key").asText("");
                for (var row : rows) {
                    String materialOwner = java.util.Objects.toString(row.get("processItemKey"), "");
                    // 兼容历史同一卡片共享JSON，带稳定键的材料只落到所属子工序。
                    if (!materialOwner.isBlank() && !materialOwner.equals(ownerKey)) continue;
                    List<Long> projects = parseSampleProjects(row.get("projectIds"));
                    if (materialOwner.isBlank() && !projects.isEmpty() && !projects.contains(process.getStdProcessId())) continue;
                    String name = java.util.Objects.toString(row.get("name"), "");
                    if (name.isBlank()) continue;
                    String materialKey = row.get("materialId") != null ? "id:" + row.get("materialId")
                            : "name:" + name + "|" + java.util.Objects.toString(row.get("spec"), "");
                    if (!seen.add(process.getProcessId() + "|" + materialKey)) continue;
                    SalesSampleBom bom = new SalesSampleBom();
                    bom.setOrderId(orderId);
                    bom.setRoundNo(round);
                    bom.setLayerName(java.util.Objects.toString(row.get("layerName"), ""));
                    bom.setMaterialName(name);
                    bom.setSpecification((String) row.get("spec"));
                    bom.setMaterialId(row.get("materialId") == null ? null : Long.valueOf(row.get("materialId").toString()));
                    bom.setMaterialCode((String) row.get("materialCode"));
                    bom.setUnit(java.util.Objects.toString(row.get("unit"), "PCS"));
                    var quantities = SampleMaterialQuantity.normalize(sampleDecimal(row.get("baseQty")), sampleDecimal(row.get("moduleQty")), sampleDecimal(row.get("qty")));
                    bom.setBaseQty(quantities[0]);
                    bom.setModuleQty(quantities[1]);
                    bom.setQuantity(quantities[2]);
                    bom.setSplit(normalizeSampleSplit(row.get("split")));
                    bom.setProjectIds(mapper.writeValueAsString(process.getStdProcessId() == null ? List.of() : List.of(process.getStdProcessId())));
                    bom.setRemark(PROCESS_MATERIAL_BOM + process.getProcessId());
                    out.add(bom);
                }
            } catch (Exception e) {
                throw new BusinessException("工序材料同步打样BOM失败：" + e.getMessage());
            }
        }
        return out;
    }

    /** 只比较独立材料的业务值，原样保存时保留记录ID及录入信息。 */
    private List<Object> sampleBomValues(SalesSampleBom row) {
        return java.util.Arrays.asList(row.getLayerName(), row.getMaterialName(), row.getSpecification(),
                row.getMaterialId(), row.getMaterialCode(), parseSampleProjects(row.getProjectIds()),
                row.getBaseQty(), row.getModuleQty(), row.getQuantity() == null ? null : row.getQuantity().stripTrailingZeros(),
                row.getUnit(), row.getSplit(), row.getRemark());
    }

    private record SampleShortageRefresh(Long orderId,Runnable refresh)
            implements org.springframework.transaction.support.TransactionSynchronization {
        @Override public void afterCommit() { refresh.run(); }
    }

    private void refreshSampleShortageAfterCommit(Long orderId) {
        Runnable refresh = () -> {
            try {
                inventoryAlertService.checkSampleShortage(orderId);
            } catch (Exception e) {
                log.warn("样品单[{}]保存成功后刷新缺料预警失败", orderId, e);
            }
        };
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            if (org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations().stream()
                    .anyMatch(value -> value instanceof SampleShortageRefresh pending && java.util.Objects.equals(pending.orderId(),orderId))) return;
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new SampleShortageRefresh(orderId,refresh));
        } else {
            refresh.run();
        }
    }

    /**
     * 删除单条打样BOM
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteSampleBomItem(Long bomId) {
        var row = sampleBomMapper.selectById(bomId);
        if (row == null) return false;
        var current = lockCurrentSample(row.getOrderId());
        if (!java.util.Objects.equals(row.getRoundNo(), current.getSampleRound() == null ? 1 : current.getSampleRound()))
            throw new BusinessException("历史轮次只读，不能删除材料");
        if (isProcessMaterialBom(row)) throw new BusinessException("工序材料请通过打样方案维护");
        if (!java.util.Set.of(SampleOrderStatusEnum.ENGINEERING.getValue(), SampleOrderStatusEnum.SAMPLE_READY.getValue(),
                SampleOrderStatusEnum.SAMPLE_SENT.getValue(), SampleOrderStatusEnum.CONFIRMED.getValue(), SampleOrderStatusEnum.TRANSFERRED.getValue())
                .contains(current.getSampleStatus())) throw new BusinessException("当前状态不可删除材料");
        return sampleBomMapper.deleteById(bomId) > 0;
    }

    /** 已发料单的金额快照是领料成本来源；读查询不回写样品成本。 */
    @Override
    @Transactional(readOnly = true)
    public PickCostSummary getPickCostSummary(Long orderId, Integer roundNo) {
        if (sampleOrderMapper.selectByOrderId(orderId) == null) {
            throw new BusinessException("样品单不存在");
        }
        if (roundNo != null && roundNo < 1) throw new BusinessException("打样轮次必须大于零");
        var orders = sampleOutboundOrderMapper.selectList(
                new LambdaQueryWrapper<com.jjx.inventory.domain.InventoryOutboundOrder>()
                        .eq(com.jjx.inventory.domain.InventoryOutboundOrder::getSourceType, "sample")
                        .eq(com.jjx.inventory.domain.InventoryOutboundOrder::getSourceId, orderId)
                        .eq(com.jjx.inventory.domain.InventoryOutboundOrder::getOrderStatus,
                                InventoryOrderStatusEnum.COMPLETED.getValue())
                        .orderByAsc(com.jjx.inventory.domain.InventoryOutboundOrder::getOutboundId));
        List<PickCostDetail> details = new ArrayList<>();
        BigDecimal knownAmount = BigDecimal.ZERO;
        int missingCostCount = 0;
        int unknownRoundOrderCount = 0;
        for (var order : orders) {
            boolean unknownRound = false;
            for (var item : sampleOutboundItemMapper.selectByOutboundId(order.getOutboundId())) {
                // 明细轮次不受取消/驳回改写单头备注影响；历史无轮次单不猜轮次。
                String remark = item.getRemark() != null && item.getRemark().startsWith("[sampleRound=")
                        ? item.getRemark() : order.getRemark();
                boolean hasRound = remark != null && remark.matches("\\[sampleRound=\\d+].*");
                if (!hasRound) unknownRound = true;
                if (roundNo != null && (remark == null || !remark.startsWith("[sampleRound=" + roundNo + "]"))) continue;
                details.add(new PickCostDetail(order.getOutboundId(), order.getOutboundNo(), item.getMaterialId(),
                        item.getMaterialCode(), item.getMaterialName(), item.getQuantity(),
                        item.getUnitPrice(), item.getAmount(), item.getBatchNo()));
                if (item.getAmount() == null || item.getUnitPrice() == null) missingCostCount++;
                else knownAmount = knownAmount.add(item.getAmount());
            }
            if (unknownRound) unknownRoundOrderCount++;
        }
        return new PickCostSummary(missingCostCount == 0 ? knownAmount : null, knownAmount,
                missingCostCount, unknownRoundOrderCount, details);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PickCostSummary recalculatePickCost(Long orderId, Integer roundNo) {
        // 与领料建单共用订单行锁，重算及成本写入在同一事务完成。
        if (orderMapper.selectByIdForUpdate(orderId) == null) throw new BusinessException("样品单不存在");
        PickCostSummary summary = getPickCostSummary(orderId, roundNo);
        if (summary.items().isEmpty()) throw new BusinessException("暂无已发料领料明细，不能重算打样成本");
        if (summary.missingCostCount() > 0) throw new BusinessException("领料明细存在缺失成本，不能覆盖打样成本");
        if (roundNo != null && summary.unknownRoundOrderCount() > 0) {
            throw new BusinessException("历史领料单缺少轮次，请按全部轮次重算");
        }
        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        update.setSampleCost(summary.totalAmount());
        if (orderMapper.updateById(update) != 1) throw new BusinessException("打样成本更新失败");
        return summary;
    }

    /**
     * 录入打样成本/工时
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder recordSampleCost(Long orderId, java.math.BigDecimal cost, java.math.BigDecimal workHours) {
        SalesOrder current = orderMapper.selectById(orderId);
        if (current == null || current.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }

        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        if (cost != null) update.setSampleCost(cost);
        if (workHours != null) update.setSampleWorkHours(workHours);
        orderMapper.updateById(update);

        log.info("样品单[{}] 录入打样成本: {}, 工时: {}h", current.getOrderNo(), cost, workHours);
        return orderMapper.selectById(orderId);
    }

    /**
     * 查询打样轮次快照列表
     */
    @Override
    public List<com.jjx.sales.domain.entity.SalesSampleRound> listSampleRounds(Long orderId) {
        var rounds = sampleRoundMapper.selectByOrderId(orderId);
        for (var round : rounds) {
            round.setAttachmentRefs(attachmentEvidence.listSnapshot(round.getAttachmentRefIds(), "sample", orderId));
        }
        return rounds;
    }

    /**
     * 产品资料转移（DEV-505）：样品确认后，把打样成果建档为正式产品/BOM/工艺路线
     * 状态全部初始化（产品=待审核，BOM/路线=草稿），事件通知+派任务由工程完善后提交审核
     */
    @Override
        @Transactional(rollbackFor = Exception.class)
    public java.util.Map<String, Object> transferMaterials(Long orderId) {
        var round = requireConfirmedRound(orderId,null);
        var dto = new com.jjx.sales.dto.transfer.SampleTransferConfirmDTO();
        dto.setOrderId(orderId); dto.setRoundId(round.getRoundId()); dto.setConfirmedSchemeId(round.getRoundId());
        dto.setRequestId("legacy-transfer-"+orderId+"-"+round.getRoundId());
        return confirmTransfer(dto);
    }

    private com.jjx.sales.domain.entity.SalesSampleRound requireConfirmedRound(Long orderId,Long roundId) {
        var rounds = sampleRoundMapper.selectByOrderId(orderId).stream()
                .filter(row -> SampleRoundResultEnum.CONFIRMED.getValue().equals(row.getResult()))
                .filter(row -> roundId == null || roundId.equals(row.getRoundId())).toList();
        if (rounds.size()!=1) throw new BusinessException("请选择本单唯一明确的已确认归档方案，不能自动取最新轮次");
        var round=rounds.getFirst();
        if (!orderId.equals(round.getOrderId()) || round.getRoundId()==null) throw new BusinessException("归档方案身份无效");
        readRoundProcesses(round); readRoundMaterials(round);
        return round;
    }

    private List<SalesSampleProcess> readRoundProcesses(com.jjx.sales.domain.entity.SalesSampleRound round) {
        try {
            if (round.getProcessSnapshot()==null || !objectMapper.readTree(round.getProcessSnapshot()).isArray())
                throw new BusinessException("归档方案缺少工序快照");
            List<SalesSampleProcess> rows=objectMapper.readValue(round.getProcessSnapshot(),new com.fasterxml.jackson.core.type.TypeReference<>() {});
            java.util.Set<Long> ids=new java.util.HashSet<>();
            for (var row : rows) {
                if (row.getProcessId()==null || !ids.add(row.getProcessId()) || !java.util.Objects.equals(round.getOrderId(),row.getOrderId())
                        || !java.util.Objects.equals(round.getRoundNo(),row.getRoundNo())) throw new BusinessException("归档工序身份与轮次不一致");
            }
            if (rows.isEmpty()) throw new BusinessException("归档方案没有工序");
            rows.sort(java.util.Comparator.comparing((SalesSampleProcess row)->java.util.Objects.requireNonNullElse(row.getProcessOrder(),Integer.MAX_VALUE))
                    .thenComparing(SalesSampleProcess::getProcessId));
            return rows;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("归档工序快照损坏，请核实原轮次"); }
    }

    private List<Map<String,Object>> readRoundMaterials(com.jjx.sales.domain.entity.SalesSampleRound round) {
        try {
            if (round.getBomSnapshot()==null || !objectMapper.readTree(round.getBomSnapshot()).isArray())
                throw new BusinessException("归档方案缺少完整BOM快照，请核实原轮次");
            return objectMapper.readValue(round.getBomSnapshot(),new com.fasterxml.jackson.core.type.TypeReference<>() {});
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("归档BOM快照损坏，请核实原轮次"); }
    }

    private BigDecimal snapshotDecimal(Map<String,Object> row,String key) {
        Object value=row.get(key);
        try { return value==null ? null : new BigDecimal(value.toString()); }
        catch (NumberFormatException e) { throw new BusinessException("归档材料数量无效："+key); }
    }

    private List<com.jjx.sales.domain.vo.SampleTransferPreviewVO.SampleMaterialItem> previewRoundMaterials(
            com.jjx.sales.domain.entity.SalesSampleRound round,List<com.jjx.inventory.domain.InventoryMaterial> standards) {
        var out=new ArrayList<com.jjx.sales.domain.vo.SampleTransferPreviewVO.SampleMaterialItem>();
        int index=0;
        for (var source : readRoundMaterials(round)) {
            var row=new com.jjx.sales.domain.vo.SampleTransferPreviewVO.SampleMaterialItem();
            row.setRowKey("snapshot_"+round.getRoundId()+"_"+index++);
            if (source.get("sourceProcessId")!=null) row.setSourceProcessId(Long.valueOf(source.get("sourceProcessId").toString()));
            row.setSourceProcessName(source.get("process")==null ? null : source.get("process").toString());
            row.setName(source.get("name")==null ? null : source.get("name").toString());
            row.setSpec(source.get("spec")==null ? null : source.get("spec").toString());
            row.setUnit(source.get("unit")==null ? null : source.get("unit").toString());
            row.setQty(snapshotDecimal(source,"qty")); row.setModuleQty(snapshotDecimal(source,"moduleQty")); row.setBaseQty(snapshotDecimal(source,"baseQty"));
            row.setSplit(normalizeSampleSplit(source.get("split")));
            if (source.get("projectIds")!=null) row.setProjectIds(parseSampleProjects(objectMapper.valueToTree(source.get("projectIds")).toString()));
            Long materialId=source.get("materialId")==null ? null : Long.valueOf(source.get("materialId").toString());
            row.setMaterialId(materialId);
            var match=materialId==null ? matchStandardMaterial(row.getName(),standards) : inventoryMaterialMapper.selectById(materialId);
            row.setMatched(match!=null);
            if (match!=null) { row.setMatchedMaterialId(match.getMaterialId());row.setMatchedMaterialName(match.getMaterialName());row.setMatchedMaterialCode(match.getMaterialCode()); }
            out.add(row);
        }
        return out;
    }

    /**
     * 打样转标准-预览：读取打样数据（工序+物料JSON），自动匹配标准工序/物料
     * 匹配逻辑：取括号前内容（如“丝印（临时）” → “丝印”）模糊匹配，匹配不上返回 null
     */
    @Override
    @Transactional(readOnly = true)
    public com.jjx.sales.domain.vo.SampleTransferPreviewVO previewTransfer(Long orderId) {
        return previewTransfer(orderId,null);
    }

    @Override
    @Transactional(readOnly = true)
    public com.jjx.sales.domain.vo.SampleTransferPreviewVO previewTransfer(Long orderId,Long roundId) {
        SalesOrder sampleOrder = orderMapper.selectById(orderId);
        if (sampleOrder == null || sampleOrder.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }

        com.jjx.sales.domain.vo.SampleTransferPreviewVO vo = new com.jjx.sales.domain.vo.SampleTransferPreviewVO();
        vo.setOrderId(orderId);
        vo.setOrderNo(sampleOrder.getOrderNo());

        var selected = requireConfirmedRound(orderId,roundId);
        var processes = readRoundProcesses(selected);
        vo.setRoundId(selected.getRoundId()); vo.setConfirmedSchemeId(selected.getRoundId()); vo.setRoundNo(selected.getRoundNo());
        vo.setConfirmedSchemes(sampleRoundMapper.selectByOrderId(orderId).stream()
                .filter(value -> value.getRoundId()!=null && SampleRoundResultEnum.CONFIRMED.getValue().equals(value.getResult()))
                .map(value -> { java.util.Map<String,Object> choice=new LinkedHashMap<>(); choice.put("roundId",value.getRoundId());
                    choice.put("confirmedSchemeId",value.getRoundId()); choice.put("roundNo",value.getRoundNo()); return choice; }).toList());

        // ===== 标准库仅用于服务端名称兜底匹配，不再作为下拉选项返回 =====
        java.util.List<com.jjx.product.domain.entity.ProductStandardProcess> stdProcesses =
                standardProcessMapper.selectEnabledProcesses();
        java.util.List<com.jjx.inventory.domain.InventoryMaterial> stdMaterials =
                inventoryMaterialMapper.selectList(
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.inventory.domain.InventoryMaterial>()
                                .eq(com.jjx.inventory.domain.InventoryMaterial::getStatus, 1));

        // ===== 打样工序列表 + 匹配推荐 =====
        java.util.List<com.jjx.sales.domain.vo.SampleTransferPreviewVO.SampleProcessItem> processItems =
                new java.util.ArrayList<>();
        if (processes != null) {
            for (com.jjx.sales.domain.entity.SalesSampleProcess sp : processes) {
                com.jjx.sales.domain.vo.SampleTransferPreviewVO.SampleProcessItem item =
                        new com.jjx.sales.domain.vo.SampleTransferPreviewVO.SampleProcessItem();
                item.setProcessId(sp.getProcessId());
                item.setProcessName(sp.getProcessName());
                item.setProcessOrder(sp.getProcessOrder());
                item.setProcessCategory(sp.getProcessCategory());
                item.setProcessNote(sp.getProcessNote());
                item.setRemark(sp.getRemark());
                item.setCustomProcessParams(sp.getCustomProcessParams());
                item.setMajorCategory(sp.getMajorCategory());
                item.setArtworkVersionId(sp.getArtworkVersionId()); item.setFilmId(sp.getFilmId()); item.setFilmStyleJson(sp.getFilmStyleJson()); item.setDefaultPlateId(sp.getDefaultPlateId()); item.setPrintRequirements(sp.getPrintRequirements());
                item.setDurationMinutes(sp.getDurationMinutes());
                // 匹配推荐：优先用打样已关联的标准工序，其次按名称模糊匹配
                com.jjx.product.domain.entity.ProductStandardProcess match = null;
                if (sp.getStdProcessId() != null) {
                    match = standardProcessMapper.selectById(sp.getStdProcessId());
                }
                if (match == null) {
                    match = matchStandardProcess(sp.getProcessName(), stdProcesses);
                }
                if (match != null) {
                    item.setMatchedStdProcessId(match.getProcessId());
                    item.setMatchedStdProcessName(match.getProcessName());
                    item.setMatched(true);
                    // 下标：hasIndex 取匹配标准工序的 has_index；indexNumber 优先打样工序真实下标，无则回退顺序号
                    item.setHasIndex(match.getHasIndex() != null ? match.getHasIndex() : 0);
                    item.setHasWorkInstruction(match.getHasWorkInstruction() != null ? match.getHasWorkInstruction() : 0);
                    if (match.getHasIndex() != null && match.getHasIndex() == 1) {
                        item.setIndexNumber(sp.getIndexNumber() != null ? sp.getIndexNumber() : sp.getProcessOrder());
                    }
                } else {
                    item.setMatched(false);
                }
                processItems.add(item);
            }
        }
        vo.setSampleProcesses(processItems);

        var materialItems = previewRoundMaterials(selected,stdMaterials);
        vo.setSampleMaterials(materialItems);

        log.info("样品单[{}] 打样转标准预览：工序{}道 物料{}行", orderId, processItems.size(), materialItems.size());
        return vo;
    }

    /**
     * 样品转产兜底建档：产品明细缺档案时补建，必须同时写入并校验客户归属与名称（dev-20261218-013）。
     */
    private com.jjx.product.domain.entity.Product createTransferProduct(
            com.jjx.sales.domain.vo.SalesOrderProductVO prod, SalesOrder sampleOrder) {
        Long customerId = sampleOrder == null ? null : sampleOrder.getCustomerId();
        if (customerId == null) throw new BusinessException("样品单缺少客户，无法建立产品档案");
        String customerName = productService.requireCustomerName(customerId);
        if (org.apache.commons.lang3.StringUtils.isBlank(customerName)) {
            throw new BusinessException("客户档案缺少客户名称，无法建立产品档案：" + customerId);
        }
        com.jjx.product.domain.entity.Product np = new com.jjx.product.domain.entity.Product();
        np.setProductCode(prod.getProductCode());
        np.setProductName(prod.getProductName());
        np.setProductStatus(2); // 待审核
        np.setUnit(prod.getUnit());
        np.setCustomerId(customerId);
        np.setCustomerName(customerName.trim());
        np.setCreateBy(SecurityUtils.getUsername());
        productMapper.insert(np);
        return np;
    }

    /**
     * 打样转标准-确认转移：接收前端编辑后的标准数据（工序映射+物料映射）
     * 生成新版本BOM/Routing，旧版本失效，回填打样单和产品表
     * 复用版本化逻辑（版本递增、parent/source关联），数据来源为前端传入
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public java.util.Map<String, Object> confirmTransfer(com.jjx.sales.dto.transfer.SampleTransferConfirmDTO dto) {
        Long orderId = dto.getOrderId();
        if (dto.getRoundId()==null || !dto.getRoundId().equals(dto.getConfirmedSchemeId()))
            throw new BusinessException("转产必须明确选择已确认方案及轮次身份");
        if (dto.getRequestId()==null || dto.getRequestId().isBlank() || dto.getRequestId().length()>64)
            throw new BusinessException("资料转移须提供有效requestId");
        String requestHash;
        var requestReplay=sampleTransferMapper.selectOne(new LambdaQueryWrapper<SalesSampleTransfer>().eq(SalesSampleTransfer::getRequestId,dto.getRequestId()));
        if (requestReplay!=null && (!orderId.equals(requestReplay.getOrderId()) || !dto.getRoundId().equals(requestReplay.getSourceRoundId())))
            throw new BusinessException("requestId已用于其他转移");
        var replay=sampleTransferMapper.selectOne(new LambdaQueryWrapper<SalesSampleTransfer>()
                .eq(SalesSampleTransfer::getOrderId,orderId).eq(SalesSampleTransfer::getSourceRoundId,dto.getRoundId()));
        if (replay!=null) {
            return replayConfirmedTransfer(dto,replay);
        }
        SalesOrder sampleOrder = orderMapper.selectById(orderId);
        if (sampleOrder == null || sampleOrder.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }
        // 当前轮可继续试样；转移依据明确的历史已确认方案，不猜最新轮。
        Integer st = sampleOrder.getSampleStatus();
        if (st==null || !java.util.Set.of(SampleOrderStatusEnum.CONFIRMED.getValue(),SampleOrderStatusEnum.TRANSFERRED.getValue(),
                SampleOrderStatusEnum.ENGINEERING.getValue(),SampleOrderStatusEnum.SAMPLE_READY.getValue(),
                SampleOrderStatusEnum.SAMPLE_SENT.getValue(),SampleOrderStatusEnum.REJECTED.getValue()).contains(st)) {
            throw new BusinessException("当前状态不可转移已确认方案");
        }
        var selectedRound=requireConfirmedRound(orderId,dto.getRoundId());
        var canonical=buildRoundTransferMappings(orderId,selectedRound.getRoundId());
        java.util.List<com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.ProcessMapping> processMappings =
                dto.getProcessMappings();
        java.util.List<com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.MaterialMapping> materialMappings =
                dto.getMaterialMappings();
        boolean automaticMode = (processMappings == null || processMappings.isEmpty())
                && (materialMappings == null || materialMappings.isEmpty());
        if (automaticMode) {
            com.jjx.sales.dto.transfer.SampleTransferConfirmDTO automaticMappings =
                    canonical;
            processMappings = automaticMappings.getProcessMappings();
            materialMappings = automaticMappings.getMaterialMappings();
        } else if (processMappings == null || processMappings.isEmpty()) {
            throw new BusinessException("工序映射不能为空");
        } else {
            mergeConfirmedMappings(canonical,dto);
            processMappings=canonical.getProcessMappings(); materialMappings=canonical.getMaterialMappings();
        }
        var printingVersions=processMappings.stream().filter(pm->pm.getFilmId()==null).map(com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.ProcessMapping::getArtworkVersionId)
                .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
        // 必填校验：工序必须选择标准工序（2026-08-12 豁免：带自定义参数的印刷工序可不选，原样转入路线）
        for (com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.ProcessMapping pm : processMappings) {
            boolean hasCustomParams = pm.getCustomProcessParams() != null && !pm.getCustomProcessParams().isBlank();
            if (pm.getStdProcessId() == null && !hasCustomParams) {
                throw new BusinessException("存在未选择标准工序的工序：" + pm.getProcessName());
            }
        }

        java.util.Map<String, com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.MaterialProjectSelection> choices = new java.util.HashMap<>();
        if (dto.getMaterialProjects() != null) {
            for (var choice : dto.getMaterialProjects()) {
                if (choices.put(choice.getRowKey(), choice) != null) throw new BusinessException("材料项目确认重复");
            }
        }
        for (var mm : materialMappings) {
            var choice = choices.remove(mm.getRowKey());
            if (choice != null) { mm.setProcessId(choice.getProcessId()); mm.setIsCommon(choice.getIsCommon()); }
            mm.setIsCommon(mm.getProcessId() == null);
            if (mm.getProcessId() == null) {
                if (mm.getProjectIds() != null && mm.getProjectIds().size() > 1) throw new BusinessException("组合项目须选择其中一个工序：" + mm.getMaterialName());
                mm.setProcessId(null);
            } else {
                if (mm.getProjectIds() != null && !mm.getProjectIds().isEmpty() && !mm.getProjectIds().contains(mm.getProcessId())) throw new BusinessException("所选项目不在材料项目范围内");
                if (replay==null) {
                    var project = standardProcessMapper.selectById(mm.getProcessId());
                    if (project == null || !Integer.valueOf(1).equals(project.getIsEnabled())) throw new BusinessException("所选项目不存在或已停用");
                }
            }
            var quantities = SampleMaterialQuantity.normalize(mm.getBaseQty(), mm.getModuleQty(), mm.getQty());
            mm.setBaseQty(quantities[0]); mm.setModuleQty(quantities[1]); mm.setQty(quantities[2]);
            mm.setSplit(normalizeSampleSplit(mm.getSplit()));
        }
        if (!choices.isEmpty()) throw new BusinessException("材料已变化，请刷新资料转移预览后重新确认");
        try {
            requestHash=com.jjx.common.utils.Sha256Utils.ofText(objectMapper.writeValueAsString(List.of(processMappings,materialMappings)));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("转移请求无效"); }
        if(!printingVersions.isEmpty())throw new BusinessException("旧印刷绑定不能转产，请在打样印刷行选择菲林档案与样式");
        SalesOrder lockedSample=lockCurrentSample(orderId);
        if (SampleOrderStatusEnum.CLOSED.getValue().equals(lockedSample.getSampleStatus())
                || SampleOrderStatusEnum.CANCELLED.getValue().equals(lockedSample.getSampleStatus()))
            throw new BusinessException("样品单已结束，不能新建转移");
        sampleOrder=lockedSample;
        var concurrentReplay=sampleTransferMapper.lockByRound(orderId,selectedRound.getRoundId());
        if (concurrentReplay!=null) return replayConfirmedTransfer(dto,concurrentReplay);
        for (var pm:processMappings) if ("PRINT".equals(pm.getMajorCategory())) {
            if(pm.getFilmId()!=null) {
                var snapshot=filmBindings.frozen(pm.getFilmId(),pm.getFilmStyleJson());pm.setArtworkVersionId(null);
                pm.setPrintRequirements(filmBindings.requirements(snapshot,pm.getPrintRequirements()));
                screenService.validateRequirements(pm.getPrintRequirements());
                if(pm.getDefaultPlateId()!=null)screenService.requireUsableFilmPlate(pm.getDefaultPlateId(),snapshot.toString(),pm.getPrintRequirements());
                continue;
            }
            throw new BusinessException("正式转产的印刷工序必须在打样行绑定菲林档案与样式");
        }

        String transferNo = redisSequenceService.generateBusinessNumberByType(
                "material_transfer", "TF", "yyMMdd", 3);
        String transferredVersion = null;
        java.util.List<String> details = new java.util.ArrayList<>();
        String productAction = "NONE", bomAction = "NONE", routingAction = "NONE";
        Long builtProductId = null, builtBomId = null, builtRoutingId = null;
        List<Map<String,Long>> sourceMappings = new ArrayList<>();

        // 产品明细：样品单若无明细则从报价单补复制（数据断链兜底）
        java.util.List<com.jjx.sales.domain.vo.SalesOrderProductVO> prodList =
                orderProductService.getListByOrderId(orderId);
        if (prodList == null || prodList.isEmpty()) {
            SalesQuotation sourceQuotation = findSourceQuotation(sampleOrder);
            if (sourceQuotation != null) {
                copyQuotationItemsToOrder(sourceQuotation.getQuotationId(), orderId);
                updateTotalQuantityByItems(orderId);
                prodList = orderProductService.getListByOrderId(orderId);
            }
        }

        if (prodList==null || prodList.isEmpty()) {
            if (dto.getTargetProductId()==null) throw new BusinessException("归档方案缺少产品明细，请明确目标产品");
            prodList=List.of(new com.jjx.sales.domain.vo.SalesOrderProductVO());
        }
        if (dto.getTargetProductId()!=null) {
            if (prodList.size()!=1) throw new BusinessException("多产品打样不能用单一目标产品覆盖");
            productCustomerValidator.validateBelongsToCustomer(dto.getTargetProductId(),sampleOrder.getCustomerId());
            var target=productMapper.selectById(dto.getTargetProductId());
            if (target==null) throw new BusinessException("目标产品不存在");
            prodList.getFirst().setProductId(target.getProductId());
            prodList.getFirst().setProductCode(target.getProductCode());prodList.getFirst().setProductName(target.getProductName());
        }
        if (prodList != null) {
            for (com.jjx.sales.domain.vo.SalesOrderProductVO prod : prodList) {
                Long pid = prod.getProductId();

                // ===== ① 产品建档：无则建草稿（待审核），有则核对 =====
                com.jjx.product.domain.entity.Product product = pid != null ? productMapper.selectById(pid) : null;
                if (product == null) {
                    com.jjx.product.domain.entity.Product np = createTransferProduct(prod, sampleOrder);
                    pid = np.getProductId();
                    productAction = "CREATE";
                    details.add("产品[" + prod.getProductCode() + "]新建建档(待审核)");
                    try {
                        com.jjx.sales.domain.entity.SalesOrderProduct op = new com.jjx.sales.domain.entity.SalesOrderProduct();
                        op.setId(prod.getId());
                        op.setProductId(pid);
                        orderProductMapper.updateById(op);
                    } catch (Exception e) {
                        log.warn("样品单明细回写productId失败: {}", e.getMessage());
                    }
                } else {
                    productAction = "UPDATE";
                    details.add("产品[" + prod.getProductCode() + "]已存在，档案核对");
                }
                if (builtProductId == null) builtProductId = pid;
                if (pid == null) continue;
                // ===== ② BOM 建档：版本化，明细来自前端物料映射 =====
                com.jjx.engineering.domain.entity.EngineeringBom existBom = bomService.getOne(
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBom>()
                                .eq(com.jjx.engineering.domain.entity.EngineeringBom::getProductId, pid)
                                .eq(com.jjx.engineering.domain.entity.EngineeringBom::getIsCurrent, true)
                                .last("LIMIT 1"));
                java.util.List<String> bomVersions = bomService.list(
                                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBom>()
                                        .eq(com.jjx.engineering.domain.entity.EngineeringBom::getProductId, pid))
                        .stream()
                        .map(b -> b.getVersion() != null ? b.getVersion() : b.getBomVersion())
                        .collect(java.util.stream.Collectors.toList());
                String newBomVersion = computeNextVersion(bomVersions);
                boolean hasMaterials = materialMappings != null && !materialMappings.isEmpty();
                if (hasMaterials) {
                    // 旧版本失效
                    if (existBom != null) {
                        existBom.setIsCurrent(false);
                        bomService.updateById(existBom);
                    }
                    com.jjx.engineering.domain.entity.EngineeringBom newBom = new com.jjx.engineering.domain.entity.EngineeringBom();
                    newBom.setBomCode("BOM-" + prod.getProductCode() + "-SAMPLE");
                    newBom.setBomName(prod.getProductName() + "（打样传承BOM）");
                    newBom.setProductId(pid);
                    newBom.setBomVersion(newBomVersion);
                    newBom.setVersion(newBomVersion);
                    newBom.setBomType("manufacturing");
                    newBom.setIsCurrent(true);
                    newBom.setSourceSampleId(orderId);
                    newBom.setParentBomId(existBom != null ? existBom.getBomId() : null);
                    newBom.setApproveStatus(1); // 草稿
                    newBom.setRemark("由样品单[" + sampleOrder.getOrderNo() + "]打样转标准确认生成V" + newBomVersion + "，请工程确认后批准");
                    newBom.setCreateBy(SecurityUtils.getUsername());
                    bomService.save(newBom);

                    // 明细：物料映射每行一个物料
                    int itemOrder = 1;
                    for (com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.MaterialMapping mm : materialMappings) {
                        if (mm.getMaterialId() == null) continue;
                        com.jjx.engineering.domain.entity.EngineeringBomItem item = new com.jjx.engineering.domain.entity.EngineeringBomItem();
                        item.setBomId(newBom.getBomId());
                        item.setMaterialId(mm.getMaterialId());
                        com.jjx.inventory.domain.InventoryMaterial mat = inventoryMaterialMapper.selectById(mm.getMaterialId());
                        item.setMaterialCode(mat != null ? mat.getMaterialCode() : null);
                        item.setMaterialName(mm.getMaterialName() != null ? mm.getMaterialName()
                                : (mat != null ? mat.getMaterialName() : null));
                        item.setSpecification(mm.getSpec() != null ? mm.getSpec()
                                : (mat != null ? mat.getSpecification() : null));
                        item.setUnit(mm.getUnit() != null ? mm.getUnit() : (mat != null ? mat.getUnit() : "PCS"));
                        item.setQuantity(mm.getQty() != null ? mm.getQty() : java.math.BigDecimal.ONE);
                        item.setLayer(mm.getSourceProcessName());
                        item.setProcessId(mm.getProcessId());
                        item.setProcessName(mm.getProcessId() == null ? null : standardProcessMapper.selectById(mm.getProcessId()).getProcessName());
                        item.setIsCommon(Boolean.TRUE.equals(mm.getIsCommon()));
                        item.setBaseQty(mm.getBaseQty()); item.setModuleQty(mm.getModuleQty());
                        item.setSplit(mm.getSplit());
                        item.setItemOrder(itemOrder++);
                        bomItemMapper.insert(item);
                    }
                    builtBomId = newBom.getBomId();
                    bomAction = "CREATE";
                    details.add("BOM[" + newBom.getBomCode() + "]生成草稿(" + materialMappings.size() + "条明细)");
                    if (pid != null) {
                        com.jjx.product.domain.entity.Product bomVerUpdate = new com.jjx.product.domain.entity.Product();
                        bomVerUpdate.setProductId(pid);
                        bomVerUpdate.setCurrentBomVersion(newBomVersion);
                        bomVerUpdate.setCurrentBomId(newBom.getBomId());
                        productMapper.updateById(bomVerUpdate);
                    }
                    transferredVersion = newBomVersion;
                } else {
                    bomAction = "SKIP_NO_PROCESS";
                    details.add("产品[" + prod.getProductCode() + "]无物料映射，未生成BOM");
                }

                // ===== ③ Routing 建档：版本化，明细来自前端工序映射 =====
                com.jjx.engineering.domain.entity.EngineeringRouting existRouting = routingService.getOne(
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringRouting>()
                                .eq(com.jjx.engineering.domain.entity.EngineeringRouting::getProductId, pid)
                                .eq(com.jjx.engineering.domain.entity.EngineeringRouting::getIsCurrent, 1)
                                .last("LIMIT 1"));
                java.util.List<String> routingVersions = routingService.list(
                                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringRouting>()
                                        .eq(com.jjx.engineering.domain.entity.EngineeringRouting::getProductId, pid))
                        .stream()
                        .map(r -> r.getVersion() != null ? r.getVersion() : r.getRoutingVersion())
                        .collect(java.util.stream.Collectors.toList());
                String newRoutingVersion = computeNextVersion(routingVersions);
                if (processMappings != null && !processMappings.isEmpty()) {
                    // 新版保持草稿；由P08批准/设现行流程替换旧现行路线。
                    com.jjx.engineering.domain.entity.EngineeringRouting newRouting = new com.jjx.engineering.domain.entity.EngineeringRouting();
                    newRouting.setRoutingCode("RTE-" + prod.getProductCode() + "-SAMPLE");
                    newRouting.setRoutingName(prod.getProductName() + "（打样传承工艺路线）");
                    newRouting.setProductId(pid);
                    newRouting.setProductCode(prod.getProductCode());
                    newRouting.setProductName(prod.getProductName());
                    newRouting.setRoutingVersion(newRoutingVersion);
                    newRouting.setVersion(newRoutingVersion);
                    newRouting.setIsCurrent(0);
                    newRouting.setSourceSampleId(orderId);
                    newRouting.setParentRoutingId(existRouting != null ? existRouting.getRoutingId() : null);
                    newRouting.setApproveStatus(com.jjx.common.enums.ApproveStatusEnum.DRAFT.getValue());
                    newRouting.setCreateBy(SecurityUtils.getUsername());

                    int stepOrder = 1;
                    java.math.BigDecimal totalLabor = java.math.BigDecimal.ZERO;
                    java.math.BigDecimal totalMachine = java.math.BigDecimal.ZERO;
                    // 组合工序：前端临时负数 groupId → 真实 groupId（同组合共享）
                    java.util.Map<Long, Long> tempToRealGroupId = new java.util.HashMap<>();
                    // 组合顺序号（2026-08-11：修复转移后编辑页组合排序）
                    java.util.Map<Long, Integer> tempGroupSeqMap = new java.util.HashMap<>();
                        // 2026-09-05 父子结构：收集行，循环后统一按组合分组插父+子（替换逐行 insertItem）
                        java.util.List<RoutingRowData> routingRows = new java.util.ArrayList<>();
                    for (com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.ProcessMapping pm : processMappings) {
                        // 2026-08-12：印刷工序（无标准工序但有自定义参数）也写入路线，参数原样保留
                        boolean hasCustomParams = pm.getCustomProcessParams() != null && !pm.getCustomProcessParams().isBlank();
                        if (pm.getStdProcessId() == null && !hasCustomParams) continue;
                        com.jjx.product.domain.entity.ProductStandardProcess std = pm.getStdProcessId() != null
                                ? standardProcessMapper.selectById(pm.getStdProcessId()) : null;
                        Long stdProcessId = std != null ? std.getProcessId() : pm.getStdProcessId();
                        String category = pm.getProcessCategory() != null && !pm.getProcessCategory().isEmpty()
                                ? pm.getProcessCategory()
                                : (std != null && std.getProcessCategory() != null ? std.getProcessCategory() : "OTHER");
                        java.math.BigDecimal laborHours = pm.getDurationMinutes() != null
                                ? java.math.BigDecimal.valueOf(pm.getDurationMinutes()).divide(java.math.BigDecimal.valueOf(60), 2, java.math.RoundingMode.HALF_UP)
                                : (std != null && std.getStandardLaborHours() != null ? std.getStandardLaborHours() : java.math.BigDecimal.ZERO);
                        java.math.BigDecimal machineHours = std != null && std.getStandardMachineHours() != null
                                ? std.getStandardMachineHours() : laborHours;
                        totalLabor = totalLabor.add(laborHours);
                        totalMachine = totalMachine.add(machineHours);
                        // 组合工序：同一组合共享真实 groupId
                        Long groupId = null;
                        String groupName = null;
                        Integer groupOrder = null;
                        if (pm.getGroupId() != null) {
                            groupId = tempToRealGroupId.computeIfAbsent(pm.getGroupId(), k -> generateGroupId());
                            groupName = pm.getGroupName() != null ? pm.getGroupName()
                                    : processCategoryToGroupName(category);
                            groupOrder = tempGroupSeqMap.computeIfAbsent(pm.getGroupId(), k -> tempGroupSeqMap.size() + 1);
                        }
                        routingRows.add(new RoutingRowData(
                                stdProcessId,
                                // 2026-08-12：大类透传（印刷工序=PRINT，其余组装）
                                pm.getMajorCategory(),
                                pm.getProcessName(),
                                laborHours,
                                machineHours,
                                // 2026-08-12：透传印刷自定义参数（色号/油墨/网框）到工艺路线
                                hasCustomParams ? pm.getCustomProcessParams() : null,
                                null,
                                pm.getProcessNote(),
                                pm.getRemark(),
                                category,
                                groupId,
                                groupName,
                                groupOrder,
                                pm.getIndexNumber())); // DEV-777：对照版下标透传到工艺路线
                        var binding=routingRows.getLast();
                        binding.sampleProcessId=pm.getSampleProcessId();
                        binding.filmId=pm.getFilmId();binding.filmStyleJson=pm.getFilmStyleJson();binding.artworkVersionId=pm.getArtworkVersionId();binding.defaultPlateId=pm.getDefaultPlateId();binding.printRequirements=pm.getPrintRequirements();
                    }
                    newRouting.setRoutingId(createTransferredRouting(newRouting,routingRows,sourceMappings));
                    int processCnt = (int)routingRows.stream().map(row->row.groupId==null ? row : row.groupId).distinct().count();
                    builtRoutingId = newRouting.getRoutingId();
                    routingAction = "CREATE";
                    details.add("工艺路线[" + newRouting.getRoutingCode() + "]生成草稿(" + processCnt + "道工序)");
                    transferredVersion = newRoutingVersion;
                } else {
                    routingAction = "SKIP_NO_PROCESS";
                    details.add("产品[" + prod.getProductCode() + "]无工序映射，未生成工艺路线");
                }
            }
        }

        // 写转移记录
        com.jjx.sales.domain.entity.SalesSampleTransfer transfer = new com.jjx.sales.domain.entity.SalesSampleTransfer();
        transfer.setOrderId(orderId);
        transfer.setSourceRoundId(selectedRound.getRoundId()); transfer.setRequestId(dto.getRequestId()); transfer.setRequestHash(requestHash);
        transfer.setOrderNo(sampleOrder.getOrderNo());
        transfer.setTransferNo(transferNo);
        transfer.setProductId(builtProductId);
        transfer.setBomId(builtBomId);
        transfer.setRoutingId(builtRoutingId);
        transfer.setProductAction(productAction);
        transfer.setBomAction(bomAction);
        transfer.setRoutingAction(routingAction);
        transfer.setStatus("SUCCESS");
        var frozen=new com.jjx.sales.dto.transfer.SampleTransferConfirmDTO();
        frozen.setOrderId(orderId);frozen.setRoundId(selectedRound.getRoundId());frozen.setConfirmedSchemeId(selectedRound.getRoundId());
        frozen.setProcessMappings(processMappings);frozen.setMaterialMappings(materialMappings);
        var audit=new LinkedHashMap<String,Object>();audit.put("messages",details);audit.put("canonical",frozen);audit.put("sourceMappings",sourceMappings);audit.put("version",transferredVersion);
        try { transfer.setDetail(objectMapper.writeValueAsString(audit)); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("无法保存转移结果快照"); }
        transfer.setCreateBy(SecurityUtils.getUsername());
        sampleTransferMapper.insert(transfer);

        // 版本化回填：打样单记录最近转移版本号 + 时间
        if (transferredVersion != null) {
            com.jjx.sales.domain.entity.SalesOrder formalUpdate = new com.jjx.sales.domain.entity.SalesOrder();
            formalUpdate.setOrderId(orderId);
            formalUpdate.setFormalVersion(transferredVersion);
            formalUpdate.setLastTransferTime(java.time.LocalDateTime.now());
            orderMapper.updateById(formalUpdate);
        }

        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("transferNo", transferNo);
        result.put("transferId", transfer.getTransferId());
        result.put("productAction", productAction);
        result.put("bomAction", bomAction);
        result.put("routingAction", routingAction);
        result.put("productId", builtProductId);
        result.put("bomId", builtBomId);
        result.put("routingId", builtRoutingId);
        result.put("version", transferredVersion);
        result.put("roundId",selectedRound.getRoundId());result.put("confirmedSchemeId",selectedRound.getRoundId());
        result.put("sourceMappings",sourceMappings);
        result.put("detail", details);
        log.info("样品单[{}] 打样转标准确认完成[{}] 产品={} BOM={} 路线={} 版本={}",
                sampleOrder.getOrderNo(), transferNo, productAction, bomAction, routingAction, transferredVersion);
        return result;
    }

    private Map<String,Object> replayConfirmedTransfer(com.jjx.sales.dto.transfer.SampleTransferConfirmDTO requested,SalesSampleTransfer transfer) {
        if (requested.getTargetProductId()!=null && !requested.getTargetProductId().equals(transfer.getProductId()))
            throw new BusinessException("该确认方案已经转移到其他目标产品");
        try {
            var audit=objectMapper.readTree(transfer.getDetail());
            if (!audit.hasNonNull("canonical")) throw new BusinessException("转移记录缺少冻结映射，不能猜测重放");
            var frozen=objectMapper.treeToValue(audit.get("canonical"),com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.class);
            if (!java.util.Objects.equals(frozen.getOrderId(),transfer.getOrderId()) || !java.util.Objects.equals(frozen.getRoundId(),transfer.getSourceRoundId()))
                throw new BusinessException("冻结转移身份不一致");
            boolean explicit=requested.getProcessMappings()!=null && !requested.getProcessMappings().isEmpty();
            if (explicit) mergeConfirmedMappings(frozen,requested);
            else if (requested.getMaterialMappings()!=null && !requested.getMaterialMappings().isEmpty()) throw new BusinessException("工序映射不能为空");
            var choices=new java.util.HashMap<String,com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.MaterialProjectSelection>();
            if (requested.getMaterialProjects()!=null) for (var choice:requested.getMaterialProjects())
                if (choices.put(choice.getRowKey(),choice)!=null) throw new BusinessException("材料项目确认重复");
            for (var row:frozen.getMaterialMappings()) {
                var choice=choices.remove(row.getRowKey());
                if (choice!=null) row.setProcessId(choice.getProcessId());
                row.setIsCommon(row.getProcessId()==null);
                var quantity=SampleMaterialQuantity.normalize(row.getBaseQty(),row.getModuleQty(),row.getQty());
                row.setBaseQty(quantity[0]);row.setModuleQty(quantity[1]);row.setQty(quantity[2]);row.setSplit(normalizeSampleSplit(row.getSplit()));
            }
            if (!choices.isEmpty()) throw new BusinessException("材料不属于原转移记录");
            var hash=com.jjx.common.utils.Sha256Utils.ofText(objectMapper.writeValueAsString(List.of(frozen.getProcessMappings(),frozen.getMaterialMappings())));
            if (!java.util.Objects.equals(hash,transfer.getRequestHash())) throw new BusinessException("该确认方案已经转移，请勿改写重放载荷");
            return sampleTransferReplay(transfer);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("转移快照损坏，不能猜测重放"); }
    }

    private Map<String,Object> sampleTransferReplay(SalesSampleTransfer transfer) {
        var result=new LinkedHashMap<String,Object>();
        result.put("transferId",transfer.getTransferId());result.put("transferNo",transfer.getTransferNo());
        result.put("productId",transfer.getProductId());result.put("bomId",transfer.getBomId());result.put("routingId",transfer.getRoutingId());
        result.put("productAction",transfer.getProductAction());result.put("bomAction",transfer.getBomAction());result.put("routingAction",transfer.getRoutingAction());
        result.put("roundId",transfer.getSourceRoundId());result.put("confirmedSchemeId",transfer.getSourceRoundId());
        try {
            var audit=objectMapper.readTree(transfer.getDetail());
            if (audit.has("sourceMappings"))
                result.put("sourceMappings",objectMapper.convertValue(audit.get("sourceMappings"),
                        new com.fasterxml.jackson.core.type.TypeReference<List<Map<String,Long>>>() {}));
            result.put("detail",objectMapper.convertValue(audit.path("messages"),new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {}));
            result.put("version",audit.path("version").isNull() ? null : audit.path("version").asText());
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("转移结果快照损坏"); }
        return result;
    }

    /** 客户端只能补标准库映射，不能改写已确认方案的成员、版本、参数或数量。 */
    private void mergeConfirmedMappings(com.jjx.sales.dto.transfer.SampleTransferConfirmDTO canonical,
            com.jjx.sales.dto.transfer.SampleTransferConfirmDTO requested) {
        var processMap=new java.util.HashMap<Long,com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.ProcessMapping>();
        for (var row:requested.getProcessMappings()) {
            if (row.getSampleProcessId()==null || processMap.put(row.getSampleProcessId(),row)!=null)
                throw new BusinessException("工序映射必须来自所选归档方案且不能重复");
        }
        if (processMap.size()!=canonical.getProcessMappings().size()) throw new BusinessException("归档方案工序成员不完整");
        for (var source:canonical.getProcessMappings()) {
            var input=processMap.remove(source.getSampleProcessId());
            if (input==null) throw new BusinessException("工序不属于所选已确认方案");
            if ((input.getFilmId()!=null && !input.getFilmId().equals(source.getFilmId()))
                    || (input.getFilmStyleJson()!=null && !sameSampleJson(input.getFilmStyleJson(),source.getFilmStyleJson()))
                    || (input.getArtworkVersionId()!=null && !input.getArtworkVersionId().equals(source.getArtworkVersionId()))
                    || (input.getDefaultPlateId()!=null && !input.getDefaultPlateId().equals(source.getDefaultPlateId()))
                    || (input.getPrintRequirements()!=null && !sameSampleJson(input.getPrintRequirements(),source.getPrintRequirements())))
                throw new BusinessException("不能在转产时修改已确认印刷版本和要求");
            if (source.getStdProcessId()==null) source.setStdProcessId(input.getStdProcessId());
            else if (input.getStdProcessId()!=null && !input.getStdProcessId().equals(source.getStdProcessId()))
                throw new BusinessException("不能改写已确认工序的标准作业身份");
        }
        var materials=new java.util.HashMap<String,com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.MaterialMapping>();
        if (requested.getMaterialMappings()!=null) for (var row:requested.getMaterialMappings()) {
            if (materials.put(row.getRowKey(),row)!=null) throw new BusinessException("材料映射重复");
        }
        if (materials.size()!=canonical.getMaterialMappings().size()) throw new BusinessException("归档方案材料成员不完整");
        for (var source:canonical.getMaterialMappings()) {
            var input=materials.remove(source.getRowKey());
            if (input==null) throw new BusinessException("材料不属于所选已确认方案");
            if (source.getMaterialId()==null) source.setMaterialId(input.getMaterialId());
            else if (input.getMaterialId()!=null && !source.getMaterialId().equals(input.getMaterialId()))
                throw new BusinessException("不能改写已确认材料身份");
            var sourceQty=SampleMaterialQuantity.normalize(source.getBaseQty(),source.getModuleQty(),source.getQty());
            var inputQty=SampleMaterialQuantity.normalize(input.getBaseQty()==null ? source.getBaseQty() : input.getBaseQty(),
                    input.getModuleQty()==null ? source.getModuleQty() : input.getModuleQty(),input.getQty()==null ? source.getQty() : input.getQty());
            if (sourceQty[0].compareTo(inputQty[0])!=0 || sourceQty[1].compareTo(inputQty[1])!=0 || sourceQty[2].compareTo(inputQty[2])!=0
                    || (input.getSplit()!=null && !java.util.Objects.equals(normalizeSampleSplit(input.getSplit()),normalizeSampleSplit(source.getSplit())))
                    || (input.getUnit()!=null && !java.util.Objects.equals(input.getUnit(),source.getUnit())))
                throw new BusinessException("不能在转产时修改已确认材料数量、单位或跳距");
            source.setProcessId(input.getProcessId());source.setIsCommon(input.getIsCommon());
        }
    }

    /**
     * 直接转移模式：从明确已确认的归档方案构建映射。
     * 全部匹配校验在建档/版本化之前完成，避免部分落库。
     */
    private com.jjx.sales.dto.transfer.SampleTransferConfirmDTO buildAutomaticTransferMappings(Long orderId) {
        return buildRoundTransferMappings(orderId,null);
    }

    private com.jjx.sales.dto.transfer.SampleTransferConfirmDTO buildRoundTransferMappings(Long orderId,Long roundId) {
        var preview=previewTransfer(orderId,roundId);
        var result=new com.jjx.sales.dto.transfer.SampleTransferConfirmDTO();
        result.setOrderId(orderId); result.setRoundId(preview.getRoundId()); result.setConfirmedSchemeId(preview.getConfirmedSchemeId());
        var processes=new ArrayList<com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.ProcessMapping>();
        for (var source : preview.getSampleProcesses()) {
            var row=new com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.ProcessMapping();
            row.setSampleProcessId(source.getProcessId()); row.setMajorCategory(source.getMajorCategory());
            row.setStdProcessId(source.getMatchedStdProcessId()); row.setProcessName(source.getProcessName()); row.setProcessOrder(source.getProcessOrder());
            if (source.getProcessOrder()!=null) row.setGroupId(source.getProcessOrder().longValue());
            row.setProcessCategory(source.getProcessCategory()); row.setProcessNote(source.getProcessNote()); row.setRemark(source.getRemark());
            row.setCustomProcessParams(source.getCustomProcessParams()); row.setDurationMinutes(source.getDurationMinutes()); row.setIndexNumber(source.getIndexNumber());
            row.setArtworkVersionId(source.getArtworkVersionId()); row.setFilmId(source.getFilmId()); row.setFilmStyleJson(source.getFilmStyleJson()); row.setDefaultPlateId(source.getDefaultPlateId()); row.setPrintRequirements(source.getPrintRequirements());
            processes.add(row);
        }
        var materials=new ArrayList<com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.MaterialMapping>();
        for (var source : preview.getSampleMaterials()) {
            var row=new com.jjx.sales.dto.transfer.SampleTransferConfirmDTO.MaterialMapping();
            row.setRowKey(source.getRowKey()); row.setSourceProcessId(source.getSourceProcessId()); row.setSourceProcessName(source.getSourceProcessName());
            row.setMaterialId(source.getMatchedMaterialId()); row.setMaterialName(source.getName()); row.setSpec(source.getSpec()); row.setUnit(source.getUnit());
            row.setQty(source.getQty()); row.setBaseQty(source.getBaseQty()); row.setModuleQty(source.getModuleQty()); row.setProjectIds(source.getProjectIds()); row.setSplit(source.getSplit());
            if (source.getProjectIds()!=null && source.getProjectIds().size()==1) row.setProcessId(source.getProjectIds().getFirst());
            materials.add(row);
        }
        result.setProcessMappings(processes); result.setMaterialMappings(materials);
        return result;
    }

    /**
     * 样品转量产-资料转移提醒（DEV-1228，2026-09-03 改走事件配置）
     * 转量产就绪检查处置栏：不再直接转移，改为发布任务提醒工程执行资料转移（建档产品/BOM/工艺路线）
     * 任务+通知统一走事件 sample.transfer.remind（sys_event_config id=159，both，收件角色 17/18），
     * 本方法只做防重复 + 幂等返回（duplicated=true 时 @Event condition 拦掉不再发布）
     */
    @Override
    @Event(value = "sample.transfer.remind", bizId = "#orderId", bizType = "'sample'",
            params = {"bizNo = #result.orderNo", "orderNo = #result.orderNo"},
            condition = "!#result.duplicated")
    @Transactional(rollbackFor = Exception.class)
    public java.util.Map<String, Object> remindTransfer(Long orderId) {
        SalesOrder sampleOrder = orderMapper.selectById(orderId);
        if (sampleOrder == null || sampleOrder.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        // 防重复：同一单未完成的提醒任务只发一次（status=10 已完成允许再次提醒）
        Long existCount = sysTaskMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.system.domain.entity.SysTask>()
                        // 2026-09-21：兼容历史 office 值（新值统一为 biz）
                        .in(com.jjx.system.domain.entity.SysTask::getKanbanModule, "biz", "office")
                        .eq(com.jjx.system.domain.entity.SysTask::getSourceEvent, "sample.transfer.remind")
                        .eq(com.jjx.system.domain.entity.SysTask::getBizType, "sample")
                        .eq(com.jjx.system.domain.entity.SysTask::getBizId, orderId)
                        .ne(com.jjx.system.domain.entity.SysTask::getStatus, 10));
        if (existCount != null && existCount > 0) {
            result.put("reminded", true);
            result.put("duplicated", true);
            result.put("message", "该样品单已提醒过工程处理资料转移，请勿重复提醒");
            return result; // duplicated=true → @Event condition 拦掉，不再发任务/通知
        }
        result.put("reminded", true);
        result.put("duplicated", false);
        result.put("orderNo", sampleOrder.getOrderNo());
        return result;
    }

    /**
     * 取括号前内容（“丝印（临时）” → “丝印”），用于模糊匹配
     */
    private String stripBracketSuffix(String name) {
        if (name == null) return null;
        String s = name.trim();
        int idx = s.indexOf('（');
        int idx2 = s.indexOf('(');
        int cut = -1;
        if (idx >= 0 && idx2 >= 0) cut = Math.min(idx, idx2);
        else if (idx >= 0) cut = idx;
        else if (idx2 >= 0) cut = idx2;
        return cut >= 0 ? s.substring(0, cut).trim() : s;
    }

    /**
     * 打样工序名 → 标准工序库模糊匹配（优先精确，其次括号前内容包含）
     */
    private com.jjx.product.domain.entity.ProductStandardProcess matchStandardProcess(String name,
            java.util.List<com.jjx.product.domain.entity.ProductStandardProcess> stdProcesses) {
        if (name == null || stdProcesses == null || stdProcesses.isEmpty()) return null;
        String base = stripBracketSuffix(name);
        if (base.isEmpty()) return null;
        // 1. 精确匹配
        for (com.jjx.product.domain.entity.ProductStandardProcess p : stdProcesses) {
            if (base.equals(p.getProcessName())) return p;
        }
        // 2. 包含匹配（标准工序名包含基础名）
        for (com.jjx.product.domain.entity.ProductStandardProcess p : stdProcesses) {
            if (p.getProcessName() != null && p.getProcessName().contains(base)) return p;
        }
        return null;
    }

    /**
     * 打样物料名 → 标准物料库模糊匹配（优先精确，其次括号前内容包含）
     */
    private com.jjx.inventory.domain.InventoryMaterial matchStandardMaterial(String name,
            java.util.List<com.jjx.inventory.domain.InventoryMaterial> stdMaterials) {
        if (name == null || stdMaterials == null || stdMaterials.isEmpty()) return null;
        String base = stripBracketSuffix(name);
        if (base.isEmpty()) return null;
        // 1. 精确匹配
        for (com.jjx.inventory.domain.InventoryMaterial m : stdMaterials) {
            if (base.equals(m.getMaterialName())) return m;
        }
        // 2. 包含匹配（标准物料名包含基础名）
        for (com.jjx.inventory.domain.InventoryMaterial m : stdMaterials) {
            if (m.getMaterialName() != null && m.getMaterialName().contains(base)) return m;
        }
        return null;
    }

    /**
     * 计算下一个版本号（V1.0 → V2.0）：取现有版本号整数部分最大值+1
     * 兼容 V1 / V1.0 / v2.0 格式
     */
    private String computeNextVersion(java.util.List<String> existingVersions) {
        // 2026-08-10 DEV-765：统一走公共工具类
        return com.jjx.common.utils.VersionUtils.next(existingVersions);
    }

    /**
     * 生成组合工序ID（时间戳+随机数，避免冲突，与工程路线保存逻辑一致）
     */
    private Long generateGroupId() {
        return System.currentTimeMillis() * 1000 + (long) (Math.random() * 1000);
    }

    /**
     * 打样工序卡片结构 → 组合名称（PANEL→面板组等），NULL/空返回 null
     */
    private String processCategoryToGroupName(String category) {
        if (category == null || category.isEmpty()) return null;
        switch (category) {
            case "PANEL": return "面板组";
            case "UP_LINE": return "上线组";
            case "DOWN_LINE": return "下线组";
            case "OTHER": return "其他组";
            default: return category;
        }
    }

    @Override
    public com.jjx.sales.domain.vo.SampleConvertCheckVO checkConvertReady(Long orderId) {
        return buildConvertCheck(orderId);
    }

    /**
     * 转量产就绪检查：产品/BOM/工艺路线/菲林/资料转移（check 接口与 convert 共用）
     */
    private com.jjx.sales.domain.vo.SampleConvertCheckVO buildConvertCheck(Long orderId) {
        com.jjx.sales.domain.vo.SampleConvertCheckVO vo = new com.jjx.sales.domain.vo.SampleConvertCheckVO();
        SalesOrder sampleOrder = orderMapper.selectById(orderId);
        vo.setOrderId(orderId);
        vo.setOrderNo(sampleOrder != null ? sampleOrder.getOrderNo() : null);
        java.util.List<com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem> items = new java.util.ArrayList<>();

        boolean returnToSource = sampleOrder != null && SOURCE_SALES_ORDER.equals(sampleOrder.getSourceType());
        vo.setReturnToSourceOrder(returnToSource);
        if (returnToSource) {
            vo.setSourceOrderNo(sampleOrder.getSourceNo());
            vo.setProductCode(sampleOrder.getSampleProductCode());
            vo.setProductName(sampleOrder.getSampleProductName());
            var sourceItem = new com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem();
            sourceItem.setCode("source-order"); sourceItem.setName("原销售订单"); sourceItem.setLevel("required");
            try {
                var source = resolveReturnSource(sampleOrder, false);
                vo.setSourceOrderId(source.order().getOrderId());
                vo.setSourceOrderProductId(source.product().getId());
                sourceItem.setPass(true); sourceItem.setStatus("ready");
                sourceItem.setMessage("关联回原订单 " + source.order().getOrderNo() + "，保留原订单数量、价格及状态");
            } catch (BusinessException e) {
                sourceItem.setPass(false); sourceItem.setStatus("missing"); sourceItem.setMessage(e.getMessage());
            }
            items.add(sourceItem);
            var confirmation = new com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem();
            confirmation.setCode("customer-confirmation"); confirmation.setName("客户确认"); confirmation.setLevel("required");
            confirmation.setPass(SampleOrderStatusEnum.CONFIRMED.getValue().equals(sampleOrder.getSampleStatus())
                    && sampleOrder.getConvertedOrderId() == null);
            confirmation.setMessage(confirmation.getPass() ? "客户已确认，可关联原订单" : "样品未确认或已关联，请刷新");
            items.add(confirmation);
            vo.setItems(items);
            vo.setAllPass(items.stream().allMatch(i -> Boolean.TRUE.equals(i.getPass())));
            return vo;
        }

        java.util.List<com.jjx.sales.domain.vo.SalesOrderProductVO> prodList =
                orderProductService.getListByOrderId(orderId);
        // 去重产品集合
        java.util.LinkedHashSet<Long> productIds = new java.util.LinkedHashSet<>();
        java.util.Map<Long, String> prodCodeMap = new java.util.HashMap<>();

        // ===== ① 产品：建档 + 已发布 =====
        boolean productPass = true;
        if (prodList == null || prodList.isEmpty()) {
            productPass = false;
        } else {
            for (com.jjx.sales.domain.vo.SalesOrderProductVO prod : prodList) {
                Long pid = prod.getProductId();
                if (pid == null) {
                    productPass = false;
                    continue;
                }
                com.jjx.product.domain.entity.Product product = productMapper.selectById(pid);
                if (product == null) {
                    productPass = false;
                    continue;
                }
                productIds.add(pid);
                prodCodeMap.putIfAbsent(pid, product.getProductCode());
                if (product.getProductStatus() == null || product.getProductStatus() != 6) {
                    productPass = false;
                }
            }
        }
        com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem productItem = new com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem();
        productItem.setCode("product");
        productItem.setName("产品建档");
        productItem.setLevel("required");
        productItem.setPass(productPass);
        if (productPass) {
            productItem.setStatus("ready");
            productItem.setMessage("明细产品已建档并发布");
        } else {
            productItem.setStatus("missing");
            productItem.setAction("list-product");
            // 找出第一个未建档/未发布产品
            com.jjx.sales.domain.vo.SalesOrderProductVO bad = null;
            if (prodList != null) {
                for (com.jjx.sales.domain.vo.SalesOrderProductVO prod : prodList) {
                    if (prod.getProductId() == null) {
                        bad = prod;
                        break;
                    }
                    com.jjx.product.domain.entity.Product p = productMapper.selectById(prod.getProductId());
                    if (p == null || p.getProductStatus() == null || p.getProductStatus() != 6) {
                        bad = prod;
                        break;
                    }
                }
            }
            if (bad != null && bad.getProductId() == null) {
                productItem.setMessage("明细产品[" + (bad.getProductCode() != null ? bad.getProductCode() : "未编码") + "]未建档，请先资料转移建档或在产品列表新建");
                productItem.setAction("list-product");
            } else if (bad != null) {
                productItem.setMessage("产品[" + bad.getProductCode() + "]未发布（状态:" + (productMapper.selectById(bad.getProductId()) != null ? productMapper.selectById(bad.getProductId()).getProductStatus() : "?") + "），请到产品编辑页发布");
                productItem.setAction("edit-product");
                productItem.setProductId(bad.getProductId());
            } else {
                productItem.setMessage("请先完善样品单明细产品");
            }
        }
        items.add(productItem);

        // ===== ② BOM：每个产品有已批准BOM =====
        boolean bomPass = true;
        String bomMsg = "产品已有已批准BOM";
        Long bomBadPid = null;
        if (productIds.isEmpty()) {
            bomPass = false;
            bomMsg = "产品未建档，无法校验BOM";
        } else {
            for (Long pid : productIds) {
                com.jjx.engineering.domain.entity.EngineeringBom bom = bomService.getOne(
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBom>()
                                .eq(com.jjx.engineering.domain.entity.EngineeringBom::getProductId, pid)
                                .eq(com.jjx.engineering.domain.entity.EngineeringBom::getIsCurrent, true)
                                .last("LIMIT 1"));
                if (bom == null || bom.getApproveStatus() == null || bom.getApproveStatus() != 3) {
                    bomPass = false;
                    bomBadPid = pid;
                    bomMsg = "产品[" + prodCodeMap.getOrDefault(pid, String.valueOf(pid)) + "]无已批准BOM（请资料转移建档后走工程审核批准）";
                    break;
                }
            }
        }
        com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem bomItem = new com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem();
        bomItem.setCode("bom");
        bomItem.setName("BOM");
        bomItem.setLevel("required");
        bomItem.setPass(bomPass);
        bomItem.setStatus(bomPass ? "ready" : "missing");
        bomItem.setMessage(bomMsg);
        if (!bomPass) {
            bomItem.setAction("transfer");
            bomItem.setProductId(bomBadPid);
        }
        items.add(bomItem);

        // ===== ③ 工艺路线：每个产品有已批准路线 =====
        boolean routingPass = true;
        String routingMsg = "产品已有已批准工艺路线";
        Long routingBadPid = null;
        if (productIds.isEmpty()) {
            routingPass = false;
            routingMsg = "产品未建档，无法校验工艺路线";
        } else {
            for (Long pid : productIds) {
                com.jjx.engineering.domain.entity.EngineeringRouting routing = routingService.getOne(
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringRouting>()
                                .eq(com.jjx.engineering.domain.entity.EngineeringRouting::getProductId, pid)
                                .eq(com.jjx.engineering.domain.entity.EngineeringRouting::getIsCurrent, true)
                                .last("LIMIT 1"));
                if (routing == null || routing.getApproveStatus() == null || routing.getApproveStatus() != 3) {
                    routingPass = false;
                    routingBadPid = pid;
                    routingMsg = "产品[" + prodCodeMap.getOrDefault(pid, String.valueOf(pid)) + "]无已批准工艺路线（请资料转移建档后走工程审核批准）";
                    break;
                }
            }
        }
        com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem routingItem = new com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem();
        routingItem.setCode("routing");
        routingItem.setName("工艺路线");
        routingItem.setLevel("required");
        routingItem.setPass(routingPass);
        routingItem.setStatus(routingPass ? "ready" : "missing");
        routingItem.setMessage(routingMsg);
        if (!routingPass) {
            routingItem.setAction("transfer");
            routingItem.setProductId(routingBadPid);
        }
        items.add(routingItem);

        // ===== ④ 菲林：建议项 =====
        boolean filmPass = true;
        String filmMsg = "产品已有菲林档案";
        if (productIds.isEmpty()) {
            filmPass = false;
            filmMsg = "产品未建档，无法校验菲林";
        } else {
            for (Long pid : productIds) {
                Long cnt = engineeringFilmMapper.selectCount(
                        new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringFilm>()
                                .eq(com.jjx.engineering.domain.entity.EngineeringFilm::getProductId, pid));
                if (cnt == null || cnt == 0) {
                    filmPass = false;
                    filmMsg = "产品[" + prodCodeMap.getOrDefault(pid, String.valueOf(pid))
                            + "]无菲林档案（可在「工程管理→菲林管理」建档，或先做资料转移由打样菲林图自动生成草稿；不阻塞转量产）";
                    break;
                }
            }
        }
        com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem filmItem = new com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem();
        filmItem.setCode("film");
        filmItem.setName("菲林");
        filmItem.setLevel("suggest");
        filmItem.setPass(filmPass);
        filmItem.setStatus(filmPass ? "ready" : "missing");
        filmItem.setMessage(filmMsg);
        items.add(filmItem);

        // ===== ⑤ 资料转移记录（辅助信息） =====
        com.jjx.sales.domain.entity.SalesSampleTransfer transferRec = sampleTransferMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesSampleTransfer>()
                        .eq(com.jjx.sales.domain.entity.SalesSampleTransfer::getOrderId, orderId)
                        .orderByDesc(com.jjx.sales.domain.entity.SalesSampleTransfer::getTransferId)
                        .last("LIMIT 1"));
        com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem transferItem = new com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem();
        transferItem.setCode("transfer");
        transferItem.setName("资料转移");
        transferItem.setLevel("info");
        transferItem.setPass(transferRec != null);
        transferItem.setStatus(transferRec != null ? "done" : "none");
        transferItem.setMessage(transferRec != null
                ? "已生成转移单 " + transferRec.getTransferNo() + "（" + transferRec.getProductAction() + "/" + transferRec.getBomAction() + "/" + transferRec.getRoutingAction() + "）"
                : "未执行资料转移（建档产品/BOM/路线的快捷方式）");
        if (transferRec == null) {
            transferItem.setAction("transfer");
        }
        items.add(transferItem);

        vo.setItems(items);
        vo.setAllPass(items.stream()
                .filter(i -> "required".equals(i.getLevel()))
                .allMatch(com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem::getPass));
        return vo;
    }

    /** 锁主单和样品扩展行后再读取，所有转换入口共用，重试不重复落库/发事件。 */
    private SalesOrder lockConfirmedSample(Long orderId) {
        SalesOrder main = orderMapper.selectByIdForUpdate(orderId);
        if (main == null || !SalesOrderTypeEnum.SAMPLE.getCode().equals(main.getOrderType())) {
            throw new BusinessException("样品单不存在");
        }
        SalesSampleOrder profile = sampleOrderMapper.selectOne(Wrappers.<SalesSampleOrder>lambdaQuery()
                .eq(SalesSampleOrder::getOrderId, orderId).eq(SalesSampleOrder::getDeleted, 0).last("FOR UPDATE"));
        if (profile == null) throw new BusinessException("样品单不存在");
        if (!SampleOrderStatusEnum.CONFIRMED.getValue().equals(profile.getSampleStatus())
                || profile.getConvertedOrderId() != null) {
            throw new BusinessException("样品单已处理或状态已变化，请刷新后查看关联订单");
        }
        main.setSourceType(profile.getSourceType());
        main.setSourceNo(profile.getSourceNo());
        main.setSampleStatus(profile.getSampleStatus());
        main.setSampleProductId(profile.getProductId());
        main.setSampleProductCode(profile.getProductCode());
        main.setSampleProductName(profile.getProductName());
        main.setEngineeringNote(profile.getEngineeringNote());
        main.setCurrentProcess(profile.getCurrentProcess());
        return main;
    }

    private record SourceOrderProduct(SalesOrder order, com.jjx.sales.domain.entity.SalesOrderProduct product) {}

    /** 只用服务端来源及产品身份，不采信转换请求里的客户/产品/原订单。 */
    private SourceOrderProduct resolveReturnSource(SalesOrder sample, boolean lock) {
        if (!org.springframework.util.StringUtils.hasText(sample.getSourceNo())) {
            throw new BusinessException("来源销售订单不存在，请核查来源单号");
        }
        var query = Wrappers.<SalesOrder>lambdaQuery().eq(SalesOrder::getOrderNo, sample.getSourceNo())
                .eq(SalesOrder::getDeleted, 0);
        if (lock) query.last("FOR UPDATE");
        var sources = orderMapper.selectList(query);
        if (sources.size() != 1 || !SalesOrderTypeEnum.STANDARD.getCode().equals(sources.getFirst().getOrderType())) {
            throw new BusinessException("来源销售订单不存在或不唯一");
        }
        SalesOrder source = sources.getFirst();
        if (sample.getCustomerId() == null || !sample.getCustomerId().equals(source.getCustomerId())) {
            throw new BusinessException("来源销售订单与样品单客户不一致");
        }
        var productQuery = Wrappers.<com.jjx.sales.domain.entity.SalesOrderProduct>lambdaQuery()
                .eq(com.jjx.sales.domain.entity.SalesOrderProduct::getOrderId, source.getOrderId());
        if (lock) productQuery.last("FOR UPDATE");
        var matches = orderProductMapper.selectList(productQuery).stream().filter(row ->
                sample.getSampleProductId() != null ? sample.getSampleProductId().equals(row.getProductId())
                        : org.springframework.util.StringUtils.hasText(sample.getSampleProductCode())
                            && sample.getSampleProductCode().equals(row.getProductCode())).toList();
        if (matches.size() != 1) throw new BusinessException("原订单中的打样产品已移除或不唯一，请核查原订单产品");
        return new SourceOrderProduct(source, matches.getFirst());
    }

    private SalesOrder returnSampleToSource(SalesOrder sample) {
        SourceOrderProduct source = resolveReturnSource(sample, true);
        if (!SampleOrderStatusEnum.CONFIRMED.getValue().equals(sample.getSampleStatus())
                || sample.getConvertedOrderId() != null)
            throw new BusinessException("样品单未确认或已关联，请刷新后重试");
        SalesOrder update = new SalesOrder();
        update.setOrderId(sample.getOrderId());
        update.setSampleStatus(SampleOrderStatusEnum.TRANSFERRED.getValue());
        update.setConvertedOrderId(source.order().getOrderId());
        update.setConvertOrderTime(new Date());
        if (orderMapper.updateById(update) < 1) throw new BusinessException("关联原订单失败，请刷新后重试");
        return source.order();
    }

    @Override
    @Event(value = "sample.converted", bizId = "#orderId", bizType = "'sample'")
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder convertToProduction(Long orderId) {
        return convertToProduction(orderId, null);
    }

    @Override
    @Event(value = "sample.converted", bizId = "#orderId", bizType = "'sample'")
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder convertToProduction(Long orderId,
                                          java.util.List<com.jjx.sales.domain.dto.SampleConvertItemDTO> items) {
        return convertToProduction(orderId, items, null);
    }

    @Override
    @Event(value = "sample.converted", bizId = "#orderId", bizType = "'sample'")
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder convertToProduction(Long orderId,
                                          java.util.List<com.jjx.sales.domain.dto.SampleConvertItemDTO> items,
                                          com.jjx.sales.domain.dto.SampleConvertExtrasDTO extras) {
        SalesOrder sampleOrder = lockConfirmedSample(orderId);
        if (SOURCE_SALES_ORDER.equals(sampleOrder.getSourceType())) return returnSampleToSource(sampleOrder);

        safeTransition(orderId,
                SampleOrderStatusEnum.CONFIRMED,
                SampleOrderStatusEnum.TRANSFERRED,
                "转量产");

        // ========== 转量产：标准化（可选 items）→ 就绪校验 → 流转生成 ==========
        java.util.List<com.jjx.sales.domain.vo.SalesOrderProductVO> prodList =
                orderProductService.getListByOrderId(sampleOrder.getOrderId());
        if (prodList != null) {
            // ① 标准化：前端传了 items 则按明细ID替换产品，并以产品档案信息覆盖明细（编码/名称/规格/单位）
            if (items != null && !items.isEmpty()) {
                java.util.Map<Long, Long> itemMap = new java.util.HashMap<>();
                for (com.jjx.sales.domain.dto.SampleConvertItemDTO it : items) {
                    if (it.getOrderProductId() != null) {
                        itemMap.put(it.getOrderProductId(), it.getProductId());
                    }
                }
                for (com.jjx.sales.domain.vo.SalesOrderProductVO prod : prodList) {
                    Long newPid = itemMap.get(prod.getId());
                    if (newPid != null) {
                        com.jjx.product.domain.entity.Product product = productMapper.selectById(newPid);
                        if (product == null) {
                            throw new BusinessException("产品[" + newPid + "]不存在");
                        }
                        com.jjx.sales.domain.entity.SalesOrderProduct op = new com.jjx.sales.domain.entity.SalesOrderProduct();
                        op.setId(prod.getId());
                        op.setProductId(newPid);
                        op.setProductCode(product.getProductCode());
                        op.setProductName(product.getProductName());
                        if (product.getSpecJson() != null) {
                            op.setSpecification(product.getSpecJson());
                        }
                        if (product.getUnit() != null) {
                            op.setUnit(product.getUnit());
                        }
                        orderProductMapper.updateById(op);
                        // 刷新当前 VO 供后续校验
                        prod.setProductId(newPid);
                        prod.setProductCode(product.getProductCode());
                        prod.setProductName(product.getProductName());
                    }
                }
            }
        }

        // ② 就绪校验（产品/BOM/工艺路线/菲林，必需项强制）
        com.jjx.sales.domain.vo.SampleConvertCheckVO check = buildConvertCheck(orderId);
        if (!java.lang.Boolean.TRUE.equals(check.getAllPass())) {
            String miss = check.getItems().stream()
                    .filter(i -> "required".equals(i.getLevel()) && !java.lang.Boolean.TRUE.equals(i.getPass()))
                    .map(com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem::getName)
                    .collect(java.util.stream.Collectors.joining("、"));
            throw new BusinessException("转量产资料未就绪：" + miss + "。请先补全（可在转量产就绪检查中查看明细）");
        }

        // 生成标准订单
        String standardOrderNo = redisSequenceService.generateBusinessNumberByType("sales_order", "SO", "yyMMdd", 3);

        SalesOrder standardOrder = new SalesOrder();
        standardOrder.setOrderNo(standardOrderNo);
        SalesQuotation sourceQuotation = findSourceQuotation(sampleOrder);
        standardOrder.setQuotationId(sourceQuotation == null ? null : sourceQuotation.getQuotationId());
        standardOrder.setCustomerId(sampleOrder.getCustomerId());
        standardOrder.setCustomerName(sampleOrder.getCustomerName());
        standardOrder.setCustomerShortName(sampleOrder.getCustomerShortName());
        standardOrder.setContactPerson(sampleOrder.getContactPerson());
        standardOrder.setContactPhone(sampleOrder.getContactPhone());
        if (extras != null) {
            standardOrder.setPaymentTerms(extras.getPaymentTerms());
            standardOrder.setDeliveryTerms(extras.getDeliveryTerms());
            standardOrder.setDeliveryAddress(extras.getDeliveryAddress());
            if (extras.getContactPerson() != null && !extras.getContactPerson().isEmpty()) {
                standardOrder.setContactPerson(extras.getContactPerson());
            }
            if (extras.getContactPhone() != null && !extras.getContactPhone().isEmpty()) {
                standardOrder.setContactPhone(extras.getContactPhone());
            }
        }
        standardOrder.setOrderDate(new Date());
        standardOrder.setDeliveryDate(sampleOrder.getDeliveryDate());
        standardOrder.setOrderType(SalesOrderTypeEnum.STANDARD.getCode());
        standardOrder.setOrderStatus(1); // DRAFT
        standardOrder.setCurrency(sampleOrder.getCurrency());
        standardOrder.setExchangeRate(sampleOrder.getExchangeRate());
        standardOrder.setSalesManagerId(sampleOrder.getSalesManagerId());
        standardOrder.setSalesManagerName(sampleOrder.getSalesManagerName());
        // DEV-806：total_quantity 按样品单明细求和（不依赖样品单 total_quantity 字段，兼容存量脏数据）
        int sumQty = 0;
        java.util.List<com.jjx.sales.domain.vo.SalesOrderProductVO> sampleItems =
                orderProductService.getListByOrderId(sampleOrder.getOrderId());
        if (sampleItems != null) {
            for (com.jjx.sales.domain.vo.SalesOrderProductVO it : sampleItems) {
                sumQty += it.getQuantity() != null ? it.getQuantity() : 0;
            }
        }
        standardOrder.setTotalQuantity(sumQty);
        standardOrder.setTotalAmount(sampleOrder.getTotalAmount());
        standardOrder.setFinalAmount(sampleOrder.getFinalAmount());
        // 打样汇总自动计算（总工时+材料成本），替代手填 sampleCost/sampleWorkHours
        java.util.Map<String, Object> summary = getSampleSummary(orderId);
        java.math.BigDecimal totalHours = summary.get("totalHours") instanceof java.math.BigDecimal
                ? (java.math.BigDecimal) summary.get("totalHours") : java.math.BigDecimal.ZERO;
        java.math.BigDecimal materialCost = summary.get("materialCost") instanceof java.math.BigDecimal
                ? (java.math.BigDecimal) summary.get("materialCost") : java.math.BigDecimal.ZERO;
        standardOrder.setRemark("由样品单[" + sampleOrder.getOrderNo() + "]转量产生成"
                + (sampleOrder.getEngineeringNote() != null && !sampleOrder.getEngineeringNote().isEmpty()
                    ? "\n【工艺参数传承】" + sampleOrder.getEngineeringNote() : "")
                + (sampleOrder.getCurrentProcess() != null && !sampleOrder.getCurrentProcess().isEmpty()
                    ? "\n【最后工序】" + sampleOrder.getCurrentProcess() : "")
                + (materialCost.compareTo(java.math.BigDecimal.ZERO) > 0
                    ? "\n【材料成本】" + materialCost + "元" : "")
                + (totalHours.compareTo(java.math.BigDecimal.ZERO) > 0
                    ? "\n【打样工时】" + totalHours + "小时" : ""));

        // 继承样品单链路 traceId（转量产生成的订单可查看完整流水/链路追踪）
        standardOrder.setTraceId(sampleOrder.getTraceId());

        orderMapper.insert(standardOrder);

        // 订单首条操作日志（带 traceId，供销售订单“查看流水”链路追踪）
        try {
            SysOperLog operLog = new SysOperLog();
            operLog.setModule("订单管理");
            operLog.setBusinessType(2); // 修改/转换
            operLog.setOperUrl("/sales/sample-order/convert-to-production/" + orderId);
            operLog.setBizType("order");
            operLog.setBizId(String.valueOf(standardOrder.getOrderId()));
            operLog.setTraceId(sampleOrder.getTraceId());
            operLog.setBizStatus(InventoryOrderStatusEnum.DRAFT.getLabel()); // 订单草稿
            operLog.setStatus(1);
            operLog.setOperParam("{\"orderNo\":\"" + standardOrder.getOrderNo()
                    + "\",\"sourceSample\":\"" + sampleOrder.getOrderNo() + "\"}");
            operLog.setCreateTime(LocalDateTime.now());
            try {
                operLog.setUserId(SecurityUtils.getUserId());
                operLog.setUsername(SecurityUtils.getUsername());
                operLog.setRealName(SecurityUtils.getRealName());
            } catch (Exception ignored) {
            }
            logSaveService.saveOperLog(operLog);
        } catch (Exception e) {
            log.warn("记录订单转量产操作日志失败: {}", e.getMessage());
        }

        // 复制产品明细
        copyOrderProducts(sampleOrder.getOrderId(), standardOrder.getOrderId());

        // 更新报价单的 convertedOrderId（如果有报价单关联）
        if (sourceQuotation != null) {
            try {
                SalesQuotation quotation = sourceQuotation;
                if (quotation != null) {
                    quotation.setConvertedOrderId(standardOrder.getOrderId());
                    quotation.setConvertTime(java.time.LocalDateTime.now());
                    quotationMapper.updateById(quotation);
                }
            } catch (Exception e) {
                log.warn("更新报价单转换信息失败: {}", e.getMessage());
            }
        }

        // 回写样品单的 convertedOrderId
        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        update.setConvertedOrderId(standardOrder.getOrderId());
        update.setConvertOrderTime(new Date());
        orderMapper.updateById(update);

        log.info("样品单[{}] 转量产成功，生成标准订单[{}] (orderId={})",
                sampleOrder.getOrderNo(), standardOrderNo, standardOrder.getOrderId());
        return orderMapper.selectById(orderId);
    }

    /**
     * 样品转量产（2026-09-07 复用标准订单新增：以样品单为底稿预填，数量/单价由操作员确认后创建）
     */
    @Override
    @Event(value = "sample.converted", bizId = "#orderId", bizType = "'sample'")
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder convertSampleToProduction(Long orderId,
                                                com.jjx.sales.domain.dto.SalesOrderAddDTO dto) {
        SalesOrder sampleOrder = lockConfirmedSample(orderId);
        if (SOURCE_SALES_ORDER.equals(sampleOrder.getSourceType())) return returnSampleToSource(sampleOrder);
        if (dto == null) {
            throw new BusinessException("缺少标准订单数据，请从转量产页提交");
        }
        // 固定为标准订单；普通订单的报价关联按样品单来源单号解析，链路沿用样品单。
        dto.setOrderType(SalesOrderTypeEnum.STANDARD.getCode());
        dto.setQuotationConversionValidated(true); // 已经由样品转量产入口校验，兼容其报价溯源。
        if (dto.getQuotationId() == null) {
            SalesQuotation sourceQuotation = findSourceQuotation(sampleOrder);
            dto.setQuotationId(sourceQuotation == null ? null : sourceQuotation.getQuotationId());
        }
        dto.setTraceId(sampleOrder.getTraceId());
        String prefix = "由样品单[" + sampleOrder.getOrderNo() + "]转量产生成";
        dto.setRemark(dto.getRemark() != null && !dto.getRemark().isEmpty()
                ? prefix + "\n" + dto.getRemark() : prefix);
        // 与另一转量产入口相同的必需项校验，不依赖标准订单草稿保存的产品状态限制。
        com.jjx.sales.domain.vo.SampleConvertCheckVO check = buildConvertCheck(orderId);
        if (!java.lang.Boolean.TRUE.equals(check.getAllPass())) {
            String miss = check.getItems().stream()
                    .filter(i -> "required".equals(i.getLevel()) && !java.lang.Boolean.TRUE.equals(i.getPass()))
                    .map(com.jjx.sales.domain.vo.SampleConvertCheckVO.CheckItem::getName)
                    .collect(java.util.stream.Collectors.joining("、"));
            throw new BusinessException("转量产资料未就绪：" + miss + "。请先补全（可在转量产就绪检查中查看明细）");
        }
        // 复用标准订单新增核心（编号唯一校验/明细校验/金额/明细落库/创建日志）
        Long newOrderId = orderService.insertOrder(dto);

        // 回写样品单（状态/关联）
        SalesOrder update = new SalesOrder();
        update.setOrderId(orderId);
        update.setSampleStatus(SampleOrderStatusEnum.TRANSFERRED.getValue());
        update.setConvertedOrderId(newOrderId);
        update.setConvertOrderTime(new Date());
        orderMapper.updateById(update);

        // 报价单回写转换信息
        SalesQuotation sourceQuotation = findSourceQuotation(sampleOrder);
        if (sourceQuotation != null) {
            try {
                SalesQuotation quotation = sourceQuotation;
                if (quotation != null) {
                    quotation.setConvertedOrderId(newOrderId);
                    quotation.setConvertTime(java.time.LocalDateTime.now());
                    quotationMapper.updateById(quotation);
                }
            } catch (Exception e) {
                log.warn("更新报价单转换信息失败: {}", e.getMessage());
            }
        }
        log.info("样品单[{}] 转量产成功（复用标准订单新增），生成标准订单[{}] (orderId={})",
                sampleOrder.getOrderNo(), dto.getOrderNo(), newOrderId);
        return orderMapper.selectById(newOrderId);
    }

    /**
     * 样品单作废
     * 非终态（未转量产/未关闭/未作废）样品单可作废
     */
    @Override
    @Event(value = "sample.cancelled", bizId = "#orderId", bizType = "'sample'",
            params = {"bizNo=#result.orderNo"})
    @Transactional(rollbackFor = Exception.class)
    public SalesOrder cancelSample(Long orderId, String cancelReason) {
        SalesOrder sampleOrder = orderMapper.selectById(orderId);
        if (sampleOrder == null || sampleOrder.getDeleted() == 1) {
            throw new BusinessException("样品单不存在");
        }

        // 终态不允许作废：已转量产(7)/已关闭(8)/已作废(10)
        Integer current = sampleOrder.getSampleStatus();
        if (SampleOrderStatusEnum.TRANSFERRED.getValue().equals(current)
                || SampleOrderStatusEnum.CLOSED.getValue().equals(current)
                || SampleOrderStatusEnum.CANCELLED.getValue().equals(current)) {
            String name = SampleOrderStatusEnum.getByValueSafe(current)
                    .map(SampleOrderStatusEnum::getLabel).orElse("未知");
            throw new BusinessException("当前状态[" + name + "]不允许作废");
        }

        int affected = orderMapper.updateSampleStatus(orderId, current, SampleOrderStatusEnum.CANCELLED.getValue());
        if (affected == 0) {
            throw new BusinessException("样品单状态已变更，无法作废，请刷新后重试");
        }

        // 记录作废原因
        try {
            SalesOrder update = new SalesOrder();
            update.setOrderId(orderId);
            update.setRemark("[作废] " + (cancelReason != null ? cancelReason : ""));
            orderMapper.updateById(update);
        } catch (Exception e) {
            log.warn("记录样品单作废原因失败: {}", e.getMessage());
        }

        // DEV-527：已接单 → 派任务到接单人（具体人），未接单由事件按角色通知工程管理
        if (sampleOrder.getEngineeringAcceptor() != null && !sampleOrder.getEngineeringAcceptor().isEmpty()) {
            try {
                com.jjx.system.domain.entity.SysTask task = new com.jjx.system.domain.entity.SysTask();
                task.setTaskCode("sample.cancelled-" + System.currentTimeMillis());
                task.setTaskType("general");
                task.setTitle("样品单【" + sampleOrder.getOrderNo() + "】已作废，请停止打样并确认");
                task.setDescription("作废原因：" + (cancelReason != null ? cancelReason : "-")
                        + "\n接单人：" + sampleOrder.getEngineeringAcceptor());
                task.setKanbanModule("biz");
                task.setAssignRole(9L);
                task.setAssigneeName(sampleOrder.getEngineeringAcceptor());
                task.setSourceEvent("sample.cancelled");
                task.setBizType("sample");
                task.setBizId(orderId);
                task.setPriority("high");
                task.setStatus(0);
                task.setStartTime(java.time.LocalDateTime.now());
                sysTaskMapper.insert(task);
                log.info("样品单[{}] 作废，已派任务给接单人[{}]", sampleOrder.getOrderNo(), sampleOrder.getEngineeringAcceptor());
            } catch (Exception te) {
                log.warn("派任务给接单人失败: {}", te.getMessage());
            }
        }

        notifyInkSampleClosed(orderId, null, "样品单作废，自动关闭并释放未使用预占");
        log.info("样品单[{}] 已作废，原因: {}", sampleOrder.getOrderNo(), cancelReason);
        return orderMapper.selectById(orderId);
    }

    /**
     * 复制报价单明细到样品单/订单（产品资料转移与转量产的数据基础）
     */
    private void copyQuotationItemsToOrder(Long quotationId, Long targetOrderId) {
        java.util.List<com.jjx.sales.domain.entity.SalesQuotationItem> items = quotationItemMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesQuotationItem>()
                        .eq(com.jjx.sales.domain.entity.SalesQuotationItem::getQuotationId, quotationId));
        validateSingleSampleProduct(items);
        validateSampleQuantity(items.get(0).getQuantity());
        java.util.List<com.jjx.sales.domain.dto.SalesOrderProductDTO> dtos = new java.util.ArrayList<>();
        for (com.jjx.sales.domain.entity.SalesQuotationItem it : items) {
            com.jjx.sales.domain.dto.SalesOrderProductDTO dto = new com.jjx.sales.domain.dto.SalesOrderProductDTO();
            dto.setOrderId(targetOrderId);
            dto.setProductId(it.getProductId());
            dto.setProductCode(it.getProductCode());
            dto.setProductName(it.getProductName());
            dto.setQuantity(it.getQuantity());
            dto.setUnitPrice(it.getUnitPrice());
            dto.setAmount(it.getAmount());
            dto.setUnit(it.getUnit());
            dto.setSpecification(it.getCustomRequirements());
            dtos.add(dto);
        }
        orderProductService.batchAdd(dtos);
        syncSampleProductProfile(targetOrderId);
        log.info("报价单[{}]明细已复制到订单[{}] ({}条)", quotationId, targetOrderId, dtos.size());
    }

    /** 样品单产品一对一：从复制后的唯一明细写入样品扩展表。 */
    private void syncSampleProductProfile(Long orderId) {
        if (orderId == null) return;
        SalesSampleOrder profile = sampleOrderMapper.selectByOrderId(orderId);
        if (profile == null) return;
        List<com.jjx.sales.domain.entity.SalesOrderProduct> products = orderProductMapper.selectList(
                Wrappers.<com.jjx.sales.domain.entity.SalesOrderProduct>lambdaQuery()
                        .eq(com.jjx.sales.domain.entity.SalesOrderProduct::getOrderId, orderId));
        if (products != null && !products.isEmpty()) {
            com.jjx.sales.domain.entity.SalesOrderProduct p = products.get(0);
            profile.setProductId(p.getProductId());
            profile.setProductCode(p.getProductCode());
            profile.setProductName(p.getProductName());
            profile.setProductSpecification(p.getSpecification());
            profile.setCustomerMaterialNo(p.getCustomerMaterialNo());
            profile.setUnit(p.getUnit());
            profile.setUnitPrice(p.getUnitPrice());
            profile.setAmount(p.getAmount());
            profile.setProductRemark(p.getRemark());
            sampleOrderMapper.updateById(profile);
            if (products.size() > 1) {
                log.warn("样品单[{}]存在{}条产品明细，后续迁移需按产品拆单", orderId, products.size());
            }
        }
    }

    /**
     * DEV-806：统一打样聚合口径——total_quantity 按明细 quantity 求和刷新
     */
    private void updateTotalQuantityByItems(Long orderId) {
        try {
            java.util.List<com.jjx.sales.domain.vo.SalesOrderProductVO> items =
                    orderProductService.getListByOrderId(orderId);
            int sum = 0;
            if (items != null) {
                for (com.jjx.sales.domain.vo.SalesOrderProductVO it : items) {
                    sum += it.getQuantity() != null ? it.getQuantity() : 0;
                }
            }
            SalesOrder upd = new SalesOrder();
            upd.setOrderId(orderId);
            upd.setTotalQuantity(sum);
            orderMapper.updateById(upd);
        } catch (Exception e) {
            log.warn("刷新订单[{}] total_quantity 失败: {}", orderId, e.getMessage());
        }
    }

    /**
     * 复制样品单的产品明细到新标准订单
     */
    private void copyOrderProducts(Long sourceOrderId, Long targetOrderId) {
        List<SalesOrderProductDTO> items = new ArrayList<>();
        var productVOs = orderProductService.getListByOrderId(sourceOrderId);

        for (var vo : productVOs) {
            SalesOrderProductDTO dto = new SalesOrderProductDTO();
            dto.setOrderId(targetOrderId);
            dto.setProductId(vo.getProductId());
            dto.setProductCode(vo.getProductCode());
            dto.setProductName(vo.getProductName());
            dto.setQuantity(vo.getQuantity());
            dto.setUnitPrice(vo.getUnitPrice());
            dto.setAmount(vo.getAmount());
            dto.setUnit(vo.getUnit());
            dto.setSpecification(vo.getSpecification());
            dto.setRemark(vo.getRemark());
            items.add(dto);
        }

        if (!items.isEmpty()) {
            orderProductService.batchAdd(items);
            log.info("转量产时复制了 {} 条产品明细到标准订单[{}]", items.size(), targetOrderId);
        }
    }

    @Override
    public SalesOrder selectById(Long orderId) {
        SalesOrder order = orderMapper.selectById(orderId);
        if (order == null || order.getDeleted() == 1) {
            throw new BusinessException("样品单不存在或已被删除");
        }
        // 工作台报价/询价摘要由样品单的来源类型、来源单号解析。
        fillSourceDocNos(order);
        return order;
    }

    private SalesQuotation findQuotationByNo(String quotationNo) {
        if (!org.springframework.util.StringUtils.hasText(quotationNo)) return null;
        return quotationMapper.selectOne(Wrappers.<SalesQuotation>lambdaQuery()
                .eq(SalesQuotation::getQuotationNo, quotationNo)
                .eq(SalesQuotation::getDeleted, 0));
    }

    private SalesQuotation findSourceQuotation(SalesOrder sampleOrder) {
        if (sampleOrder == null || !SOURCE_QUOTATION.equals(sampleOrder.getSourceType())) return null;
        return findQuotationByNo(sampleOrder.getSourceNo());
    }

    /**
     * 补充来源单据信息（报价单号/询价单号/询价单ID），用于工程打样工作台"来源单据"展示与查看入口
     * 链路：样品单来源类型/单号 → 报价单 → 询价单.converted_quotation_id
     */
    private void fillSourceDocNos(SalesOrder order) {
        try {
            SalesQuotation quotation = findSourceQuotation(order);
            if (quotation == null) return;
            order.setQuotationNo(quotation.getQuotationNo());
            com.jjx.sales.domain.entity.SalesInquiry inquiry = findSourceInquiry(quotation.getQuotationId());
            if (inquiry != null) {
                order.setInquiryId(inquiry.getInquiryId());
                order.setInquiryNo(inquiry.getInquiryNo());
            }
        } catch (Exception e) {
            log.warn("补充样品单来源单据信息失败: {}", e.getMessage());
        }
    }

    /**
     * 按报价单ID反查来源询价单（询价单.converted_quotation_id = 报价单ID），无则返回 null
     */
    private com.jjx.sales.domain.entity.SalesInquiry findSourceInquiry(Long quotationId) {
        if (quotationId == null) {
            return null;
        }
        try {
            return inquiryMapper.selectOne(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesInquiry>()
                            .eq(com.jjx.sales.domain.entity.SalesInquiry::getConvertedQuotationId, quotationId)
                            .last("LIMIT 1"));
        } catch (Exception e) {
            log.warn("反查来源询价单失败: {}", e.getMessage());
            return null;
        }
    }

    @Override
    public com.jjx.sales.domain.vo.SampleSourceDocVO.QuotationSummary getSourceQuotationSummary(Long orderId) {
        SalesOrder order = orderMapper.selectById(orderId);
        if (order == null || order.getDeleted() == 1) {
            return null;
        }
        SalesQuotation quotation = findSourceQuotation(order);
        if (quotation == null) {
            return null;
        }
        com.jjx.sales.domain.vo.SampleSourceDocVO.QuotationSummary vo =
                new com.jjx.sales.domain.vo.SampleSourceDocVO.QuotationSummary();
        vo.setQuotationId(quotation.getQuotationId());
        vo.setQuotationNo(quotation.getQuotationNo());
        vo.setQuotationType(quotation.getQuotationType());
        vo.setCustomerName(quotation.getCustomerName());
        vo.setQuotationDate(quotation.getQuotationDate());
        vo.setValidUntil(quotation.getValidUntil());
        vo.setQuotationStatus(quotation.getQuotationStatus());
        vo.setRemark(quotation.getRemark());
        // 来源询价单号（同链路反查，可空）
        com.jjx.sales.domain.entity.SalesInquiry sourceInquiry = findSourceInquiry(quotation.getQuotationId());
        if (sourceInquiry != null) {
            vo.setSourceInquiryNo(sourceInquiry.getInquiryNo());
        }
        // 明细：保留全部技术/规格字段，单价/金额不入VO
        java.util.List<com.jjx.sales.domain.entity.SalesQuotationItem> items = quotationItemMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesQuotationItem>()
                        .eq(com.jjx.sales.domain.entity.SalesQuotationItem::getQuotationId, quotation.getQuotationId())
                        .orderByAsc(com.jjx.sales.domain.entity.SalesQuotationItem::getItemOrder));
        if (items != null && !items.isEmpty()) {
            java.util.List<com.jjx.sales.domain.vo.SampleSourceDocVO.QuotationItem> itemVOs = new java.util.ArrayList<>();
            for (com.jjx.sales.domain.entity.SalesQuotationItem it : items) {
                com.jjx.sales.domain.vo.SampleSourceDocVO.QuotationItem item =
                        new com.jjx.sales.domain.vo.SampleSourceDocVO.QuotationItem();
                item.setProductCode(it.getProductCode());
                item.setProductName(it.getProductName());
                item.setKeyCount(it.getKeyCount());
                item.setWidth(it.getWidth());
                item.setHeight(it.getHeight());
                item.setThickness(it.getThickness());
                item.setMaterialType(it.getMaterialType());
                item.setColor(it.getColor());
                item.setCircuitType(it.getCircuitType());
                item.setSerialNo(it.getSerialNo());
                item.setPanelType(it.getPanelType());
                item.setPanelFeature(it.getPanelFeature());
                item.setCircuitFeature(it.getCircuitFeature());
                item.setConnectorType(it.getConnectorType());
                item.setQuantity(it.getQuantity());
                item.setUnit(it.getUnit());
                item.setDeliveryDays(it.getDeliveryDays());
                item.setEstimatedDeliveryDate(it.getEstimatedDeliveryDate());
                item.setCustomRequirements(it.getCustomRequirements());
                item.setLogoRequirement(it.getLogoRequirement());
                item.setCertificationRequirement(it.getCertificationRequirement());
                itemVOs.add(item);
            }
            vo.setItems(itemVOs);
        }
        return vo;
    }

    @Override
    public com.jjx.sales.domain.vo.SampleSourceDocVO.InquirySummary getSourceInquirySummary(Long orderId) {
        SalesOrder order = orderMapper.selectById(orderId);
        if (order == null || order.getDeleted() == 1) {
            return null;
        }
        SalesQuotation quotation = findSourceQuotation(order);
        if (quotation == null) return null;
        com.jjx.sales.domain.entity.SalesInquiry inquiry = findSourceInquiry(quotation.getQuotationId());
        if (inquiry == null) {
            return null;
        }
        com.jjx.sales.domain.vo.SampleSourceDocVO.InquirySummary vo =
                new com.jjx.sales.domain.vo.SampleSourceDocVO.InquirySummary();
        vo.setInquiryId(inquiry.getInquiryId());
        vo.setInquiryNo(inquiry.getInquiryNo());
        vo.setCustomerName(inquiry.getCustomerName());
        vo.setContactPerson(inquiry.getContactPerson());
        vo.setInquiryDate(inquiry.getInquiryDate());
        vo.setExpectedQuantity(inquiry.getExpectedQuantity());
        vo.setProductCode(inquiry.getProductCode());
        vo.setProductName(inquiry.getProductName());
        vo.setKeyCount(inquiry.getKeyCount());
        vo.setSizeDescription(inquiry.getSizeDescription());
        vo.setMaterialRequirements(inquiry.getMaterialRequirements());
        vo.setCircuitRequirements(inquiry.getCircuitRequirements());
        vo.setConnectorRequirements(inquiry.getConnectorRequirements());
        vo.setSpecialRequirements(inquiry.getSpecialRequirements());
        vo.setProductDescription(inquiry.getProductDescription());
        vo.setHasDrawing(inquiry.getHasDrawing());
        vo.setInquiryType(inquiry.getInquiryType());
        vo.setInquiryStatus(inquiry.getInquiryStatus());
        vo.setStartDate(inquiry.getStartDate());
        vo.setEndDate(inquiry.getEndDate());
        vo.setRemark(inquiry.getRemark());
        return vo;
    }

    @Override
    public List<SalesOrder> selectSampleList(Long customerId, Integer sampleStatus, Long salesPersonId) {
        return selectSampleList(customerId, sampleStatus, salesPersonId, null, null);
    }

    @Override
    public List<SalesOrder> selectSampleList(Long customerId, Integer sampleStatus, Long salesPersonId, Boolean hasAcceptor, Long productId) {
        LambdaQueryWrapper<SalesOrder> wrapper = Wrappers.lambdaQuery();
        wrapper.eq(SalesOrder::getOrderType, SalesOrderTypeEnum.SAMPLE.getCode())
                .eq(SalesOrder::getDeleted, 0)
                .eq(customerId != null, SalesOrder::getCustomerId, customerId)
                .apply(sampleStatus != null, "EXISTS (SELECT 1 FROM sales_sample_order ss WHERE ss.order_id=sales_order.order_id AND ss.sample_status={0} AND ss.deleted=0)", sampleStatus)
                .eq(salesPersonId != null, SalesOrder::getSalesManagerId, salesPersonId)
                .apply(productId != null, "EXISTS (SELECT 1 FROM sales_sample_order ss WHERE ss.order_id=sales_order.order_id AND ss.product_id={0} AND ss.deleted=0)", productId);
        if (Boolean.TRUE.equals(hasAcceptor)) {
            wrapper.apply("EXISTS (SELECT 1 FROM sales_sample_order ss WHERE ss.order_id=sales_order.order_id AND ss.engineering_acceptor IS NOT NULL AND ss.engineering_acceptor <> '' AND ss.deleted=0)");
        } else if (Boolean.FALSE.equals(hasAcceptor)) {
            wrapper.apply("NOT EXISTS (SELECT 1 FROM sales_sample_order ss WHERE ss.order_id=sales_order.order_id AND ss.engineering_acceptor IS NOT NULL AND ss.engineering_acceptor <> '' AND ss.deleted=0)");
        }
        wrapper.orderByDesc(SalesOrder::getCreateTime);
        List<SalesOrder> result = orderMapper.selectList(wrapper);
        fillSampleTransferSummary(result);
        return result;
    }

    @Override
    public PageResult<SalesOrder> pageSampleOrders(SampleOrderQueryDTO queryDTO) {
        LambdaQueryWrapper<SalesOrder> wrapper = Wrappers.lambdaQuery();
        wrapper.eq(SalesOrder::getOrderType, SalesOrderTypeEnum.SAMPLE.getCode())
                .eq(SalesOrder::getDeleted, 0)
                .like(org.springframework.util.StringUtils.hasText(queryDTO.getOrderNo()),
                        SalesOrder::getOrderNo, queryDTO.getOrderNo())
                .eq(queryDTO.getCustomerId() != null, SalesOrder::getCustomerId, queryDTO.getCustomerId())
                .like(org.springframework.util.StringUtils.hasText(queryDTO.getCustomerName()),
                        SalesOrder::getCustomerName, queryDTO.getCustomerName())
                .like(org.springframework.util.StringUtils.hasText(queryDTO.getCustomerShortName()),
                        SalesOrder::getCustomerShortName, queryDTO.getCustomerShortName())
                .apply(queryDTO.getSampleStatus() != null, "EXISTS (SELECT 1 FROM sales_sample_order ss WHERE ss.order_id=sales_order.order_id AND ss.sample_status={0} AND ss.deleted=0)", queryDTO.getSampleStatus())
                .eq(queryDTO.getSalesPersonId() != null,
                        SalesOrder::getSalesManagerId, queryDTO.getSalesPersonId());
        if (Boolean.TRUE.equals(queryDTO.getHasAcceptor())) {
            wrapper.apply("EXISTS (SELECT 1 FROM sales_sample_order ss WHERE ss.order_id=sales_order.order_id AND ss.engineering_acceptor IS NOT NULL AND ss.engineering_acceptor <> '' AND ss.deleted=0)");
        } else if (Boolean.FALSE.equals(queryDTO.getHasAcceptor())) {
            wrapper.apply("NOT EXISTS (SELECT 1 FROM sales_sample_order ss WHERE ss.order_id=sales_order.order_id AND ss.engineering_acceptor IS NOT NULL AND ss.engineering_acceptor <> '' AND ss.deleted=0)");
        }
        wrapper.orderByDesc(SalesOrder::getCreateTime);

        Page<SalesOrder> page = orderMapper.selectPage(
                new Page<>(queryDTO.getPageNum(), queryDTO.getPageSize()), wrapper);
        fillSampleTransferSummary(page.getRecords());
        Set<String> shortageNos = inventoryAlertService.sampleShortageOrderNos(page.getRecords().stream()
                .map(SalesOrder::getOrderNo).filter(java.util.Objects::nonNull).toList());
        for (SalesOrder order : page.getRecords()) {
            order.getParams().put("sampleShortage", shortageNos.contains(order.getOrderNo()));
        }
        return PageResult.of(page, page.getRecords());
    }

    /**
     * 批量回填样品单资料转移次数及最近一次转移信息，避免列表逐行查询。
     */
    private void fillSampleTransferSummary(List<SalesOrder> orders) {
        // 列表查询主表不再包含样品字段，统一从一对一扩展表回填。
        for (SalesOrder order : orders) {
            SalesSampleOrder profile = sampleOrderMapper.selectByOrderId(order.getOrderId());
            if (profile == null) continue;
            order.setSourceType(profile.getSourceType());
            order.setSourceNo(profile.getSourceNo());
            order.setSampleStatus(profile.getSampleStatus());
            order.setSampleRound(profile.getSampleRound());
            order.setSampleQty(profile.getSampleQty());
            order.setEngineeringNote(profile.getEngineeringNote());
            order.setEngineeringAcceptor(profile.getEngineeringAcceptor());
            order.setEngineeringAcceptTime(profile.getEngineeringAcceptTime());
            order.setRejectReason(profile.getRejectReason());
            order.setCurrentProcess(profile.getCurrentProcess());
            order.setSampleCost(profile.getSampleCost());
            order.setSampleWorkHours(profile.getSampleWorkHours());
            order.setSampleTrackingNo(profile.getSampleTrackingNo());
            order.setSampleSendDate(profile.getSampleSendDate());
            order.setSampleConfirmDate(profile.getSampleConfirmDate());
            order.setConfirmBy(profile.getConfirmBy());
            order.setConfirmMethod(profile.getConfirmMethod());
            order.setConfirmTime(profile.getConfirmTime());
            order.setConfirmSentTime(profile.getConfirmSentTime());
            order.setSampleClientName(profile.getSampleClientName());
            order.setConvertedOrderId(profile.getConvertedOrderId());
            order.setConvertOrderTime(profile.getConvertOrderTime());
            order.setFormalVersion(profile.getFormalVersion());
            order.setLastTransferTime(profile.getLastTransferTime());
            order.setDispatchToId(profile.getDispatchToId());
            order.setDispatchToName(profile.getDispatchToName());
            order.setDispatchBy(profile.getDispatchBy());
            order.setDispatchTime(profile.getDispatchTime());
            order.setSampleProductId(profile.getProductId());
            order.setSampleProductCode(profile.getProductCode());
            order.setSampleProductName(profile.getProductName());
            order.setSampleProductSpecification(profile.getProductSpecification());
        }
        List<Long> orderIds = orders.stream()
                .map(SalesOrder::getOrderId)
                .filter(java.util.Objects::nonNull)
                .toList();
        if (orderIds.isEmpty()) {
            return;
        }

        List<Map<String, Object>> summaries = sampleTransferMapper.selectMaps(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<SalesSampleTransfer>()
                        .select("order_id AS orderId", "COUNT(*) AS transferCount",
                                "MAX(transfer_id) AS lastTransferId")
                        .in("order_id", orderIds)
                        .groupBy("order_id"));

        Map<Long, Integer> countByOrderId = new java.util.HashMap<>();
        Map<Long, Long> latestTransferIdByOrderId = new java.util.HashMap<>();
        for (Map<String, Object> summary : summaries) {
            Number orderId = (Number) summary.get("orderId");
            Number transferCount = (Number) summary.get("transferCount");
            Number lastTransferId = (Number) summary.get("lastTransferId");
            if (orderId != null && transferCount != null && lastTransferId != null) {
                countByOrderId.put(orderId.longValue(), transferCount.intValue());
                latestTransferIdByOrderId.put(orderId.longValue(), lastTransferId.longValue());
            }
        }

        Map<Long, SalesSampleTransfer> latestByOrderId = new java.util.HashMap<>();
        if (!latestTransferIdByOrderId.isEmpty()) {
            sampleTransferMapper.selectList(new LambdaQueryWrapper<SalesSampleTransfer>()
                            .select(SalesSampleTransfer::getTransferId, SalesSampleTransfer::getOrderId,
                                    SalesSampleTransfer::getTransferNo, SalesSampleTransfer::getCreateTime)
                            .in(SalesSampleTransfer::getTransferId, latestTransferIdByOrderId.values()))
                    .forEach(transfer -> latestByOrderId.put(transfer.getOrderId(), transfer));
        }

        orders.forEach(order -> {
            order.setTransferCount(countByOrderId.getOrDefault(order.getOrderId(), 0));
            SalesSampleTransfer latest = latestByOrderId.get(order.getOrderId());
            if (latest != null) {
                order.setLastTransferNo(latest.getTransferNo());
                order.setLastTransferTime(latest.getCreateTime());
            }
        });
    }

    @Override
    public java.util.Map<String, java.util.List<String>> processHistory() {
        java.util.List<SalesSampleProcess> all = sampleProcessMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<SalesSampleProcess>()
                        .isNotNull(SalesSampleProcess::getProcessName));
        java.util.LinkedHashSet<String> printNames = new java.util.LinkedHashSet<>();
        java.util.LinkedHashSet<String> colorNos = new java.util.LinkedHashSet<>();
        java.util.LinkedHashSet<String> inkNos = new java.util.LinkedHashSet<>();
        for (SalesSampleProcess p : all) {
            // dev-20261018-036：印刷名称只联想历史「印刷」工序列（majorCategory=PRINT），
            // 不再把组装/冲型工序名混进印刷名称下拉；其余历史字段口径不变。
            if (SalesSampleCraftType.of(p.getMajorCategory()) == SalesSampleCraftType.PRINT
                    && p.getProcessName() != null && !p.getProcessName().isBlank()) {
                printNames.add(p.getProcessName().trim());
            }
            if (p.getCustomProcessParams() != null && !p.getCustomProcessParams().isBlank()) {
                String colorNo = extractJsonField(p.getCustomProcessParams(), "colorNo");
                String inkNo = extractJsonField(p.getCustomProcessParams(), "inkNo");
                if (colorNo != null && !colorNo.isBlank()) colorNos.add(colorNo.trim());
                if (inkNo != null && !inkNo.isBlank()) inkNos.add(inkNo.trim());
            }
        }
        java.util.Map<String, java.util.List<String>> result = new java.util.HashMap<>();
        result.put("printNames", new java.util.ArrayList<>(printNames));
        result.put("colorNos", new java.util.ArrayList<>(colorNos));
        result.put("inkNos", new java.util.ArrayList<>(inkNos));
        return result;
    }

    /**
     * 色号联想（2026-09-04 打样印刷搜索式下拉）：
     * 空输入 → 常用 TOP（历史印刷 colorNo 频次降序，不足用字典排序补足）；
     * 有输入 → 字典模糊搜索（label/itemKey/itemValue/remark）。
     * 返回统一 "PANTONE xxx" 展示文本。
     * 注：当前数据量小，历史频次全表扫描（同 processHistory 模式）；量大后应改 SQL/JSON 统计。
     */
    @Override
    public java.util.List<String> suggestColors(String keyword, Integer limit) {
        int max = (limit == null || limit < 1) ? 10 : Math.min(limit, 20);
        // engineering_color 启用字典项（按 sort_order）
        java.util.List<SysDictItem> dict = sysDictItemMapper.selectList(
                new LambdaQueryWrapper<SysDictItem>()
                        .eq(SysDictItem::getDictCode, "engineering_color")
                        .eq(SysDictItem::getIsActive, 1)
                        .eq(SysDictItem::getDeleted, 0)
                        .orderByAsc(SysDictItem::getSortOrder));
        String kw = keyword == null ? "" : keyword.trim();

        if (!kw.isEmpty()) {
            // 有输入：字典模糊搜（大小写不敏感）
            String lower = kw.toLowerCase();
            return dict.stream()
                    .filter(i -> containsIgnoreCase(i.getLabel(), lower)
                            || containsIgnoreCase(i.getItemKey(), lower)
                            || containsIgnoreCase(i.getItemValue(), lower)
                            || containsIgnoreCase(i.getRemark(), lower)
                            || matchesColorGroups(i, lower))
                    .limit(max)
                    .map(this::dictLabelText)
                    .collect(Collectors.toList());
        }

        // 空输入：历史频次 TOP → 不足补字典序
        Map<String, Integer> freq = new LinkedHashMap<>();
        java.util.List<SalesSampleProcess> all = sampleProcessMapper.selectList(
                new LambdaQueryWrapper<SalesSampleProcess>()
                        .isNotNull(SalesSampleProcess::getProcessName));
        for (SalesSampleProcess p : all) {
            if (p.getCustomProcessParams() == null || p.getCustomProcessParams().isBlank()) {
                continue;
            }
            String colorNo = extractJsonField(p.getCustomProcessParams(), "colorNo");
            if (colorNo == null || colorNo.isBlank()) {
                continue;
            }
            String norm = normalizeColorText(colorNo);
            if (!norm.isEmpty()) {
                freq.merge(norm, 1, Integer::sum);
            }
        }
        java.util.List<String> hotCodes = freq.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .map(Map.Entry::getKey)
                .collect(Collectors.toList());

        java.util.List<String> result = new ArrayList<>();
        Set<String> added = new LinkedHashSet<>();
        for (String code : hotCodes) {
            if (result.size() >= max) {
                break;
            }
            String text = findDictLabelByCode(dict, code);
            if (added.add(text)) {
                result.add(text);
            }
        }
        for (SysDictItem item : dict) {
            if (result.size() >= max) {
                break;
            }
            String text = dictLabelText(item);
            if (text != null && !text.isEmpty() && added.add(text)) {
                result.add(text);
            }
        }
        return result;
    }

    /** 字典项展示文本：label 优先，回退 itemValue */
    private String dictLabelText(SysDictItem item) {
        String label = item.getLabel();
        if (label == null || label.isBlank()) {
            label = item.getItemValue();
        }
        return label == null ? "" : label.trim();
    }

    /** 是否包含（大小写不敏感，s 可能为 null） */
    private boolean containsIgnoreCase(String s, String lowerKeyword) {
        return s != null && s.toLowerCase().contains(lowerKeyword);
    }

    /** 色组多选后按 ext_data.groups 匹配；旧单选 remark 由调用方继续按备注匹配。 */
    private boolean matchesColorGroups(SysDictItem item, String lowerKeyword) {
        String extData = item.getExtData();
        if (extData == null || extData.isBlank()) {
            return false;
        }
        try {
            return ColorCode.groups(objectMapper.readTree(extData), null).stream()
                    .anyMatch(group -> group.toLowerCase().contains(lowerKeyword));
        } catch (Exception ignored) {
            return false;
        }
    }

    /** 归一化：剥离 PANTONE 前缀/空格后的大写短号（185C） */
    private String normalizeColorText(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase();
        return s.replace("PANTONE", "").replaceAll("\\s+", "").trim();
    }

    /** 按归一化短号找字典展示文本；字典无此色号则补 "PANTONE " 前缀 */
    private String findDictLabelByCode(java.util.List<SysDictItem> dict, String code) {
        for (SysDictItem item : dict) {
            String keyNorm = normalizeColorText(item.getItemKey());
            String valNorm = normalizeColorText(item.getItemValue());
            if (code.equals(keyNorm) || code.equals(valNorm)) {
                return dictLabelText(item);
            }
        }
        return "PANTONE " + code;
    }

    /**
     * 油墨联想（2026-09-04，参考色号方案）：
     * 空输入 → 历史 inkNo 频次 TOP + INK 物料补足；有输入 → INK 物料（编码/名称/规格）模糊搜 + 历史 inkNo 模糊。
     * 返回 [{text, materialId}]，text="物料名 (编码)" 或历史原文；命中物料时带 materialId。
     */
    @Override
    public java.util.List<java.util.Map<String, Object>> suggestInks(String keyword, Integer limit) {
        int max = (limit == null || limit < 1) ? 10 : Math.min(limit, 20);
        java.util.List<java.util.Map<String, Object>> result = new ArrayList<>();
        Set<String> added = new LinkedHashSet<>();
        String kw = keyword == null ? "" : keyword.trim();

        // 有输入：① INK 物料模糊搜（油墨印刷分类）② 历史 inkNo 模糊
        if (!kw.isEmpty()) {
            String lower = kw.toLowerCase();
            java.util.List<com.jjx.inventory.domain.InventoryMaterial> mats =
                    inventoryMaterialMapper.selectList(new LambdaQueryWrapper<com.jjx.inventory.domain.InventoryMaterial>()
                            .eq(com.jjx.inventory.domain.InventoryMaterial::getCategoryId, INK_CATEGORY_ID)
                            .eq(com.jjx.inventory.domain.InventoryMaterial::getStatus, 1)
                            .and(w -> w.like(com.jjx.inventory.domain.InventoryMaterial::getMaterialCode, kw)
                                    .or().like(com.jjx.inventory.domain.InventoryMaterial::getMaterialName, kw)
                                    .or().like(com.jjx.inventory.domain.InventoryMaterial::getSpecification, kw))
                            .orderByDesc(com.jjx.inventory.domain.InventoryMaterial::getMaterialId)
                            .last("LIMIT " + max));
            for (com.jjx.inventory.domain.InventoryMaterial m : mats) {
                String text = inkMaterialText(m);
                if (text != null && !text.isEmpty() && added.add(text)) {
                    result.add(inkEntry(text, m.getMaterialId()));
                }
            }
            // ② 历史 inkNo 模糊补充
            for (String h : scanInkHistory().keySet()) {
                if (result.size() >= max) break;
                if (h.toLowerCase().contains(lower) && added.add(h)) {
                    result.add(inkEntry(h, matchInkMaterialId(h)));
                }
            }
            return result;
        }

        // 空输入：历史 inkNo 频次 TOP → 不足用 INK 物料（最新建档）补足
        Map<String, Integer> freq = scanInkHistory();
        for (Map.Entry<String, Integer> e : freq.entrySet()) {
            if (result.size() >= max) break;
            String text = e.getKey();
            if (added.add(text)) {
                result.add(inkEntry(text, matchInkMaterialId(text)));
            }
        }
        if (result.size() < max) {
            java.util.List<com.jjx.inventory.domain.InventoryMaterial> mats =
                    inventoryMaterialMapper.selectList(new LambdaQueryWrapper<com.jjx.inventory.domain.InventoryMaterial>()
                            .eq(com.jjx.inventory.domain.InventoryMaterial::getCategoryId, INK_CATEGORY_ID)
                            .eq(com.jjx.inventory.domain.InventoryMaterial::getStatus, 1)
                            .orderByDesc(com.jjx.inventory.domain.InventoryMaterial::getMaterialId)
                            .last("LIMIT " + (max - result.size())));
            for (com.jjx.inventory.domain.InventoryMaterial m : mats) {
                String text = inkMaterialText(m);
                if (text != null && !text.isEmpty() && added.add(text)) {
                    result.add(inkEntry(text, m.getMaterialId()));
                }
            }
        }
        return result;
    }

    /** 油墨物料分类（油墨印刷） */
    private static final Long INK_CATEGORY_ID = 1L;

    /** 物料展示文本："物料名 (编码)"，与前端 inkStoredText 一致 */
    private String inkMaterialText(com.jjx.inventory.domain.InventoryMaterial m) {
        String name = m.getMaterialName() == null ? "" : m.getMaterialName().trim();
        if (m.getMaterialCode() != null && !m.getMaterialCode().isBlank()) {
            return name.isEmpty() ? m.getMaterialCode().trim() : name + " (" + m.getMaterialCode().trim() + ")";
        }
        return name;
    }

    private java.util.Map<String, Object> inkEntry(String text, Long materialId) {
        java.util.Map<String, Object> m = new java.util.HashMap<>();
        m.put("text", text);
        m.put("materialId", materialId);
        return m;
    }

    /** 扫描全部印刷历史 inkNo（原文 trim 频次统计） */
    private Map<String, Integer> scanInkHistory() {
        Map<String, Integer> freq = new LinkedHashMap<>();
        java.util.List<SalesSampleProcess> all = sampleProcessMapper.selectList(
                new LambdaQueryWrapper<SalesSampleProcess>()
                        .isNotNull(SalesSampleProcess::getProcessName));
        for (SalesSampleProcess p : all) {
            if (p.getCustomProcessParams() == null || p.getCustomProcessParams().isBlank()) {
                continue;
            }
            String inkNo = extractJsonField(p.getCustomProcessParams(), "inkNo");
            if (inkNo == null || inkNo.isBlank()) {
                continue;
            }
            freq.merge(inkNo.trim(), 1, Integer::sum);
        }
        // 频次降序（保持首次出现顺序）
        return freq.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                        (a, b) -> a, LinkedHashMap::new));
    }

    /** 历史 inkNo 文本 → 命中物料 id（名称/编码一致）；否则 null */
    private Long matchInkMaterialId(String text) {
        if (text == null || text.isBlank()) return null;
        String namePart = text;
        String codePart = null;
        int p = text.lastIndexOf('(');
        if (p > 0 && text.endsWith(")")) {
            namePart = text.substring(0, p).trim();
            codePart = text.substring(p + 1, text.length() - 1).trim();
        }
        final String n = namePart;
        final String c = codePart;
        java.util.List<com.jjx.inventory.domain.InventoryMaterial> mats =
                inventoryMaterialMapper.selectList(new LambdaQueryWrapper<com.jjx.inventory.domain.InventoryMaterial>()
                        .eq(com.jjx.inventory.domain.InventoryMaterial::getCategoryId, INK_CATEGORY_ID)
                        .eq(com.jjx.inventory.domain.InventoryMaterial::getStatus, 1)
                        .and(w -> {
                            if (c != null && !c.isEmpty()) {
                                w.eq(com.jjx.inventory.domain.InventoryMaterial::getMaterialCode, c);
                            } else {
                                w.eq(com.jjx.inventory.domain.InventoryMaterial::getMaterialName, n);
                            }
                        })
                        .last("LIMIT 1"));
        return mats.isEmpty() ? null : mats.get(0).getMaterialId();
    }

    /** 从 JSON 字符串提取字段值（custom_process_params 为 {printName,colorNo,inkNo,screenNo}） */
    private String extractJsonField(String json, String field) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + field + "\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(json);
        return m.find() ? m.group(1) : null;
    }
    private java.math.BigDecimal sampleDecimal(Object value) {
        return value == null ? null : new java.math.BigDecimal(value.toString());
    }

    private java.util.List<Long> parseSampleProjects(Object raw) {
        if (raw == null) return new java.util.ArrayList<>();
        try {
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            java.util.List<Long> ids = raw instanceof String
                ? mapper.readValue((String) raw, new com.fasterxml.jackson.core.type.TypeReference<java.util.List<Long>>() {})
                : mapper.convertValue(raw, new com.fasterxml.jackson.core.type.TypeReference<java.util.List<Long>>() {});
            if (ids == null || ids.stream().anyMatch(id -> id == null || id <= 0)) throw new IllegalArgumentException();
            return ids.stream().distinct().collect(Collectors.toList());
        } catch (Exception e) { throw new BusinessException("项目须为有效标准工序ID列表"); }
    }

    private String normalizeSampleSplit(Object raw) {
        if (raw == null || raw.toString().isBlank()) return null;
        String value = raw.toString().trim();
        if (!value.matches("[0-9]+(?:mm)?")) throw new BusinessException("跳距须为正整数，单位mm，或留空");
        String digits = value.endsWith("mm") ? value.substring(0, value.length() - 2) : value;
        var number = new java.math.BigInteger(digits);
        if (number.signum() == 0) return null;
        if (number.compareTo(new java.math.BigInteger("9007199254740991")) > 0) throw new BusinessException("跳距超出有效整数范围");
        return number + "mm";
    }

    private String normalizeSampleMaterials(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            var rows = mapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<java.util.List<java.util.Map<String,Object>>>() {});
            for (var row : rows) {
                var quantities = SampleMaterialQuantity.normalize(sampleDecimal(row.get("baseQty")), sampleDecimal(row.get("moduleQty")), sampleDecimal(row.get("qty")));
                row.put("baseQty", quantities[0]); row.put("moduleQty", quantities[1]); row.put("qty", quantities[2]);
                if (row.containsKey("split")) row.put("split", normalizeSampleSplit(row.get("split")));
                if (row.containsKey("projectIds")) row.put("projectIds", parseSampleProjects(row.get("projectIds")));
            }
            return mapper.writeValueAsString(rows);
        } catch (Exception e) { throw new BusinessException("材料数据无效：" + e.getMessage()); }
    }

}
