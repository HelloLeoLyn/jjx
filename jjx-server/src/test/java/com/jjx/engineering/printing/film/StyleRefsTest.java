package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 规范/路线 JSON 样式引用扫描：开工闸用它判断“引用了哪些样式”。 */
class StyleRefsTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void collectsStyleIdsAndNosFromNestedTree() throws Exception {
        var node = json.readTree("""
                {"printingItems":[{"requirements":{"styles":[{"styleId":7,"styleNo":"ST-7"},
                  {"styleIds":[9,11]}]}}],"other":{"styleNo":"ST-8"}}
                """);
        assertEquals(Set.of(7L, 9L, 11L), StyleRefs.styleIds(node));
        assertEquals(Set.of("ST-7", "ST-8"), StyleRefs.styleNos(node));
        assertTrue(StyleRefs.references(node, 9, "ST-7"));
    }

    @Test void emptySnapshotHasNoRefs() throws Exception {
        var node = json.readTree("{\"printingItems\":[]}");
        assertTrue(StyleRefs.styleIds(node).isEmpty());
        assertTrue(StyleRefs.styleNos(node).isEmpty());
    }
}
