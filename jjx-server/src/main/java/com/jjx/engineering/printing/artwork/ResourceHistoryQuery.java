package com.jjx.engineering.printing.artwork;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * 局部操作记录读模型（CONVENTIONS §17，任务码 dev-20261129-007）。
 * 只做单表查询：按「资源类型 + 资源 ID」分页取 engineering_resource_maintenance，
 * 不做跨对象聚合，也不猜测缺失的历史关联。
 */
@Repository
@RequiredArgsConstructor
public class ResourceHistoryQuery {
    private final JdbcTemplate jdbc;

    long count(String resourceType, long resourceId) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM engineering_resource_maintenance WHERE resource_type=? AND resource_id=?",
                Long.class, resourceType, resourceId);
        return count == null ? 0L : count;
    }

    List<Map<String, Object>> page(String resourceType, long resourceId, int pageSize, int offset) {
        return jdbc.queryForList("""
            SELECT maintenance_id AS maintenanceId, resource_type AS resourceType, resource_id AS resourceId,
                   action_type AS actionType, before_status AS beforeStatus, after_status AS afterStatus,
                   successor_type AS successorType, successor_id AS successorId, description, operator,
                   operate_time AS operateTime
            FROM engineering_resource_maintenance
            WHERE resource_type=? AND resource_id=?
            ORDER BY operate_time DESC, maintenance_id DESC
            LIMIT ? OFFSET ?
            """, resourceType, resourceId, pageSize, offset);
    }
}
