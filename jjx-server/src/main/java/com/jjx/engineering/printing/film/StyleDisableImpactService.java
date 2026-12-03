package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
        for (Map<String, Object> row : query.specItemsReferencing(styleNo, styleId)) {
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
            item.put("allowedActions", List.of("KEEP"));
            item.put("recommended", "KEEP");
            item.put("detail", "路线版本引用，只读；如需替换请新建路线版本");
            routes.add(item);
        }

        List<Map<String, Object>> groups = List.of(
                group("FILM", "档案", true, filmItems),
                group("FILM_COPY", "实体片", false, copies),
                group("SCREEN_PLATE", "网版", false, plates),
                group("SPEC_VERSION", "规范版本", false, specs),
                group("ROUTING_ITEM", "工艺路线", false, routes));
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
        if (input.items() != null) for (Item item : input.items()) {
            if (item == null || item.id() == null) continue;
            String type = Objects.toString(item.type(), "").toUpperCase(Locale.ROOT);
            if (!"FILM".equals(type)) throw new BusinessException("只有档案支持处置动作");
            if (!filmById.containsKey(item.id())) throw new BusinessException("档案不在该样式的影响范围内（filmId=" + item.id() + "）");
            String action = Objects.toString(item.action(), "KEEP").toUpperCase(Locale.ROOT);
            if (!ACTIONS.contains(action)) throw new BusinessException("处置动作只能是保持或换绑");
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
                        VALUES('FILM',?,'KEEP',?,?,'停用样式保留引用：' + ?,?)
                        """, filmId, styleNo, styleNo, styleNo, user);
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("filmId", filmId);
            row.put("filmNo", film.get("filmNo"));
            row.put("action", action);
            row.put("rebindStyleId", target);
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

    private static JsonNode parse(Object raw) {
        if (raw == null) return null;
        try {
            String text = raw.toString();
            return text.isBlank() ? null : JSON.readTree(text);
        } catch (Exception error) {
            return null;
        }
    }

    /** 递归查找引用：支持 styleId / styleNo / styleIds 三种写法。 */
    static boolean references(JsonNode node, long styleId, String styleNo) {
        if (node == null) return false;
        if (node.isObject()) {
            JsonNode id = node.get("styleId");
            if (id != null && id.isNumber() && id.asLong() == styleId) return true;
            JsonNode no = node.get("styleNo");
            if (no != null && no.isTextual() && styleNo != null && !styleNo.isBlank() && styleNo.equals(no.asText())) return true;
            JsonNode ids = node.get("styleIds");
            if (ids != null && ids.isArray()) for (JsonNode value : ids) if (value.isNumber() && value.asLong() == styleId) return true;
            for (Iterator<JsonNode> it = node.elements(); it.hasNext(); ) if (references(it.next(), styleId, styleNo)) return true;
            return false;
        }
        if (node.isArray()) {
            for (JsonNode value : node) if (references(value, styleId, styleNo)) return true;
        }
        return false;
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
