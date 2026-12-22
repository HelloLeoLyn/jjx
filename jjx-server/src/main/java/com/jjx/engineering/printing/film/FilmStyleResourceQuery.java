package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/**
 * 色版详情资源读模型：不写业务表。
 * 底片以 idx_film_copy_style_style 过滤，聚合内两表 JOIN 到 film_copy 主键；
 * 库位跨聚合按本页 location_id 单表 IN 补齐。网版单表按 sources_json 精确覆盖身份筛选，无跨聚合 JOIN。
 * 可用数复用台账既有实现，不在前端或此处重定义可用规则。
 */
@Repository
@RequiredArgsConstructor
public class FilmStyleResourceQuery {
    private final JdbcTemplate jdbc;
    private final FilmLedgerQuery ledger;
    @Autowired(required = false)
    private FilmStyleCoPlateQuery coPlateQuery;

    public enum Kind { COPY, PLATE }
    public record Page(List<Map<String, Object>> records, long total, int availableCount, int pageNum, int pageSize) {}

    @Transactional(readOnly = true)
    public Page page(long styleId, Kind kind, int page, int size) {
        if (styleId <= 0 || kind == null || page < 1 || page > 100000 || size < 1 || size > 50)
            throw new BusinessException(422, "色版资源分页参数无效");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM style WHERE style_id=?", Long.class, styleId) == 0)
            throw new BusinessException(404, "色版不存在，请刷新列表");
        return kind == Kind.COPY ? copies(styleId, page, size) : plates(styleId, page, size);
    }

    private Page copies(long styleId, int page, int size) {
        List<Long> ids = styleGroup(styleId);
        String from = " FROM film_copy_style cs JOIN film_copy c ON c.copy_id=cs.copy_id WHERE cs.style_id IN ("
                + FilmQuery.marks(ids.size()) + ")";
        long total = jdbc.queryForObject("SELECT COUNT(DISTINCT c.copy_id)" + from, Long.class, ids.toArray());
        List<Object> args = new ArrayList<>(ids);
        args.add(size);
        args.add((page - 1) * size);
        var rows = jdbc.queryForList("SELECT DISTINCT c.copy_id AS id,c.copy_no AS no,c.status,c.location,"
                + "c.location_id AS locationId,c.slot_no AS slotNo" + from
                + " ORDER BY c.copy_id DESC LIMIT ? OFFSET ?", args.toArray());
        attachLocations(rows);
        attachSources(rows, ids, Kind.COPY);
        int available = ledger.availableCopyCounts(List.of(styleId)).getOrDefault(styleId, 0);
        return new Page(rows, total, available, page, size);
    }

    private void attachLocations(List<Map<String, Object>> rows) {
        var ids = rows.stream().map(row -> row.get("locationId")).filter(Number.class::isInstance)
                .map(value -> ((Number) value).longValue()).distinct().toList();
        if (ids.isEmpty()) return;
        var labels = new HashMap<Long, Map<String, Object>>();
        for (var row : jdbc.queryForList("SELECT location_id AS locationId,location_code AS locationCode,"
                + "location_name AS locationName FROM inventory_storage_location WHERE location_id IN ("
                + FilmQuery.marks(ids.size()) + ")", ids.toArray()))
            labels.put(((Number) row.get("locationId")).longValue(), row);
        for (var row : rows) {
            if (row.get("locationId") instanceof Number id && labels.containsKey(id.longValue())) {
                var location = labels.get(id.longValue());
                row.put("locationCode", location.get("locationCode"));
                row.put("locationName", location.get("locationName"));
            }
        }
    }

    private Page plates(long styleId, int page, int size) {
        // 与台账 JSON_TABLE 的 BIGINT 身份口径一致，精确匹配；共版组内样式也纳入同一资源集合。
        List<Long> ids = styleGroup(styleId);
        String from = " FROM engineering_screen_plate p CROSS JOIN JSON_TABLE(p.sources_json,'$[*]'"
                + " COLUMNS(NESTED PATH '$.styles[*]' COLUMNS(style_id BIGINT PATH '$.styleId' NULL ON EMPTY))) covered"
                + " WHERE p.sources_json IS NOT NULL AND covered.style_id IN (" + FilmQuery.marks(ids.size()) + ")";
        long total = jdbc.queryForObject("SELECT COUNT(DISTINCT p.plate_id)" + from, Long.class, ids.toArray());
        List<Object> args = new ArrayList<>(ids);
        args.add(size);
        args.add((page - 1) * size);
        var rows = jdbc.queryForList("SELECT DISTINCT p.plate_id AS id,p.plate_no AS no,p.status,p.position" + from
                + " ORDER BY p.plate_id DESC LIMIT ? OFFSET ?", args.toArray());
        attachSources(rows, ids, Kind.PLATE);
        int available = ledger.availablePlateCounts(List.of(styleId)).getOrDefault(styleId, 0);
        return new Page(rows, total, available, page, size);
    }

    /** 本页资源的原始覆盖色版，与当前共版组取交集；产品跨聚合单表 IN 补齐。 */
    private void attachSources(List<Map<String, Object>> rows, List<Long> groupIds, Kind kind) {
        if (rows.isEmpty()) return;
        List<Long> resourceIds = rows.stream().map(row -> ((Number) row.get("id")).longValue()).toList();
        List<Object> args = new ArrayList<>(resourceIds);
        args.addAll(groupIds);
        String resourceMarks = FilmQuery.marks(resourceIds.size());
        String styleMarks = FilmQuery.marks(groupIds.size());
        String sql = kind == Kind.COPY
                ? "SELECT copy_id AS id,style_id AS styleId FROM film_copy_style WHERE copy_id IN ("
                    + resourceMarks + ") AND style_id IN (" + styleMarks + ")"
                : "SELECT p.plate_id AS id,covered.style_id AS styleId FROM engineering_screen_plate p"
                    + " CROSS JOIN JSON_TABLE(p.sources_json,'$[*]' COLUMNS(NESTED PATH '$.styles[*]'"
                    + " COLUMNS(style_id BIGINT PATH '$.styleId' NULL ON EMPTY))) covered"
                    + " WHERE p.plate_id IN (" + resourceMarks + ") AND covered.style_id IN (" + styleMarks + ")";
        var coverage = jdbc.queryForList(sql, args.toArray());
        Map<Long, Set<Long>> sources = new LinkedHashMap<>();
        Set<Long> styleIds = new LinkedHashSet<>();
        for (var source : coverage) {
            long id = ((Number) source.get("id")).longValue();
            long styleId = ((Number) source.get("styleId")).longValue();
            sources.computeIfAbsent(id, key -> new LinkedHashSet<>()).add(styleId);
            styleIds.add(styleId);
        }
        // 可选注入仅兼容既有单元测试；运行时由 Spring 注入同一共版读模型。
        var identities = (coPlateQuery == null ? new FilmStyleCoPlateQuery(jdbc) : coPlateQuery).identities(styleIds);
        for (var row : rows) {
            var ids = sources.getOrDefault(((Number) row.get("id")).longValue(), Set.of());
            row.put("sources", identities.entrySet().stream().filter(entry -> ids.contains(entry.getKey()))
                    .map(Map.Entry::getValue).toList());
        }
    }

    /** 共版组内的底片/网版都算本行可用；无共版时仍是本行。 */
    private List<Long> styleGroup(long styleId) {
        if (coPlateQuery == null) return List.of(styleId);
        Set<Long> members = coPlateQuery.expand(List.of(styleId));
        return members.isEmpty() ? List.of(styleId) : new ArrayList<>(members);
    }
}
