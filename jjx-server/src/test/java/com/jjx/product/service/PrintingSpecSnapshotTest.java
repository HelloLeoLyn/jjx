package com.jjx.product.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.enums.ApproveStatusEnum;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.artwork.ArtworkService;
import com.jjx.engineering.printing.screen.ScreenService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PrintingSpecSnapshotTest {
    final ObjectMapper json=new ObjectMapper();
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final ArtworkService artwork=mock(ArtworkService.class);
    final ScreenService screen=new ScreenService(null,json);
    final WorkSpecDocsetSnapshotService service=new WorkSpecDocsetSnapshotService(null,null,null,null,null,db,json,null);
    {
        ReflectionTestUtils.setField(service,"artworkService",artwork);
        ReflectionTestUtils.setField(service,"screenService",screen);
    }
    @Test void newFilmSnapshotPublishesWithoutLegacyVersionOrPlateAndStaysFrozen() throws Exception {
        var bindings=new com.jjx.engineering.printing.film.FilmEngineeringService(mock(com.jjx.engineering.printing.film.FilmQuery.class),mock(com.jjx.engineering.printing.film.FilmEngineeringRepository.class),json);
        ReflectionTestUtils.setField(service,"filmBindings",bindings);
        var snapshot="{\"model\":\"FILM\",\"filmId\":10,\"filmNo\":\"FL10\",\"filmName\":\"设计档案\",\"styles\":[{\"styleId\":20,\"styleNo\":\"ST20\",\"name\":\"正面\",\"inkColor\":\"RED\"}]}";
        var routing=json.createObjectNode().put("routingId",7).put("routingVersion","V2").put("approveStatus",ApproveStatusEnum.APPROVED.getValue());
        routing.putArray("items").addObject().put("itemId",901).put("majorCategory","PRINT").put("filmId",10).put("filmStyleJson",snapshot);
        var frozen=service.freezePrinting(routing);
        assertEquals(10,frozen.get(0).path("filmId").asInt());assertFalse(frozen.get(0).has("artworkVersionId"));
        assertEquals("FL10",frozen.get(0).path("filmNo").asText());
        verifyNoInteractions(artwork,db);
    }

    @Test void frozenMembersKeepOrderIdentityAndRequirementsWhenCurrentVersionChanges() throws Exception {
        var routing=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree("""
                {"routingId":7,"routingVersion":"V2","items":[
                  {"itemId":11,"majorCategory":"PRINT","artworkVersionId":3,"defaultPlateId":9,"printRequirements":"{\\\"meshMin\\\":100}"},
                  {"itemId":12,"majorCategory":"PRINT","artworkVersionId":4,"defaultPlateId":10,"children":[]}]}
                """);
        routing.put("approveStatus",ApproveStatusEnum.APPROVED.getValue());
        // dev-20261202-010：规范发布新增“印刷工序必须关联网版”校验，用例补默认网版；
        // requireUsablePlate 用 mock 隔离（真实实现需要仓储，测试无库）。
        var validation=mock(ScreenService.class);
        when(validation.validateRequirements(nullable(String.class))).thenAnswer(call->screen.validateRequirements(call.getArgument(0)));
        ReflectionTestUtils.setField(service,"screenService",validation);
        when(db.queryForMap(anyString(),eq(3L))).thenReturn(Map.of("artwork_id",1L,"artwork_no","A1","name","旧名称","version_no","V2"));
        when(db.queryForMap(anyString(),eq(4L))).thenReturn(Map.of("artwork_id",2L,"artwork_no","A2","name","第二图","version_no","V1"));
        when(db.queryForList(contains("FROM engineering_resource_maintenance"),eq(3L))).thenReturn(java.util.List.of(
                Map.of("result_snapshot","{\"controlledContent\":{\"contentDigest\":\"release-digest\",\"verification\":\"VERIFIED\"}}")));
        var frozen=service.freezePrinting(routing);
        assertEquals("release-digest",frozen.get(0).path("controlledContent").path("contentDigest").asText());
        assertEquals("UNVERIFIED",frozen.get(1).path("controlledContent").path("verification").asText());
        assertEquals(2,frozen.size());
        assertEquals(11,frozen.get(0).path("routingItemId").asInt());
        assertEquals(2,frozen.get(1).path("memberOrder").asInt());
        assertEquals(100,frozen.get(0).path("requirements").path("meshMin").asInt());
        String historical=frozen.toString();
        ((com.fasterxml.jackson.databind.node.ObjectNode)routing.path("items").get(0)).put("artworkVersionId",99);
        assertEquals(historical,frozen.toString());
        assertEquals(3,routing.path("items").get(0).path("printingSnapshot").path("artworkVersionId").asInt());
        verify(artwork).requireUsableVersion(3); verify(artwork).requireUsableVersion(4);
    }

    @Test void unapprovedAndUnknownIdentityCannotBecomeControlledSnapshot() throws Exception {
        var route=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree("{\"items\":[{\"majorCategory\":\"PRINT\",\"itemId\":1}]}");
        assertThrows(BusinessException.class,()->service.freezePrinting(route));
        route.put("approveStatus",ApproveStatusEnum.APPROVED.getValue());
        assertThrows(BusinessException.class,()->service.freezePrinting(route));
        verifyNoInteractions(db,artwork);
    }

    @Test void multiFilmSourcesSelectedStylesAndOverrideAreFrozenTogether() throws Exception {
        var validation=mock(ScreenService.class);
        when(validation.validateRequirements(anyString())).thenAnswer(call->screen.validateRequirements(call.getArgument(0)));
        ReflectionTestUtils.setField(service,"screenService",validation);
        var route=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree("""
            {"items":[{"itemId":1,"majorCategory":"PRINT","artworkVersionId":3,"defaultPlateId":9,
            "printRequirements":{"styles":[{"versionId":4,"styleNo":"B","inkColor":"OVERRIDE"}]}}]}
            """);
        route.put("approveStatus",ApproveStatusEnum.APPROVED.getValue());
        when(db.queryForMap(anyString(),eq(3L))).thenReturn(Map.of("artwork_id",1L,"artwork_no","A","name","图案","version_no","V1"));
        var plate=new java.util.HashMap<String,Object>(Map.of("plate_no","P9","frame_no","F1","layout","A左B右",
            "sources_json","[{\"versionId\":3,\"filmId\":21,\"styles\":[{\"styleNo\":\"A\",\"inkColor\":\"RED\"}]},{\"versionId\":4,\"filmId\":22,\"styles\":[{\"styleNo\":\"B\",\"inkColor\":\"BLACK\"}]}]"));
        when(db.queryForMap(contains("SELECT p.plate_no"),eq(9L))).thenReturn(plate);
        var frozen=service.freezePrinting(route);
        assertEquals(2,frozen.get(0).path("plateSources").size());
        assertEquals("OVERRIDE",frozen.get(0).path("requirements").path("styles").get(0).path("inkColor").asText());
        assertEquals("A左B右",frozen.get(0).path("plateLayout").asText());
        String historical=frozen.toString();plate.put("sources_json","[]");plate.put("layout","changed");
        assertEquals(historical,frozen.toString());
        verify(validation).requireUsablePlate(3L,9L,route.path("items").get(0).path("printRequirements").toString());
    }
}
