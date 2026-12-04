package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.utils.Sha256Utils;
import com.jjx.event.EventPublishSupport;
import com.jjx.event.PrintingEventDelivery;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/**
 * 工艺路线待晒版提醒（任务码 dev-20261203-020）：只为「有档案、定版后仍无可用网版」发一次提醒，
 * 网版放行后按样式反查受影响路线并关闭对应待办。缺版判定复用齐套/开工的同一候选口径。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RoutePlateDemandService {
    public static final String EVENT = "printing.route.missingplate";
    private static final Set<String> DEAD_PLATE = Set.of("WASHED", "SCRAPPED");

    private final FilmEngineeringQuery queries;
    private final FilmEngineeringService bindings;
    private final FilmPlateService plates;
    private final PrintChainQuery chains;
    private final PrintingEventDelivery delivery;
    private final ObjectMapper json;

    public List<Map<String, Object>> gaps(long routingId) {
        return gaps(routingId, plates.evaluator());
    }

    /** 提交/审批/发布时按当前冻结绑定重算；状态区分「未晒版」与「有版未放行」。 */
    public void notify(long routingId, String source) {
        var route = queries.routing(routingId);
        if (route == null) return;
        List<Map<String, Object>> gaps = gaps(routingId, plates.evaluator());
        if (gaps.isEmpty()) {
            complete(routingId, operator());
            return;
        }
        queue(routingId, source, gaps, route, null);
    }

    /**
     * 网版洗版/报废/检验失败后重算受影响路线：缺版则按「处置事件」新周期再提醒，
     * 周期带 plateId+action，避免与提交/发布时的旧周期去重后不再提醒。
     */
    public void resourceChanged(Collection<Long> styleIds, long plateId, String action, String actor) {
        if (styleIds == null || styleIds.isEmpty()) return;
        var evaluator = plates.evaluator();
        for (long routingId : queries.routingIdsByStyles(styleIds)) {
            var route = queries.routing(routingId);
            if (route == null) continue;
            try {
                var gaps = gaps(routingId, evaluator);
                if (!gaps.isEmpty()) queue(routingId, "resource", gaps, route, "res:" + plateId + ":" + action);
            } catch (RuntimeException error) {
                log.warn("路线待晒版重算跳过 routingId={}：{}", routingId, error.getMessage());
            }
        }
    }

    /** 待晒版汇总：当前已批准路线逐条重算缺口，分页返回（路线数有限，内存组装）。 */
    public Map<String, Object> summary(Long productId, String keyword, Integer pageNum, Integer pageSize) {
        int page = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int size = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 100);
        var routes = queries.routesForPlateGaps(productId, keyword);
        var evaluator = plates.evaluator();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var route : routes) {
            long routingId = ((Number) route.get("routingId")).longValue();
            try {
                for (var gap : gaps(routingId, evaluator)) {
                    Map<String, Object> row = new LinkedHashMap<>(route);
                    row.putAll(gap);
                    rows.add(row);
                }
            } catch (RuntimeException error) {
                log.warn("待晒版汇总跳过 routingId={}：{}", routingId, error.getMessage());
            }
        }
        rows.sort(Comparator.comparing((Map<String, Object> row) -> Objects.toString(row.get("routingCode"), ""))
                .thenComparing(row -> Objects.toString(row.get("styleNo"), "")));
        int from = Math.min((page - 1) * size, rows.size());
        int to = Math.min(from + size, rows.size());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", new ArrayList<>(rows.subList(from, to)));
        result.put("total", rows.size());
        result.put("pageNum", page);
        result.put("pageSize", size);
        return result;
    }

    private void queue(long routingId, String source, List<Map<String, Object>> gaps,
                       Map<String, Object> route, String extraCycle) {
        String styleNos = gaps.stream().map(gap -> Objects.toString(gap.get("styleNo"), ""))
                .filter(no -> !no.isBlank()).distinct().collect(Collectors.joining("、"));
        Map<String, Object> body = EventPublishSupport.payload("printing", routingId,
                Objects.toString(route.get("routingCode"), null));
        body.put("count", gaps.size());
        body.put("styleNos", styleNos);
        body.put("source", source);
        body.put("routingVersion", Objects.toString(route.get("routingVersion"), ""));
        String fingerprint = gaps.stream().map(gap -> gap.get("styleId") + ":" + gap.get("state"))
                .sorted().collect(Collectors.joining(","));
        String cycle = "route:" + routingId + ":" + Objects.toString(route.get("routingVersion"), "")
                + ":" + Sha256Utils.ofText(fingerprint).substring(0, 16)
                + (extraCycle == null ? "" : ":" + extraCycle);
        delivery.queue(EVENT, routingId, cycle, body);
    }

    /** 发布生产规范时按冻结快照里的路线逐条复查，路线重复只算一次。 */
    public void notifySnapshot(String snapshotJson) {
        JsonNode snapshot = bindings.parse(snapshotJson);
        if (snapshot == null || !snapshot.path("printingItems").isArray()) return;
        Set<Long> routingIds = new LinkedHashSet<>();
        for (JsonNode item : snapshot.path("printingItems")) {
            long routingId = item.path("routingId").asLong();
            if (routingId > 0) routingIds.add(routingId);
        }
        for (long routingId : routingIds) notify(routingId, "publish");
    }

    /** 版放行后关闭已满足的路线待办；仍缺版的不动，保留原提醒周期。 */
    public void closedForStyles(Collection<Long> styleIds, String actor) {
        if (styleIds == null || styleIds.isEmpty()) return;
        var evaluator = plates.evaluator();
        for (long routingId : queries.routingIdsByStyles(styleIds)) {
            try {
                if (gaps(routingId, evaluator).isEmpty())
                    delivery.complete(List.of(EVENT), routingId, actor == null || actor.isBlank() ? operator() : actor);
            } catch (BusinessException error) {
                log.warn("路线待晒版复查跳过 routingId={}：{}", routingId, error.getMessage());
            }
        }
    }

    private List<Map<String, Object>> gaps(long routingId, BiFunction<JsonNode, JsonNode, List<Map<String, Object>>> evaluator) {
        var rows = queries.routingPrintRows(routingId);
        if (rows.isEmpty()) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (var row : rows) {
            long filmId = ((Number) row.get("filmId")).longValue();
            Object rawBinding = row.get("filmStyleJson");
            ObjectNode binding;
            try {
                binding = bindings.frozen(filmId, rawBinding == null ? null : rawBinding.toString());
            } catch (BusinessException error) {
                log.warn("路线印刷快照无效，跳过缺版提醒 routingItemId={}：{}", row.get("routingItemId"), error.getMessage());
                continue;
            }
            JsonNode requirements = bindings.parse(row.get("printRequirements") == null ? null : row.get("printRequirements").toString());
            for (JsonNode style : binding.path("styles")) {
                long styleId = style.path("styleId").asLong();
                ObjectNode single = binding.deepCopy();
                single.putArray("styles").add(style);
                int candidates;
                try {
                    candidates = evaluator.apply(single, requirements).size();
                } catch (RuntimeException error) {
                    candidates = 0;
                }
                if (candidates > 0) continue;
                boolean anyPlate = chains.platesOfStyles(List.of(styleId)).stream()
                        .anyMatch(plate -> !DEAD_PLATE.contains(Objects.toString(plate.get("status"), "")));
                Map<String, Object> gap = new LinkedHashMap<>();
                gap.put("routingItemId", row.get("routingItemId"));
                gap.put("processName", row.get("processName"));
                gap.put("styleId", styleId);
                gap.put("styleNo", style.path("styleNo").asText());
                gap.put("styleName", style.path("name").asText(null));
                gap.put("filmNo", binding.path("filmNo").asText(null));
                gap.put("state", anyPlate ? "PLATE_NOT_READY" : "NO_PLATE");
                result.add(gap);
            }
        }
        return result;
    }

    private void complete(long routingId, String actor) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) return;
        delivery.complete(List.of(EVENT), routingId, actor);
    }

    private String operator() {
        try {
            String name = SecurityUtils.getUsername();
            return name == null || name.isBlank() ? "system" : name;
        } catch (RuntimeException error) {
            return "system";
        }
    }
}
