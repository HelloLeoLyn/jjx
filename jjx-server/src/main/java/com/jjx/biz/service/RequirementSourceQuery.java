package com.jjx.biz.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 需求来源单据搜索（读模型，dev-20261208-113）：按来源类型单表查单号，供业务选来源。
 * 每种类型一条单表查询，不跨聚合 JOIN；未知类型返回空列表，前端退化为手填单号。
 */
@Component
@RequiredArgsConstructor
public class RequirementSourceQuery {

    private final JdbcTemplate jdbc;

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
            case "sample_order" -> jdbc.queryForList(
                    "SELECT order_id id, order_no no, product_name label, '' sub "
                            + "FROM sales_sample_order WHERE deleted = 0 AND order_no LIKE ? "
                            + "ORDER BY order_id DESC LIMIT 20", like);
            default -> new ArrayList<>();
        };
    }
}
