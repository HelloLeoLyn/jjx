package com.jjx.engineering.printing.screen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.engineering.printing.film.FilmStyleCoPlateQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** 网版读模型：主表筛选分页；色版、产品、网框按主键批量IN组装，无跨聚合JOIN。
 * 共版关系仅按既有人工分组展开，来源快照不改写。 */
@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
class ScreenPlateQuery {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> CURRENT_STATUSES = Arrays.stream(ScreenService.PlateStatus.values())
            .filter(ScreenService.PlateStatus::occupiesFrame).map(Enum::name).toList();
    private static final List<String> HISTORY_STATUSES = Arrays.stream(ScreenService.PlateStatus.values())
            .filter(status -> !status.occupiesFrame()).map(Enum::name).toList();
    private final JdbcTemplate db;
    private final FilmStyleCoPlateQuery coPlate;
    private final ScreenPlateUsageQuery usageQuery;
    private static String marks(int size) { return String.join(",", Collections.nCopies(size, "?")); }
    /**
     * film-center 网版列表（任务码 dev-20261208-149）：只读，仅实体底片来源的 v2 网版。
     * 主表按状态/关键字过滤后分页，网框编号按主键批量 IN 回填，不做跨聚合 JOIN。
     */
    public Map<String,Object> listPlates(String keyword,String status,int pageNum,int pageSize) {
        return listPlates(keyword, status, null, null, pageNum, pageSize);
    }

    public Map<String,Object> listPlates(String keyword,String status,Long productId,int pageNum,int pageSize) {
        return listPlates(keyword, status, productId, null, pageNum, pageSize);
    }

    /**
     * 当前/历史范围先筛选后分页：当前=仍占框 PENDING/FAILED/RELEASED，历史=WASHED/SCRAPPED。
     * currentTotal/historyTotal 只忽略跨范围不适用的状态条件，其余关键字、产品/共版条件一致。
     */
    public Map<String,Object> listPlates(String keyword,String status,Long productId,String rawScope,
                                         int pageNum,int pageSize) {
        String scope = "HISTORY".equalsIgnoreCase(rawScope == null ? "" : rawScope.trim()) ? "HISTORY" : "CURRENT";
        String statusValue = status == null || status.isBlank() ? null : status.trim();
        StringBuilder base = new StringBuilder(
                " WHERE v2_registered=1 AND version_id IS NULL AND sources_json IS NOT NULL"
                + " AND JSON_UNQUOTE(JSON_EXTRACT(sources_json,'$[0].model'))='FILM'");
        List<Object> baseArgs = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            base.append(" AND (plate_no LIKE ? OR CAST(sources_json AS CHAR) LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            baseArgs.add(like);
            baseArgs.add(like);
        }
        if (productId != null) {
            var productStyles = db.queryForList("SELECT style_id FROM style WHERE product_id=?", Long.class, productId);
            var expanded = coPlate.expand(productStyles);
            List<Object> matchingStyles = new ArrayList<>(expanded);
            matchingStyles.addAll(expanded.stream().map(String::valueOf).toList());
            // 来源头部和逐色版行都可能保存产品；按完整JSON值匹配，1不会匹配到11，兼容历史字符串ID。
            base.append(" AND (JSON_CONTAINS(JSON_EXTRACT(sources_json,'$[*].productId'),CAST(? AS JSON))"
                    + " OR JSON_CONTAINS(JSON_EXTRACT(sources_json,'$[*].styles[*].productId'),CAST(? AS JSON))"
                    + " OR JSON_CONTAINS(JSON_EXTRACT(sources_json,'$[*].productId'),JSON_QUOTE(?))"
                    + " OR JSON_CONTAINS(JSON_EXTRACT(sources_json,'$[*].styles[*].productId'),JSON_QUOTE(?))");
            baseArgs.add(productId); baseArgs.add(productId); baseArgs.add(String.valueOf(productId)); baseArgs.add(String.valueOf(productId));
            if (!matchingStyles.isEmpty()) {
                base.append(" OR JSON_OVERLAPS(JSON_EXTRACT(sources_json,'$[*].styles[*].styleId'),CAST(? AS JSON))");
                baseArgs.add(JSON.valueToTree(matchingStyles).toString());
            }
            base.append(")");
        }
        String currentStatus = statusValue != null && CURRENT_STATUSES.contains(statusValue) ? statusValue : null;
        String historyStatus = statusValue != null && HISTORY_STATUSES.contains(statusValue) ? statusValue : null;
        int currentTotal = count(base, baseArgs, "CURRENT", currentStatus);
        int historyTotal = count(base, baseArgs, "HISTORY", historyStatus);
        int total = count(base, baseArgs, scope, statusValue);
        StringBuilder where = scoped(base, scope)
                .append(statusValue == null ? "" : " AND status=?");
        List<Object> args = new ArrayList<>(baseArgs);
        args.addAll("HISTORY".equals(scope) ? HISTORY_STATUSES : CURRENT_STATUSES);
        if (statusValue != null) args.add(statusValue);
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(pageSize);
        pageArgs.add((pageNum - 1) * pageSize);
        var rows = db.queryForList("""
            SELECT plate_id AS plateId, plate_no AS plateNo, frame_id AS frameId, stretch_id AS stretchId,
                   position, status, sources_json AS sourcesJson, released_by AS releasedBy,
                   released_time AS releasedTime, washed_time AS washedTime, end_reason AS endReason,
                   revision, create_by AS createdBy, create_time AS createTime
              FROM engineering_screen_plate
            """ + where + " ORDER BY plate_id DESC LIMIT ? OFFSET ?", pageArgs.toArray());
        var frameIds = rows.stream().map(row -> row.get("frameId")).filter(Objects::nonNull).distinct().toList();
        Map<Long,Object> frameNos = new HashMap<>();
        if (!frameIds.isEmpty())
            for (var frame : db.queryForList("SELECT frame_id AS frameId,frame_no AS frameNo FROM engineering_screen_frame WHERE frame_id IN (" + marks(frameIds.size()) + ")", frameIds.toArray()))
                frameNos.put(((Number) frame.get("frameId")).longValue(), frame.get("frameNo"));
        for (var row : rows) row.put("frameNo", frameNos.get(((Number) row.get("frameId")).longValue()));
        enrich(rows);
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("records", rows);
        result.put("total", total);
        result.put("scope", scope);
        result.put("currentTotal", currentTotal);
        result.put("historyTotal", historyTotal);
        return result;
    }

    private StringBuilder scoped(StringBuilder base, String scope) {
        List<String> statuses = "HISTORY".equals(scope) ? HISTORY_STATUSES : CURRENT_STATUSES;
        StringBuilder result = new StringBuilder(base).append(" AND status IN (")
                .append(marks(statuses.size())).append(")");
        return result;
    }

    private int count(StringBuilder base, List<Object> baseArgs, String scope, String status) {
        List<String> statuses = "HISTORY".equals(scope) ? HISTORY_STATUSES : CURRENT_STATUSES;
        StringBuilder where = scoped(base, scope);
        List<Object> args = new ArrayList<>(baseArgs);
        args.addAll(statuses);
        if (status != null) {
            where.append(" AND status=?");
            args.add(status);
        }
        Integer total = db.queryForObject("SELECT COUNT(*) FROM engineering_screen_plate" + where, Integer.class, args.toArray());
        return total == null ? 0 : total;
    }

    /** 批量补充当前/历史网版的真实占用；读取失败或缺资料用 usage/异常字段表达，不伪装空闲。 */
    public void enrichUsage(List<Map<String,Object>> rows) {
        if (usageQuery == null || rows == null || rows.isEmpty()) return;
        List<Long> ids = rows.stream().map(row -> row.get("plateId"))
                .filter(Objects::nonNull).map(value -> ((Number) value).longValue()).toList();
        if (ids.isEmpty()) return;
        Map<Long, ScreenPlateUsageQuery.Usage> usages;
        try {
            usages = usageQuery.byPlateIds(ids);
        } catch (RuntimeException error) {
            for (var row : rows) if (row.get("plateId") != null)
                row.put("usage", new ScreenPlateUsageQuery.Usage(ScreenPlateUsageQuery.State.UNKNOWN,
                        List.of(), List.of(), List.of("占用资料读取失败")));
            return;
        }
        for (var row : rows) {
            if (row.get("plateId") == null) continue;
            long id = ((Number) row.get("plateId")).longValue();
            if (usages.containsKey(id)) row.put("usage", usages.get(id));
        }
    }

    public void enrich(List<Map<String,Object>> rows) {
        Map<Map<String,Object>,Set<Long>> stylesOf = new IdentityHashMap<>();
        Map<Map<String,Object>,Set<Long>> productsOf = new IdentityHashMap<>();
        Set<Long> all = new LinkedHashSet<>();
        for (var row : rows) {
            Set<Long> styles = new LinkedHashSet<>(), products = new LinkedHashSet<>();
            try {
                JsonNode sources = JSON.readTree(Objects.toString(row.get("sourcesJson"), "[]"));
                if (sources.isArray()) for (var source : sources) {
                    add(products, source.path("productId"));
                    for (var style : source.path("styles")) { add(styles, style.path("styleId")); add(products, style.path("productId")); }
                }
            } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) { /* 旧来源缺失保留空展示，不推断覆盖 */ }
            stylesOf.put(row, styles); productsOf.put(row, products); all.addAll(styles);
        }
        var members = coPlate.members(all);
        Set<Long> expanded = new LinkedHashSet<>(all);
        members.values().forEach(expanded::addAll);
        var identities = coPlate.identities(expanded);
        Set<Long> productIds = new LinkedHashSet<>();
        productsOf.values().forEach(productIds::addAll);
        for (var identity : identities.values()) if (identity.get("productId") instanceof Number n) productIds.add(n.longValue());
        Map<Long,Map<String,Object>> products = new LinkedHashMap<>();
        if (!productIds.isEmpty()) for (var product : db.queryForList("SELECT product_id AS productId,product_code AS productCode,product_name AS productName FROM product WHERE product_id IN (" + marks(productIds.size()) + ")", productIds.toArray()))
            products.put(((Number) product.get("productId")).longValue(), product);
        for (var row : rows) {
            var direct = stylesOf.get(row);
            var originalProducts = productsOf.get(row);
            Set<Long> shared = new LinkedHashSet<>();
            for (Long id : direct) {
                shared.addAll(members.getOrDefault(id, Set.of(id)));
                var identity = identities.get(id);
                if (identity != null && identity.get("productId") instanceof Number n) originalProducts.add(n.longValue());
            }
            shared.removeAll(direct);
            var sharedStyles = shared.stream().map(identities::get).filter(Objects::nonNull).toList();
            Set<Long> sharedProductIds = new LinkedHashSet<>();
            for (var identity : sharedStyles) if (identity.get("productId") instanceof Number n) sharedProductIds.add(n.longValue());
            sharedProductIds.removeAll(originalProducts);
            row.put("sourceProducts", originalProducts.stream().map(products::get).filter(Objects::nonNull).toList());
            row.put("sharedProducts", sharedProductIds.stream().map(products::get).filter(Objects::nonNull).toList());
            row.put("sharedStyles", sharedStyles);
        }
        enrichUsage(rows);
    }
    private static void add(Set<Long> ids, JsonNode node) { long id = node.asLong(); if (id > 0) ids.add(id); }
}
