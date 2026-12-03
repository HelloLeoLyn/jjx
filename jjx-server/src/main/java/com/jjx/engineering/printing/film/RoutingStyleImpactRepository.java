package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/** 工艺路线聚合内锁定路线及工序行，只写两份样式引用。 */
@Repository
@RequiredArgsConstructor
public class RoutingStyleImpactRepository {
    private final JdbcTemplate jdbc;

    void lock(Collection<Long> routeIds) {
        if (routeIds.isEmpty()) return;
        var ids = new TreeSet<>(routeIds);
        jdbc.queryForList(
                "SELECT routing_id FROM engineering_routing WHERE routing_id IN ("
                        + FilmQuery.marks(ids.size())
                        + ") ORDER BY routing_id FOR UPDATE",
                ids.toArray());
        jdbc.queryForList(
                "SELECT detail_id FROM engineering_routing_item WHERE routing_id IN ("
                        + FilmQuery.marks(ids.size())
                        + ") ORDER BY detail_id FOR UPDATE",
                ids.toArray());
    }

    void rebind(
            long id,
            String beforeStyles,
            String afterStyles,
            Object beforeRequirements,
            String afterRequirements) {
        int count =
                jdbc.update(
                        "UPDATE engineering_routing_item SET"
                            + " film_style_json=?,print_requirements=?,update_time=NOW() WHERE"
                            + " detail_id=?",
                        afterStyles,
                        afterRequirements,
                        id);
        if (count != 1) throw new BusinessException(409, "路线工序已变化，请刷新");
    }
}
