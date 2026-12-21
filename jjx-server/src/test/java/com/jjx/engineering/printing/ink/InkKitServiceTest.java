package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InkKitServiceTest {
    final InkBatchQuery query=mock(InkBatchQuery.class);
    final InkKitService service=new InkKitService(query,new ObjectMapper());
    @Test void frozenOverrideIsUsedAndRepeatedColorKeepsProcessOwnership() {
        when(query.available(Set.of("BLUE"))).thenReturn(Map.of("BLUE",2));
        var result=service.checkSnapshot("""
            {"printingItems":[{"routingItemId":11,"processName":"第一道","requirements":{"styles":[{"inkColor":" blue "}]},"filmStyleJson":[{"colorNo":"RED"}]},
            {"routingItemId":12,"processName":"第二道","requirements":{"styles":[{"inkColor":"BLUE"}]}}]}
            """);
        assertTrue(result.verified());assertTrue(result.gaps().isEmpty());assertEquals(1,result.checks().size());
        assertEquals(List.of(11L,12L),result.checks().getFirst().get("routingItemIds"));verify(query).available(Set.of("BLUE"));
    }
    @Test void newBindingMissingColorAndQueryFaultCannotMasqueradeAsReady() {
        when(query.available(Set.of("C1"))).thenReturn(Map.of());
        var result=service.checkSnapshot("{\"printingItems\":[{\"filmStyleJson\":\"[{\\\"colorNo\\\":\\\"C1\\\"}]\"}]}");
        assertTrue(result.verified());assertEquals(1,result.gaps().size());
        assertFalse(service.checkSnapshot("{\"printingItems\":[{\"requirements\":{\"styles\":[{\"inkColor\":\"\",\"colorNo\":\"C1\"}]}}]}").verified());
        when(query.available(Set.of("C1"))).thenThrow(new IllegalStateException("DB故障"));
        assertFalse(service.checkSnapshot("{\"printingItems\":[{\"filmStyleJson\":[{\"colorNo\":\"C1\"}]}]}").verified());
        assertFalse(service.checkSnapshot(null).verified());
    }
    @Test void noPrintingRequiresNoInkAndLongColorHasBoundedResourceKey() {
        assertTrue(service.checkSnapshot("{\"printingItems\":[]}").verified());
        String color="X".repeat(100);
        when(query.available(Set.of(color))).thenReturn(Map.of());
        var result=service.checkSnapshot("{\"printingItems\":[{\"filmStyleJson\":[{\"colorNo\":\""+color+"\"}]}]}");
        assertEquals(color,result.gaps().getFirst().get("resourceCode"));assertTrue(result.gaps().getFirst().get("resourceKey").toString().length()<=64);
    }
    @Test void selectedLegacyStyleInheritsOnlyItsFrozenSourceAndExplicitEmptyStaysUnknown() {
        when(query.available(Set.of("BLUE"))).thenReturn(Map.of("BLUE",1));
        String source="\"plateSources\":[{\"versionId\":2,\"styles\":[{\"styleNo\":\"S1\",\"inkColor\":\"RED\"}]},{\"versionId\":3,\"styles\":[{\"styleNo\":\"S1\",\"inkColor\":\"BLUE\"}]}]";
        var result=service.checkSnapshot("{\"printingItems\":[{"+source+",\"requirements\":{\"styles\":[{\"versionId\":3,\"styleNo\":\"S1\"}]}}]}");
        assertTrue(result.verified());assertTrue(result.gaps().isEmpty());verify(query).available(Set.of("BLUE"));
        var empty=service.checkSnapshot("{\"printingItems\":[{"+source+",\"requirements\":{\"styles\":[{\"versionId\":3,\"styleNo\":\"S1\",\"inkColor\":\"\"}]}}]}");
        assertFalse(empty.verified());
    }

    @Test void requiredColorsReadsFrozenSpecWithoutGlobalAvailabilityQuery() {
        when(query.orderSnapshot(5)).thenReturn("{\"printingItems\":[{\"requirements\":{\"styles\":[{\"inkColor\":\" c1 \"}]}}]}");
        var required=service.requiredColors(5);
        assertTrue(required.verified());assertEquals(Set.of("C1"),required.colors());
        verify(query,never()).available(anyCollection());
        when(query.orderSnapshot(6)).thenReturn("{\"printingItems\":[]}");
        var none=service.requiredColors(6);
        assertTrue(none.verified());assertTrue(none.colors().isEmpty());
        when(query.orderSnapshot(7)).thenReturn("{\"other\":1}");
        var invalid=service.requiredColors(7);
        assertFalse(invalid.verified());assertEquals("规范缺少印刷需求，油墨需求未核验",invalid.message());
        when(query.orderSnapshot(8)).thenReturn("{\"printingItems\":[{\"requirements\":{\"styles\":[{\"inkColor\":\"\"}]}}]}");
        assertFalse(service.requiredColors(8).verified());
        when(query.orderSnapshot(9)).thenThrow(new IllegalStateException("DB故障"));
        assertFalse(service.requiredColors(9).verified());
    }

    @Test void productPrecheckUsesCurrentRouteAndPreservesCompleteProcessReferences() throws Exception {
        var json=new ObjectMapper();String name="印刷工序".repeat(40);
        var route=json.createObjectNode();var items=route.putArray("items");
        for(long id:new long[]{11,12}) {
            var row=items.addObject();row.put("itemId",id);row.put("processName",name+id);row.put("majorCategory","PRINT");
            row.put("printRequirements","{\"styles\":[{\"inkColor\":\"BLUE\"}]}");
        }
        when(query.productRouting(2)).thenReturn(route);when(query.available(Set.of("BLUE"))).thenReturn(Map.of());
        var result=service.checkProduct(2);assertTrue(result.verified());assertEquals(1,result.gaps().size());
        var refs=json.valueToTree(result.gaps().getFirst().get("processRefs"));assertEquals(2,refs.size());assertEquals(name+12,refs.get(1).path("processName").asText());
        items.removeAll();assertTrue(service.checkProduct(2).verified());assertTrue(service.checkProduct(2).checks().isEmpty());
        var invalid=items.addObject();invalid.put("majorCategory","PRINT");invalid.put("printRequirements","bad-json");
        assertFalse(service.checkProduct(2).verified());
        when(query.productRouting(2)).thenThrow(new IllegalStateException("读取失败"));assertFalse(service.checkProduct(2).verified());
    }
}
