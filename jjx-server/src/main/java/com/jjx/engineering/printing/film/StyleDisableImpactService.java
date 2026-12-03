package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 样式停用影响确认（dev-20261202-017 阶段一）：停用前预览五组关联对象，档案可保持/换绑，
 * 其余组只读；应用与审计同事务，requestId 幂等。
 */
@Service
@RequiredArgsConstructor
public class StyleDisableImpactService {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> GROUPS = List.of("FILM", "FILM_COPY", "SCREEN_PLATE", "SPEC_VERSION", "ROUTING_ITEM");
    private static final Set<String> ACTIONS = Set.of("KEEP", "REBIND");

    private final JdbcTemplate jdbc;
    private final FilmQuery query;

    public record Item(String type, Long id, String action, Long rebindStyleId) {}

    public record Apply(String requestId, Integer expectedRevision, String reason, List<Item> items) {}

    /** 预览：只读，不写库。 */
    public Map<String, Object> preview(long styleId) {
        Map<String, Object> style = query.style(styleId);
        if (style == null) throw new BusinessException(404, "样式不存在");
        String styleNo = Objects.toString(style.get("styleNo"), "");
        long productId = style.get("productId") instanceof Number number ? number.longValue() : 0L;

        List<Map<String, Object>> films = query.filmsOfStyle(styleId);
        List<Map<String, Object>> filmItems = new ArrayList<>();
        for (Map<String, Object> row : films) {
            int count = ((Number) row.get("styleCount")).intValue();
            boolean only = count == 1;
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("onlyThisStyle", only);
            item.put("allowedActions", only ? List.of("REBIND") : List.of("KEEP", "REBIND"));
            item.put("recommended", only ? "REBIND" : "KEEP");
            filmItems.add(item);
        }

        List<Map<String, Object>> copies = new ArrayList<>();
        for (Map<String, Object> row : query.copiesOfStyle(styleId)) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("allowedActions", List.of("KEEP"));
            item.put("recommended", "KEEP");
            copies.add(item);
        }

        List<Map<String, Object>> plates = new ArrayList<>();
        for (Map<String, Object> row : query.platesOfStyleNo(styleNo)) {
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.put("allowedActions", List.of("KEEP"));
            item.put("recommended", "KEEP");
            plates.add(item);
        }

        List<Map<String, Object>> specs = new ArrayList<>();
        java.util.Set<Long> seenVersions = new java.util.LinkedHashSet<>();
        for (Map<String, Object> row : query.specItemsReferencing(styleNo, styleId)) {
            Object versionId = row.get("versionId");
            if (versionId instanceof Number number && !seenVersions.add(number.longValue())) continue;
            if (!references(parse(row.get("snapshotJson")), styleId, styleNo)) continue;
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.remove("snapshotJson");
            item.put("allowedActions", List.of("KEEP"));
            item.put("recommended", "KEEP");
            item.put("detail", "已定版快照，只读；如需替换请新建规范版本");
            specs.add(item);
        }

        List<Map<String, Object>> routes = new ArrayList<>();
        for (Map<String, Object> row : query.routingItemsReferencing(styleNo, styleId)) {
            if (!references(parse(row.get("filmStyleJson")), styleId, styleNo)) continue;
            Map<String, Object> item = new LinkedHashMap<>(row);
            item.remove("filmStyleJson");
            item.remove("printRequirements");
            boolean editable = routeEditable(row);
            item.put("editable", editable);
            item.put("routeLabel", Objects.toString(row.get("routingCode"), "") + " "
                    + Objects.toString(row.get("routingVersion"), "") + "（" + routeState(row) + "）");
            item.put("allowedActions", editable ? List.of("KEEP", "REBIND") : List.of("KEEP"));
            item.put("recommended", "KEEP");
            item.put("detail", editable ? "草稿路线，可换绑" : "已审批/现行路线，只读；如需替换请新建路线版本");
            routes.add(item);
        }

        List<Map<String, Object>> groups = List.of(
                group("FILM", "档案", true, filmItems),
                group("FILM_COPY", "实体片", false, copies),
                group("SCREEN_PLATE", "网版", false, plates),
                group("SPEC_VERSION", "规范版本", false, specs),
                group("ROUTING_ITEM", "工艺路线", true, routes));
        Map<String, Integer> summary = new LinkedHashMap<>();
        summary.put("FILM", filmItems.size());
        summary.put("FILM_COPY", copies.size());
        summary.put("SCREEN_PLATE", plates.size());
        summary.put("SPEC_VERSION", specs.size());
        summary.put("ROUTING_ITEM", routes.size());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("style", style);
        result.put("productId", productId > 0 ? productId : null);
        result.put("groups", groups);
        result.put("summary", summary);
        return result;
    }

    /** 应用：样式停用 + 档案保持/换绑 + 审计，同事务；requestId 幂等。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Map<String, Object> apply(long styleId, Apply input) {
        String user = requireUser();
        if (input == null) throw new BusinessException("停用内容不能为空");
        String requestId = text(input.requestId(), 64, "请求编号", true);
        String reason = text(input.reason(), 300, "停用原因", true);
        Map<String, Object> style = query.style(styleId);
        if (style == null) throw new BusinessException(404, "样式不存在");
        String status = Objects.toString(style.get("status"), "");
        if ("DISABLED".equals(status)) throw new BusinessException("样式已是停用状态");
        int revision = ((Number) style.get("revision")).intValue();
        if (input.expectedRevision() == null || input.expectedRevision() != revision)
            throw new BusinessException(409, "样式已变化，请刷新后重试");

        String requestHash = sha256(styleId + "|" + revision + "|" + reason + "|" + canonical(input.items()));
        Map<String, Object> done = query.disableImpactRequest(requestId);
        if (done != null) {
            if (!requestHash.equals(Objects.toString(done.get("requestHash"), "")))
                throw new BusinessException(409, "请求编号已用于其它停用操作");
            return parseResult(done.get("resultSnapshot"));
        }

        String styleNo = Objects.toString(style.get("styleNo"), "");
        Long styleProduct = style.get("productId") instanceof Number number ? number.longValue() : null;
        List<Map<String, Object>> films = query.filmsOfStyle(styleId);
        Map<Long, Map<String, Object>> filmById = new LinkedHashMap<>();
        for (Map<String, Object> row : films) filmById.put(((Number) row.get("filmId")).longValue(), row);

        Map<Long, String> actions = new LinkedHashMap<>();
        Map<Long, Long> rebinds = new LinkedHashMap<>();
        Map<Long, Long> routeRebinds = new LinkedHashMap<>();
        if (input.items() != null) for (Item item : input.items()) {
            if (item == null || item.id() == null) continue;
            String type = Objects.toString(item.type(), "").toUpperCase(Locale.ROOT);
            String action = Objects.toString(item.action(), "KEEP").toUpperCase(Locale.ROOT);
            if (!ACTIONS.contains(action)) throw new BusinessException("处置动作只能是保持或换绑");
            if ("ROUTING_ITEM".equals(type)) {
                Map<String, Object> routeItem = query.routingItem(item.id());
                if (routeItem == null) throw new BusinessException("工序行不存在（itemId=" + item.id() + "）");
                if (!references(parse(routeItem.get("filmStyleJson")), styleId, styleNo))
                    throw new BusinessException("工序行未引用该样式（itemId=" + item.id() + "）");
                if (!routeEditable(routeItem)) throw new BusinessException("路线已审批或已现行，不能在此换绑（itemId=" + item.id() + "）");
                if ("REBIND".equals(action)) {
                    if (item.rebindStyleId() == null) throw new BusinessException("换绑必须选择目标样式");
                    Long filmId = routeItem.get("filmId") instanceof Number number ? number.longValue() : null;
                    validateRebindTarget(item.rebindStyleId(), styleProduct, filmId);
                    routeRebinds.put(item.id(), item.rebindStyleId());
                }
                continue;
            }
            if (!"FILM".equals(type)) throw new BusinessException("不支持的处置对象类型：" + type);
            if (!filmById.containsKey(item.id())) throw new BusinessException("档案不在该样式的影响范围内（filmId=" + item.id() + "）");
            actions.put(item.id(), action);
            if ("REBIND".equals(action)) {
                if (item.rebindStyleId() == null) throw new BusinessException("换绑必须选择目标样式");
                rebinds.put(item.id(), item.rebindStyleId());
            }
        }

        for (Map<String, Object> film : films) {
            long filmId = ((Number) film.get("filmId")).longValue();
            int count = ((Number) film.get("styleCount")).intValue();
            String action = actions.getOrDefault(filmId, "KEEP");
            if (count == 1 && !"REBIND".equals(action))
                throw new BusinessException("档案 " + film.get("filmNo") + " 只剩该样式，必须换绑");
            if (!"REBIND".equals(action)) continue;
            long target = rebinds.get(filmId);
            Map<String, Object> targetStyle = query.style(target);
            if (targetStyle == null) throw new BusinessException("换绑目标样式不存在（styleId=" + target + "）");
            if (!"ACTIVE".equals(Objects.toString(targetStyle.get("status"), "")))
                throw new BusinessException("换绑目标样式未启用（styleId=" + target + "）");
            if (target == styleId) throw new BusinessException("换绑目标不能是当前停用样式");
            Long targetProduct = targetStyle.get("productId") instanceof Number number ? number.longValue() : null;
            if (styleProduct != null && targetProduct != null && !styleProduct.equals(targetProduct))
                throw new BusinessException("换绑目标与当前样式不属于同一产品");
            if (query.styleLinked(filmId, target))
                throw new BusinessException("档案已关联该目标样式（filmId=" + filmId + "）");
        }

        int updated = jdbc.update("""
                UPDATE style SET status='DISABLED', lock_version=lock_version+1, update_by=?, update_time=NOW(3)
                WHERE style_id=? AND lock_version=?
                """, user, styleId, revision);
        if (updated != 1) throw new BusinessException(409, "样式已变化，请刷新后重试");

        List<Map<String, Object>> applied = new ArrayList<>();
        for (Map<String, Object> film : films) {
            long filmId = ((Number) film.get("filmId")).longValue();
            String action = actions.getOrDefault(filmId, "KEEP");
            Long target = "REBIND".equals(action) ? rebinds.get(filmId) : null;
            if (target != null) {
                jdbc.update("DELETE FROM film_style_rel WHERE film_id=? AND style_id=?", filmId, styleId);
                jdbc.update("""
                        INSERT INTO film_style_rel(film_id,style_id,create_by,create_time) VALUES(?,?,?,NOW(3))
                        ON DUPLICATE KEY UPDATE style_id=style_id
                        """, filmId, target, user);
                jdbc.update("""
                        INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,before_status,after_status,
                          successor_type,successor_id,description,operator)
                        VALUES('FILM',?,'REBIND',?,'ACTIVE','STYLE',?,?,?)
                        """, filmId, styleNo, target, "停用样式换绑：" + styleNo + " → " + target, user);
            } else {
                jdbc.update("""
                        INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,before_status,after_status,
                          description,operator)
                        VALUES('FILM',?,'KEEP',?,?,CONCAT('停用样式保留引用：',?),?)
                        """, filmId, styleNo, styleNo, styleNo, user);
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("filmId", filmId);
            row.put("filmNo", film.get("filmNo"));
            row.put("action", action);
            row.put("rebindStyleId", target);
            applied.add(row);
        }

        for (var entry : routeRebinds.entrySet()) {
            rebindRouteItem(entry.getKey(), styleId, styleNo, entry.getValue(), user);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("type", "ROUTING_ITEM");
            row.put("itemId", entry.getKey());
            row.put("action", "REBIND");
            row.put("rebindStyleId", entry.getValue());
            applied.add(row);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("styleId", styleId);
        result.put("styleNo", styleNo);
        result.put("status", "DISABLED");
        result.put("requestId", requestId);
        result.put("appliedAt", LocalDateTime.now().toString());
        result.put("films", applied);
        jdbc.update("""
                INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,before_status,after_status,
                  description,operator,request_id,request_hash,result_snapshot)
                VALUES('STYLE',?,'DISABLE',?,'DISABLED',?,?,?,?,?)
                """, styleId, status, reason, user, requestId, requestHash, toJson(result));
        return result;
    }

    private Map<String, Object> group(String type, String label, boolean writable, List<Map<String, Object>> items) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("type", type);
        group.put("label", label);
        group.put("writable", writable);
        group.put("items", items);
        return group;
    }

    /** MySQL JSON 列经 JDBC 可能是 byte[]/String/JsonNode，统一成树；解析失败按“无引用”处理。 */
    static JsonNode parse(Object raw) {
        if (raw == null) return null;
        if (raw instanceof JsonNode node) return node;
        try {
            String text;
            if (raw instanceof byte[] bytes) text = new String(bytes, StandardCharsets.UTF_8);
            else text = raw.toString();
            return text.isBlank() ? null : JSON.readTree(text);
        } catch (Exception error) {
            return null;
        }
    }

    /** 递归查找引用：支持 styleId / styleNo / styleIds 三种写法（实现见 StyleRefs）。 */
    static boolean references(JsonNode node, long styleId, String styleNo) {
        return StyleRefs.references(node, styleId, styleNo);
    }

    private static String routeState(Map<String, Object> row) {
        boolean current = row.get("isCurrent") instanceof Number number && number.intValue() == 1;
        if (current) return "现行";
        int status = row.get("approveStatus") instanceof Number number ? number.intValue() : 0;
        return switch (status) {
            case 1 -> "草稿";
            case 2 -> "待审批";
            case 3 -> "已批准";
            case 4 -> "已拒绝";
            case 5 -> "已取消";
            default -> "未知";
        };
    }

    /** 草稿/被拒且非现行的路线才允许在这里换绑。 */
    static boolean routeEditable(Map<String, Object> row) {
        if (row == null) return false;
        boolean current = row.get("isCurrent") instanceof Number number && number.intValue() == 1;
        if (current) return false;
        int status = row.get("approveStatus") instanceof Number number ? number.intValue() : 0;
        return status == 1 || status == 4;
    }

    private void validateRebindTarget(long targetStyleId, Long styleProduct, Long filmId) {
        Map<String, Object> target = query.style(targetStyleId);
        if (target == null) throw new BusinessException("换绑目标样式不存在（styleId=" + targetStyleId + "）");
        if (!"ACTIVE".equals(Objects.toString(target.get("status"), "")))
            throw new BusinessException("换绑目标样式未启用（styleId=" + targetStyleId + "）");
        Long targetProduct = target.get("productId") instanceof Number number ? number.longValue() : null;
        if (styleProduct != null && targetProduct != null && !styleProduct.equals(targetProduct))
            throw new BusinessException("换绑目标与当前样式不属于同一产品");
        if (filmId != null && filmId > 0 && !query.styleLinked(filmId, targetStyleId))
            throw new BusinessException("换绑目标样式不在该工序所在档案内（filmId=" + filmId + "）");
    }

    private void rebindRouteItem(long itemId, long oldStyleId, String oldStyleNo, long targetStyleId, String user) {
        Map<String, Object> row = query.routingItem(itemId);
        if (row == null) throw new BusinessException("工序行不存在（itemId=" + itemId + "）");
        if (!routeEditable(row)) throw new BusinessException("路线已审批或已现行，不能在此换绑（itemId=" + itemId + "）");
        Map<String, Object> target = query.style(targetStyleId);
        ObjectNode filmRoot = asObject(row.get("filmStyleJson"));
        if (filmRoot == null) throw new BusinessException("工序行样式数据无法解析（itemId=" + itemId + "）");
        boolean replaced = replaceStyleEntry(filmRoot.path("styles"), oldStyleId, oldStyleNo, target);
        ObjectNode requestRoot = asObject(row.get("printRequirements"));
        if (requestRoot != null) replaceStyleEntry(requestRoot.path("styles"), oldStyleId, oldStyleNo, target);
        if (!replaced) throw new BusinessException("工序行未找到该样式引用（itemId=" + itemId + "）");
        if (requestRoot != null) recomputeMesh(requestRoot, filmRoot.path("styles"));
        jdbc.update("UPDATE engineering_routing_item SET film_style_json=?, print_requirements=?, update_time=NOW() WHERE detail_id=?",
                filmRoot.toString(), requestRoot == null ? null : requestRoot.toString(), itemId);
        jdbc.update("""
                INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,before_status,after_status,
                  successor_type,successor_id,description,operator)
                VALUES('ROUTING_ITEM',?,'REBIND',?,'ACTIVE','STYLE',?,?,?)
                """, itemId, oldStyleNo, targetStyleId, "停用样式换绑路线：工序行 " + itemId + " " + oldStyleNo + " → " + targetStyleId, user);
    }

    private static ObjectNode asObject(Object raw) {
        JsonNode node = parse(raw);
        if (node != null && node.isTextual()) node = parse(node.asText());
        return node instanceof ObjectNode object ? object : null;
    }

    private static boolean replaceStyleEntry(JsonNode styles, long oldStyleId, String oldStyleNo, Map<String, Object> target) {
        if (!(styles instanceof ArrayNode array)) return false;
        boolean replaced = false;
        for (JsonNode element : array) {
            if (!(element instanceof ObjectNode object)) continue;
            JsonNode idNode = object.get("styleId");
            JsonNode noNode = object.get("styleNo");
            boolean match = (idNode != null && idNode.isNumber() && idNode.asLong() == oldStyleId)
                    || (noNode != null && noNode.isTextual() && oldStyleNo != null && oldStyleNo.equals(noNode.asText()));
            if (!match) continue;
            object.put("styleId", ((Number) target.get("styleId")).longValue());
            object.put("styleNo", Objects.toString(target.get("styleNo"), ""));
            if (target.get("name") != null) object.put("name", Objects.toString(target.get("name")));
            String colorNo = Objects.toString(target.get("colorNo"), "");
            if (object.has("colorNo")) object.put("colorNo", colorNo);
            if (object.has("inkColor")) object.put("inkColor", colorNo);
            if (target.get("mesh") instanceof Number mesh) object.put("mesh", mesh.intValue());
            if (object.has("finish")) object.put("finish", target.get("finish") == null ? null : Objects.toString(target.get("finish")));
            if (object.has("printSide")) object.put("printSide", target.get("printSide") == null ? null : Objects.toString(target.get("printSide")));
            replaced = true;
        }
        return replaced;
    }

    private static void recomputeMesh(ObjectNode requestRoot, JsonNode filmStyles) {
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (JsonNode style : filmStyles) {
            JsonNode mesh = style.get("mesh");
            if (mesh == null || !mesh.isNumber()) continue;
            int value = mesh.asInt();
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        if (min == Integer.MAX_VALUE) return;
        requestRoot.put("meshMin", min);
        requestRoot.put("meshMax", max);
    }

    private static String toJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (Exception error) {
            throw new BusinessException("停用结果序列化失败");
        }
    }

    private Map<String, Object> parseResult(Object raw) {
        if (raw == null) throw new BusinessException("停用结果丢失，请联系管理员");
        JsonNode node = parse(raw);
        if (node == null) throw new BusinessException("停用结果无法解析");
        @SuppressWarnings("unchecked") Map<String, Object> map = JSON.convertValue(node, Map.class);
        return map;
    }

    private static String canonical(List<Item> items) {
        if (items == null || items.isEmpty()) return "";
        List<String> parts = new ArrayList<>();
        for (Item item : items) {
            if (item == null) continue;
            parts.add(Objects.toString(item.type(), "") + ":" + item.id() + ":" + Objects.toString(item.action(), "KEEP")
                    + ":" + (item.rebindStyleId() == null ? "" : item.rebindStyleId()));
        }
        Collections.sort(parts);
        return String.join(",", parts);
    }

    static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            for (byte value : bytes) builder.append(String.format("%02x", value));
            return builder.toString();
        } catch (Exception error) {
            throw new BusinessException("请求指纹计算失败");
        }
    }

    private String requireUser() {
        String user = SecurityUtils.getUsername();
        if (user == null || user.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        return user;
    }

    private String text(String raw, int max, String name, boolean required) {
        String value = raw == null ? "" : raw.trim();
        if ((required && value.isEmpty()) || value.length() > max) throw new BusinessException(name + "必填且不能超过" + max + "字");
        return value;
    }
}
