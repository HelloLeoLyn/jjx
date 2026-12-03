package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

/** 通用停用编排：提供者扩展影响组，统一校验、幂等、事务与审计。 */
@Service
@RequiredArgsConstructor
public class DisableImpactCoordinator {
    public record Source(
            String type, long id, String no, int revision, String status, Long productId) {}

    public record Item(String type, Long id, String action, Long rebindStyleId) {}

    public record Apply(
            String requestId, Integer expectedRevision, String reason, List<Item> items) {}

    public interface Root {
        Source load(long id);

        Source lock(long id, Collection<Long> targetIds);

        void disable(Source source, String user);
    }

    private final MaintenanceAuditRepository audit;

    public Map<String, Object> preview(Root root, long id, List<DisableImpactProvider> providers) {
        Source source = root.load(id);
        List<Map<String, Object>> groups = new ArrayList<>();
        Map<String, Integer> summary = new LinkedHashMap<>();
        for (var provider : providers) {
            var rows = provider.preview(source);
            groups.add(
                    Map.of(
                            "type",
                            provider.type(),
                            "label",
                            provider.label(),
                            "writable",
                            rows.stream().anyMatch(r -> Boolean.TRUE.equals(r.get("editable"))),
                            "items",
                            rows));
            summary.put(provider.type(), rows.size());
        }
        var result = new LinkedHashMap<String, Object>();
        result.put(
                "resource",
                Map.of(
                        "id",
                        source.id(),
                        "no",
                        source.no(),
                        "type",
                        source.type(),
                        "status",
                        source.status(),
                        "revision",
                        source.revision()));
        result.put("productId", source.productId());
        result.put("groups", groups);
        result.put("summary", summary);
        return result;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> apply(
            Root root, long id, Apply input, List<DisableImpactProvider> providers) {
        String user = SecurityUtils.getUsername();
        if (user == null || user.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        if (input == null || input.expectedRevision() == null)
            throw new BusinessException("缺少停用内容或版本");
        String requestId = required(input.requestId(), 64, "请求编号"),
                reason = required(input.reason(), 300, "停用原因");
        Map<String, Item> selected = new LinkedHashMap<>();
        if (input.items() != null)
            for (var item : input.items()) {
                if (item == null
                        || item.type() == null
                        || item.id() == null
                        || item.id() <= 0
                        || !("KEEP".equals(item.action()) || "REBIND".equals(item.action())))
                    throw new BusinessException("处置对象或动作无效");
                if ("REBIND".equals(item.action())
                        && (item.rebindStyleId() == null || item.rebindStyleId() <= 0))
                    throw new BusinessException("换绑必须选择目标样式");
                if (selected.putIfAbsent(key(item.type(), item.id()), item) != null)
                    throw new BusinessException("处置对象重复");
            }
        var targets =
                selected.values().stream()
                        .filter(i -> "REBIND".equals(i.action()))
                        .map(Item::rebindStyleId)
                        .distinct()
                        .toList();
        // 所有样式按主键顺序锁定；重复请求等待首次事务结束后读取回执。
        Source source = root.lock(id, targets);
        String hash =
                DisableImpactSupport.sha256(
                        source.type()
                                + "|"
                                + id
                                + "|"
                                + input.expectedRevision()
                                + "|"
                                + reason
                                + "|"
                                + canonical(selected));
        var receipt = audit.receipt(requestId);
        if (receipt != null) {
            if (!hash.equals(receipt.hash())) throw new BusinessException(409, "请求编号已用于其它停用操作");
            return receipt.result();
        }
        if ("DISABLED".equals(source.status())) throw new BusinessException(409, "对象已是停用状态，请刷新");
        if (input.expectedRevision() != source.revision())
            throw new BusinessException(409, "对象已变化，请刷新后重试");
        record Work(DisableImpactProvider provider, Map<String, Object> row, Item item) {}
        List<Work> work = new ArrayList<>();
        Set<String> known = new HashSet<>();
        for (var provider : providers) {
            var rows = provider.preview(source);
            provider.lock(source, rows);
            // 锁后重读，不能用预览时的关联数量、路线状态决定写入。
            rows = provider.preview(source);
            for (var row : rows) {
                long objectId = ((Number) row.get("id")).longValue();
                String key = key(provider.type(), objectId);
                known.add(key);
                var item =
                        selected.getOrDefault(
                                key,
                                new Item(
                                        provider.type(),
                                        objectId,
                                        Objects.toString(row.get("recommended"), "KEEP"),
                                        null));
                if ("REBIND".equals(item.action()) && item.rebindStyleId() == null)
                    throw new BusinessException("对象 " + row.get("no") + " 必须选择换绑目标");
                @SuppressWarnings("unchecked")
                var allowed = (List<String>) row.get("allowedActions");
                if (allowed == null || !allowed.contains(item.action()))
                    throw new BusinessException("对象 " + row.get("no") + " 不允许所选处置，请刷新");
                provider.validate(source, row, item, selected);
                work.add(new Work(provider, row, item));
            }
        }
        if (!known.containsAll(selected.keySet()))
            throw new BusinessException(409, "处置对象已不在影响范围，请刷新");
        root.disable(source, user);
        List<Map<String, Object>> applied = new ArrayList<>();
        for (var entry : work) {
            var after = entry.provider().apply(source, entry.row(), entry.item(), user);
            audit.object(
                    entry.provider().type(),
                    entry.item().id(),
                    entry.item().action(),
                    entry.row(),
                    after,
                    reason,
                    user,
                    requestId);
            var result = new LinkedHashMap<String, Object>();
            result.put("type", entry.provider().type());
            result.put("id", entry.item().id());
            result.put("action", entry.item().action());
            result.put("rebindStyleId", entry.item().rebindStyleId());
            applied.add(result);
        }
        var result = new LinkedHashMap<String, Object>();
        result.put("resourceId", id);
        result.put("resourceNo", source.no());
        result.put("resourceType", source.type());
        result.put("status", "DISABLED");
        result.put("requestId", requestId);
        result.put("appliedAt", LocalDateTime.now().toString());
        result.put("items", applied);
        audit.complete(source, reason, user, requestId, hash, result);
        return result;
    }

    private static String key(String type, long id) {
        return type + ":" + id;
    }

    private static String canonical(Map<String, Item> items) {
        try {
            return new ObjectMapper().writeValueAsString(new TreeMap<>(items));
        } catch (Exception e) {
            throw new BusinessException("处置内容无法序列化");
        }
    }

    private static String required(String value, int max, String name) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty() || text.length() > max)
            throw new BusinessException(name + "必填且不能超过" + max + "字");
        return text;
    }
}
