package com.jjx.biz.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.jjx.sales.domain.entity.SalesOrderProduct;
import com.jjx.sales.domain.entity.SalesQuotationItem;
import com.jjx.sales.domain.entity.SalesSampleOrder;
import com.jjx.sales.mapper.SalesOrderProductMapper;
import com.jjx.sales.mapper.SalesQuotationItemMapper;
import com.jjx.sales.mapper.SalesSampleOrderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 需求来源读模型（dev-20261208-113 / dev-20261209-004）。
 *
 * <p>职责一：按来源类型单表查单号，供业务选来源；每种类型一条单表查询，不跨聚合 JOIN，
 * 未知类型返回空列表，前端退化为手填单号。
 *
 * <p>职责二：按来源单解析产品并只存 product_id——来源=产品直接取 biz_id；打样单取
 * sales_sample_order.product_id；销售单/报价单取明细，唯一才取、多个留空；解析不到不阻断建单。
 */
@Component
@RequiredArgsConstructor
public class RequirementSourceQuery {

    public static final String SOURCE_PRODUCT = "product";
    public static final String SOURCE_SAMPLE_ORDER = "sample_order";
    public static final String SOURCE_SALES_ORDER = "sales_order";
    public static final String SOURCE_QUOTATION = "quotation";

    private final JdbcTemplate jdbc;
    private final SalesSampleOrderMapper sampleOrderMapper;
    private final SalesOrderProductMapper orderProductMapper;
    private final SalesQuotationItemMapper quotationItemMapper;

    public List<Map<String, Object>> search(String type, String keyword) {
        String kw = keyword == null ? "" : keyword.trim();
        String like = "%" + kw + "%";
        return switch (type == null ? "" : type) {
            case "product" -> jdbc.queryForList(
                    "SELECT product_id id, product_code no, product_name label, customer_name sub "
                            + "FROM product WHERE product_code LIKE ? OR product_name LIKE ? "
                            + "ORDER BY product_id DESC LIMIT 20", like, like);
            case "quotation" -> jdbc.queryForList(
                    "SELECT quotation_id id, quotation_no no, customer_name label, '' sub "
                            + "FROM sales_quotation WHERE deleted = 0 AND quotation_no LIKE ? "
                            + "ORDER BY quotation_id DESC LIMIT 20", like);
            case "sales_order" -> jdbc.queryForList(
                    "SELECT order_id id, order_no no, customer_name label, '' sub "
                            + "FROM sales_order WHERE deleted = 0 AND order_no LIKE ? "
                            + "ORDER BY order_id DESC LIMIT 20", like);
            // 打样单号在 sales_order.order_no（sales_sample_order 与 sales_order 一对一，order_id 为主键）；
            // 读模型允许按主键一跳，不能用 source_no 冒充单号（dev-20261209-010）。
            case "sample_order" -> jdbc.queryForList(
                    "SELECT s.order_id id, o.order_no no, s.product_name label, '' sub "
                            + "FROM sales_sample_order s JOIN sales_order o ON o.order_id = s.order_id "
                            + "WHERE s.deleted = 0 AND o.deleted = 0 AND o.order_no LIKE ? "
                            + "ORDER BY s.order_id DESC LIMIT 20", like);
            default -> new ArrayList<>();
        };
    }

    /**
     * 按来源单解析产品 ID；无法唯一确定时返回 null。
     */
    public Long resolveProductId(String sourceType, Long bizId) {
        if (sourceType == null || bizId == null) {
            return null;
        }
        return switch (sourceType) {
            case SOURCE_PRODUCT -> bizId;
            case SOURCE_SAMPLE_ORDER -> uniqueProductId(sampleOrderMapper.selectList(
                            new QueryWrapper<SalesSampleOrder>()
                                    .select("product_id")
                                    .eq("order_id", bizId)
                                    .eq("deleted", 0))
                    .stream()
                    .map(SalesSampleOrder::getProductId)
                    .toList());
            case SOURCE_SALES_ORDER -> uniqueProductId(orderProductMapper.selectList(
                            new QueryWrapper<SalesOrderProduct>()
                                    .select("product_id")
                                    .eq("order_id", bizId))
                    .stream()
                    .map(SalesOrderProduct::getProductId)
                    .toList());
            case SOURCE_QUOTATION -> uniqueProductId(quotationItemMapper.selectList(
                            new QueryWrapper<SalesQuotationItem>()
                                    .select("product_id")
                                    .eq("quotation_id", bizId))
                    .stream()
                    .map(SalesQuotationItem::getProductId)
                    .toList());
            default -> null;
        };
    }

    private Long uniqueProductId(List<Long> productIds) {
        Set<Long> distinct = productIds.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        return distinct.size() == 1 ? distinct.iterator().next() : null;
    }
}
