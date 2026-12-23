package com.jjx.product.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.jjx.common.core.page.PageResult;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.exception.BusinessExceptionEnum;
import com.jjx.product.domain.converter.ProductConverter;
import com.jjx.product.domain.dto.ProductDTO;
import com.jjx.product.domain.dto.ProductUpdateDTO;
import com.jjx.product.domain.entity.Product;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringRouting;
import com.jjx.product.domain.query.ProductQuery;
import com.jjx.product.domain.vo.*;
import com.jjx.product.enums.ProductEnums;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.service.*;
import com.jjx.system.annotation.Event;
import com.jjx.notification.service.NotificationService;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 产品Service实现
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProductServiceImpl extends ServiceImpl<ProductMapper,Product> implements IProductService {

    private final ProductMapper productMapper;
    /** 2026-09-21（dev-20260921-013）：产品事件改手写 payload。 */
    private final com.jjx.event.EventPublisher eventPublisher;
    private final ProductCodeGenerator productCodeGenerator;
    private final com.jjx.product.service.ProductCodeService productCodeService;
    private final ProductConverter productConverter;
    private final IEngineeringBomService bomService;
    private final IEngineeringRoutingService routingService;
    private final IProductCategoryService categoryService;
    private final IEngineeringFilmService filmService;
    private final com.jjx.inventory.service.InventoryItemService inventoryItemService;
    private final com.jjx.sales.mapper.SalesQuotationItemMapper quotationItemMapper;
    private final com.jjx.sales.mapper.SalesOrderProductMapper orderProductMapper;
    private final com.jjx.sales.mapper.CustomerMapper salesCustomerMapper;
    private final com.jjx.system.service.OperLogChangeRecorder changeRecorder;
    private final com.jjx.system.service.LogSaveService logSaveService;
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    /**
     * 聚合引用该产品的询价、报价和销售订单附件（读 sys_attachment_ref；老 biz_type/biz_id 通道已退役）。
     * product_id 优先精确匹配，product_code 用于兼容历史未回填 product_id 的记录；
     * 另并入显式挂到本产品上的业务来源引用（ref.product_id = 本产品）。
     */
    public List<Map<String, Object>> getBizAttachments(Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null) {
            return List.of();
        }

        String productCode = product.getProductCode();
        String sourceSql = """
                SELECT 'inquiry' AS source_type, i.inquiry_id AS source_id,
                       i.inquiry_no AS source_no, i.create_time AS source_time
                  FROM sales_inquiry i
                 WHERE COALESCE(i.deleted, 0) = 0
                   AND (i.product_id = ? OR (? IS NOT NULL AND i.product_code = ?))
                UNION ALL
                SELECT 'quotation' AS source_type, q.quotation_id AS source_id,
                       q.quotation_no AS source_no, q.create_time AS source_time
                  FROM sales_quotation_item qi
                  JOIN sales_quotation q ON q.quotation_id = qi.quotation_id
                 WHERE COALESCE(q.deleted, 0) = 0
                   AND (qi.product_id = ? OR (? IS NOT NULL AND qi.product_code = ?))
                UNION ALL
                SELECT 'sales_order' AS source_type, o.order_id AS source_id,
                       o.order_no AS source_no, o.create_time AS source_time
                  FROM sales_order_product op
                  JOIN sales_order o ON o.order_id = op.order_id
                 WHERE COALESCE(o.deleted, 0) = 0
                   AND (op.product_id = ? OR (? IS NOT NULL AND op.product_code = ?))
                 ORDER BY source_time DESC
                """;
        List<BizAttachmentSource> sources = jdbcTemplate.query(sourceSql,
                (rs, rowNum) -> new BizAttachmentSource(
                        rs.getString("source_type"),
                        rs.getLong("source_id"),
                        rs.getString("source_no"),
                        rs.getTimestamp("source_time") == null
                                ? null : rs.getTimestamp("source_time").toLocalDateTime()),
                productId, productCode, productCode,
                productId, productCode, productCode,
                productId, productCode, productCode);

        // 同一报价/订单可能有多个命中明细，按来源单据去重并保留 SQL 的时间倒序。
        Map<String, BizAttachmentSource> uniqueSources = sources.stream().collect(Collectors.toMap(
                source -> source.sourceType() + ':' + source.sourceId(),
                source -> source,
                (first, ignored) -> first,
                LinkedHashMap::new));

        // 读引用行：命中来源单据的引用，或显式挂到本产品上的业务来源引用。
        List<Long> inquiryIds = sourceIds(uniqueSources, "inquiry");
        List<Long> quotationIds = sourceIds(uniqueSources, "quotation");
        List<Long> orderIds = sourceIds(uniqueSources, "sales_order");
        StringBuilder refSql = new StringBuilder("""
                SELECT r.id, r.attachment_id, r.source_type, r.source_id, r.source_no,
                       r.document_type, r.display_name, r.remark, r.sort_order, r.create_by,
                       r.create_time, r.product_code, r.product_id, a.file_name, a.file_size, a.file_type
                  FROM sys_attachment_ref r
                  JOIN sys_attachment a ON a.id = r.attachment_id
                 WHERE r.deleted = 0
                   AND r.ref_state <> 'draft'
                   AND r.source_type IN ('inquiry', 'quotation', 'sales_order')
                   AND (r.product_code = ? OR r.product_id = ?""");
        refSql.append(inClause("r.source_type = 'inquiry' AND r.source_id", inquiryIds));
        refSql.append(inClause("r.source_type = 'quotation' AND r.source_id", quotationIds));
        refSql.append(inClause("r.source_type = 'sales_order' AND r.source_id", orderIds));
        refSql.append(")\n                 ORDER BY r.sort_order ASC, r.id ASC");

        List<Object> args = new ArrayList<>();
        args.add(productCode);
        args.add(productId);
        args.addAll(inquiryIds);
        args.addAll(quotationIds);
        args.addAll(orderIds);
        List<Map<String, Object>> refRows = jdbcTemplate.query(refSql.toString(),
                (rs, rowNum) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("attachmentId", rs.getLong("attachment_id"));
                    row.put("sourceType", rs.getString("source_type"));
                    row.put("sourceId", rs.getLong("source_id"));
                    row.put("sourceNo", rs.getString("source_no"));
                    row.put("productCode", rs.getString("product_code"));
                    row.put("documentType", rs.getString("document_type"));
                    row.put("displayName", rs.getString("display_name"));
                    row.put("remark", rs.getString("remark"));
                    row.put("sortOrder", rs.getInt("sort_order"));
                    row.put("createBy", rs.getString("create_by"));
                    row.put("createTime", rs.getString("create_time"));
                    Long rowPid = rs.getObject("product_id") == null ? null : rs.getLong("product_id");
                    String rowCode = rs.getString("product_code");
                    // 归属只按字段判：product_id=本产品，或 product_id 为空时 product_code=本产品编码（dev-20261013-046 口径）
                    row.put("owned", (rowPid != null && rowPid.equals(productId))
                            || (rowPid == null && rowCode != null && rowCode.equals(productCode)));
                    row.put("fileName", rs.getString("file_name"));
                    row.put("fileSize", rs.getObject("file_size") == null ? 0L : rs.getLong("file_size"));
                    row.put("fileType", rs.getString("file_type"));
                    return row;
                },
                args.toArray());

        // 只显示「明确归属本产品」的行（dev-20261013-046）：不并集、不分层、不兜底；整单级/他产品行均不显示。
        refRows.removeIf(row -> !Boolean.TRUE.equals(row.get("owned")));

        Map<String, List<Map<String, Object>>> filesBySource = new LinkedHashMap<>();
        for (Map<String, Object> row : refRows) {
            filesBySource.computeIfAbsent(row.get("sourceType") + ":" + row.get("sourceId"),
                    key -> new ArrayList<>()).add(row);
        }

        // 先按来源单据时间倒序输出，再补上仅由 ref.product_id 命中（其来源未在该产品上）的引用。
        List<Map<String, Object>> result = new ArrayList<>();
        Set<String> placed = new HashSet<>();
        for (BizAttachmentSource source : uniqueSources.values()) {
            String key = source.sourceType() + ":" + source.sourceId();
            List<Map<String, Object>> files = filesBySource.get(key);
            if (files == null || files.isEmpty()) {
                continue;
            }
            placed.add(key);
            Map<String, Object> group = new LinkedHashMap<>();
            group.put("sourceType", source.sourceType());
            group.put("sourceId", source.sourceId());
            group.put("sourceNo", source.sourceNo());
            group.put("files", files);
            result.add(group);
        }
        for (Map.Entry<String, List<Map<String, Object>>> entry : filesBySource.entrySet()) {
            if (placed.contains(entry.getKey())) {
                continue;
            }
            Map<String, Object> first = entry.getValue().get(0);
            Map<String, Object> group = new LinkedHashMap<>();
            group.put("sourceType", first.get("sourceType"));
            group.put("sourceId", first.get("sourceId"));
            group.put("sourceNo", first.get("sourceNo"));
            group.put("files", entry.getValue());
            result.add(group);
        }
        return result;
    }

    private static List<Long> sourceIds(Map<String, BizAttachmentSource> sources, String sourceType) {
        return sources.values().stream()
                .filter(source -> source.sourceType().equals(sourceType))
                .map(BizAttachmentSource::sourceId)
                .distinct()
                .toList();
    }

    private static String inClause(String predicate, List<Long> ids) {
        if (ids.isEmpty()) {
            return "";
        }
        String placeholders = ids.stream().map(id -> "?").collect(Collectors.joining(","));
        return "\n                     OR (" + predicate + " IN (" + placeholders + "))";
    }

    private record BizAttachmentSource(String sourceType, Long sourceId, String sourceNo,
                                       LocalDateTime sourceTime) {
    }

    /**
     * 产品类事件统一发布（2026-09-21 dev-20260921-013 产品批）：
     * 手写 payload，bizNo 取产品/实例/分类/工序编码。
     */
    private void publishProductEvent(String eventCode, Long id, String knownNo) {
        Product entity = (id == null || knownNo != null) ? null : productMapper.selectById(id);
        String no = knownNo != null ? knownNo : (entity == null ? null : entity.getProductCode());
        java.util.Map<String, Object> payload = com.jjx.event.EventPublishSupport.payload(
                "product", id, no);
        com.jjx.event.EventPublishSupport.fireAfterCommit(eventPublisher, eventCode, payload);
    }

    @Override
    public List<ProductVo> getProductList(ProductQuery query) {
        LambdaQueryWrapper<Product> wrapper = buildWrapper(query);
        List<Product> products = productMapper.selectList(wrapper);
        return productConverter.toVOList(products);
    }

    private static @NonNull LambdaQueryWrapper<Product> buildWrapper(ProductQuery query) {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();

        // 产品编码查询
        if (StringUtils.isNotBlank(query.getProductCode())) {
            wrapper.like(Product::getProductCode, query.getProductCode());
        }

        // 产品名称查询
        if (StringUtils.isNotBlank(query.getProductName())) {
            wrapper.like(Product::getProductName, query.getProductName());
        }

        if (StringUtils.isNotBlank(query.getKeyword())) {
            String keyword = query.getKeyword().trim();
            wrapper.and(row -> row.like(Product::getMachineModel, keyword)
                    .or().like(Product::getProductCode, keyword)
                    .or().like(Product::getProductName, keyword));
        }

        // 分类ID查询
        if (query.getCategoryId() != null) {
            wrapper.eq(Product::getCategoryId, query.getCategoryId());
        }

        // DEV-1121：专属客户过滤（定制产品都有固定客户）
        if (query.getCustomerId() != null) {
            wrapper.eq(Product::getCustomerId, query.getCustomerId());
        }

        // 产品状态查询
        if (StringUtils.isNotBlank(query.getProductStatus())) {
            wrapper.eq(Product::getProductStatus, query.getProductStatus());
        }
        // 日期范围查询
        if (StringUtils.isNotBlank(query.getStartDate())) {
            wrapper.ge(Product::getCreateTime, query.getStartDate());
        }
        if (StringUtils.isNotBlank(query.getEndDate())) {
            wrapper.le(Product::getCreateTime, query.getEndDate());
        }

        return wrapper;
    }

    @Override
    public PageResult<ProductVo> getProductPage(ProductQuery query) {
        LambdaQueryWrapper<Product> wrapper = buildWrapper(query);

        // 分页查询
        Page<Product> page = new Page<>(query.getPageNum(), query.getPageSize());
        IPage<Product> productPage = productMapper.selectPage(page, wrapper);
        List<ProductVo> list = productConverter.toVOList(productPage.getRecords());
        return PageResult.build(list, productPage.getTotal());
    }

    @Override
    public PageResult<ProductVo> getProductFullPage(ProductQuery query) {
        LambdaQueryWrapper<Product> wrapper = buildWrapper(query);
        // 分页查询
        Page<Product> page = new Page<>(query.getPageNum(), query.getPageSize());
        Page<ProductVo> productFullPage = productMapper.getProductFullPage(page, wrapper);
        // 现有列表读模型未选此列；按本页产品ID一次补齐，避免跨聚合JOIN及逐行查询。
        if (!productFullPage.getRecords().isEmpty()) {
            Map<Long, Product> archives = productMapper.selectList(new LambdaQueryWrapper<Product>()
                    .select(Product::getProductId, Product::getCustomerMaterialNo)
                    .in(Product::getProductId, productFullPage.getRecords().stream().map(ProductVo::getProductId).toList()))
                    .stream().collect(Collectors.toMap(Product::getProductId, product -> product));
            productFullPage.getRecords().forEach(row -> {
                Product archive = archives.get(row.getProductId());
                if (archive != null) row.setCustomerMaterialNo(archive.getCustomerMaterialNo());
            });
        }
        return PageResult.build(productFullPage.getRecords(),productFullPage.getTotal());
    }


    @Override
    public ProductVo getProductDetail(Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null) {
            return null;
        }
        return productConverter.toVO(product);
    }

    @Override
    public boolean checkProductCodeUnique(String productCode, Long productId) {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getProductCode, productCode);
        if (productId != null) {
            wrapper.ne(Product::getProductId, productId);
        }
        return productMapper.selectCount(wrapper) == 0;
    }

    @Override
    public boolean checkProductNameUnique(String productName, Long productId) {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getProductName, productName);
        if (productId != null) {
            wrapper.ne(Product::getProductId, productId);
        }
        return productMapper.selectCount(wrapper) == 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean releaseProduct(Long productId) {
        // 1. 获取产品
        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_NOT_FOUND);
        }

        // 2. 检查产品当前状态
        if (Objects.equals(ProductEnums.Status.RELEASED.getValue(), product.getProductStatus())) {
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_ALREADY_RELEASED);
        }

        if (Objects.equals(ProductEnums.Status.OBSOLETE.getValue(), product.getProductStatus())) {
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_ALREADY_OBSOLETE);
        }

        // 2.5 校验：BOM和路线是否已配置且审批通过
        // DEV-771：current_bom_id 为空时回退用 is_current=1 的BOM（兼容历史数据/指针未同步场景）
        Long bomId = product.getCurrentBomId();
        EngineeringBom bom = null;
        if (bomId != null) {
            bom = bomService.getById(bomId);
        }
        if (bom == null) {
            bom = bomService.getOne(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<EngineeringBom>()
                            .eq(EngineeringBom::getProductId, product.getProductId())
                            .eq(EngineeringBom::getIsCurrent, true)
                            .last("LIMIT 1"));
        }
        if (bom == null || !ProductEnums.BomStatus.APPROVED.getValue().equals(bom.getApproveStatus())) {
            throw new BusinessException("当前BOM未审批通过，无法发布产品");
        }

        Long routeId = product.getCurrentRouteId();
        EngineeringRouting routing = null;
        if (routeId != null) {
            routing = routingService.getById(routeId);
        }
        if (routing == null) {
            routing = routingService.getOne(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<EngineeringRouting>()
                            .eq(EngineeringRouting::getProductId, product.getProductId())
                            .eq(EngineeringRouting::getIsCurrent, 1)
                            .last("LIMIT 1"));
        }
        if (routing == null || !ProductEnums.RouteStatus.APPROVED.getValue().equals(routing.getApproveStatus())) {
            throw new BusinessException("当前工艺路线未审批通过，无法发布产品");
        }

        // 3. 更新状态为已发布
        product.setProductStatus(ProductEnums.Status.RELEASED.getValue());
        boolean updated = productMapper.updateById(product) > 0;

        if (updated) {
            log.info("产品发布成功，产品ID: {}, 产品编码: {}", productId, product.getProductCode());
            inventoryItemService.ensure(
                    com.jjx.inventory.enums.InventoryItemTypeEnum.PRODUCT,
                    productId, product.getProductCode(), product.getProductName(),
                    null, product.getUnit() != null ? product.getUnit() : "PCS");
        }

        return updated;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean obsoleteProduct(Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_NOT_FOUND);
        }

        // 更新状态为已停产
        product.setProductStatus(ProductEnums.Status.OBSOLETE.getValue());
        return productMapper.updateById(product) > 0;
    }

    @Override
    public List<Product> getProductsByCategory(Long categoryId) {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Product::getCategoryId, categoryId);
        wrapper.eq(Product::getProductStatus, ProductEnums.Status.RELEASED.getValue()); // 只查询已发布的产品
        return productMapper.selectList(wrapper);
    }

    @Override
    public List<Product> searchProducts(String keyword, Long customerId, String scope) {
        LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
        // DEV-1121：专属客户过滤（定制产品都有固定客户）
        if (customerId != null) {
            wrapper.eq(Product::getCustomerId, customerId);
        }
        if (StringUtils.isNotBlank(keyword)) {
            // 修正 OR 分组：keyword 条件整体与 customerId/状态 AND 连接
            wrapper.and(w -> w.like(Product::getProductCode, keyword)
                    .or()
                    .like(Product::getProductName, keyword));
        }
        // 2026-09-15：状态范围按场景区分
        //   active   = 除 停产(7)/取消(8) 外均可选（开发中1/待审核2/审核中3/已通过4/已发布6）
        //              —— 用于 BOM / 工艺路线建档：产品尚未发布时也要能建 BOM/路线，否则「发布需BOM、建BOM需已发布」死锁
        //   其他(默认) = 仅已发布(6)，保持销售等对外场景原行为
        if ("active".equalsIgnoreCase(scope)) {
            // 2026-09-15：NOT IN 对 NULL 不成立（SQL 三值逻辑），历史数据 product_status 为 NULL 的产品
            // 必须显式纳入，否则在 active 口径下依旧选不出来
            wrapper.and(w -> w.isNull(Product::getProductStatus)
                    .or()
                    .notIn(Product::getProductStatus,
                            ProductEnums.Status.OBSOLETE.getValue(),
                            ProductEnums.Status.CANCELLED.getValue()));
        } else {
            wrapper.eq(Product::getProductStatus, ProductEnums.Status.RELEASED.getValue()); // 只查询已发布的产品
        }
        wrapper.orderByDesc(Product::getCreateTime);
        return productMapper.selectList(wrapper);
    }


    /** 写模型：单表查询唯一机种号，不跨聚合 JOIN；机种号只由服务端编码派生。 */
    public void prepareIdentity(Product product) {
        if (product.getProductCode() == null) return; // 部分更新不触碰编码
        String code = ProductCodeGenerator.normalizeStructuredCode(product.getProductCode());
        if (code == null) {
            Product old = product.getProductId() == null ? null : productMapper.selectById(product.getProductId());
            if (old != null && Objects.equals(old.getProductCode(), product.getProductCode())) {
                product.setMachineModel(null); // 无法解析的历史编码保留，不猜
                return;
            }
            throw new BusinessException("产品编码格式应为 客户简称-序号-结构4位");
        }
        product.setProductCode(code);
        product.setMachineModel(ProductCodeGenerator.machineModel(code));
        LambdaQueryWrapper<Product> query = new LambdaQueryWrapper<>();
        query.and(w -> w.eq(Product::getMachineModel, product.getMachineModel()).or().eq(Product::getProductCode, code));
        if (product.getProductId() != null) query.ne(Product::getProductId, product.getProductId());
        Product occupied = productMapper.selectOne(query.last("LIMIT 1"));
        if (occupied != null) throw new BusinessException("编码或机种号 " + product.getMachineModel()
                + " 已被产品 " + occupied.getProductCode() + "（" + occupied.getProductName() + "）占用");
    }

    @Override
    public boolean save(Product product) {
        prepareIdentity(product);
        try {
            return super.save(product);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            prepareIdentity(product); // 并发撞唯一索引后回查占用产品，返回业务提示
            throw new BusinessException("产品编码或机种号已被占用：" + product.getProductCode());
        }
    }

    @Override
    public boolean updateById(Product product) {
        // 手工编辑/内部补档只给 customer_id 时同样补齐名称；已有名称不覆盖。
        if (product.getCustomerId() != null && StringUtils.isBlank(product.getCustomerName())) {
            product.setCustomerName(requireCustomerName(product.getCustomerId()));
        }
        prepareIdentity(product);
        try {
            return super.updateById(product);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            prepareIdentity(product);
            throw new BusinessException("产品编码或机种号已被占用：" + product.getProductCode());
        }
    }

    @Override
    public Long addProduct(ProductDTO productDTO) {
        // dev-20261218-013：产品以 customer_id 为准时，客户名称必须从客户档案取，禁止自动建档只写 ID。
        if (productDTO.getCustomerId() != null) {
            productDTO.setCustomerName(requireCustomerName(productDTO.getCustomerId()));
        }
        // 产品编码由后端生成（dev-20260918）：客户简称(1-3)+流水号(3)+面板结构(2)+线路结构(2)
        fillProductCodeIfAbsent(productDTO);
        if (StringUtils.isBlank(productDTO.getProductName())) productDTO.setProductName(productDTO.getProductCode());
        // 这里需要实现新增产品的逻辑，包括校验、转换和保存
        if (StringUtils.isNotBlank(productDTO.getProductCode())&&!checkProductCodeUnique(productDTO.getProductCode(), null)) {
            throw new BusinessException("产品编码已被产品 " + describeProductByCode(productDTO.getProductCode()) + " 占用");
        }
        if (!checkProductNameUnique(productDTO.getProductName(), null)) {
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_DUPLICATE);
        }
        // 生成productCode（如果没有提供），设置默认状态等
        Product product = new Product();
        BeanUtils.copyProperties(productDTO, product);
        product.setProductStatus(ProductEnums.Status.DEVELOPING.getValue());
        boolean saved = save(product);
        return saved ? product.getProductId() : null;
    }

    @Override
    public String getProductCode(String categoryCode) {
        if(StringUtils.isNotBlank(categoryCode)){
            return productCodeGenerator.generateProductCodeByCategory(categoryCode);
        }
        return productCodeGenerator.generateProductCode();
    }

    @Override
    public ProductFullVO getFullProductDetail(Long productId) {
        ProductFullVO fullVO = new ProductFullVO();

        Product product = productMapper.selectById(productId);
        ProductVo vo = productConverter.toVO(product);
        fullVO.setProduct(vo);

        EngineeringBomVO bomVO = bomService.getBomDetail(product.getCurrentBomId());
        fullVO.setBom(bomVO);

        EngineeringRoutingVO routingVO = routingService.getRoutingItems(product.getCurrentRouteId());
        fullVO.setRouting(routingVO);

        ProductCategoryVO category = categoryService.getCategory(product.getCategoryId());
        fullVO.setCategory(category);

        List<EngineeringFilmVO> films = filmService.getFilmsByProductId(productId);
        fullVO.setFilms(films);

        return fullVO;
    }
    @Override
    public boolean submitProduct(Long productId) {
        Product product = productMapper.selectById(productId);
        if(product==null){
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_NOT_FOUND);
        }
        Integer currentStatus = product.getProductStatus();
        // 仅开发中/已驳回可提交审核；取消为终态。
        if(!Objects.equals(ProductEnums.Status.DEVELOPING.getValue(), currentStatus)
                && !Objects.equals(ProductEnums.Status.REJECTED.getValue(), currentStatus)){
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_CANNOT_SUBMIT);
        }
        ProductUpdateDTO dto = new ProductUpdateDTO();
        dto.setProductId(productId);
        dto.setApproveRemark("");
        dto.setCurrentStatus(currentStatus);
        dto.setTargetStatus(ProductEnums.Status.PENDING.getValue());
        boolean ok = updateStatus(dto);
        if (ok) {
            publishProductEvent("product.submitted", product.getProductId(), product.getProductCode());
        }
        return ok;
    }
    @Override
    public boolean approveProduct(ProductUpdateDTO dto) {
        Product product = productMapper.selectById(dto.getProductId());
        if(product==null){
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_NOT_FOUND);
        }
        if(!Objects.equals(ProductEnums.Status.PENDING.getValue(), product.getProductStatus())){
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_CANNOT_APPROVED);
        }
        dto.setProductName(product.getProductName());
        dto.setCurrentStatus(ProductEnums.Status.PENDING.getValue());
        dto.setTargetStatus(ProductEnums.Status.APPROVED.getValue());
        boolean updated = updateStatus(dto);
        boolean ok = updated;
        if (ok) {
            publishProductEvent("product.approved", product.getProductId(), product.getProductCode());
        }
        return ok;
    }

    @Override
    public boolean rejectProduct(ProductUpdateDTO dto) {
        Product product = productMapper.selectById(dto.getProductId());
        if(product==null){
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_NOT_FOUND);
        }
        if(!Objects.equals(ProductEnums.Status.PENDING.getValue(), product.getProductStatus())){
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_CANNOT_REJECT);
        }
        dto.setCurrentStatus(ProductEnums.Status.PENDING.getValue());
        dto.setTargetStatus(ProductEnums.Status.REJECTED.getValue());
        return updateStatus(dto);
    }

    private boolean updateStatus(ProductUpdateDTO dto){
        LambdaUpdateWrapper<Product> updateWrapper = new LambdaUpdateWrapper<>();
        updateWrapper.set(Product::getProductStatus,dto.getTargetStatus())
                .set(StringUtils.isNotBlank(dto.getApproveRemark()),Product::getApproveRemark,dto.getApproveRemark())
                .eq(Product::getProductId,dto.getProductId())
                .eq(Product::getProductStatus,dto.getCurrentStatus());
        return productMapper.update(updateWrapper)>0;

    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancelProduct(Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_NOT_FOUND);
        }

        Integer currentStatus = product.getProductStatus();
        // 取消操作：待审核(2) → 取消(8)，已通过(4) → 取消(8)，已驳回(5) → 取消(8)
        if (!Objects.equals(ProductEnums.Status.PENDING.getValue(), currentStatus)
                && !Objects.equals(ProductEnums.Status.APPROVED.getValue(), currentStatus)
                && !Objects.equals(ProductEnums.Status.REJECTED.getValue(), currentStatus)) {
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_CANNOT_CANCEL);
        }

        product.setProductStatus(ProductEnums.Status.CANCELLED.getValue());
        return productMapper.updateById(product) > 0;
    }

    /** 后端生成产品编码（dev-20260918）：客户简称(1-3) + 流水号(3) + 面板结构(2) + 线路结构(2) */
    private void fillProductCodeIfAbsent(ProductDTO dto) {
        if (dto == null || StringUtils.isNotBlank(dto.getProductCode())) {
            return;
        }
        String shortName = null;
        if (dto.getCustomerId() != null) {
            try {
                com.jjx.sales.domain.entity.SalesCustomer c = salesCustomerMapper.selectById(dto.getCustomerId());
                if (c != null) shortName = c.getCustomerShortName();
            } catch (Exception ignored) {
            }
        }
        if (shortName == null || shortName.isBlank()) {
            throw new BusinessException("请先选择客户（产品编码需要客户简称）");
        }
        String short3 = shortName.trim();
        if (short3.length() > 3) short3 = short3.substring(0, 3);
        String panelPart = nzStr(dto.getPanelType()) + nzStr(dto.getPanelFeature());
        String circuitPart = nzStr(dto.getCircuitType()) + nzStr(dto.getCircuitFeature());
        if (panelPart.length() != 2) throw new BusinessException("请完整选择面板结构/特征");
        if (circuitPart.length() != 2) throw new BusinessException("请完整选择线路类型/特征");
        // dev-20260929-028 / dev-20260930-011：序号可由界面手填（1~4 位数字，≤3 位补 0）；留空则自动取号
        boolean manualSerial = StringUtils.isNotBlank(dto.getSerialNo());
        String serial = manualSerial ? normalizeSerial(dto.getSerialNo()) : productCodeService.nextSerial(short3);
        String productCode = short3 + "-" + serial + "-" + panelPart + circuitPart;
        // 手填序号撞号（整条编码重复）时，直接告诉他这个号被哪个产品占了
        if (manualSerial && !checkProductCodeUnique(productCode, null)) {
            throw new BusinessException("客户「" + short3 + "」下序号 " + serial + " 已被产品 "
                    + describeProductByCode(productCode) + " 占用，请换一个序号");
        }
        dto.setProductCode(productCode);
        dto.setSpecJson(mergeCodeSpecJson(dto.getSpecJson(), serial,
                dto.getPanelType(), dto.getPanelFeature(), dto.getCircuitType(), dto.getCircuitFeature()));
    }

    /**
     * 订单预览与保存共用取号规则。空串代表自动号，非空代表锁定号；不保存预览。
     * 单表读取产品机种号/编码，避免与客户等跨聚合 JOIN。
     */
    public List<String> previewOrderSerials(Long customerId, List<String> requested) {
        return orderSerials(customerId, requested, false);
    }

    private List<String> orderSerials(Long customerId, List<String> requested, boolean currentRead) {
        if (customerId == null || requested == null || requested.isEmpty() || requested.size() > 500) {
            throw new BusinessException("请选择客户并提供1至500条产品取号明细");
        }
        var customer = salesCustomerMapper.selectById(customerId);
        if (customer == null || StringUtils.isBlank(customer.getCustomerShortName())) {
            throw new BusinessException("请先在客户档案填写客户简称");
        }
        String prefix = customer.getCustomerShortName().trim();
        if (prefix.length() > 3) prefix = prefix.substring(0, 3);
        final String machinePrefix = prefix + "-";
        Set<String> used = new HashSet<>();
        var query = new LambdaQueryWrapper<Product>()
                .select(Product::getProductCode, Product::getMachineModel)
                .likeRight(Product::getProductCode, prefix);
        // 保存使用当前读，避免订单前置查询已建立的 REPEATABLE READ 快照漏掉刚提交的编号。
        if (currentRead) query.last("FOR UPDATE");
        var stored = productMapper.selectList(query);
        for (Product product : stored) {
            String machine = ProductCodeGenerator.machineModel(product.getProductCode());
            if (machine == null) machine = product.getMachineModel();
            if (machine != null && machine.regionMatches(true, 0, machinePrefix, 0, machinePrefix.length())) {
                used.add(normalizeSerial(machine.substring(machinePrefix.length())));
            }
        }
        List<String> result = new ArrayList<>();
        Set<String> locked = new HashSet<>();
        for (String raw : requested) {
            String serial = StringUtils.isBlank(raw) ? null : normalizeSerial(raw);
            if (serial != null && !locked.add(serial)) {
                throw new BusinessException("同一订单锁定序号 " + serial + " 重复");
            }
            if (serial != null && used.contains(serial)) {
                throw new BusinessException("客户机种号 " + machinePrefix + serial + " 已存在，请换一个序号");
            }
            result.add(serial);
        }
        used.addAll(locked);
        int next = 1;
        for (int i = 0; i < result.size(); i++) {
            if (result.get(i) != null) continue;
            while (next <= 9999 && used.contains(String.format("%03d", next))) next++;
            if (next > 9999) throw new BusinessException("该客户的产品序号已用完");
            String serial = String.format("%03d", next++);
            result.set(i, serial);
            used.add(serial);
        }
        return result;
    }

    /** 保存时锁客户行，同一客户的订单自动取号在事务内串行；唯一机种号索引最终兜底。 */
    @Transactional(rollbackFor = Exception.class)
    public void allocateOrderDraftSerials(Long customerId, List<ProductDTO> drafts) {
        if (drafts.isEmpty()) return;
        var customer = salesCustomerMapper.selectOne(new LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesCustomer>()
                .eq(com.jjx.sales.domain.entity.SalesCustomer::getCustomerId, customerId).last("FOR UPDATE"));
        if (customer == null) throw new BusinessException("客户不存在");
        if (StringUtils.isBlank(customer.getCustomerName())) {
            throw new BusinessException("客户档案缺少客户名称，无法建立产品档案：" + customerId);
        }
        String customerName = customer.getCustomerName().trim();
        for (ProductDTO draft : drafts) draft.setCustomerName(customerName);
        List<String> serials = orderSerials(customerId, drafts.stream().map(ProductDTO::getSerialNo).toList(), true);
        for (int i = 0; i < drafts.size(); i++) drafts.get(i).setSerialNo(serials.get(i));
    }

    /**
     * 产品客户名唯一来源：按 customer_id 单表查客户档案（跨聚合仅单表读取，不 JOIN）。
     * 客户不存在或档案缺名时明确失败，禁止把空名称写入产品。
     */
    @Override
    public String requireCustomerName(Long customerId) {
        if (customerId == null) return null;
        com.jjx.sales.domain.entity.SalesCustomer customer = salesCustomerMapper.selectById(customerId);
        if (customer == null) {
            throw new BusinessException("客户不存在，无法建立产品档案：" + customerId);
        }
        if (StringUtils.isBlank(customer.getCustomerName())) {
            throw new BusinessException("客户档案缺少客户名称，无法建立产品档案：" + customerId);
        }
        return customer.getCustomerName().trim();
    }

    /** 手填序号规范化：只允许 1~4 位数字，≤3 位补 0（9 → 009），4 位原样（1000）（dev-20260930-011） */
    private String normalizeSerial(String raw) {
        String serial = raw == null ? "" : raw.trim();
        if (!serial.matches("\\d{1,4}")) {
            throw new BusinessException("序号只能是 1~4 位数字（当前：" + raw + "）");
        }
        return serial.length() <= 3 ? String.format("%03d", Integer.parseInt(serial)) : serial;
    }

    /** 撞号提示用：该编码对应的产品（编码 + 名称），查不到就只说编码 */
    private String describeProductByCode(String productCode) {
        try {
            LambdaQueryWrapper<Product> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(Product::getProductCode, productCode).last("LIMIT 1");
            Product existed = productMapper.selectOne(wrapper);
            if (existed != null) {
                return existed.getProductCode() + "（" + nzStr(existed.getProductName()) + "）";
            }
        } catch (Exception ignored) {
        }
        return productCode;
    }

    private static String nzStr(String s) {
        return s == null ? "" : s;
    }

    /** 把编码参数并入 spec_json（保留已有规格字段） */
    @SuppressWarnings("unchecked")
    private String mergeCodeSpecJson(String specJson, String serialNo, String panelType,
                                     String panelFeature, String circuitType, String circuitFeature) {
        java.util.Map<String, Object> spec = new java.util.LinkedHashMap<>();
        if (StringUtils.isNotBlank(specJson)) {
            try {
                spec = new com.fasterxml.jackson.databind.ObjectMapper()
                        .readValue(specJson, java.util.Map.class);
            } catch (Exception ignored) {
                spec = new java.util.LinkedHashMap<>();
            }
        }
        spec.put("panelType", nzStr(panelType));
        spec.put("panelFeature", nzStr(panelFeature));
        spec.put("circuitType", nzStr(circuitType));
        spec.put("circuitFeature", nzStr(circuitFeature));
        spec.put("serialNo", nzStr(serialNo));
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(spec);
        } catch (Exception e) {
            return specJson;
        }
    }

    @Override
    public String generateSerialNo(Long customerId) {
        // 编码格式：客户简称(1-3位) + 流水号(3位) + 面板结构(2位) + 线路结构(2位)
        // 2026-08-12：流水号逻辑统一走 ProductCodeService（兼容简称1-3位，正则提取）
        String shortName = null;
        if (customerId != null) {
            try {
                com.jjx.sales.domain.entity.SalesCustomer customer = salesCustomerMapper.selectById(customerId);
                if (customer != null && customer.getCustomerShortName() != null && !customer.getCustomerShortName().isEmpty()) {
                    shortName = customer.getCustomerShortName().trim();
                }
            } catch (Exception ignored) { }
        }
        return productCodeService.nextSerial(shortName);
    }

    @Override
    public Long ensureDraftProduct(String productCode, String productName, String unit, String source) {
        return ensureDraftProduct(productCode, productName, unit, source, null);
    }

    @Override
    public Long ensureDraftProduct(String productCode, String productName, String unit, String source, Long customerId) {
        return ensureDraftProductWithSpec(productCode, productName, unit, source, customerId,
                null, null, null, null, null);
    }

    /**
     * 建档草稿产品（带编码参数，2026-09-02）：面板/线路/流水号写入 product.spec_json
     * 供样品报价建档使用；参数不落报价明细表（已弃用），以产品档案为权威来源
     */
    @Override
    public Long ensureDraftProduct(String productCode, String productName, String unit, String source,
                                   Long customerId, String serialNo, String panelType,
                                   String panelFeature, String circuitType, String circuitFeature) {
        return ensureDraftProductWithSpec(productCode, productName, unit, source, customerId,
                serialNo, panelType, panelFeature, circuitType, circuitFeature);
    }

    private Long ensureDraftProductWithSpec(String productCode, String productName, String unit, String source,
                                            Long customerId, String serialNo, String panelType,
                                            String panelFeature, String circuitType, String circuitFeature) {
        if (productCode == null || productCode.isBlank()) return null;
        String code = ProductCodeGenerator.normalizeStructuredCode(productCode);
        if (code == null) throw new BusinessException("产品编码格式应为 客户简称-序号-结构4位");
        String customerName = requireCustomerName(customerId);
        Product exist = productMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Product>()
                        .eq(Product::getProductCode, code).last("LIMIT 1"));
        if (exist != null) {
            if (customerId != null && exist.getCustomerId() != null
                    && !customerId.equals(exist.getCustomerId())) {
                throw new BusinessException("产品编码[" + code + "]已属于其他客户");
            }
            boolean assignCustomer = customerId != null && exist.getCustomerId() == null
                    && ProductEnums.Status.DEVELOPING.getValue().equals(exist.getProductStatus());
            if (customerId != null && exist.getCustomerId() == null && !assignCustomer) {
                throw new BusinessException("产品编码[" + code + "]已存在但未归属当前客户");
            }
            if (assignCustomer) {
                Product customerUpdate = new Product();
                customerUpdate.setProductId(exist.getProductId());
                customerUpdate.setCustomerId(customerId);
                customerUpdate.setCustomerName(customerName);
                productMapper.updateById(customerUpdate);
            } else if (customerId != null && StringUtils.isBlank(exist.getCustomerName())) {
                // 幂等补写历史空名称；已有正确客户名不覆盖。
                Product nameUpdate = new Product();
                nameUpdate.setProductId(exist.getProductId());
                nameUpdate.setCustomerName(customerName);
                productMapper.updateById(nameUpdate);
            }
            // 已存在但缺编码参数：补写 spec_json（幂等，不覆盖已有规格）
            if (hasCodeParams(serialNo, panelType, panelFeature, circuitType, circuitFeature)
                    && (exist.getSpecJson() == null || exist.getSpecJson().isBlank())) {
                Product specUpdate = new Product();
                specUpdate.setProductId(exist.getProductId());
                specUpdate.setSpecJson(buildCodeSpecJson(serialNo, panelType, panelFeature, circuitType, circuitFeature));
                productMapper.updateById(specUpdate);
            }
            return exist.getProductId();
        }
        Product p = new Product();
        p.setProductCode(code);
        p.setProductName(productName != null && !productName.isBlank() ? productName : code);
        p.setProductStatus(ProductEnums.Status.DEVELOPING.getValue());
        p.setUnit(unit != null && !unit.isBlank() ? unit : "PCS");
        p.setFromSource(source);
        p.setCustomerId(customerId);
        p.setCustomerName(customerName);
        if (hasCodeParams(serialNo, panelType, panelFeature, circuitType, circuitFeature)) {
            p.setSpecJson(buildCodeSpecJson(serialNo, panelType, panelFeature, circuitType, circuitFeature));
        }
        p.setCreateBy(com.jjx.system.utils.SecurityUtils.getUsername());
        prepareIdentity(p);
        try {
            productMapper.insert(p);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            prepareIdentity(p);
            throw new BusinessException("产品编码或机种号已被占用：" + p.getProductCode());
        }
        // 自动建档也要记产品创建日志（询价/报价流程内触发，无 @Log 包裹）
        try {
            com.jjx.system.domain.entity.SysOperLog operLog = new com.jjx.system.domain.entity.SysOperLog();
            operLog.setModule("产品管理");
            operLog.setBusinessType(com.jjx.system.annotation.BusinessType.INSERT.getCode());
            operLog.setBizType("product");
            operLog.setBizId(String.valueOf(p.getProductId()));
            operLog.setDetail(com.jjx.system.utils.OperLogDetailBuilder.changes(
                    java.util.List.of("产品自动建档（来源:" + source + "）")));
            operLog.setStatus(1);
            operLog.setCreateTime(java.time.LocalDateTime.now());
            operLog.setUsername(com.jjx.system.utils.SecurityUtils.getUsername());
            operLog.setUserId(com.jjx.system.utils.SecurityUtils.getUserId());
            logSaveService.saveOperLog(operLog);
        } catch (Exception logEx) {
            log.warn("产品自动建档日志记录失败: " + logEx.getMessage());
        }
        return p.getProductId();
    }

    @Override
    public boolean cleanupDraftProduct(Long productId, String source) {
        if (productId == null) return false;
        Product p = productMapper.selectById(productId);
        if (p == null) return false;
        if (source == null || !source.equals(p.getFromSource())) return false;
        if (!ProductEnums.Status.DEVELOPING.getValue().equals(p.getProductStatus())) return false;
        // 单据明细引用检查（报价明细/订单明细仍引用则不动）
        Long qRef = quotationItemMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesQuotationItem>()
                        .eq(com.jjx.sales.domain.entity.SalesQuotationItem::getProductId, productId));
        Long oRef = orderProductMapper.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesOrderProduct>()
                        .eq(com.jjx.sales.domain.entity.SalesOrderProduct::getProductId, productId));
        if (qRef != null && qRef > 0 || oRef != null && oRef > 0) return false;
        Product upd = new Product();
        upd.setProductId(productId);
        upd.setProductStatus(ProductEnums.Status.CANCELLED.getValue());
        productMapper.updateById(upd);
        return true;
    }

    /**
     * 产品编辑变更明细（产品流水节点展开内容）
     * 白名单 = 前端表单可编辑字段，排除审计/状态流转字段
     */
    @Override
    public void validateEditable(Long productId) {
        Product product = productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_NOT_FOUND);
        }
        if (!ProductEnums.Status.fromValue(product.getProductStatus()).isEditable()) {
            throw new BusinessException(BusinessExceptionEnum.PRODUCT_CANNOT_EDIT);
        }
    }

    @Override
    public String buildEditDetail(ProductDTO dto) {
        try {
            if (dto == null || dto.getProductId() == null) return null;
            Product old = productMapper.selectById(dto.getProductId());
            if (old == null) return null;
            List<String> changes = new java.util.ArrayList<>();
            changeRecorder.diff(changes, "产品名称", old.getProductName(), dto.getProductName());
            changeRecorder.diff(changes, "客户物料号", old.getCustomerMaterialNo(), dto.getCustomerMaterialNo());
            changeRecorder.diff(changes, "产品编码", old.getProductCode(), dto.getProductCode());
            // 2026-09-04：补产品类型/规格明细/单位（dev-1404 同类排查）
            changeRecorder.diff(changes, "产品类型", old.getProductType(), dto.getProductType());
            changeRecorder.diff(changes, "规格明细", old.getSpecJson(), dto.getSpecJson());
            changeRecorder.diff(changes, "单位", old.getUnit(), dto.getUnit());
            changeRecorder.diff(changes, "分类",
                    categoryName(old.getCategoryId()), categoryName(dto.getCategoryId()));
            changeRecorder.diff(changes, "客户", old.getCustomerName(), dto.getCustomerName());
            changeRecorder.diff(changes, "最小起订量", old.getMinOrderQty(), dto.getMinOrderQty());
            changeRecorder.diff(changes, "交期天数", old.getLeadTime(), dto.getLeadTime());
            changeRecorder.diff(changes, "当前BOM", bomLabel(old.getCurrentBomId()), bomLabel(dto.getCurrentBomId()));
            changeRecorder.diff(changes, "当前工艺路线",
                    routeLabel(old.getCurrentRouteId()), routeLabel(dto.getCurrentRouteId()));
            changeRecorder.diff(changes, "备注", old.getRemark(), dto.getRemark());
            return changes.isEmpty() ? null : changeRecorder.toDetailJson(changes);
        } catch (Exception e) {
            log.warn("产品编辑变更明细生成失败: {}", e.getMessage());
            return null;
        }
    }

    private String categoryName(Long categoryId) {
        if (categoryId == null) return "空";
        try {
            com.jjx.product.domain.entity.ProductCategory c = categoryService.getById(categoryId);
            return c != null ? c.getCategoryName() : String.valueOf(categoryId);
        } catch (Exception e) {
            return String.valueOf(categoryId);
        }
    }

    private String fmtDouble(Object value) {
        if (value == null) return null;
        try {
            return new java.math.BigDecimal(String.valueOf(value)).stripTrailingZeros().toPlainString();
        } catch (Exception e) {
            return String.valueOf(value);
        }
    }

    private String bomLabel(Long bomId) {
        if (bomId == null) return "空";
        try {
            EngineeringBom bom = bomService.getById(bomId);
            return bom != null ? (bom.getBomCode() + " v" + bom.getBomVersion()) : String.valueOf(bomId);
        } catch (Exception e) {
            return String.valueOf(bomId);
        }
    }

    private String routeLabel(Long routeId) {
        if (routeId == null) return "空";
        try {
            EngineeringRouting routing = routingService.getById(routeId);
            return routing != null
                    ? (routing.getRoutingCode() != null ? routing.getRoutingCode() : routing.getRoutingName())
                          + " v" + routing.getRoutingVersion()
                    : String.valueOf(routeId);
        } catch (Exception e) {
            return String.valueOf(routeId);
        }
    }

    /** 是否有编码参数（任一项非空） */
    private boolean hasCodeParams(String serialNo, String panelType, String panelFeature,
                                  String circuitType, String circuitFeature) {
        return isNotBlank(serialNo) || isNotBlank(panelType) || isNotBlank(panelFeature)
                || isNotBlank(circuitType) || isNotBlank(circuitFeature);
    }

    /** 组装编码参数 spec_json（扁平扩展，不破坏现有规格字段） */
    private String buildCodeSpecJson(String serialNo, String panelType, String panelFeature,
                                     String circuitType, String circuitFeature) {
        java.util.Map<String, Object> spec = new java.util.LinkedHashMap<>();
        spec.put("unit", "mm");
        spec.put("width", 0);
        spec.put("height", 0);
        spec.put("length", 0);
        spec.put("ipGrade", "");
        spec.put("keyCount", 0);
        spec.put("hasBacklight", false);
        spec.put("panelType", panelType != null ? panelType : "");
        spec.put("panelFeature", panelFeature != null ? panelFeature : "");
        spec.put("circuitType", circuitType != null ? circuitType : "");
        spec.put("circuitFeature", circuitFeature != null ? circuitFeature : "");
        spec.put("serialNo", serialNo != null ? serialNo : "");
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(spec);
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isNotBlank(String s) {
        return s != null && !s.isBlank();
    }

    // ==================== 批量删除（dev-20260930-011） ====================

    /**
     * 阻断物理删除的引用来源（表 -> 中文名）。
     * 口径：只有「开发中」草稿、且完全无业务引用时才允许物理删除。
     * 不在此表内的「档案类」关联（草稿 BOM/工艺路线、PRODUCT 库存身份）走级联清理。
     */
    private static final String[][] PRODUCT_DELETE_BLOCKERS = {
            {"sales_order_product", "销售订单明细"},
            {"sales_order_stock_reserve", "销售订单产品预留"},
            {"sales_delivery_item", "销售发货明细"},
            {"sales_return_item", "销售退货明细"},
            {"sales_inquiry", "客户询价单"},
            {"sales_quotation_item", "报价单明细"},
            {"sales_sample_order", "样品单"},
            {"sales_sample_transfer", "样品转量产记录"},
            {"production_order", "生产工单"},
            {"production_trace_log", "生产追溯日志"},
            {"quality_lot", "质量批次"},
            {"quality_ncr", "质量异常单"},
            {"archive_production_quality_inspection", "质量检验归档"},
            {"engineering_film", "工程菲林"},
            {"engineering_archive_import", "工程资料归档"},
            {"engineering_resource_product_rel", "工程资源关联"},
            {"product_instance", "产品实例"},
            {"product_config_model", "产品配置模型"},
            {"portal_product_display", "门户展示配置"},
            {"inventory_material", "关联的专用物料"},
    };

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteProducts(List<Long> productIds) {
        if (productIds == null || productIds.isEmpty()) {
            return;
        }
        List<Long> ids = productIds.stream().filter(Objects::nonNull).distinct().collect(Collectors.toList());
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, Product> productMap = listByIds(ids).stream()
                .collect(Collectors.toMap(Product::getProductId, p -> p));

        // 1) 状态守卫：正式产品只允许状态流转，仅「开发中」草稿可物理删除
        List<String> blockedByStatus = new ArrayList<>();
        for (Long id : ids) {
            Product p = productMap.get(id);
            if (p == null) {
                continue; // 已不存在，幂等跳过
            }
            if (!ProductEnums.Status.DEVELOPING.getValue().equals(p.getProductStatus())) {
                blockedByStatus.add(p.getProductCode() + "（"
                        + ProductEnums.Status.fromValue(p.getProductStatus()).getLabel() + "）");
            }
        }
        if (!blockedByStatus.isEmpty()) {
            throw new BusinessException("仅「开发中」的产品草稿允许删除，以下产品不允许物理删除："
                    + String.join("、", blockedByStatus));
        }

        // 2) 引用守卫：被业务单据/档案引用的一律拒绝
        for (Long id : ids) {
            Product p = productMap.get(id);
            if (p == null) {
                continue;
            }
            String ref = findProductReference(id);
            if (ref != null) {
                throw new BusinessException("产品[" + p.getProductCode() + "]已被「" + ref
                        + "」引用，不允许删除；如需停用请走「取消/停产」状态流转");
            }
        }

        // 3) 级联清理档案残留（草稿 BOM/工艺路线 + PRODUCT 库存身份）
        for (Long id : ids) {
            if (productMap.get(id) != null) {
                cascadeDeleteProductDependents(id);
            }
        }

        // 4) 删除产品行
        removeByIds(ids);
        log.info("产品批量删除完成：{}（级联清理档案残留）", ids);
    }

    /** 返回第一个阻断删除的引用来源描述；无引用返回 null。 */
    private String findProductReference(Long productId) {
        for (String[] blocker : PRODUCT_DELETE_BLOCKERS) {
            Long count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM `" + blocker[0] + "` WHERE product_id = ?", Long.class, productId);
            if (count != null && count > 0) {
                return blocker[1];
            }
        }
        // 已批准的 BOM / 工艺路线不可删（草稿态在级联清理里删掉）
        Long approvedBom = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM engineering_bom WHERE product_id = ? AND approve_status = 3",
                Long.class, productId);
        if (approvedBom != null && approvedBom > 0) {
            return "已批准的工程BOM";
        }
        Long approvedRoute = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM engineering_routing WHERE product_id = ? AND approve_status = 3",
                Long.class, productId);
        if (approvedRoute != null && approvedRoute > 0) {
            return "已批准的工艺路线";
        }
        // 该产品的 PRODUCT 库存身份若已有实际库存 / 条码 / 流水 / 单据引用，不可删
        Long stocked = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM inventory_item ii WHERE ii.item_type = 'PRODUCT' AND ii.source_id = ? "
                        + "AND (EXISTS(SELECT 1 FROM inventory_stock s WHERE s.inventory_item_id = ii.inventory_item_id "
                        + "AND (COALESCE(s.total_quantity,0) <> 0 OR COALESCE(s.total_reserved,0) <> 0)) "
                        + "OR EXISTS(SELECT 1 FROM inventory_stock_item si WHERE si.inventory_item_id = ii.inventory_item_id) "
                        + "OR EXISTS(SELECT 1 FROM inventory_transaction t WHERE t.inventory_item_id = ii.inventory_item_id) "
                        + "OR EXISTS(SELECT 1 FROM inventory_inbound_item ib WHERE ib.inventory_item_id = ii.inventory_item_id) "
                        + "OR EXISTS(SELECT 1 FROM inventory_outbound_item ob WHERE ob.inventory_item_id = ii.inventory_item_id) "
                        + "OR EXISTS(SELECT 1 FROM inventory_stocktake_item st WHERE st.inventory_item_id = ii.inventory_item_id) "
                        + "OR EXISTS(SELECT 1 FROM inventory_transfer_item tf WHERE tf.inventory_item_id = ii.inventory_item_id))",
                Long.class, productId);
        if (stocked != null && stocked > 0) {
            return "库存/条码/库存流水";
        }
        return null;
    }

    /** 级联清理产品档案残留：草稿 BOM/工艺路线、PRODUCT 库存身份（含空壳库存行、残留预留）。 */
    private void cascadeDeleteProductDependents(Long productId) {
        // 草稿态 BOM / 工艺路线（已批准的在引用守卫里已拦截）
        jdbcTemplate.update("DELETE bi FROM engineering_bom_item bi "
                + "JOIN engineering_bom b ON b.bom_id = bi.bom_id WHERE b.product_id = ?", productId);
        jdbcTemplate.update("DELETE FROM engineering_bom WHERE product_id = ?", productId);
        jdbcTemplate.update("DELETE ri FROM engineering_routing_item ri "
                + "JOIN engineering_routing r ON r.routing_id = ri.routing_id WHERE r.product_id = ?", productId);
        jdbcTemplate.update("DELETE FROM engineering_routing WHERE product_id = ?", productId);
        // PRODUCT 库存身份：先清引用方（预留/空壳库存行），再删身份本身，避免外键拦截与孤儿
        jdbcTemplate.update("DELETE FROM sales_order_stock_reserve WHERE inventory_item_id IN "
                + "(SELECT inventory_item_id FROM inventory_item WHERE item_type = 'PRODUCT' AND source_id = ?)",
                productId);
        jdbcTemplate.update("DELETE FROM inventory_stock WHERE inventory_item_id IN "
                + "(SELECT inventory_item_id FROM inventory_item WHERE item_type = 'PRODUCT' AND source_id = ?)",
                productId);
        jdbcTemplate.update("DELETE FROM inventory_item WHERE item_type = 'PRODUCT' AND source_id = ?", productId);
    }

}
