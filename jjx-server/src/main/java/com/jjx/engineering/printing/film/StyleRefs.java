package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

/** 规范/路线/网版 JSON 中的样式引用扫描：支持 styleId、styleNo、styleIds 三种写法。 */
public final class StyleRefs {
    private StyleRefs() {}

    public static boolean references(JsonNode node, long styleId, String styleNo) {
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

    public static Set<Long> styleIds(JsonNode node) {
        Set<Long> out = new LinkedHashSet<>();
        collect(node, out, null);
        return out;
    }

    public static Set<String> styleNos(JsonNode node) {
        Set<String> out = new LinkedHashSet<>();
        collect(node, null, out);
        return out;
    }

    private static void collect(JsonNode node, Set<Long> ids, Set<String> nos) {
        if (node == null) return;
        if (node.isObject()) {
            if (ids != null) {
                JsonNode id = node.get("styleId");
                if (id != null && id.isNumber()) ids.add(id.asLong());
                JsonNode array = node.get("styleIds");
                if (array != null && array.isArray()) for (JsonNode value : array) if (value.isNumber()) ids.add(value.asLong());
            }
            if (nos != null) {
                JsonNode no = node.get("styleNo");
                if (no != null && no.isTextual() && !no.asText().isBlank()) nos.add(no.asText());
            }
            for (Iterator<JsonNode> it = node.elements(); it.hasNext(); ) collect(it.next(), ids, nos);
            return;
        }
        if (node.isArray()) for (JsonNode value : node) collect(value, ids, nos);
    }
}
