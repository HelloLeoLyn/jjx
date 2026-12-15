package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import java.util.*;

/** 印刷方向与工艺要求独立于印刷方式保存；白名单及规范化以此处为准。 */
public final class FilmPrintOptions {
    private FilmPrintOptions() {}
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<String> TAGS = List.of("打底", "盖面", "遮光", "网点", "渐变");
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            var node = JSON.readTree(raw);
            if (!node.isObject()) throw new IllegalArgumentException();
            var fields = node.fieldNames();
            while (fields.hasNext()) if (!Set.of("direction", "tags").contains(fields.next())) throw new IllegalArgumentException();
            var directionNode = node.path("direction");
            if (!directionNode.isMissingNode() && !directionNode.isNull() && !directionNode.isTextual()) throw new IllegalArgumentException();
            String direction = directionNode.asText("").trim();
            if (!Set.of("", "正印", "反印").contains(direction)) throw new IllegalArgumentException();
            var tagsNode = node.path("tags");
            if (!tagsNode.isMissingNode() && !tagsNode.isArray()) throw new IllegalArgumentException();
            Set<String> selected = new LinkedHashSet<>();
            for (var tag : tagsNode) {
                if (!tag.isTextual() || !TAGS.contains(tag.asText())) throw new IllegalArgumentException();
                selected.add(tag.asText());
            }
            var result = JSON.createObjectNode().put("direction", direction);
            var tags = result.putArray("tags");
            TAGS.stream().filter(selected::contains).forEach(tags::add);
            return result.toString();
        } catch (Exception e) {
            throw new BusinessException(422, "印刷方向须为正印或反印，工艺要求请选择规定标签");
        }
    }
}
