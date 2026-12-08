package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.jjx.common.enums.ApproveStatusEnum;
import com.jjx.common.exception.BusinessException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.util.*;

/** 样式接入通用停用编排；对象处置规则由各提供者维护。dev-20261202-017。 */
@Service
@RequiredArgsConstructor
public class StyleDisableImpactService {
    private final FilmQuery query;
    private final StyleDeletionRepository root;
    private final DisableImpactCoordinator coordinator;
    private final List<DisableImpactProvider> impactProviders;

    public record Item(String type, Long id, String action, Long rebindStyleId) {}

    public record Apply(
            String requestId, Integer expectedRevision, String reason, List<Item> items) {}

    private List<DisableImpactProvider> providers() {
        return impactProviders.stream()
                .sorted(Comparator.comparingInt(DisableImpactProvider::order))
                .toList();
    }

    public Map<String, Object> preview(long id) {
        requireDisableable(root.load(id));
        var result = coordinator.preview(root, id, providers());
        var resource = (Map<?, ?>) result.get("resource");
        result.put(
                "style",
                Map.of(
                        "styleId",
                        resource.get("id"),
                        "styleNo",
                        resource.get("no"),
                        "status",
                        resource.get("status"),
                        "revision",
                        resource.get("revision")));
        return result;
    }

    public Map<String, Object> apply(long id, Apply input) {
        requireDisableable(root.load(id));
        if (input == null) throw new BusinessException("停用内容不能为空");
        var items =
                input.items() == null
                        ? null
                        : input.items().stream()
                                .map(
                                        i ->
                                                i == null
                                                        ? null
                                                        : new DisableImpactCoordinator.Item(
                                                                i.type(),
                                                                i.id(),
                                                                i.action(),
                                                                i.rebindStyleId()))
                                .toList();
        var result =
                new LinkedHashMap<>(
                        coordinator.apply(
                                root,
                                id,
                                new DisableImpactCoordinator.Apply(
                                        input.requestId(),
                                        input.expectedRevision(),
                                        input.reason(),
                                        items),
                                providers()));
        result.put("styleId", result.get("resourceId"));
        result.put("styleNo", result.get("resourceNo"));
        return result;
    }

    /** 作废是终态：不允许再走停用/换绑；停用必须先看影响预检。 */
    private static void requireDisableable(DisableImpactCoordinator.Source source) {
        if (FilmEngineeringQuery.STYLE_VOID.equals(source.status()))
            throw new BusinessException(409, "色版行已作废，不能再停用或换绑");
    }

    public Map<String, Object> candidates(
            long styleId,
            String type,
            long objectId,
            String keyword,
            Integer pageNum,
            Integer pageSize) {
        return candidates(styleId, type, objectId, keyword, pageNum, pageSize, null);
    }

    public Map<String, Object> candidates(
            long styleId,
            String type,
            long objectId,
            String keyword,
            Integer pageNum,
            Integer pageSize,
            Long proposedTargetId) {
        var source = root.load(styleId);
        var provider =
                providers().stream()
                        .filter(p -> p.type().equals(type))
                        .findFirst()
                        .orElseThrow(() -> new BusinessException("不支持的处置对象"));
        var row =
                provider.preview(source).stream()
                        .filter(r -> ((Number) r.get("id")).longValue() == objectId)
                        .findFirst()
                        .orElseThrow(() -> new BusinessException(409, "对象不在影响范围，请刷新"));
        if (!Boolean.TRUE.equals(row.get("editable"))) throw new BusinessException("只读对象不能换绑");
        long filmId = ((Number) row.get("filmId")).longValue();
        var associated = new ArrayList<>(query.styleIdsOfFilms(List.of(filmId)));
        if ("ROUTING_ITEM".equals(type) && proposedTargetId != null) {
            validateTarget(source, query.style(proposedTargetId));
            if (!associated.contains(proposedTargetId)) associated.add(proposedTargetId);
        }
        int page = pageNum == null ? 1 : Math.max(1, pageNum),
                size = pageSize == null ? 20 : Math.max(1, Math.min(100, pageSize));
        return query.rebindCandidates(
                source.id(),
                source.productId(),
                associated,
                "ROUTING_ITEM".equals(type),
                keyword,
                page,
                size);
    }

    static void validateTarget(DisableImpactCoordinator.Source source, Map<String, Object> target) {
        if (target == null) throw new BusinessException("换绑目标样式不存在");
        if (!FilmEngineeringQuery.STYLE_ACTIVE.equals(target.get("status")))
            throw new BusinessException("换绑目标必须已启用");
        if (((Number) target.get("styleId")).longValue() == source.id())
            throw new BusinessException("不能换绑到当前停用样式");
        Long product = target.get("productId") instanceof Number n ? n.longValue() : null;
        if (source.productId() != null && !source.productId().equals(product))
            throw new BusinessException("目标样式必须属于同一产品");
    }

    static JsonNode parse(Object raw) {
        return DisableImpactSupport.parse(raw);
    }

    static boolean references(JsonNode node, long id, String no) {
        return StyleRefs.references(node, id, no);
    }

    static boolean routeEditable(Map<String, Object> row) {
        if (row == null) return false;
        if (Boolean.TRUE.equals(row.get("isCurrent")) || row.get("isCurrent") instanceof Number n && n.intValue() == 1) return false;
        Integer status = row.get("approveStatus") instanceof Number n ? n.intValue() : null;
        return status != null && ApproveStatusEnum.isEditable(status);
    }
}
