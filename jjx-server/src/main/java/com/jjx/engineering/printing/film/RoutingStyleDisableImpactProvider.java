package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.enums.ApproveStatusEnum;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.*;

@Component
@RequiredArgsConstructor
public class RoutingStyleDisableImpactProvider implements DisableImpactProvider {
    private final FilmQuery query;
    private final RoutingStyleImpactRepository repository;

    public String type() {
        return "ROUTING_ITEM";
    }

    public String label() {
        return "工艺路线";
    }

    public int order() {
        return 50;
    }

    public List<Map<String, Object>> preview(DisableImpactCoordinator.Source source) {
        var result = new ArrayList<Map<String, Object>>();
        for (var row : query.routingItemsReferencing(source.no(), source.id())) {
            if (!StyleDisableImpactService.references(
                    StyleDisableImpactService.parse(row.get("filmStyleJson")),
                    source.id(),
                    source.no())) continue;
            var item = new LinkedHashMap<>(row);
            item.remove("filmStyleJson");
            item.remove("printRequirements");
            boolean editable = StyleDisableImpactService.routeEditable(row);
            item.put("id", row.get("itemId"));
            Integer status = row.get("approveStatus") instanceof Number number ? number.intValue() : null;
            boolean current = Boolean.TRUE.equals(row.get("isCurrent")) || row.get("isCurrent") instanceof Number number && number.intValue() == 1;
            String state = current ? "现行" : status != null && ApproveStatusEnum.isValidValue(status) ? ApproveStatusEnum.getByValue(status).getLabel() : "未知";
            item.put("no", row.get("routingCode") + " " + row.get("routingVersion") + "（" + state + "）");
            item.put("editable", editable);
            item.put("candidateDependency", "FILM:" + row.get("filmId"));
            item.put("allowedActions", editable ? List.of("KEEP", "REBIND") : List.of("KEEP"));
            item.put("recommended", "KEEP");
            item.put("detail", editable ? "草稿/被拒路线，可换绑" : "引用停用样式后历史保留；如需替换请新建路线版本");
            result.add(item);
        }
        return result;
    }

    public void lock(DisableImpactCoordinator.Source source, List<Map<String, Object>> rows) {
        repository.lock(
                rows.stream()
                        .map(r -> ((Number) r.get("routingId")).longValue())
                        .distinct()
                        .toList());
    }

    public void validate(
            DisableImpactCoordinator.Source source,
            Map<String, Object> row,
            DisableImpactCoordinator.Item item,
            Map<String, DisableImpactCoordinator.Item> choices) {
        if (!"REBIND".equals(item.action())) return;
        if (!Boolean.TRUE.equals(row.get("editable"))) throw new BusinessException("已批准/现行路线只能保持");
        StyleDisableImpactService.validateTarget(source, query.style(item.rebindStyleId()));
        long filmId = row.get("filmId") instanceof Number n ? n.longValue() : 0;
        var filmChoice = choices.get("FILM:" + filmId);
        boolean addedInBatch =
                filmChoice != null
                        && "REBIND".equals(filmChoice.action())
                        && Objects.equals(filmChoice.rebindStyleId(), item.rebindStyleId());
        if (filmId <= 0 || (!query.styleLinked(filmId, item.rebindStyleId()) && !addedInBatch))
            throw new BusinessException("目标样式必须属于该工序的同一档案");
    }

    public Map<String, Object> apply(
            DisableImpactCoordinator.Source source,
            Map<String, Object> row,
            DisableImpactCoordinator.Item item,
            String user) {
        var after = new LinkedHashMap<>(row);
        if (!"REBIND".equals(item.action())) return after;
        var current = query.routingItem(item.id());
        if (current == null || !StyleDisableImpactService.routeEditable(current))
            throw new BusinessException(409, "路线状态已变化，请刷新");
        var target = query.style(item.rebindStyleId());
        row.put("filmStyleJson", current.get("filmStyleJson"));
        row.put("printRequirements", current.get("printRequirements"));
        ObjectNode styles = object(current.get("filmStyleJson"));
        if (styles == null || !replace(styles.path("styles"), source, target))
            throw new BusinessException("工序样式引用无法解析");
        Object rawRequirements = current.get("printRequirements");
        ObjectNode requirements = object(rawRequirements);
        if (rawRequirements != null && requirements == null)
            throw new BusinessException("印刷要求无法解析，不能换绑");
        if (requirements != null && !replace(requirements.path("styles"), source, target))
            throw new BusinessException("印刷要求缺少对应样式引用，不能换绑");
        repository.rebind(
                item.id(),
                Objects.toString(current.get("filmStyleJson")),
                styles.toString(),
                rawRequirements,
                requirements == null ? null : requirements.toString());
        after.put("filmStyleJson", styles.toString());
        after.put("printRequirements", requirements == null ? null : requirements.toString());
        return after;
    }

    private static ObjectNode object(Object raw) {
        JsonNode node = StyleDisableImpactService.parse(raw);
        if (node != null && node.isTextual()) node = StyleDisableImpactService.parse(node.asText());
        return node instanceof ObjectNode o ? o : null;
    }

    static boolean replace(
            JsonNode nodes, DisableImpactCoordinator.Source source, Map<String, Object> target) {
        if (!(nodes instanceof ArrayNode array)) return false;
        boolean replaced = false;
        for (var node : array) {
            if (!(node instanceof ObjectNode item)) continue;
            if (item.path("styleId").asLong(-1) != source.id()
                    && !source.no().equals(item.path("styleNo").asText())) continue;
            item.put("styleId", ((Number) target.get("styleId")).longValue());
            item.put("styleNo", Objects.toString(target.get("styleNo"), ""));
            for (String field : List.of("name", "colorNo", "printSide","printOptions", "finish", "mesh"))
                if (item.has(field))
                    item.set(
                            field,
                            new com.fasterxml.jackson.databind.ObjectMapper()
                                    .valueToTree(target.get(field)));
            if (item.has("inkColor"))
                item.put("inkColor", Objects.toString(target.get("colorNo"), ""));
            replaced = true;
        }
        return replaced;
    }
}
