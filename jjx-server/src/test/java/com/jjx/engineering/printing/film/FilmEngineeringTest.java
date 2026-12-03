package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FilmEngineeringTest {
    final ObjectMapper json=new ObjectMapper();
    final FilmQuery query=mock(FilmQuery.class);
    final FilmEngineeringRepository repository=mock(FilmEngineeringRepository.class);
    final FilmEngineeringService service=new FilmEngineeringService(query,repository,json);
    FilmEngineeringTest() {
        when(query.selfAndDescendants(10)).thenReturn(List.of(10L));
        when(query.film(10)).thenReturn(Map.of("filmId",10L,"filmNo","FL10","name","整张设计","status","ACTIVE","revision",2));
        when(query.styleIdsOfFilms(List.of(10L))).thenReturn(List.of(20L,21L));
        when(query.stylesOfFilms(List.of(10L))).thenReturn(List.of(
            Map.of("styleId",20L,"styleNo","ST20","name","正面","colorNo","RED","status","DRAFT"),
            Map.of("styleId",21L,"styleNo","ST21","name","背面","colorNo","BLUE","status","DISABLED")));
    }
    @Test void serverCapturesIdentityAndRejectsDisabledStyleForNewBindings() {
        var snapshot=service.capture(10,"[{\"styleId\":20,\"name\":\"篡改名称\"}]");
        assertEquals("正面",snapshot.path("styles").get(0).path("name").asText());
        assertEquals("FL10",snapshot.path("filmNo").asText());assertEquals(1,snapshot.path("styles").size());
        assertThrows(BusinessException.class,()->service.capture(10,"[{\"styleId\":21}]"));
        assertFalse(snapshot.toString().contains("versionId"));assertFalse(snapshot.toString().contains("inkMaterialId"));
    }
    @Test void foreignDuplicateEmptyOrWrongFilmStylesCannotBeCaptured() {
        for(String raw:List.of("[]","[{\"styleId\":99}]","[{\"styleId\":20},{\"styleId\":20}]","{\"filmId\":11,\"styles\":[{\"styleId\":20}]}"))
            assertThrows(BusinessException.class,()->service.capture(10,raw),raw);
    }
    @Test void explicitEmptyColorOverrideRemainsEmptyAndRequirementsHaveNewIdentity() {
        var snapshot=service.capture(10,"[{\"styleId\":20}]","{\"styles\":[{\"styleId\":20,\"inkColor\":\"\"}],\"meshMin\":100}");
        assertEquals("",snapshot.path("styles").get(0).path("inkColor").asText());
        var requirements=service.parse(service.requirements(snapshot,"{\"meshMin\":100}"));
        assertEquals(100,requirements.path("meshMin").asInt());assertEquals(20,requirements.path("styles").get(0).path("styleId").asInt());
        assertFalse(requirements.path("styles").get(0).has("versionId"));
    }
    @Test void frozenSnapshotDoesNotQueryOrRebuildCurrentStyles() {
        var snapshot=service.capture(10,"[{\"styleId\":20}]");
        clearInvocations(query,repository);
        assertEquals(snapshot.toString(),service.frozen(10,snapshot.toString()).toString());verifyNoInteractions(query,repository);
        assertThrows(BusinessException.class,()->service.frozen(11,snapshot.toString()));
        assertThrows(BusinessException.class,()->service.frozen(10,"{}"));
    }
    @Test void newOrderKitChecksPlateAndCopyPerFrozenStyleWithoutLegacyLookups() {
        // 历史定版快照即使引用现已停用的样式也照常读取，不走新绑定捕获。
        var snapshot=service.parse("{\"model\":\"FILM\",\"filmId\":10,\"styles\":[{\"styleId\":20,\"styleNo\":\"ST20\",\"inkColor\":\"RED\"},{\"styleId\":21,\"styleNo\":\"ST21\",\"inkColor\":\"BLUE\"}]}");
        var root=json.createObjectNode();root.putArray("printingItems").addObject().put("filmId",10).put("routingItemId",901)
            .set("filmStyleJson",snapshot);
        ((com.fasterxml.jackson.databind.node.ObjectNode)root.path("printingItems").get(0)).set("requirements",json.createObjectNode());
        var db=mock(org.springframework.jdbc.core.JdbcTemplate.class);
        when(db.queryForList(contains("FROM production_order"),eq(601L))).thenReturn(List.of(Map.of("orderId",601L,"orderNo","WO601","productId",1L,"specVersionId",801L)));
        when(db.queryForList(contains("FROM product_work_spec_item"),eq(801L))).thenReturn(List.of(Map.of("snapshot_json",root.toString())));
        var screens=mock(com.jjx.engineering.printing.screen.ScreenService.class);
        var validation=new com.jjx.engineering.printing.screen.ScreenService(null,json);
        when(screens.validateRequirements(nullable(String.class))).thenAnswer(call->validation.validateRequirements(call.getArgument(0)));
        when(screens.usablePlateCounter(anyList())).thenReturn((id,raw)->0);
        var boards=mock(FilmPlateService.class);
        when(boards.styleIds(any())).thenReturn(Set.of(20L,21L));when(boards.availableCopies(any())).thenReturn(Set.of(20L));
        when(boards.evaluator()).thenReturn((binding,requirements)->binding.path("styles").get(0).path("styleId").asLong()==20?List.of(Map.of("plateId",40L)):List.of());
        var kit=new com.jjx.production.printing.kit.PrintKitService(db,json,screens,mock(com.jjx.inventory.service.InventoryAlertService.class),mock(com.jjx.event.EventPublisher.class));
        org.springframework.test.util.ReflectionTestUtils.setField(kit,"filmBindings",service);
        org.springframework.test.util.ReflectionTestUtils.setField(kit,"filmPlates",boards);
        org.springframework.test.util.ReflectionTestUtils.setField(kit,"dieUsageWarnings",mock(com.jjx.production.printing.kit.DieUsageWarningQuery.class));
        var result=kit.orderKit(601);assertEquals(true,result.get("verified"));
        var gaps=(List<?>)result.get("gaps");assertEquals(2,gaps.size());
        for(var gap:gaps)assertEquals(21L,((Map<?,?>)gap).get("styleId"));
    }
    @Test void legacyReadsAndWritesAreRetiredWhileNewHandlersAreAccessible() throws Exception {
        var guard=new com.jjx.engineering.printing.LegacyPrintingWriteGuard();
        var controller=mock(com.jjx.engineering.printing.artwork.ArtworkController.class);
        var method=new org.springframework.web.method.HandlerMethod(controller,controller.getClass().getMethod("denied"));
        var request=new org.springframework.mock.web.MockHttpServletRequest();
        request.setMethod("POST");
        assertThrows(BusinessException.class,()->guard.preHandle(request,null,method));
        request.setMethod("GET");assertThrows(BusinessException.class,()->guard.preHandle(request,null,method));
        request.setMethod("POST");assertTrue(guard.preHandle(request,null,new Object()));

    }
}
