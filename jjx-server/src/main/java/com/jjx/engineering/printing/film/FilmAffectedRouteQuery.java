package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 定版后受影响路线只读查询（任务码 dev-20261208-151）：路线行 film_style_json 引用了变化色版，
 * 且路线已提交/已批准（approve_status=2/3）；只返回清单，不回写历史路线。
 */
@Repository
@RequiredArgsConstructor
public class FilmAffectedRouteQuery {
    private static final int PENDING = 2;
    private static final int APPROVED = 3;

    private final JdbcTemplate jdbc;

    List<Map<String, Object>> byStyleIds(Collection<Long> styleIds) {
        if (styleIds == null || styleIds.isEmpty()) return List.of();
        return jdbc.queryForList("""
            SELECT DISTINCT r.routing_id AS routingId, r.routing_code AS routingCode,
                   r.routing_name AS routingName, r.routing_version AS routingVersion,
                   r.approve_status AS approveStatus, r.product_id AS productId
              FROM engineering_routing_item i
              JOIN engineering_routing r ON r.routing_id=i.routing_id
              CROSS JOIN JSON_TABLE(i.film_style_json, '$.styles[*]'
                   COLUMNS (style_id BIGINT PATH '$.styleId' NULL ON EMPTY)) jt
             WHERE i.film_style_json IS NOT NULL
               AND jt.style_id IN (""" + FilmQuery.marks(styleIds.size()) + ") "
                + "AND r.approve_status IN (?,?) ORDER BY r.routing_id",
                append(styleIds, PENDING, APPROVED));
    }

    private static Object[] append(Collection<Long> styleIds, Object... tail) {
        Object[] args = new Object[styleIds.size() + tail.length];
        int index = 0;
        for (Long styleId : styleIds) args[index++] = styleId;
        for (Object value : tail) args[index++] = value;
        return args;
    }
}
