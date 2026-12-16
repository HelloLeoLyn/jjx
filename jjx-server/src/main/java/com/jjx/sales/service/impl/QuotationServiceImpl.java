package com.jjx.sales.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.jjx.common.exception.BusinessException;
import com.jjx.sales.domain.entity.SalesQuotation;
import com.jjx.sales.domain.entity.SalesQuotationItem;
import com.jjx.sales.domain.entity.SalesQuotationFlow;
import com.jjx.sales.domain.entity.SalesInquiry;
import com.jjx.sales.mapper.QuotationMapper;
import com.jjx.sales.mapper.QuotationFlowMapper;
import com.jjx.sales.mapper.SalesQuotationItemMapper;
import com.jjx.sales.mapper.SalesInquiryMapper;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.domain.entity.Product;
import com.jjx.common.core.page.PageResult;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.mapper.SysAttachmentMapper;
import com.jjx.system.mapper.SysAttachmentRefMapper;
import com.jjx.system.utils.AttachmentRefUtils;
import com.jjx.system.service.AttachmentRefService;
import com.jjx.system.domain.dto.AttachmentRefDTO;
import com.jjx.sales.domain.converter.SalesQuotationConverter;
import com.jjx.sales.domain.dto.SalesOrderAddDTO;
import com.jjx.sales.domain.dto.SalesQuotationAddDTO;
import com.jjx.sales.service.IOrderService;
import com.jjx.sales.service.IQuotationService;
import com.jjx.sales.domain.vo.SalesQuotationEditVO;
import com.jjx.system.service.OperLogChangeRecorder;
import com.jjx.system.utils.OperLogDetailBuilder;
import com.jjx.system.utils.SecurityUtils;
import com.jjx.framework.common.RedisSequenceService;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import com.jjx.sales.enums.QuotationStatus;
import com.jjx.system.annotation.Event;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.BeanUtils;

import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.stream.Collectors;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 销售报价单服务实现类
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QuotationServiceImpl implements IQuotationService {

    private final QuotationMapper quotationMapper;
    private final QuotationFlowMapper quotationFlowMapper;
    private final SalesQuotationItemMapper quotationItemMapper;
    private final SalesInquiryMapper salesInquiryMapper;
    private final ProductMapper productMapper;
    private final com.jjx.product.service.ProductCustomerValidator productCustomerValidator;
    private final com.jjx.product.service.IProductService productService;
    private final IOrderService orderService;
    private final com.jjx.sales.mapper.OrderMapper orderMapper;
    private final ISysAttachmentService sysAttachmentService;
    private final RedisSequenceService redisSequenceService;
    private final OperLogChangeRecorder changeRecorder;
    private final SysAttachmentMapper attachmentMapper;
    /** 附件双写收口 dev-20261014-028：报价 send/submitReview 由老字段 attachmentIds 改为引用 ID。 */
    private final SysAttachmentRefMapper attachmentRefMapper;
    /** 附件落定唯一入口（dev-20261016-066）：报价新增保存时把随单附件建成引用（草稿行同步转正）。 */
    private final AttachmentRefService attachmentRefService;
    /** 资料类型来源校验/只读判断（dev-20261019-001：转订单按目标来源过滤）。 */
    private final com.jjx.system.service.AttachmentDocumentTypeService attachmentDocumentTypeService;
    private final SalesQuotationConverter quotationConverter;
    /** 2026-09-21（dev-20260921-009）：报价改单要发事件。 */
    private final com.jjx.event.EventPublisher eventPublisher;
    /**
     * 查询销售报价单列表
     */
    @Override
    public List<SalesQuotation> selectQuotationList(SalesQuotation quotation) {
        LambdaQueryWrapper<SalesQuotation> wrapper = buildQueryWrapper(quotation);
        return quotationMapper.selectList(wrapper);
    }

    @Override
    public PageResult<SalesQuotation> selectQuotationPage(SalesQuotation quotation, Integer pageNum, Integer pageSize) {
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<SalesQuotation> page =
            new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(pageNum, pageSize);
        LambdaQueryWrapper<SalesQuotation> wrapper = buildQueryWrapper(quotation);
        com.baomidou.mybatisplus.core.metadata.IPage<SalesQuotation> result = quotationMapper.selectPage(page, wrapper);
        fillSourceInquiryNo(result.getRecords());
        fillConvertedOrder(result.getRecords());
        return com.jjx.common.core.page.PageResult.of(result, result.getRecords());
    }

    /**
     * 填充转成单信息（DEV：报价单列表展示订单类型——样品单/销售订单/未转）
     */
    private void fillConvertedOrder(List<SalesQuotation> quotations) {
        if (quotations == null || quotations.isEmpty()) {
            return;
        }
        java.util.List<Long> orderIds = quotations.stream()
                .map(SalesQuotation::getConvertedOrderId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .collect(java.util.stream.Collectors.toList());
        if (orderIds.isEmpty()) {
            return;
        }
        try {
            java.util.Map<Long, com.jjx.sales.domain.entity.SalesOrder> map = orderMapper.selectBatchIds(orderIds).stream()
                    .collect(java.util.stream.Collectors.toMap(com.jjx.sales.domain.entity.SalesOrder::getOrderId, o -> o, (a, b) -> a));
            for (SalesQuotation q : quotations) {
                if (q.getConvertedOrderId() == null) {
                    continue;
                }
                com.jjx.sales.domain.entity.SalesOrder o = map.get(q.getConvertedOrderId());
                if (o != null) {
                    q.setConvertedOrderType(o.getOrderType());
                    q.setConvertedOrderNo(o.getOrderNo());
                }
            }
        } catch (Exception e) {
            log.warn("填充转成单信息失败: {}", e.getMessage());
        }
    }

    /**
     * 填充来源询价单号（DEV-590）：按 traceId 批量关联 sales_inquiry
     */
    private void fillSourceInquiryNo(List<SalesQuotation> quotations) {
        if (quotations == null || quotations.isEmpty()) {
            return;
        }
        List<String> traceIds = quotations.stream()
            .map(SalesQuotation::getTraceId)
            .filter(t -> t != null && !t.isEmpty())
            .distinct()
            .collect(Collectors.toList());
        if (traceIds.isEmpty()) {
            return;
        }
        List<SalesInquiry> inquiries = salesInquiryMapper.selectList(
            new LambdaQueryWrapper<SalesInquiry>()
                .in(SalesInquiry::getTraceId, traceIds)
                .eq(SalesInquiry::getDeleted, 0));
        Map<String, String> traceToInquiryNo = inquiries.stream()
            .filter(i -> i.getTraceId() != null)
            .collect(Collectors.toMap(SalesInquiry::getTraceId, SalesInquiry::getInquiryNo, (a, b) -> a));
        for (SalesQuotation q : quotations) {
            if (q.getTraceId() != null) {
                q.setSourceInquiryNo(traceToInquiryNo.get(q.getTraceId()));
            }
        }
    }

    /**
     * 构建查询条件
     */
    private LambdaQueryWrapper<SalesQuotation> buildQueryWrapper(SalesQuotation quotation) {
        LambdaQueryWrapper<SalesQuotation> wrapper = Wrappers.lambdaQuery();

        // 根据报价单号查询
        if (quotation.getQuotationNo() != null && !quotation.getQuotationNo().isEmpty()) {
            wrapper.like(SalesQuotation::getQuotationNo, quotation.getQuotationNo());
        }

        // 根据客户名称查询
        if (quotation.getCustomerName() != null && !quotation.getCustomerName().isEmpty()) {
            wrapper.like(SalesQuotation::getCustomerName, quotation.getCustomerName());
        }

        // 根据报价状态查询
        if (quotation.getQuotationStatus() != null) {
            wrapper.eq(SalesQuotation::getQuotationStatus, quotation.getQuotationStatus());
        }

        // 根据销售员查询
        if (quotation.getSalesPersonId() != null) {
            wrapper.eq(SalesQuotation::getSalesPersonId, quotation.getSalesPersonId());
        }

        // 按来源询价单号过滤（DEV-590补充：traceId 关联 sales_inquiry，参数化查询防注入）
        if (quotation.getInquiryNo() != null && !quotation.getInquiryNo().isEmpty()) {
            List<SalesInquiry> matched = salesInquiryMapper.selectList(
                    new LambdaQueryWrapper<SalesInquiry>()
                            .like(SalesInquiry::getInquiryNo, quotation.getInquiryNo())
                            .eq(SalesInquiry::getDeleted, 0));
            List<String> traceIds = matched.stream()
                    .map(SalesInquiry::getTraceId)
                    .filter(t -> t != null && !t.isEmpty())
                    .distinct()
                    .collect(Collectors.toList());
            if (traceIds.isEmpty()) {
                wrapper.eq(SalesQuotation::getQuotationId, -1L);
            } else {
                wrapper.in(SalesQuotation::getTraceId, traceIds);
            }
        }

        // 未删除的数据
        wrapper.eq(SalesQuotation::getDeleted, 0);

        // 按创建时间倒序排序
        wrapper.orderByDesc(SalesQuotation::getCreateTime).orderByDesc(SalesQuotation::getQuotationId);

        return wrapper;
    }

    /**
     * 根据ID查询销售报价单
     */
    @Override
    public SalesQuotation selectQuotationById(Long quotationId) {
        SalesQuotation quotation = quotationMapper.selectById(quotationId);
        if (quotation == null || quotation.getDeleted() == 1) {
            throw new BusinessException("报价单不存在或已被删除");
        }
        fillQuotationItems(quotation);
        return quotation;
    }

    /**
     * 填充报价单明细
     */
    private void fillQuotationItems(SalesQuotation quotation) {
        if (quotation == null) return;
        List<SalesQuotationItem> items = quotationItemMapper.selectList(
                new LambdaQueryWrapper<SalesQuotationItem>()
                        .eq(SalesQuotationItem::getQuotationId, quotation.getQuotationId())
                        .orderByAsc(SalesQuotationItem::getItemOrder)
        );
        quotation.setItems(items);
    }

    @Override
    public java.util.List<com.jjx.sales.domain.entity.SalesQuotationItem> getItems(Long quotationId) {
        return quotationItemMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesQuotationItem>()
                        .eq(com.jjx.sales.domain.entity.SalesQuotationItem::getQuotationId, quotationId)
                        .orderByAsc(com.jjx.sales.domain.entity.SalesQuotationItem::getItemOrder));
    }

    /**
     * 新增销售报价单
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long insertQuotation(SalesQuotationAddDTO dto) {

        SalesQuotation quotation = quotationConverter.toEntity(dto);
        validateCustomerProducts(quotation, null);
        // 销售负责人默认当前登录用户（2026-08-08）
        if (quotation.getSalesPersonId() == null) {
            quotation.setSalesPersonId(SecurityUtils.getUserId());
        }
        if (!org.apache.commons.lang3.StringUtils.isNotBlank(quotation.getSalesPersonName())) {
            String realName = SecurityUtils.getRealName();
            quotation.setSalesPersonName(SecurityUtils.getDisplayName());
        }
        // 自动生成报价单号（未传入时，DEV-601修复：原逻辑只校验不生成，导致新增保存报错）
        if (quotation.getQuotationNo() == null || quotation.getQuotationNo().isEmpty()) {
            quotation.setQuotationNo(redisSequenceService.generateBusinessNumberByType(
                    "quotation", "QT", "yyMMdd", 3));
        }
        // 检查报价单号是否唯一
        if (!checkQuotationNoUnique(quotation.getQuotationNo())) {
            throw new BusinessException("报价单号已存在");
        }

        // 自动生成链路追踪ID（未传入时）
        if (quotation.getTraceId() == null || quotation.getTraceId().isEmpty()) {
            quotation.setTraceId(java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        }

        // 设置默认值
        if (quotation.getQuotationStatus() == null) {
            quotation.setQuotationStatus(QuotationStatus.DRAFT.getValue()); // 草稿状态
        }

        // valid_until 为数据库必填字段。手工新增或其他调用方未传日期时，
        // 统一按报价日期起 30 天生成，避免 MyBatis-Plus 省略 null 字段导致插入失败。
        if (quotation.getQuotationDate() == null) {
            quotation.setQuotationDate(LocalDate.now());
        }
        if (quotation.getValidUntil() == null) {
            quotation.setValidUntil(quotation.getQuotationDate().plusDays(30));
        }

        if (quotation.getCurrency() == null || quotation.getCurrency().isEmpty()) {
            quotation.setCurrency("CNY");
        }

        if (quotation.getExchangeRate() == null) {
            quotation.setExchangeRate(java.math.BigDecimal.valueOf(1.0000));
        }

        if (quotation.getSubtotalAmount() == null) {
            quotation.setSubtotalAmount(java.math.BigDecimal.ZERO);
        }

        if (quotation.getTotalAmount() == null) {
            quotation.setTotalAmount(java.math.BigDecimal.ZERO);
        }

        if (quotation.getShippingFee() == null) {
            quotation.setShippingFee(java.math.BigDecimal.ZERO);
        }

        if (quotation.getFinalAmount() == null) {
            quotation.setFinalAmount(java.math.BigDecimal.ZERO);
        }

        if (quotation.getTaxRate() == null) {
            quotation.setTaxRate(java.math.BigDecimal.ZERO);
        }

        if (quotation.getTaxAmount() == null) {
            quotation.setTaxAmount(java.math.BigDecimal.ZERO);
        }

        if (quotation.getDiscountAmount() == null) {
            quotation.setDiscountAmount(java.math.BigDecimal.ZERO);
        }

        int rows = quotationMapper.insert(quotation);
        // 明细编码重复防线（2026-09-02：同码会导致两行指向同一草稿产品）
        validateItemCodeUnique(quotation.getItems());
        // 新产品随报价建档，两种报价类型共用
        ensureDraftProducts(quotation);
        // 保存报价单明细（自动汇总金额：税率百分数÷100 算税额，total=subtotal+tax，final=total-折扣）
        saveQuotationItems(quotation.getQuotationId(), quotation.getItems(),
                quotation.getTaxRate(), quotation.getDiscountAmount());
        // 附件落定（dev-20261016-066）：明细产品 id 已回填/建档，此时建引用并把草稿行转正；
        // 任一条（缺类型/附件不存在/无权/产品不属于本单）抛业务异常 ⇒ 整单回滚，不留半成功。
        bindQuotationAttachments(quotation, dto.getAttachments());
        // 返回新报价单 ID（2026-09-02：前端保存后不关弹窗，需凭 ID 续改/挂资料）
        return quotation.getQuotationId();
    }

    private static Integer deliveryDays(java.time.LocalDate base, java.time.LocalDate estimated) {
        if (base == null || estimated == null) return null;
        long days = java.time.temporal.ChronoUnit.DAYS.between(base, estimated);
        return days > 0 ? (int) days : null;
    }

    /** 已有产品始终校验客户归属；报价阶段不再限制产品发布状态（dev-20261019-012）。 */
    private void validateCustomerProducts(SalesQuotation quotation, SalesQuotation existing) {
        if (quotation.getItems() == null) return;
        for (SalesQuotationItem item : quotation.getItems()) {
            // 交期以「预计交期」为唯一真源：天数由 预计交期 − 报价日期 推算，客户端传值一律忽略（dev-20261028-016）
            item.setDeliveryDays(deliveryDays(quotation.getQuotationDate(), item.getEstimatedDeliveryDate()));
            if (item.getProductId() == null && item.getProductDraft() != null) {
                // 行内新建产品：编码是预览号，保存时统一分配真实号并复用产品管理新增入口建档（dev-20261216-035）。
                if (item.getProductName() == null || item.getProductName().isBlank()) item.setProductName(item.getProductCode());
                continue;
            }
            if (item.getProductId() == null && item.getProductCode() != null && !item.getProductCode().isBlank()) {
                Product matched = productMapper.selectOne(new LambdaQueryWrapper<Product>()
                        .eq(Product::getProductCode, item.getProductCode().trim()).last("LIMIT 1"));
                if (matched != null) item.setProductId(matched.getProductId());
            }
            if (item.getProductId() == null) {
                if (item.getProductCode() == null || item.getProductCode().isBlank()
                        || item.getProductName() == null || item.getProductName().isBlank()) {
                    throw new BusinessException("新产品编码和名称不能为空");
                }
                item.setProductCode(item.getProductCode().trim());
                continue;
            }
            // dev-20261019-012：报价阶段不再要求产品已发布（开发中/待审核/驳回等也可报价），
            // 只校验客户归属；生产就绪由转订单/生产入口负责（与订单草稿口径一致）。
            Product product = productCustomerValidator.validateBelongsToCustomer(item.getProductId(), quotation.getCustomerId());
            if (product != null) {
                if (item.getProductCode() != null && !item.getProductCode().isBlank()
                        && !product.getProductCode().equals(item.getProductCode().trim())) {
                    throw new BusinessException("产品编码与所选产品不一致");
                }
                item.setProductCode(product.getProductCode());
                // 已有产品名称取档案，防止前端切换产品后携带另一产品的旧名称。
                if (org.apache.commons.lang3.StringUtils.isNotBlank(product.getProductName())) {
                    item.setProductName(product.getProductName());
                }
            }
        }
    }

    private void validateItemCodeUnique(List<SalesQuotationItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (SalesQuotationItem item : items) {
            if (item.getProductCode() == null || item.getProductCode().isBlank()) {
                continue;
            }
            String code = item.getProductCode().trim();
            if (!seen.add(code)) {
                throw new BusinessException("明细产品编码重复：" + code + "，请重新生成");
            }
        }
    }

    private void ensureDraftProducts(SalesQuotation quotation) {
        if (quotation.getItems() == null) return;
        Long customerId = quotation.getCustomerId();
        java.util.List<com.jjx.product.domain.dto.ProductDTO> drafts = new java.util.ArrayList<>();
        for (SalesQuotationItem item : quotation.getItems()) {
            if (item.getProductId() == null && item.getProductDraft() != null) {
                // 与订单/打样共用同一草稿整理口径；编码与序号由服务端按客户结构分配。
                drafts.add(com.jjx.product.service.ProductDraftFactory.fromForm(customerId, item.getProductDraft(),
                        item.getProductCode(), item.getProductName(), item.getUnit(), item.getSerialNo(),
                        item.getPanelType(), item.getPanelFeature(), item.getCircuitType(), item.getCircuitFeature()));
            }
        }
        if (!drafts.isEmpty()) productService.allocateOrderDraftSerials(customerId, drafts);
        int draftIndex = 0;
        for (SalesQuotationItem item : quotation.getItems()) {
            if (item.getProductId() != null) continue;
            Long pid;
            if (item.getProductDraft() != null) {
                var draft = drafts.get(draftIndex++);
                // 复用产品管理新增入口，由服务器按真实客户和结构重新生成编码。
                pid = productService.addProduct(draft);
                if (pid != null) item.setProductCode(draft.getProductCode());
            } else if (item.getProductCode() != null && !item.getProductCode().isBlank()) {
                // 兼容旧前端：只有编码时仍走轻量草稿建档入口（询价/转报价）。
                pid = productService.ensureDraftProduct(
                        item.getProductCode(), item.getProductName(), item.getUnit(), "quotation",
                        customerId,
                        item.getSerialNo(), item.getPanelType(), item.getPanelFeature(),
                        item.getCircuitType(), item.getCircuitFeature());
                if (pid == null) throw new BusinessException("报价产品建档失败：" + item.getProductCode());
            } else {
                continue;
            }
            if (pid == null) throw new BusinessException("报价产品建档失败：" + item.getProductCode());
            Product product = productCustomerValidator.validateBelongsToCustomer(pid, customerId);
            if (product != null && org.apache.commons.lang3.StringUtils.isNotBlank(product.getProductName())) {
                item.setProductName(product.getProductName());
            }
            if (product != null && org.apache.commons.lang3.StringUtils.isNotBlank(product.getProductCode())) {
                item.setProductCode(product.getProductCode());
            }
            item.setProductId(pid);
            item.setProductDraft(null);
        }
    }

    /**
     * 报价保存（新增 dev-20261016-066 / 编辑 dev-20261016-081）时把随单附件落定。
     *
     * 口径（jjx-docs/reference/attachment-refactor-decisions-dev-20261016-001.md §2/§4/§5）：
     * 1）保存单据 = 建引用 + 草稿行转正（原子）——转正唯一入口是 {@link AttachmentRefService#create}，
     *    本方法不写第二套转正 SQL；来源单号由 create 按来源自证取得，不在此传。
     * 2）归属 = 报价单 + 产品：产品 id 优先取入参，缺失则按明细编码回填（未建档产品已在
     *    {@link #ensureDraftProducts} 建档、标准单在 {@link #saveQuotationItems} 按码兜底）。
     * 3）缺 attachmentId / documentType 一律抛业务异常（服务层兜底，与 Controller 校验同口径）。
     * 4）本方法分别在 {@link #insertQuotation} 与 {@link #updateQuotation} 的
     *    {@code @Transactional(rollbackFor = Exception.class)} 内执行：
     *    任一条失败直接抛出 ⇒ 整单回滚，禁止 try-catch 吞掉造成「单据存了、附件没落」的半成功。
     */
    private void bindQuotationAttachments(SalesQuotation quotation,
                                          List<SalesQuotationAddDTO.QuotationAttachmentDTO> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return;
        }
        for (int i = 0; i < attachments.size(); i++) {
            SalesQuotationAddDTO.QuotationAttachmentDTO attachment = attachments.get(i);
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
        // 明细产品 id：编码 → productId（此时明细已保存，productId 已建档/回填）
        Map<String, Long> productIdByCode = new HashMap<>();
        if (quotation.getItems() != null) {
            for (SalesQuotationItem item : quotation.getItems()) {
                if (item.getProductCode() == null || item.getProductCode().isBlank() || item.getProductId() == null) {
                    continue;
                }
                productIdByCode.putIfAbsent(item.getProductCode().trim(), item.getProductId());
            }
        }
        int sortOrder = 0;
        for (SalesQuotationAddDTO.QuotationAttachmentDTO attachment : attachments) {
            String productCode = attachment.getProductCode() == null ? null : attachment.getProductCode().trim();
            if (productCode != null && productCode.isEmpty()) {
                productCode = null;
            }
            Long productId = attachment.getProductId();
            if (productId == null && productCode != null) {
                productId = productIdByCode.get(productCode);
                if (productId == null) {
                    throw new BusinessException("附件产品编码不属于当前报价单明细: " + productCode);
                }
            }
            if (productId != null && productCode != null
                    && !productId.equals(productIdByCode.get(productCode))) {
                throw new BusinessException("附件产品ID与编码不一致，不能混用其他产品资料");
            }
            if (productId != null) {
                boolean belongsToQuotation = false;
                if (quotation.getItems() != null) {
                    for (SalesQuotationItem item : quotation.getItems()) {
                        if (productId.equals(item.getProductId())) {
                            belongsToQuotation = true;
                            break;
                        }
                    }
                }
                if (!belongsToQuotation) {
                    throw new BusinessException("附件产品不属于当前报价单明细");
                }
            }
            AttachmentRefDTO ref = new AttachmentRefDTO();
            ref.setAttachmentId(attachment.getAttachmentId());
            ref.setSourceType("quotation");
            ref.setSourceId(quotation.getQuotationId());
            ref.setProductId(productId);
            ref.setProductCode(productCode);
            ref.setDocumentType(attachment.getDocumentType().trim());
            ref.setSortOrder(sortOrder++);
            attachmentRefService.create(ref);
        }
    }

    /**
     * 修改销售报价单
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SalesQuotationEditVO updateQuotation(SalesQuotation quotation) {
        // 检查报价单是否存在
        SalesQuotation existingQuotation = selectQuotationById(quotation.getQuotationId());
        if (existingQuotation == null) {
            throw new BusinessException("报价单不存在");
        }
        validateCustomerProducts(quotation, existingQuotation);

        // 检查报价单号是否唯一（排除自身）
        if (quotation.getQuotationNo() != null && !quotation.getQuotationNo().equals(existingQuotation.getQuotationNo())) {
            if (!checkQuotationNoUnique(quotation.getQuotationNo())) {
                throw new BusinessException("报价单号已存在");
            }
        }

        int rows = quotationMapper.updateById(quotation);
        // 明细编码重复防线（2026-09-02：同码会导致两行指向同一草稿产品）
        validateItemCodeUnique(quotation.getItems());
        // 新产品随报价建档，两种报价类型共用
        ensureDraftProducts(quotation);
        // DEV-1116：更新未携带明细时跳过"先删后插"，避免误删明细且表头不重算
        if (quotation.getItems() == null || quotation.getItems().isEmpty()) {
            log.info("报价单[{}]更新未携带明细，跳过明细重写", quotation.getQuotationId());
        } else {
            // 先删后插，更新报价单明细
            quotationItemMapper.delete(new LambdaQueryWrapper<SalesQuotationItem>()
                    .eq(SalesQuotationItem::getQuotationId, quotation.getQuotationId()));
            saveQuotationItems(quotation.getQuotationId(), quotation.getItems(),
                    quotation.getTaxRate(), quotation.getDiscountAmount());
        }

        // 附件落定（dev-20261016-081）：编辑保存与新增同口径——随单附件在本事务内建引用 / 草稿行转正；
        // 缺 attachmentId/documentType 抛业务异常 ⇒ 整单（含报价单修改）回滚（001 §7-1 方案 A：「落定」只由单据保存负责，新增/修改都走它）。
        bindQuotationAttachments(quotation, quotation.getAttachments());

        SalesQuotation updatedQuotation = selectQuotationById(quotation.getQuotationId());
        List<String> changes = buildQuotationChanges(existingQuotation, updatedQuotation);
        SalesQuotationEditVO result = new SalesQuotationEditVO();
        result.setRows(rows);
        if (quotation.getAttachmentIds() != null && !quotation.getAttachmentIds().isEmpty()) {
            List<Map<String, Object>> attList = attachmentMapper.selectByIds(quotation.getAttachmentIds()).stream()
                .map(attachment -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", attachment.getId());
                    item.put("fileName", attachment.getFileName());
                    return item;
                })
                .toList();
            result.setDetailMessage(OperLogDetailBuilder.build(changes, attList));
        } else {
            result.setDetailMessage(changeRecorder.toDetailJson(changes));
        }
        QuotationStatus updatedStatus = QuotationStatus.getByValue(updatedQuotation.getQuotationStatus());
        result.setBizStatus(updatedStatus != null ? updatedStatus.getLabel() : null);
        result.setTraceId(updatedQuotation.getTraceId());
        return result;
    }

    List<String> buildQuotationChanges(SalesQuotation oldQuotation, SalesQuotation newQuotation) {
        List<String> changes = new ArrayList<>();
        changeRecorder.diff(changes, "报价类型", oldQuotation.getQuotationType(), newQuotation.getQuotationType());
        changeRecorder.diff(changes, "客户", oldQuotation.getCustomerName(), newQuotation.getCustomerName());
        changeRecorder.diff(changes, "联系人", oldQuotation.getContactPerson(), newQuotation.getContactPerson());
        changeRecorder.diff(changes, "联系电话", oldQuotation.getContactPhone(), newQuotation.getContactPhone());
        changeRecorder.diff(changes, "报价日期",
            changeRecorder.fmtDate(oldQuotation.getQuotationDate()),
            changeRecorder.fmtDate(newQuotation.getQuotationDate()));
        changeRecorder.diff(changes, "有效期",
            changeRecorder.fmtDate(oldQuotation.getValidUntil()),
            changeRecorder.fmtDate(newQuotation.getValidUntil()));
        changeRecorder.diff(changes, "币种", oldQuotation.getCurrency(), newQuotation.getCurrency());
        changeRecorder.diffDecimal(changes, "汇率", oldQuotation.getExchangeRate(), newQuotation.getExchangeRate());
        changeRecorder.diffDecimal(changes, "税率", oldQuotation.getTaxRate(), newQuotation.getTaxRate());
        changeRecorder.diffDecimal(changes, "运费", oldQuotation.getShippingFee(), newQuotation.getShippingFee());
        changeRecorder.diffDecimal(changes, "折扣金额", oldQuotation.getDiscountAmount(), newQuotation.getDiscountAmount());
        changeRecorder.diff(changes, "备注", oldQuotation.getRemark(), newQuotation.getRemark());
        changeRecorder.diff(changes, "销售负责人", oldQuotation.getSalesPersonName(), newQuotation.getSalesPersonName());
        diffQuotationItems(changes, oldQuotation.getItems(), newQuotation.getItems());
        return changes;
    }

    private void diffQuotationItems(List<String> changes, List<SalesQuotationItem> oldItems,
                                    List<SalesQuotationItem> newItems) {
        Map<String, SalesQuotationItem> oldMap = indexQuotationItems(oldItems);
        Map<String, SalesQuotationItem> newMap = indexQuotationItems(newItems);
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(oldMap.keySet());
        keys.addAll(newMap.keySet());
        for (String key : keys) {
            SalesQuotationItem oldItem = oldMap.get(key);
            SalesQuotationItem newItem = newMap.get(key);
            if (oldItem == null) {
                changes.add("新增明细[" + itemLabel(newItem) + "]");
                continue;
            }
            if (newItem == null) {
                changes.add("删除明细[" + itemLabel(oldItem) + "]");
                continue;
            }
            String prefix = "明细[" + itemLabel(newItem) + "]";
            changeRecorder.diff(changes, prefix + "产品名称", oldItem.getProductName(), newItem.getProductName());
            changeRecorder.diff(changes, prefix + "数量", oldItem.getQuantity(), newItem.getQuantity());
            changeRecorder.diffDecimal(changes, prefix + "单价", oldItem.getUnitPrice(), newItem.getUnitPrice());
            changeRecorder.diff(changes, prefix + "单位", oldItem.getUnit(), newItem.getUnit());
            changeRecorder.diff(changes, prefix + "交期天数", oldItem.getDeliveryDays(), newItem.getDeliveryDays());
            changeRecorder.diff(changes, prefix + "预计交期",
                changeRecorder.fmtDate(oldItem.getEstimatedDeliveryDate()),
                changeRecorder.fmtDate(newItem.getEstimatedDeliveryDate()));
            changeRecorder.diff(changes, prefix + "自定义要求", oldItem.getCustomRequirements(), newItem.getCustomRequirements());
            changeRecorder.diff(changes, prefix + "Logo要求", oldItem.getLogoRequirement(), newItem.getLogoRequirement());
            changeRecorder.diff(changes, prefix + "认证要求", oldItem.getCertificationRequirement(), newItem.getCertificationRequirement());
            changeRecorder.diff(changes, prefix + "按键数", oldItem.getKeyCount(), newItem.getKeyCount());
            changeRecorder.diffDecimal(changes, prefix + "宽度", oldItem.getWidth(), newItem.getWidth());
            changeRecorder.diffDecimal(changes, prefix + "高度", oldItem.getHeight(), newItem.getHeight());
            changeRecorder.diffDecimal(changes, prefix + "厚度", oldItem.getThickness(), newItem.getThickness());
            changeRecorder.diff(changes, prefix + "材料", oldItem.getMaterialType(), newItem.getMaterialType());
            changeRecorder.diff(changes, prefix + "颜色", oldItem.getColor(), newItem.getColor());
            changeRecorder.diff(changes, prefix + "线路类型", oldItem.getCircuitType(), newItem.getCircuitType());
            changeRecorder.diff(changes, prefix + "连接器", oldItem.getConnectorType(), newItem.getConnectorType());
        }
    }

    private Map<String, SalesQuotationItem> indexQuotationItems(List<SalesQuotationItem> items) {
        Map<String, SalesQuotationItem> indexed = new LinkedHashMap<>();
        Map<String, Integer> occurrences = new HashMap<>();
        if (items == null) {
            return indexed;
        }
        for (SalesQuotationItem item : items) {
            String productCode = item.getProductCode() == null ? "" : item.getProductCode();
            int occurrence = occurrences.merge(productCode, 1, Integer::sum);
            indexed.put(productCode + "#" + occurrence, item);
        }
        return indexed;
    }

    private String itemLabel(SalesQuotationItem item) {
        if (item.getProductCode() != null && !item.getProductCode().isBlank()) {
            return item.getProductCode();
        }
        return item.getProductName() == null ? "未命名产品" : item.getProductName();
    }

    /**
     * 批量保存报价单明细（金额汇总参考销售订单口径：
     * subtotal=行合计；tax=subtotal×税率÷100（税率存百分数）；total=subtotal+tax+运费（含税）；final=total-折扣）
     */
    private void saveQuotationItems(Long quotationId, List<SalesQuotationItem> items,
                                    BigDecimal taxRate, BigDecimal discountAmount) {
        if (quotationId == null || items == null || items.isEmpty()) {
            return;
        }
        for (SalesQuotationItem item : items) {
            item.setItemId(null);
            item.setQuotationId(quotationId);
            // 2026-09-02：编码参数（serial_no/panel_type/panel_feature/circuit_type/circuit_feature）已弃用不落库
            // （参数随建档写入 product.spec_json，明细只存 product_id 引用）；置空避免写库
            item.setSerialNo(null);
            item.setPanelType(null);
            item.setPanelFeature(null);
            item.setCircuitType(null);
            item.setCircuitFeature(null);
            // 兑底：标准单明细有产品编码但缺 productId 时回填（前端漏传/旧数据）
            if (item.getProductId() == null && item.getProductCode() != null && !item.getProductCode().isEmpty()) {
                try {
                    Product matched = productMapper.selectOne(new LambdaQueryWrapper<Product>()
                            .eq(Product::getProductCode, item.getProductCode()).last("LIMIT 1"));
                    if (matched != null) {
                        item.setProductId(matched.getProductId());
                    }
                } catch (Exception e) {
                    log.warn("回填报价明细产品ID失败: {}", e.getMessage());
                }
            }
            if (item.getQuantity() == null) item.setQuantity(1);
            if (item.getUnitPrice() == null) item.setUnitPrice(java.math.BigDecimal.ZERO);
            // 自动计算行金额 = 数量 × 单价
            if (item.getAmount() == null) {
                item.setAmount(java.math.BigDecimal.valueOf(item.getQuantity().longValue())
                        .multiply(item.getUnitPrice()));
            }
            if (item.getUnit() == null) item.setUnit("PCS");
            if (item.getItemOrder() == null) item.setItemOrder(0);
            quotationItemMapper.insert(item);
        }
        // DEV-1116：统一走重算方法汇总表头金额（口径：subtotal=Σ行金额；tax=subtotal×税率%÷100；total=subtotal+tax+运费；final=total-折扣≥0）
        recalcQuotationAmounts(quotationId);
    }

    /**
     * 按当前明细重算报价单表头金额（DEV-1116）
     * 提交审核/发送前兑底调用，保证明细有金额时表头金额一致，不再误报"报价金额必须大于0"
     * 口径（对齐销售订单）：subtotal=Σ行金额；tax=subtotal×税率%÷100；total=subtotal+tax+运费；final=total-折扣≥0
     */
    @Override
    public void recalcQuotationAmounts(Long quotationId) {
        if (quotationId == null) {
            return;
        }
        try {
            java.util.List<SalesQuotationItem> items = quotationItemMapper.selectList(
                    new LambdaQueryWrapper<SalesQuotationItem>()
                            .eq(SalesQuotationItem::getQuotationId, quotationId));
            java.math.BigDecimal subtotal = java.math.BigDecimal.ZERO;
            if (items != null) {
                for (SalesQuotationItem it : items) {
                    subtotal = subtotal.add(it.getAmount() != null ? it.getAmount() : java.math.BigDecimal.ZERO);
                }
            }
            SalesQuotation q = quotationMapper.selectById(quotationId);
            if (q == null) {
                return;
            }
            BigDecimal rate = q.getTaxRate() != null ? q.getTaxRate() : java.math.BigDecimal.ZERO;
            BigDecimal tax = subtotal.multiply(rate)
                    .divide(java.math.BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
            BigDecimal shipping = q.getShippingFee() != null ? q.getShippingFee() : java.math.BigDecimal.ZERO;
            BigDecimal total = subtotal.add(tax).add(shipping); // 含税总价（含运费）
            BigDecimal discount = q.getDiscountAmount() != null ? q.getDiscountAmount() : java.math.BigDecimal.ZERO;
            BigDecimal finalAmount = total.subtract(discount).max(java.math.BigDecimal.ZERO);

            SalesQuotation upd = new SalesQuotation();
            upd.setQuotationId(quotationId);
            upd.setSubtotalAmount(subtotal);
            upd.setTaxAmount(tax);
            upd.setTotalAmount(total);
            upd.setDiscountAmount(discount);
            upd.setFinalAmount(finalAmount);
            quotationMapper.updateById(upd);
        } catch (Exception e) {
            log.warn("重算报价单金额失败: {}", e.getMessage());
        }
    }

    /**
     * 删除销售报价单
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteQuotationById(Long quotationId) {
        SalesQuotation quotation = selectQuotationById(quotationId);
        if (quotation == null) {
            throw new BusinessException("报价单不存在");
        }

        // 检查报价单状态：已发送/待审核/已审核/已确认/已完成/改单中的报价单不能删除（DEV-594 补待审核/已审核）
        if (QuotationStatus.SENT.getValue().equals(quotation.getQuotationStatus())
                || QuotationStatus.PENDING_REVIEW.getValue().equals(quotation.getQuotationStatus())
                || QuotationStatus.APPROVED.getValue().equals(quotation.getQuotationStatus())
                || QuotationStatus.ACCEPTED.getValue().equals(quotation.getQuotationStatus())
                || QuotationStatus.COMPLETED.getValue().equals(quotation.getQuotationStatus())
                || QuotationStatus.MODIFYING.getValue().equals(quotation.getQuotationStatus())) {
            throw new BusinessException("已发送、待审核、已审核、已确认、已完成或改单中的报价单不能删除");
        }

        // 附件清理必须放在主表逻辑删**之前**（dev-20261016-052）：
        // deleteAttachmentsByBiz 第一步是 AttachmentSourcePolicy.check 的来源自证，其 SQL 要求 deleted=0；
        // 主表先置 deleted=1 会让它查不到来源 → 抛「业务来源不存在或不唯一」，而该异常从 @Transactional
        // 代理穿出会把本事务标 rollback-only，外层 catch 吞掉后提交时仍抛 UnexpectedRollbackException，
        // 导致整单删除回滚（2026-10-16 实测 quotationId=2）。与报价单有没有附件无关。
        try {
            sysAttachmentService.deleteAttachmentsByBiz("quotation", quotationId);
        } catch (Exception e) {
            // 说明：此处吞掉异常并不能「不影响主表删除」——共享事务已被标 rollback-only，本次删除会整体回滚。
            // 日志必须写明后果，否则失败后从日志看不出真实结果。
            log.warn("报价单附件清理失败（本次删除将整体回滚）: quotationId={}, {}", quotationId, e.getMessage());
        }

        // 逻辑删除（MP @TableLogic：deleteById 自动 SET deleted=1 WHERE id AND deleted=0）
        // 注意：不能 setDeleted(1)+updateById —— MP 逻辑删除字段不参与 UPDATE SET，那样 deleted 不会变
        int rows = quotationMapper.deleteById(quotationId);

        // 连带清理：明细与流转记录（子表无 deleted 字段，物理删除）
        java.util.List<Long> deletedProductIds = new java.util.ArrayList<>();
        try {
            java.util.List<SalesQuotationItem> items = quotationItemMapper.selectList(
                    new LambdaQueryWrapper<SalesQuotationItem>().eq(SalesQuotationItem::getQuotationId, quotationId));
            for (SalesQuotationItem item : items) {
                if (item.getProductId() != null) deletedProductIds.add(item.getProductId());
            }
            quotationItemMapper.delete(new LambdaQueryWrapper<SalesQuotationItem>()
                    .eq(SalesQuotationItem::getQuotationId, quotationId));
            quotationFlowMapper.delete(new LambdaQueryWrapper<SalesQuotationFlow>()
                    .eq(SalesQuotationFlow::getQuotationId, quotationId));
        } catch (Exception e) {
            // 子表清理失败不影响主表删除结果，记录日志
            log.warn("删除报价单子表数据失败: quotationId={}, {}", quotationId, e.getMessage());
        }
        // 作废联动：清理报价建档的草稿产品（2026-08-08）
        for (Long pid : deletedProductIds) {
            try {
                productService.cleanupDraftProduct(pid, "quotation");
            } catch (Exception e) {
                log.warn("清理报价草稿产品失败: productId={}, err={}", pid, e.getMessage());
            }
        }
        return rows;
    }

    /**
     * 批量删除销售报价单
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int deleteQuotationByIds(Long[] quotationIds) {
        int count = 0;
        for (Long quotationId : quotationIds) {
            count += deleteQuotationById(quotationId);
        }
        return count;
    }

    /**
     * 检查报价单号是否存在
     */
    @Override
    public boolean checkQuotationNoUnique(String quotationNo) {
        LambdaQueryWrapper<SalesQuotation> wrapper = Wrappers.lambdaQuery();
        wrapper.eq(SalesQuotation::getQuotationNo, quotationNo)
               .eq(SalesQuotation::getDeleted, 0);
        Long count = quotationMapper.selectCount(wrapper);
        return count == 0;
    }

    /**
     * 记录状态流转
     */
    private void recordFlow(SalesQuotation quotation, String actionCode, String actionName,
                            Integer fromStatus, Integer toStatus, String remark, List<Long> attachmentRefIds) {
        SalesQuotationFlow flow = new SalesQuotationFlow();
        flow.setQuotationId(quotation.getQuotationId());
        flow.setActionCode(actionCode);
        flow.setActionName(actionName);
        flow.setFromStatus(fromStatus);
        flow.setToStatus(toStatus);
        flow.setOperatorId(SecurityUtils.getUserId());
        flow.setOperatorName(SecurityUtils.getDisplayName());
        flow.setRemark(remark);
        flow.setAttachmentRefIds(AttachmentRefUtils.toJson(attachmentRefIds));
        flow.setCreateTime(LocalDateTime.now());
        if (quotationFlowMapper.insert(flow) != 1) throw new BusinessException("保存报价附件留痕失败");
        // 由本次请求的 @Log 保存精确流水身份；不新增日志，也不按时间猜测关联。
        var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (flow.getFlowId() != null
                && attributes instanceof org.springframework.web.context.request.ServletRequestAttributes servlet) {
            servlet.getRequest().setAttribute("jjx.quotationFlowLog", Map.of(
                    "quotationId", quotation.getQuotationId(), "reviewFlowId", "qf-" + flow.getFlowId()));
        }
    }

    private void validateFlowAttachments(Long quotationId, String legacyIds, List<Long> refIds) {
        AttachmentRefUtils.rejectLegacyField(legacyIds, "请使用附件引用 ID 提交报价资料");
        AttachmentRefUtils.assertRefsBelong(attachmentRefMapper, refIds,
                "quotation", quotationId, "附件引用不属于当前报价单");
    }

    /**
     * 更新报价单状态（客户确认/拒绝，兼容旧调用）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateQuotationStatus(Long quotationId, Integer status, String attachmentIds, List<Long> attachmentRefIds) {
        validateFlowAttachments(quotationId, attachmentIds, attachmentRefIds);
        if (status != null && status == 2) {
            return confirmQuotation(quotationId, attachmentIds, attachmentRefIds);
        }
        if (status != null && status == 3) {
            return rejectQuotation(quotationId, null, attachmentIds, attachmentRefIds);
        }
        SalesQuotation quotation = selectQuotationById(quotationId);
        if (quotation == null) {
            throw new BusinessException("报价单不存在");
        }
        validateStatusTransition(quotation.getQuotationStatus(), status);
        Integer from = quotation.getQuotationStatus();
        quotation.setQuotationStatus(status);
        int rows = quotationMapper.updateById(quotation);
        recordFlow(quotation, "STATUS_CHANGE", "状态变更", from, status, null, attachmentRefIds);
        return rows;
    }

    /**
     * 客户确认报价
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int confirmQuotation(Long quotationId, String attachmentIds, List<Long> attachmentRefIds) {
        validateFlowAttachments(quotationId, attachmentIds, attachmentRefIds);
        int rows = changeToStatus(quotationId, QuotationStatus.ACCEPTED.getValue(), "CUSTOMER_CONFIRM", "客户确认报价", attachmentRefIds, null);
        if (rows > 0) {
            publishQuotationEvent("quotation.confirmed", selectQuotationById(quotationId));
        }
        return rows;
    }

    /**
     * 客户拒绝报价
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int rejectQuotation(Long quotationId, String reason, String attachmentIds, List<Long> attachmentRefIds) {
        validateFlowAttachments(quotationId, attachmentIds, attachmentRefIds);
        int rows = changeToStatus(quotationId, QuotationStatus.REJECTED.getValue(), "CUSTOMER_REJECT", "客户拒绝报价", attachmentRefIds, reason);
        if (rows > 0) {
            publishQuotationEvent("quotation.rejected", selectQuotationById(quotationId));
        }
        return rows;
    }

    /**
     * 报价类事件统一发布（2026-09-21 dev-20260921-013）：
     * 改为手写 payload，带上信封字段 bizNo=报价单号，模板里可以写 {bizNo}（此前只能写内部编号 {bizId}）。
     */
    private void publishQuotationEvent(String eventCode, SalesQuotation quotation) {
        if (quotation == null) {
            return;
        }
        java.util.Map<String, Object> payload = com.jjx.event.EventPublishSupport.payload(
                "quotation", quotation.getQuotationId(), quotation.getQuotationNo());
        payload.put("customerName", quotation.getCustomerName());
        payload.put("quotationStatus", quotation.getQuotationStatus());
        payload.put("finalAmount", quotation.getFinalAmount());
        com.jjx.event.EventPublishSupport.fireAfterCommit(eventPublisher, eventCode, payload);
    }

    /**
     * 已完成报价单改单（回到改单状态，可重新编辑流转）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int modifyQuotation(Long quotationId, String attachmentIds, List<Long> attachmentRefIds) {
        validateFlowAttachments(quotationId, attachmentIds, attachmentRefIds);
        SalesQuotation quotation = selectQuotationById(quotationId);
        if (quotation == null) {
            throw new BusinessException("报价单不存在");
        }
        // 只有已完成状态可以改单
        if (!QuotationStatus.COMPLETED.getValue().equals(quotation.getQuotationStatus())) {
            throw new BusinessException("只有已完成的报价单可以改单");
        }
        Integer from = quotation.getQuotationStatus();
        quotation.setQuotationStatus(QuotationStatus.MODIFYING.getValue());
        int rows = quotationMapper.updateById(quotation);
        recordFlow(quotation, "MODIFY", "改单", from, QuotationStatus.MODIFYING.getValue(), null, attachmentRefIds);
        // 2026-09-21（dev-20260921-009）：报价改单发事件（报价全链里此前唯独「改单」无通知）
        java.util.Map<String, Object> payload = com.jjx.event.EventPublishSupport.payload("quotation", quotationId, quotation.getQuotationNo());
        payload.put("quotationNo", quotation.getQuotationNo());
        payload.put("customerName", quotation.getCustomerName());
        com.jjx.event.EventPublishSupport.fireAfterCommit(eventPublisher, "quotation.modified", payload);
        return rows;
    }

    /**
     * 通用状态变更 + 流转记录
     */
    private int changeToStatus(Long quotationId, Integer targetStatus, String actionCode, String actionName,
                               List<Long> attachmentRefIds, String remark) {
        SalesQuotation quotation = selectQuotationById(quotationId);
        if (quotation == null) {
            throw new BusinessException("报价单不存在");
        }
        validateStatusTransition(quotation.getQuotationStatus(), targetStatus);
        Integer from = quotation.getQuotationStatus();
        quotation.setQuotationStatus(targetStatus);
        int rows = quotationMapper.updateById(quotation);
        recordFlow(quotation, actionCode, actionName, from, targetStatus, remark, attachmentRefIds);
        return rows;
    }

    /**
     * 发送报价单给客户
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int sendQuotation(Long quotationId, String attachmentIds, List<Long> attachmentRefIds) {
        // 双写收口：拒绝老字段（附件 file id），只收附件引用 ID（sys_attachment_ref.id）
        AttachmentRefUtils.rejectLegacyField(attachmentIds, "请使用附件引用 ID 发送报价");
        AttachmentRefUtils.assertRefsBelong(attachmentRefMapper, attachmentRefIds,
                "quotation", quotationId, "附件引用不属于当前报价单");
        SalesQuotation quotation = selectQuotationById(quotationId);
        if (quotation == null) {
            throw new BusinessException("报价单不存在");
        }

        // 只有审核通过(6)状态的报价单可以发送（规则：仅审核通过的报价单才能上传/发送报价）
        if (!QuotationStatus.APPROVED.getValue().equals(quotation.getQuotationStatus())) {
            throw new BusinessException("只有审核通过的报价单可以发送");
        }

        // DEV-1116：发送前按当前明细兑底重算表头金额后重新读取，再校验
        recalcQuotationAmounts(quotationId);
        quotation = selectQuotationById(quotationId);

        // 发送前校验报价单信息完整性（客户/日期/金额，与提交审核一致）
        validateQuotationForReview(quotation);

        // 更新发送信息
        Integer from = quotation.getQuotationStatus();
        quotation.setQuotationStatus(QuotationStatus.SENT.getValue());
        quotation.setSendTime(LocalDateTime.now());
        quotation.setSendMethod("email"); // 默认邮件发送

        int rows = quotationMapper.updateById(quotation);
        // 保存本次动作引用快照，不以单据当前引用列表代替历史证据
        recordFlow(quotation, "SEND", "发送报价", from, QuotationStatus.SENT.getValue(), null, attachmentRefIds);
        publishQuotationEvent("quotation.sent", quotation);
        return rows;
    }

    /**
     * 报价单转为订单
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Object convertToOrder(Long quotationId) {
        return saveQuotationOrder(quotationId, null);
    }

    private SalesQuotation requireConvertibleQuotation(Long id, boolean lock) {
        var query = Wrappers.<SalesQuotation>lambdaQuery().eq(SalesQuotation::getQuotationId, id).eq(SalesQuotation::getDeleted, 0);
        if (lock) query.last("FOR UPDATE");
        var quotation = quotationMapper.selectOne(query);
        if (quotation == null) throw new BusinessException("报价单不存在");
        if (!QuotationStatus.ACCEPTED.getValue().equals(quotation.getQuotationStatus()) || quotation.getConvertedOrderId() != null)
            throw new BusinessException("报价单已变更或已转换，请刷新报价列表");
        return quotation;
    }

    /** 目标来源是否允许该资料类型（只影响复制结果；空类型=普通附件）。 */
    private boolean orderAttachmentSupported(String documentType) {
        return attachmentDocumentTypeService.supports(documentType, "sales_order");
    }

    private List<com.jjx.system.domain.entity.SysAttachmentRef> quotationOrderRefs(Long id) {
        return attachmentRefMapper.selectList(Wrappers.<com.jjx.system.domain.entity.SysAttachmentRef>lambdaQuery()
                .eq(com.jjx.system.domain.entity.SysAttachmentRef::getSourceType, "quotation")
                .eq(com.jjx.system.domain.entity.SysAttachmentRef::getSourceId, id)
                .eq(com.jjx.system.domain.entity.SysAttachmentRef::getDeleted, 0)
                .orderByAsc(com.jjx.system.domain.entity.SysAttachmentRef::getId));
    }

    private String quotationOrderVersion(SalesQuotation q) {
        var rows = quotationItemMapper.selectList(Wrappers.<SalesQuotationItem>lambdaQuery().eq(SalesQuotationItem::getQuotationId, q.getQuotationId()).orderByAsc(SalesQuotationItem::getItemId));
        try {
            byte[] bytes = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules()
                    .writeValueAsBytes(List.of(q, rows, quotationOrderRefs(q.getQuotationId())));
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("无法读取报价转换版本", e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public com.jjx.sales.domain.dto.QuotationOrderDraftDTO getOrderDraft(Long quotationId) {
        var q = requireConvertibleQuotation(quotationId, false);
        var result = new com.jjx.sales.domain.dto.QuotationOrderDraftDTO();
        result.setOrder(buildQuotationOrder(q)); result.setSourceVersion(quotationOrderVersion(q));
        // 目标来源（订单）不支持的报价专用证据：不复制到订单，只在转换页提示（报价侧引用保留）
        var omitted = quotationOrderRefs(q.getQuotationId()).stream()
                .filter(ref -> !orderAttachmentSupported(ref.getDocumentType())).toList();
        result.setOmittedAttachmentCount(omitted.size());
        result.setOmittedAttachmentTypes(omitted.stream()
                .map(ref -> attachmentDocumentTypeService.labelOf(ref.getDocumentType()))
                .filter(java.util.Objects::nonNull).distinct().toList());
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long convertToOrder(Long quotationId, com.jjx.sales.domain.dto.QuotationOrderDraftDTO draft) {
        if (draft == null || draft.getOrder() == null || draft.getSourceVersion() == null) throw new BusinessException("请重新读取报价预填资料");
        return saveQuotationOrder(quotationId, draft);
    }

    private SalesOrderAddDTO buildQuotationOrder(SalesQuotation quotation) {
        Long quotationId = quotation.getQuotationId();

        // 从报价单创建订单
        SalesOrderAddDTO orderDTO = new SalesOrderAddDTO();
        orderDTO.setCustomerId(quotation.getCustomerId());
        orderDTO.setCustomerName(quotation.getCustomerName());
        orderDTO.setOrderDate(new java.util.Date());
        orderDTO.setOrderType(com.jjx.sales.enums.SalesOrderTypeEnum.STANDARD.getCode());
        orderDTO.setContactPerson(quotation.getContactPerson()); orderDTO.setContactPhone(quotation.getContactPhone());
        orderDTO.setSalesManagerId(quotation.getSalesPersonId()); orderDTO.setSalesManagerName(quotation.getSalesPersonName());
        // 报价有效期只约束报价有效性，不能用作订单交货日期。
        orderDTO.setRemark("由报价单[" + quotation.getQuotationNo() + "]转换");
        // 记录来源报价单（正向引用）
        orderDTO.setQuotationId(quotationId);
        // 透传链路追踪ID
        orderDTO.setTraceId(quotation.getTraceId());
        // 金额信息传递（报价单→订单：税率同为百分数口径，直接透传；折扣/运费继承报价，税额由订单按明细重算）
        if (quotation.getSubtotalAmount() != null) orderDTO.setTotalAmount(quotation.getSubtotalAmount());
        if (quotation.getTaxRate() != null) orderDTO.setTaxRate(quotation.getTaxRate());
        if (quotation.getDiscountAmount() != null) orderDTO.setDiscountAmount(quotation.getDiscountAmount());
        if (quotation.getShippingFee() != null) orderDTO.setShippingFee(quotation.getShippingFee());
        // 币种/汇率透传（DEV-605：报价单选外币转订单时币种丢失，订单金额仍为 CNY 口径，币种/汇率仅记录溯源）
        if (quotation.getCurrency() != null) orderDTO.setCurrency(quotation.getCurrency());
        if (quotation.getExchangeRate() != null) orderDTO.setExchangeRate(quotation.getExchangeRate());

        // 报价单明细 → 订单明细
        List<SalesQuotationItem> quotationItems = quotationItemMapper.selectList(
                new LambdaQueryWrapper<SalesQuotationItem>().eq(SalesQuotationItem::getQuotationId, quotationId));
        if (quotationItems != null && !quotationItems.isEmpty()) {
            // 只有全部行给出同一明确交期时自动继承；有缺项/不同日期/仅天数时由销售确认。
            LocalDate commonDate = quotationItems.getFirst().getEstimatedDeliveryDate();
            if (commonDate != null && quotationItems.stream()
                    .allMatch(item -> commonDate.equals(item.getEstimatedDeliveryDate()))) {
                orderDTO.setDeliveryDate(java.util.Date.from(commonDate.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()));
            }
            List<com.jjx.sales.domain.dto.SalesOrderProductDTO> items = new ArrayList<>();
            for (SalesQuotationItem qi : quotationItems) {
                com.jjx.sales.domain.dto.SalesOrderProductDTO item = new com.jjx.sales.domain.dto.SalesOrderProductDTO();
                item.setProductId(qi.getProductId());
                item.setProductCode(qi.getProductCode());
                item.setProductName(qi.getProductName());
                item.setSerialNo(qi.getSerialNo()); item.setPanelType(qi.getPanelType()); item.setPanelFeature(qi.getPanelFeature());
                item.setCircuitType(qi.getCircuitType()); item.setCircuitFeature(qi.getCircuitFeature());
                if (qi.getProductId() != null) {
                    var product = productMapper.selectById(qi.getProductId());
                    if (product != null) item.setSpecification(product.getSpecJson());
                }
                item.setQuantity(qi.getQuantity());
                item.setDeliveryDays(qi.getDeliveryDays());
                item.setEstimatedDeliveryDate(qi.getEstimatedDeliveryDate());
                item.setUnitPrice(qi.getUnitPrice());
                item.setUnit(qi.getUnit());
                item.setAmount(qi.getAmount());
                item.setRemark(qi.getCustomRequirements());
                items.add(item);
            }
            orderDTO.setItems(items);
        }

        orderDTO.setAttachments(quotationOrderRefs(quotationId).stream()
                .filter(ref -> orderAttachmentSupported(ref.getDocumentType()))
                .map(ref -> {
                    var a = new SalesOrderAddDTO.OrderAttachmentDTO(); a.setAttachmentId(ref.getAttachmentId()); a.setDocumentType(ref.getDocumentType());
                    a.setProductId(ref.getProductId()); a.setProductCode(ref.getProductCode()); return a;
                }).toList());
        return orderDTO;
    }

    private Long saveQuotationOrder(Long quotationId, com.jjx.sales.domain.dto.QuotationOrderDraftDTO draft) {
        var quotation = requireConvertibleQuotation(quotationId, true);
        var canonical = buildQuotationOrder(quotation);
        SalesOrderAddDTO orderDTO = draft == null ? canonical : draft.getOrder();
        if (draft != null && !quotationOrderVersion(quotation).equals(draft.getSourceVersion())) throw new BusinessException("报价资料已变化，请重新打开报价转换页面");
        if (!java.util.Objects.equals(orderDTO.getCustomerId(), quotation.getCustomerId())) throw new BusinessException("报价来源客户不能更换");
        orderDTO.setQuotationId(quotationId); orderDTO.setTraceId(quotation.getTraceId());
        orderDTO.setCustomerName(quotation.getCustomerName()); orderDTO.setOrderNo(null);
        orderDTO.setOrderType(com.jjx.sales.enums.SalesOrderTypeEnum.STANDARD.getCode());
        orderDTO.setQuotationConversionValidated(true);
        // 与询价转报价一致：来源附件沿原链路查阅，订单只绑定自己新增的附件。
        // 兼容旧预填请求带回的报价附件ID，避免再次挂为订单来源。
        var sourceAttachmentIds = quotationOrderRefs(quotationId).stream()
                .map(com.jjx.system.domain.entity.SysAttachmentRef::getAttachmentId)
                .collect(java.util.stream.Collectors.toSet());
        orderDTO.setAttachments(orderDTO.getAttachments() == null ? List.of() : orderDTO.getAttachments().stream()
                .filter(a -> !sourceAttachmentIds.contains(a.getAttachmentId()))
                .filter(a -> orderAttachmentSupported(a.getDocumentType())).toList());
        Long orderId = orderService.insertOrder(orderDTO);
        if (orderId == null) throw new BusinessException("订单保存失败，报价转换已回滚");

        // 转订单成功后：报价单状态改为已完成(9)，并回写转换结果（反向引用）
        Integer from = quotation.getQuotationStatus();
        quotation.setQuotationStatus(QuotationStatus.COMPLETED.getValue());
        quotation.setConvertedOrderId(orderId);
        quotation.setConvertTime(LocalDateTime.now());
        if (quotationMapper.updateById(quotation) != 1) throw new BusinessException("报价转换状态保存失败，整单已回滚");
        recordFlow(quotation, "CONVERT_ORDER", "转订单完成", from, QuotationStatus.COMPLETED.getValue(), "转为销售订单，订单号:" + orderId, null);

        // 来源报价附件沿原链路查阅；仅收集实际建立在订单上的引用，不复制来源附件。
        var orderRefIds = attachmentRefMapper.selectList(Wrappers.<com.jjx.system.domain.entity.SysAttachmentRef>lambdaQuery()
                .eq(com.jjx.system.domain.entity.SysAttachmentRef::getSourceType, "sales_order")
                .eq(com.jjx.system.domain.entity.SysAttachmentRef::getSourceId, orderId)
                .eq(com.jjx.system.domain.entity.SysAttachmentRef::getDeleted, 0)).stream()
                .map(com.jjx.system.domain.entity.SysAttachmentRef::getId).toList();
        var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attributes instanceof org.springframework.web.context.request.ServletRequestAttributes servlet) {
            var params = new java.util.HashMap<String, Object>();
            params.put("quotationId", quotationId);
            params.put("attachmentRefIds", orderRefIds);
            params.put("traceId", orderDTO.getTraceId());
            servlet.getRequest().setAttribute("jjx.quotationConversionLog", params);
        }
        publishQuotationEvent("quotation.converted", quotation);
        log.info("报价单{}已转为订单: orderId={}", quotationId, orderId);
        return orderId;
    }

    @Override
    public byte[] exportExcel(Long quotationId) {
        SalesQuotation quotation = selectQuotationById(quotationId);
        if (quotation == null) {
            throw new BusinessException("报价单不存在");
        }
        List<SalesQuotationItem> items = quotationItemMapper.selectList(
                new LambdaQueryWrapper<SalesQuotationItem>().eq(SalesQuotationItem::getQuotationId, quotationId));
        return buildQuotationExcel(quotation, items);
    }

    /** 报价单 PDF 变量（占位符 → 值，行内容拼装） */

    /** 报价单 Excel（单张表单） */
    private byte[] buildQuotationExcel(SalesQuotation q, List<SalesQuotationItem> items) {
        DecimalFormat df = new DecimalFormat("#,##0.00");
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream os = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("报价单");
            int r = 0;
            // 标题
            Row title = sheet.createRow(r++);
            title.createCell(0).setCellValue("报价单 " + (q.getQuotationNo() == null ? "" : q.getQuotationNo()));
            // 单据信息（两列）
            String[][] info = {
                    {"客户名称", q.getCustomerName()}, {"报价日期", String.valueOf(q.getQuotationDate() == null ? "" : q.getQuotationDate())},
                    {"联系人", joinContact(q.getContactPerson(), q.getContactPhone())}, {"有效期至", String.valueOf(q.getValidUntil() == null ? "" : q.getValidUntil())},
                    {"币种", buildCurrency(q)}, {"来源询价", q.getInquiryNo() == null ? "-" : q.getInquiryNo()},
                    {"销售负责人", q.getSalesPersonName() == null ? "-" : q.getSalesPersonName()}, {"备注", q.getRemark() == null ? "" : q.getRemark()},
            };
            for (int i = 0; i < info.length; i += 2) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(info[i][0]);
                row.createCell(1).setCellValue(safe(info[i][1]));
                row.createCell(3).setCellValue(info[i + 1][0]);
                row.createCell(4).setCellValue(safe(info[i + 1][1]));
            }
            r++;
            // 明细表头
            String[] headers = {"序号", "产品编码", "产品名称/规格", "数量", "单位", "单价", "金额"};
            Row head = sheet.createRow(r++);
            for (int i = 0; i < headers.length; i++) {
                head.createCell(i).setCellValue(headers[i]);
            }
            // 明细行
            int idx = 0;
            for (SalesQuotationItem item : items) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(++idx);
                row.createCell(1).setCellValue(safe(item.getProductCode()));
                row.createCell(2).setCellValue(buildItemSpec(item));
                row.createCell(3).setCellValue(item.getQuantity() == null ? 0 : item.getQuantity().doubleValue());
                row.createCell(4).setCellValue(safe(item.getUnit()));
                row.createCell(5).setCellValue(item.getUnitPrice() == null ? 0 : item.getUnitPrice().doubleValue());
                row.createCell(6).setCellValue(item.getAmount() == null ? 0 : item.getAmount().doubleValue());
            }
            r++;
            // 汇总
            String[][] sums = {
                    {"小计", fmt(q.getSubtotalAmount(), df)}, {"税率(%)", q.getTaxRate() == null ? "" : df.format(q.getTaxRate())},
                    {"税额", fmt(q.getTaxAmount(), df)}, {"运费", fmt(q.getShippingFee(), df)},
                    {"折扣", fmt(q.getDiscountAmount(), df)},
                    {"合计", fmt(q.getFinalAmount(), df)},
            };
            for (String[] s : sums) {
                Row row = sheet.createRow(r++);
                row.createCell(5).setCellValue(s[0]);
                row.createCell(6).setCellValue(s[1]);
            }
            // 列宽
            int[] widths = {6, 14, 36, 10, 8, 14, 16};
            for (int i = 0; i < widths.length; i++) {
                sheet.setColumnWidth(i, widths[i] * 256);
            }
            wb.write(os);
            return os.toByteArray();
        } catch (Exception e) {
            throw new BusinessException("报价单Excel生成失败: " + e.getMessage());
        }
    }

    /** 明细规格描述：尺寸×厚度+材质/颜色/线路/连接器/logo/认证（非空拼接） */
    private String buildItemSpec(SalesQuotationItem item) {
        StringBuilder sb = new StringBuilder();
        if (item.getProductName() != null && !item.getProductName().isBlank()) {
            sb.append(item.getProductName());
        }
        StringBuilder spec = new StringBuilder();
        if (item.getWidth() != null && item.getHeight() != null) {
            spec.append(item.getWidth().stripTrailingZeros().toPlainString()).append("×")
                .append(item.getHeight().stripTrailingZeros().toPlainString());
            if (item.getThickness() != null) {
                spec.append("×").append(item.getThickness().stripTrailingZeros().toPlainString());
            }
        }
        appendNonEmpty(spec, item.getMaterialType());
        appendNonEmpty(spec, item.getColor());
        appendNonEmpty(spec, item.getCircuitType());
        appendNonEmpty(spec, item.getConnectorType());
        if (spec.length() > 0) {
            if (sb.length() > 0) {
                sb.append(" / ");
            }
            sb.append(spec);
        }
        if (item.getCustomRequirements() != null && !item.getCustomRequirements().isBlank()) {
            sb.append("\n备注:").append(item.getCustomRequirements());
        }
        return sb.toString();
    }

    private void appendNonEmpty(StringBuilder sb, String v) {
        if (v != null && !v.isBlank()) {
            if (sb.length() > 0) {
                sb.append(" / ");
            }
            sb.append(v);
        }
    }

    private String joinContact(String person, String phone) {
        if (person == null || person.isBlank()) {
            return phone == null ? "" : phone;
        }
        return phone == null || phone.isBlank() ? person : person + " " + phone;
    }

    private String buildCurrency(SalesQuotation q) {
        if (q.getCurrency() == null) {
            return "CNY";
        }
        if (q.getExchangeRate() != null && q.getExchangeRate().compareTo(BigDecimal.ONE) != 0) {
            return q.getCurrency() + " (汇率 " + q.getExchangeRate().stripTrailingZeros().toPlainString() + ")";
        }
        return q.getCurrency();
    }

    private String fmt(BigDecimal v, DecimalFormat df) {
        return v == null ? "" : df.format(v);
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }

    /**
     * 复制报价单
     */
    @Override
    public SalesQuotation copyQuotation(Long quotationId) {
        SalesQuotation original = selectQuotationById(quotationId);
        if (original == null) {
            throw new BusinessException("报价单不存在");
        }

        // 复制接口只准备新增表单数据；真正落库统一由新增接口完成，避免先复制落库、再提交新增造成双记录。
        SalesQuotation copy = new SalesQuotation();
        BeanUtils.copyProperties(original, copy,
                "quotationId", "traceId", "quotationNo", "quotationStatus", "approverId", "approverName",
                "approveTime", "approveRemark", "sendTime", "sendMethod", "sendRemark", "convertedOrderId",
                "convertTime", "deleted", "createBy", "createTime", "updateBy", "updateTime", "remark",
                "items", "attachmentIds", "attachments", "sourceInquiryNo", "inquiryNo",
                "convertedOrderType", "convertedOrderNo", "params");
        String quotationNo = null;
        for (int attempt = 0; attempt < 10; attempt++) {
            String candidate = "COPY_" + redisSequenceService.generateBusinessNumberByType(
                    "quotation", "QT", "yyMMdd", 3);
            if (checkQuotationNoUnique(candidate)) {
                quotationNo = candidate;
                break;
            }
        }
        if (quotationNo == null) {
            throw new BusinessException("生成复制报价单号失败，请重试");
        }
        copy.setQuotationId(null);
        copy.setTraceId(null);
        copy.setQuotationNo(quotationNo);
        copy.setQuotationStatus(QuotationStatus.DRAFT.getValue());
        copy.setRemark("复制自报价单：" + original.getQuotationNo() + "\n" + original.getRemark());
        List<SalesQuotationItem> copiedItems = new ArrayList<>();
        if (original.getItems() != null) {
            for (SalesQuotationItem item : original.getItems()) {
                SalesQuotationItem copiedItem = new SalesQuotationItem();
                BeanUtils.copyProperties(item, copiedItem, "itemId", "quotationId", "createTime", "updateTime");
                copiedItem.setItemId(null);
                copiedItem.setQuotationId(null);
                copiedItems.add(copiedItem);
            }
        }
        copy.setItems(copiedItems);
        return copy;
    }

    /**
     * 提交审核（DEV-1116：校验前按当前明细兑底重算表头金额，避免明细有金额但表头未汇总误报）
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int submitReview(Long quotationId, String attachmentIds, List<Long> attachmentRefIds) {
        // 双写收口：拒绝老字段（附件 file id），只收附件引用 ID（sys_attachment_ref.id）
        AttachmentRefUtils.rejectLegacyField(attachmentIds, "请使用附件引用 ID 提交报价审核");
        AttachmentRefUtils.assertRefsBelong(attachmentRefMapper, attachmentRefIds,
                "quotation", quotationId, "附件引用不属于当前报价单");
        SalesQuotation quotation = selectQuotationById(quotationId);
        if (quotation == null) {
            throw new BusinessException("报价单不存在");
        }

        // 草稿(0)或改单(8)状态的报价单可以提交审核（改单后重新流转）
        if (!QuotationStatus.DRAFT.getValue().equals(quotation.getQuotationStatus())
                && !QuotationStatus.MODIFYING.getValue().equals(quotation.getQuotationStatus())) {
            throw new BusinessException("只有草稿或改单状态的报价单可以提交审核");
        }

        // DEV-1116：按当前明细兑底重算表头金额后重新读取，再校验
        recalcQuotationAmounts(quotationId);
        quotation = selectQuotationById(quotationId);

        // 检查报价单信息是否完整
        validateQuotationForReview(quotation);

        // 更新状态为待审核
        Integer from = quotation.getQuotationStatus();
        quotation.setQuotationStatus(QuotationStatus.PENDING_REVIEW.getValue());
        int rows = quotationMapper.updateById(quotation);
        // 保存本次动作引用快照，不以单据当前引用列表代替历史证据
        recordFlow(quotation, "SUBMIT_REVIEW", "提交审核", from, QuotationStatus.PENDING_REVIEW.getValue(), null, attachmentRefIds);
        publishQuotationEvent("quotation.submitted", quotation);
        return rows;
    }

    /**
     * 审核报价单
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public QuotationStatus reviewQuotation(Long quotationId, Boolean approved, String remark, String attachmentIds, List<Long> attachmentRefIds) {
        validateFlowAttachments(quotationId, attachmentIds, attachmentRefIds);
        SalesQuotation quotation = selectQuotationById(quotationId);
        if (quotation == null) {
            throw new BusinessException("报价单不存在");
        }

        // 只有待审核状态的报价单可以审核
        if (!QuotationStatus.PENDING_REVIEW.getValue().equals(quotation.getQuotationStatus())) {
            throw new BusinessException("只有待审核状态的报价单可以审核");
        }

        // 更新审核信息（从当前登录用户获取，不再硬编码）
        quotation.setApproverId(SecurityUtils.getUserId());
        quotation.setApproverName(SecurityUtils.getDisplayName());
        quotation.setApproveTime(LocalDateTime.now());
        quotation.setApproveRemark(remark);

        Integer from = quotation.getQuotationStatus();
        if (approved) {
            quotation.setQuotationStatus(QuotationStatus.APPROVED.getValue());
        } else {
            quotation.setQuotationStatus(QuotationStatus.REJECTED.getValue());
        }

        int rows = quotationMapper.updateById(quotation);
        recordFlow(quotation, approved ? "APPROVE" : "REJECT", approved ? "审核通过" : "审核驳回",
                from, quotation.getQuotationStatus(), remark, attachmentRefIds);
        if (rows > 0) {
            publishQuotationEvent("quotation.reviewed", quotation);
        }
        // 返回落库后的真实状态：审核结果由入参决定，注解里不能写死，@Log 取 #result.data.label
        return rows > 0 ? QuotationStatus.getByValue(quotation.getQuotationStatus()) : null;
    }

    /**
     * 查询报价单流转记录
     */
    @Override
    public List<SalesQuotationFlow> selectFlowRecords(Long quotationId) {
        return quotationFlowMapper.selectByQuotationId(quotationId);
    }

    /**
     * 导出报价单列表
     */
    @Override
    public byte[] exportQuotationList(SalesQuotation quotation) {
        List<SalesQuotation> list = selectQuotationList(quotation);
        fillSourceInquiryNo(list);
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("报价单列表");
            String[] headers = {"报价单号", "来源询价单", "客户名称", "报价日期", "有效期至", "状态", "币种", "总金额", "销售员", "创建时间"};
            Row header = sheet.createRow(0);
            for (int i = 0; i < headers.length; i++) {
                header.createCell(i).setCellValue(headers[i]);
            }
            int r = 1;
            for (SalesQuotation q : list) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(q.getQuotationNo() == null ? "" : q.getQuotationNo());
                row.createCell(1).setCellValue(q.getSourceInquiryNo() == null ? "" : q.getSourceInquiryNo());
                row.createCell(2).setCellValue(q.getCustomerName() == null ? "" : q.getCustomerName());
                row.createCell(3).setCellValue(q.getQuotationDate() == null ? "" : q.getQuotationDate().toString());
                row.createCell(4).setCellValue(q.getValidUntil() == null ? "" : q.getValidUntil().toString());
                row.createCell(5).setCellValue(quotationStatusLabel(q.getQuotationStatus()));
                row.createCell(6).setCellValue(q.getCurrency() == null ? "" : q.getCurrency());
                row.createCell(7).setCellValue(q.getTotalAmount() == null ? 0d : q.getTotalAmount().doubleValue());
                row.createCell(8).setCellValue(q.getSalesPersonName() == null ? "" : q.getSalesPersonName());
                row.createCell(9).setCellValue(q.getCreateTime() == null ? "" : q.getCreateTime().toString().replace('T', ' '));
            }
            for (int i = 0; i < headers.length; i++) {
                sheet.setColumnWidth(i, 16 * 256);
            }
            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new BusinessException("导出失败: " + e.getMessage());
        }
    }

    /**
     * 报价单状态中文标签（导出用）
     */
    private String quotationStatusLabel(Integer status) {
        if (status == null) return "";
        return switch (status) {
            case 0 -> "草稿";
            case 1 -> "已发送";
            case 2 -> "已确认";
            case 3 -> "已拒绝";
            case 4 -> "已过期";
            case 5 -> "待审核";
            case 6 -> "已审核";
            case 8 -> "改单";
            case 9 -> "已完成";
            default -> String.valueOf(status);
        };
    }

    /**
     * 获取报价单状态选项
     */
    @Override
    public List<Object> getStatusOptions() {
        List<Object> options = new ArrayList<>();
        options.add(new Object() {
            public final Integer value = QuotationStatus.DRAFT.getValue();
            public final String label = "草稿";
        });
        options.add(new Object() {
            public final Integer value = QuotationStatus.SENT.getValue();
            public final String label = "已发送";
        });
        options.add(new Object() {
            public final Integer value = QuotationStatus.ACCEPTED.getValue();
            public final String label = "已接受";
        });
        options.add(new Object() {
            public final Integer value = QuotationStatus.REJECTED.getValue();
            public final String label = "已拒绝";
        });
        options.add(new Object() {
            public final Integer value = QuotationStatus.EXPIRED.getValue();
            public final String label = "已过期";
        });
        options.add(new Object() {
            public final Integer value = QuotationStatus.PENDING_REVIEW.getValue();
            public final String label = "待审核";
        });
        options.add(new Object() {
            public final Integer value = QuotationStatus.APPROVED.getValue();
            public final String label = "已审核";
        });
        return options;
    }

    /**
     * 获取币种选项
     */
    @Override
    public List<Object> getCurrencyOptions() {
        List<Object> options = new ArrayList<>();
        options.add(new Object() {
            public final String value = "CNY";
            public final String label = "人民币";
        });
        options.add(new Object() {
            public final String value = "USD";
            public final String label = "美元";
        });
        options.add(new Object() {
            public final String value = "EUR";
            public final String label = "欧元";
        });
        options.add(new Object() {
            public final String value = "JPY";
            public final String label = "日元";
        });
        options.add(new Object() {
            public final String value = "HKD";
            public final String label = "港币";
        });
        return options;
    }

    /**
     * 获取客户历史报价
     */
    @Override
    public List<SalesQuotation> getCustomerHistory(Long customerId) {
        LambdaQueryWrapper<SalesQuotation> wrapper = Wrappers.lambdaQuery();
        wrapper.eq(SalesQuotation::getCustomerId, customerId)
               .eq(SalesQuotation::getDeleted, 0)
               .orderByDesc(SalesQuotation::getCreateTime);
        return quotationMapper.selectList(wrapper);
    }

    /**
     * 获取报价单统计信息
     */
    @Override
    public Object getQuotationStatistics() {
        // 暂时返回空对象
        Map<String, Object> stats = new HashMap<>();
        List<SalesQuotation> all = quotationMapper.selectList(Wrappers.emptyWrapper());
        stats.put("totalCount", (long) all.size());
        stats.put("totalAmount", all.stream().filter(q -> q.getTotalAmount() != null).mapToDouble(q -> q.getTotalAmount().doubleValue()).sum());
        long draftCount = all.stream().filter(q -> QuotationStatus.DRAFT.getValue().equals(q.getQuotationStatus())).count();
        long sentCount = all.stream().filter(q -> QuotationStatus.SENT.getValue().equals(q.getQuotationStatus())).count();
        long acceptedCount = all.stream().filter(q -> QuotationStatus.ACCEPTED.getValue().equals(q.getQuotationStatus())).count();
        long rejectedCount = all.stream().filter(q -> QuotationStatus.REJECTED.getValue().equals(q.getQuotationStatus())).count();
        long expiredCount = all.stream().filter(q -> QuotationStatus.EXPIRED.getValue().equals(q.getQuotationStatus())).count();
        stats.put("draftCount", draftCount);
        stats.put("sentCount", sentCount);
        stats.put("acceptedCount", acceptedCount);
        stats.put("rejectedCount", rejectedCount);
        stats.put("expiredCount", expiredCount);
        return stats;
    }

    /**
     * 验证状态转换是否合法
     */
    private static void validateStatusTransition(Integer currentStatus, Integer newStatus) {
        // 状态转换规则：
        // draft -> pending_review, sent
        // pending_review -> approved, rejected
        // approved -> sent
        // sent -> accepted, rejected, expired
        // accepted -> completed (转订单) / modifying (改单)
        // completed -> modifying (改单)
        // modifying -> draft (编辑后重新提交)
        // rejected, expired -> draft (重新报价：原单状态流转复活)

        if (QuotationStatus.DRAFT.getValue().equals(currentStatus) && (QuotationStatus.PENDING_REVIEW.getValue().equals(newStatus) || QuotationStatus.SENT.getValue().equals(newStatus))) {
            return;
        }

        if (QuotationStatus.PENDING_REVIEW.getValue().equals(currentStatus) && (QuotationStatus.APPROVED.getValue().equals(newStatus) || QuotationStatus.REJECTED.getValue().equals(newStatus))) {
            return;
        }

        if (QuotationStatus.APPROVED.getValue().equals(currentStatus) && QuotationStatus.SENT.getValue().equals(newStatus)) {
            return;
        }

        if (QuotationStatus.SENT.getValue().equals(currentStatus) && (QuotationStatus.ACCEPTED.getValue().equals(newStatus) || QuotationStatus.REJECTED.getValue().equals(newStatus) || QuotationStatus.EXPIRED.getValue().equals(newStatus))) {
            return;
        }

        if (QuotationStatus.ACCEPTED.getValue().equals(currentStatus) && QuotationStatus.COMPLETED.getValue().equals(newStatus)) {
            return;
        }

        if (QuotationStatus.COMPLETED.getValue().equals(currentStatus) && QuotationStatus.MODIFYING.getValue().equals(newStatus)) {
            return;
        }

        if (QuotationStatus.MODIFYING.getValue().equals(currentStatus) && QuotationStatus.DRAFT.getValue().equals(newStatus)) {
            return;
        }

        // 重新报价：已拒绝/已过期 → 草稿（原单状态流转，保留单号与历史）
        if ((QuotationStatus.REJECTED.getValue().equals(currentStatus) || QuotationStatus.EXPIRED.getValue().equals(currentStatus))
                && QuotationStatus.DRAFT.getValue().equals(newStatus)) {
            return;
        }

        throw new BusinessException("状态转换不合法：从状态" + currentStatus + "转换到状态" + newStatus);
    }

    /**
     * 验证报价单信息是否完整（提交审核/发送报价共用）
     */
    private void validateQuotationForReview(SalesQuotation quotation) {
        if (quotation.getCustomerId() == null) {
            throw new BusinessException("客户信息不能为空");
        }

        if (quotation.getQuotationDate() == null) {
            throw new BusinessException("报价日期不能为空");
        }

        // DEV-1116：报错信息区分"明细已有金额但表头未汇总"（提示保存）与"明细本身无金额"（提示定价），避免误导
        if (quotation.getTotalAmount() == null || quotation.getTotalAmount().compareTo(java.math.BigDecimal.ZERO) <= 0) {
            if (sumItemAmounts(quotation.getQuotationId()).compareTo(java.math.BigDecimal.ZERO) > 0) {
                throw new BusinessException("报价金额必须大于0：明细已有金额但表头未汇总，请先保存报价单再提交审核");
            }
            throw new BusinessException("报价金额必须大于0：请先完善明细单价并保存报价单");
        }

        if (quotation.getFinalAmount() == null || quotation.getFinalAmount().compareTo(java.math.BigDecimal.ZERO) <= 0) {
            throw new BusinessException("最终金额必须大于0：请检查折扣金额或重新保存报价单");
        }

        // 报价明细不能为空（没有明细的报价单无法发送/审核）
        Long itemCount = quotationItemMapper.selectCount(
                new LambdaQueryWrapper<SalesQuotationItem>()
                        .eq(SalesQuotationItem::getQuotationId, quotation.getQuotationId()));
        if (itemCount == null || itemCount == 0) {
            throw new BusinessException("报价明细不能为空，请先添加报价明细");
        }
    }

    /**
     * 报价单明细金额合计（DEV-1116：报错提示区分用）
     */
    private java.math.BigDecimal sumItemAmounts(Long quotationId) {
        try {
            java.util.List<SalesQuotationItem> items = quotationItemMapper.selectList(
                    new LambdaQueryWrapper<SalesQuotationItem>()
                            .eq(SalesQuotationItem::getQuotationId, quotationId));
            java.math.BigDecimal sum = java.math.BigDecimal.ZERO;
            if (items != null) {
                for (SalesQuotationItem it : items) {
                    sum = sum.add(it.getAmount() != null ? it.getAmount() : java.math.BigDecimal.ZERO);
                }
            }
            return sum;
        } catch (Exception e) {
            return java.math.BigDecimal.ZERO;
        }
    }
}
