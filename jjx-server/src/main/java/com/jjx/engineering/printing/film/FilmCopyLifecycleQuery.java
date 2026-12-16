package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/** 生命周期读模型：均单表或批量IN组装，履历沿主键/父片/批次索引读取。 */
@Repository
@RequiredArgsConstructor
public class FilmCopyLifecycleQuery {
    private final JdbcTemplate jdbc;

    Map<String, Object> request(long id) {
        var rows =
                jdbc.queryForList(
                        "SELECT request_id AS requestId,request_no AS requestNo,biz_id AS"
                            + " filmId,quantity,status FROM biz_request WHERE request_id=? AND"
                            + " biz_type=?",
                        id,
                        FilmService.BIZ_TYPE);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /**
     * 同档案同版本、仍可用的底片及其覆盖色版（dev-20261208-160 重复出片提示）。
     * 聚合内两表：film_copy 驱动、film_copy_style 明细，均按 copy_id 主键/索引关联。
     */
    List<Map<String, Object>> availableCopiesWithStyles(long filmId, long versionId) {
        return jdbc.queryForList(
                "SELECT c.copy_id AS copyId,c.copy_no AS copyNo,c.status AS status,"
                        + "GROUP_CONCAT(cs.style_id ORDER BY cs.style_id) AS styleIds "
                        + "FROM film_copy c JOIN film_copy_style cs ON cs.copy_id=c.copy_id "
                        + "WHERE c.film_id=? AND c.film_version_id=? AND c.status IN ('AVAILABLE','REMAINING') "
                        + "GROUP BY c.copy_id,c.copy_no,c.status",
                filmId, versionId);
    }

    List<Long> styleIds(long id) {        return jdbc.queryForList(
                "SELECT style_id FROM film_copy_style WHERE copy_id=? ORDER BY style_id",
                Long.class,
                id);
    }

    Map<String, Object> copy(long id) {
        var rows =
                jdbc.queryForList(
                        "SELECT copy_id AS copyId,copy_no AS copyNo,film_id AS filmId,request_id AS"
                            + " requestId,parent_copy_id AS"
                            + " parentCopyId,status,location,location_id AS locationId,slot_no AS slotNo,size,material,thickness_mm AS"
                            + " thicknessMm,lock_version AS revision,design_file_id AS"
                            + " designFileId,design_source_json AS designSourceJson,film_version_id AS filmVersionId,imposition_id AS"
                            + " impositionId,CASE WHEN imposition_id IS NOT NULL THEN 'IMPOSITION' ELSE 'FILM' END AS sourceType,content_snapshot AS"
                            + " contentSnapshot,received_time AS"
                            + " receivedTime,create_time AS createTime FROM film_copy WHERE"
                            + " copy_id=?",
                        id);
        if (rows.isEmpty()) return null;
        attachLocations(rows);
        return rows.getFirst();
    }

    List<Map<String, Object>> requestCopies(long requestId) {
        var rows =
                jdbc.queryForList(
                        "SELECT copy_id AS copyId,copy_no AS copyNo,film_id AS filmId,request_id AS"
                            + " requestId,status,lock_version AS revision,content_snapshot AS"
                            + " contentSnapshot,location,location_id AS locationId,slot_no AS slotNo,received_time AS receivedTime FROM film_copy WHERE"
                            + " request_id=? ORDER BY copy_id",
                        requestId);
        attachLocations(rows);
        return rows;
    }

    /** 读模型展示：按 location_id 批量回填库位编码/名称（单表 IN，跨聚合不 JOIN）。 */
    private void attachLocations(List<Map<String, Object>> rows) {
        var ids = rows.stream()
                .map(row -> row.get("locationId"))
                .filter(Number.class::isInstance)
                .map(value -> ((Number) value).longValue())
                .distinct()
                .toList();
        if (ids.isEmpty()) return;
        Map<Long, Map<String, Object>> labels = new HashMap<>();
        for (var row : jdbc.queryForList(
                "SELECT location_id AS locationId,location_code AS locationCode,location_name AS locationName"
                        + " FROM inventory_storage_location WHERE location_id IN ("
                        + String.join(",", java.util.Collections.nCopies(ids.size(), "?")) + ")",
                ids.toArray()))
            labels.put(((Number) row.get("locationId")).longValue(), row);
        for (var row : rows) {
            if (!(row.get("locationId") instanceof Number id)) continue;
            var label = labels.get(id.longValue());
            if (label == null) continue;
            row.put("locationCode", label.get("locationCode"));
            row.put("locationName", label.get("locationName"));
        }
    }

    List<Map<String, Object>> children(long id) {
        return jdbc.queryForList(
                "SELECT copy_id AS copyId,copy_no AS copyNo,status FROM film_copy WHERE"
                    + " parent_copy_id=? ORDER BY copy_id",
                id);
    }

    List<Map<String, Object>> events(long id) {
        return jdbc.queryForList(
                "SELECT maintenance_id AS eventId,action_type AS action,before_status AS"
                    + " beforeStatus,after_status AS afterStatus,description AS"
                    + " reason,operator,operate_time AS time,batch_request_id AS"
                    + " batchRequestId,result_snapshot AS snapshot FROM"
                    + " engineering_resource_maintenance WHERE resource_type=? AND resource_id=?"
                    + " ORDER BY operate_time,maintenance_id",
                "FILM_COPY",
                id);
    }

    /** 最近使用的菲林片存放位置（任务码 dev-20261212-008）：单表 distinct，最近使用倒序，最多 20 条。 */
    List<String> recentLocations(int limit) {
        return jdbc.queryForList(
                "SELECT TRIM(location) FROM film_copy"
                        + " WHERE location IS NOT NULL AND TRIM(location)<>''"
                        + " GROUP BY TRIM(location)"
                        + " ORDER BY MAX(update_time) DESC, MAX(copy_id) DESC LIMIT ?",
                String.class, Math.max(1, Math.min(20, limit)));
    }

    Long requestId(long id) {
        var rows =
                jdbc.queryForList(
                        "SELECT request_id FROM film_copy WHERE copy_id=?", Long.class, id);
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
