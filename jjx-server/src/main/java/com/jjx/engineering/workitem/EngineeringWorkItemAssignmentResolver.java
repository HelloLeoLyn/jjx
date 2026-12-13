package com.jjx.engineering.workitem;

import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.JdbcTemplate;
import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 工程组/责任人解析（dev-20261213-002）：
 * 先按产品类别找工程组，类别缺失时回退到工艺路线首道工序，再按 sys_config 责任矩阵落人；
 * 矩阵无人时保留组队列，由主管改派。矩阵键：engineering.work-item.owner.&lt;groupKey&gt; / .default。
 */
@Component
@RequiredArgsConstructor
public class EngineeringWorkItemAssignmentResolver {
    private final JdbcTemplate jdbc;

    public record Assignment(String groupKey, Long assigneeId, String assigneeName) {}

    public Assignment resolve(long productId) {
        String groupKey = group(productId);
        String owner = config("engineering.work-item.owner." + groupKey);
        if (owner == null || owner.isBlank()) owner = config("engineering.work-item.owner.default");
        if (owner != null && !owner.isBlank()) {
            List<Map<String, Object>> users = jdbc.queryForList(
                    "SELECT user_id AS id, COALESCE(NULLIF(nick_name,''),user_name) AS name FROM sys_user "
                            + "WHERE user_name=? AND status='0' AND del_flag='0' LIMIT 1", owner.trim());
            if (!users.isEmpty()) {
                Map<String, Object> user = users.getFirst();
                long id = ((Number) user.get("id")).longValue();
                return new Assignment(groupKey, id, String.valueOf(user.get("name")));
            }
        }
        return new Assignment(groupKey, null, null);
    }

    /** 组键：CAT:&lt;类别ID&gt;，无类别时 PROC:&lt;首道工序编码&gt;，再回退 ENGINEERING。 */
    public String group(long productId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT p.category_id AS categoryId, c.category_name AS categoryName "
                        + "FROM product p LEFT JOIN product_category c ON c.category_id=p.category_id "
                        + "WHERE p.product_id=? LIMIT 1", productId);
        if (!rows.isEmpty() && rows.getFirst().get("categoryId") != null) {
            return "CAT:" + ((Number) rows.getFirst().get("categoryId")).longValue();
        }
        List<Map<String, Object>> process = jdbc.queryForList(
                "SELECT sp.process_code AS code FROM product p "
                        + "JOIN engineering_routing_item i ON i.routing_id=p.current_route_id "
                        + "JOIN engineering_standard_process sp ON sp.process_id=i.process_id "
                        + "WHERE p.product_id=? ORDER BY i.process_order,i.detail_id LIMIT 1", productId);
        if (!process.isEmpty() && process.getFirst().get("code") != null)
            return "PROC:" + process.getFirst().get("code");
        return "ENGINEERING";
    }

    private String config(String key) {
        List<String> values = jdbc.queryForList(
                "SELECT config_value FROM sys_config WHERE config_key=?", String.class, key);
        return values.isEmpty() ? null : values.getFirst();
    }
}
