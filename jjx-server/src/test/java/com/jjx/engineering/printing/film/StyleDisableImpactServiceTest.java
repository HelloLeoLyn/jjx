package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 停用影响引用识别：styleId / styleNo / styleIds 三种写法都要命中，不能误判其它数字。 */
class StyleDisableImpactServiceTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void matchesStyleIdInNestedRequirements() throws Exception {
        assertTrue(StyleDisableImpactService.references(
                json.readTree("{\"printingItems\":[{\"requirements\":{\"styles\":[{\"styleId\":7}]}}]}"), 7, "ST-7"));
        assertFalse(StyleDisableImpactService.references(
                json.readTree("{\"printingItems\":[{\"requirements\":{\"styles\":[{\"styleId\":8}]}}]}"), 7, "ST-7"));
    }

    @Test void parsesJsonColumnReturnedAsBytes() {
        byte[] raw = "{\"styles\":[{\"styleId\":3,\"styleNo\":\"ST-3\"}]}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(StyleDisableImpactService.references(StyleDisableImpactService.parse(raw), 3, "ST-3"));
    }

    @Test void matchesStyleNoString() throws Exception {
        assertTrue(StyleDisableImpactService.references(
                json.readTree("{\"styles\":[{\"styleNo\":\"ST-7\",\"colorNo\":\"RED\"}]}"), 7, "ST-7"));
        assertFalse(StyleDisableImpactService.references(
                json.readTree("{\"styles\":[{\"styleNo\":\"ST-70\"}]}"), 7, "ST-7"));
    }

    @Test void matchesStyleIdsArray() throws Exception {
        assertTrue(StyleDisableImpactService.references(
                json.readTree("{\"sources\":[{\"styles\":{\"styleIds\":[3,7,9]}}]}"), 7, "ST-7"));
        assertFalse(StyleDisableImpactService.references(
                json.readTree("{\"sources\":[{\"styles\":{\"styleIds\":[3,9]}}]}"), 7, "ST-7"));
    }

    @Test void onlyDraftOrRejectedNonCurrentRouteIsEditable() {
        assertTrue(StyleDisableImpactService.routeEditable(java.util.Map.of("approveStatus", 1, "isCurrent", 0)));
        assertTrue(StyleDisableImpactService.routeEditable(java.util.Map.of("approveStatus", 4, "isCurrent", 0)));
        assertFalse(StyleDisableImpactService.routeEditable(java.util.Map.of("approveStatus", 3, "isCurrent", 0)));
        assertFalse(StyleDisableImpactService.routeEditable(java.util.Map.of("approveStatus", 1, "isCurrent", 1)));
        assertFalse(StyleDisableImpactService.routeEditable(java.util.Map.of("approveStatus", 1, "isCurrent", true)));
    }

    @Test void ignoresUnrelatedTextFields() throws Exception {
        assertFalse(StyleDisableImpactService.references(
                json.readTree("{\"note\":\"ST-7\",\"colorNo\":\"7\"}"), 7, "ST-7"));
    }
}
