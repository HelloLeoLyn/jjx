package com.jjx.production.printing.kit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.screen.ScreenService;
import com.jjx.inventory.service.InventoryAlertService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PrintKitServiceTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final DieUsageWarningQuery dieWarnings=mock(DieUsageWarningQuery.class);
    final ScreenService screen=mock(ScreenService.class);
    final InventoryAlertService materials=mock(InventoryAlertService.class);
    final PrintKitService service=new PrintKitService(db,new ObjectMapper(),screen,materials,null);
    final com.jjx.engineering.printing.film.FilmEngineeringService bindings=mock(com.jjx.engineering.printing.film.FilmEngineeringService.class);
    final com.jjx.engineering.printing.film.FilmPlateService plates=mock(com.jjx.engineering.printing.film.FilmPlateService.class);
    final com.jjx.engineering.printing.film.FilmEngineeringQuery films=mock(com.jjx.engineering.printing.film.FilmEngineeringQuery.class);
    final com.fasterxml.jackson.databind.ObjectMapper json=new ObjectMapper();
    java.util.function.BiFunction<com.fasterxml.jackson.databind.JsonNode,com.fasterxml.jackson.databind.JsonNode,List<Map<String,Object>>> evaluator=(binding,requirements)->
            requirements.path("meshMin").asInt()>200?List.of():List.of(Map.of("plateId",1L));
    {
        org.springframework.test.util.ReflectionTestUtils.setField(service,"dieUsageWarnings",dieWarnings);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"filmBindings",bindings);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"filmPlates",plates);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"filmQuery",films);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"plateMatch",new PrintPlateMatchService(json));
        when(dieWarnings.byProduct(2L)).thenReturn(List.of(new DieUsageWarningQuery.WarningSource("D1","MAINTENANCE",List.of())));
        when(db.queryForList(contains("FROM production_order"),eq(1L)))
                .thenReturn(List.of(Map.of("orderId",1L,"orderNo","MO1","productId",2L,"specVersionId",3L)));
        when(bindings.frozen(eq(5L),anyString())).thenAnswer(inv->json.readTree("{\"filmNo\":\"F1\",\"styles\":[{\"styleId\":11,\"styleNo\":\"S1\",\"name\":\"样式一\"}]}"));
        when(plates.styleIds(any())).thenReturn(java.util.Set.of(11L));
        when(plates.availableCopies(any())).thenReturn(java.util.Set.of(11L));
        when(plates.evaluator()).thenAnswer(inv->evaluator);
        when(screen.validateRequirements(anyString())).thenAnswer(inv->json.readTree((String)inv.getArgument(0)));
    }

    void snapshot(String raw) {
        when(db.queryForList(contains("FROM product_work_spec_item"),eq(3L)))
                .thenReturn(List.of(Map.of("snapshot_json",raw)));
    }

    @Test void requiredPlateGapBlocksButDieOnlyWarnsAndChecksFrozenRequirements() {
        snapshot("{\"printingItems\":[{\"routingItemId\":10,\"filmId\":5,\"filmStyleJson\":{},\"requirements\":{\"meshMin\":120}}]}");
        evaluator=(binding,requirements)->List.of();
        assertEquals(false,service.orderKit(1).get("ok"));
        evaluator=(binding,requirements)->List.of(Map.of("plateId",1L));
        var result=service.orderKit(1);
        assertEquals(true,result.get("ok"));assertEquals(true,result.get("verified"));
        assertFalse(((List<?>)result.get("warnings")).isEmpty());
        verify(screen,times(2)).validateRequirements("{\"meshMin\":120}");
        verify(plates,times(2)).availableCopies(java.util.Set.of(11L));
    }

    @Test void absentOrInvalidSnapshotCannotPassOrCloseShortages() {
        for(String raw:new String[]{"{}","not-json","{\"printingItems\":[{}]}",
                "{\"printingItems\":[{\"routingItemId\":10,\"artworkVersionId\":5}]}"}) {
            snapshot(raw);
            var result=service.orderKit(1);
            assertEquals(false,result.get("ok"),raw);
            assertEquals(false,result.get("verified"),raw);
            assertThrows(BusinessException.class,()->service.recheck(1));
        }
        verify(db,never()).update(anyString(),any(Object[].class));
    }

    @Test void twentyProcessesReadCandidatesOnceAndRetainDifferentFrozenRequirements() {
        var items=new java.util.StringJoiner(",","{\"printingItems\":[","]}");
        for(int i=1;i<=20;i++) items.add("{\"routingItemId\":"+i+",\"filmId\":5,\"requirements\":{\"meshMin\":"+(i<=10?120:300)+"}}");
        snapshot(items.toString());

        var result=service.orderKit(1);
        assertEquals(40,((List<?>)result.get("checks")).size());
        assertEquals(10,((List<?>)result.get("gaps")).size());
        assertEquals(false,result.get("ok"));
        verify(plates,times(1)).availableCopies(java.util.Set.of(11L));
    }

    @Test void shortageRegistersDurableBusinessIdentityAndDoesNotClaimNotificationSucceeded() {
        snapshot("{\"printingItems\":[{\"routingItemId\":10,\"filmId\":5,\"requirements\":{}}]}");
        evaluator=(binding,requirements)->List.of();
        var delivery=mock(com.jjx.event.PrintingEventDelivery.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"printingEvents",delivery);
        when(db.queryForList(contains("SELECT id FROM print_kit_shortage"),eq(1L))).thenReturn(List.of(Map.of("id",9L)));
        try(var user=mockStatic(com.jjx.system.utils.SecurityUtils.class)) {
            user.when(com.jjx.system.utils.SecurityUtils::getUsername).thenReturn("fixture");
            service.recheck(1);
        }
        verify(delivery).queue(eq("printing.kit.shortage"),eq(1L),anyString(),argThat(body->Long.valueOf(1).equals(body.get("bizId")) && List.of(9L).equals(body.get("shortageIds"))));
        verify(db,never()).update(contains("SET last_notified_at"),any(Object[].class));
    }

    @Test void explicitEmptyPrintingListIsVerifiedNonPrintingAndNoProductLinksIsUnknown() {
        snapshot("{\"printingItems\":[]}");
        assertEquals(true,service.orderKit(1).get("ok"));
        when(films.productBindings(2L)).thenReturn(List.of());
        assertEquals(false,service.productPrecheck(2).get("ok"));
        assertEquals(false,service.productPrecheck(2).get("verified"));
        when(dieWarnings.byProduct(2L)).thenReturn(List.of());
        assertTrue(((List<?>)service.orderKit(1).get("warnings")).isEmpty());
    }

    @Test void missingCoveringCopyIsNotASecondGapWhenScreenPlateAvailable() {
        snapshot("{\"printingItems\":[{\"routingItemId\":10,\"filmId\":5,\"requirements\":{\"meshMin\":120}}]}");
        when(plates.availableCopies(any())).thenReturn(java.util.Set.of());
        var result=service.orderKit(1);
        var gaps=(List<?>)result.get("gaps");
        assertEquals(true,result.get("ok"));
        assertTrue(gaps.stream().noneMatch(item->"FILM_COPY".equals(((Map<?,?>)item).get("resourceType"))));
        var film=((List<?>)result.get("checks")).stream().map(item->(Map<?,?>)item)
                .filter(item->"FILM_COPY".equals(item.get("resourceType"))).findFirst().orElseThrow();
        assertEquals(true,film.get("coveredByScreen"));
    }


    /** 冻结版本命中同版本已放行网版：唯一候选直接采用，并在核对项回传版本身份。 */
    @Test void versionedRouteAdoptsUniquePlateOfFrozenVersion() {
        snapshot("{\"printingItems\":[{\"routingItemId\":10,\"filmId\":5,\"filmStyleJson\":{\"versionId\":2,\"versionNo\":2},\"requirements\":{}}]}");
        when(bindings.frozen(eq(5L),anyString())).thenAnswer(inv->json.readTree(
                "{\"filmNo\":\"F1\",\"versionId\":2,\"versionNo\":2,\"styles\":[{\"styleId\":11,\"styleNo\":\"S1\",\"name\":\"样式一\"}]}"));
        evaluator=(binding,requirements)->List.of(Map.of("plateId",7L,"plateNo","PL7",
                "sourcesJson","[{\"filmVersionId\":2,\"filmVersionNo\":2,\"styles\":[{\"styleId\":11}]}]"));
        var result=service.orderKit(1);
        assertEquals(true,result.get("ok"));
        var screen=((List<?>)result.get("checks")).stream().map(item->(Map<?,?>)item)
                .filter(item->"SCREEN_PLATE".equals(item.get("resourceType"))).findFirst().orElseThrow();
        assertEquals(1,screen.get("available"));assertEquals(7L,((Number)screen.get("plateId")).longValue());
        assertEquals("PL7",screen.get("plateNo"));assertEquals("UNIQUE",screen.get("selection"));
        assertEquals(2,screen.get("plateVersionNo"));assertEquals("FILM_VERSION",screen.get("versionSource"));
    }

    /** 只有其他版本或来源版本未记录的网版时不得静默采用，缺口要说明原因并阻断开工。 */
    @Test void versionedRouteRejectsOtherVersionAndUnversionedPlates() {
        snapshot("{\"printingItems\":[{\"routingItemId\":10,\"filmId\":5,\"filmStyleJson\":{\"versionId\":2,\"versionNo\":2},\"requirements\":{}}]}");
        when(bindings.frozen(eq(5L),anyString())).thenAnswer(inv->json.readTree(
                "{\"filmNo\":\"F1\",\"versionId\":2,\"versionNo\":2,\"styles\":[{\"styleId\":11,\"styleNo\":\"S1\",\"name\":\"样式一\"}]}"));
        evaluator=(binding,requirements)->List.of(
                Map.of("plateId",3L,"plateNo","PL3","sourcesJson","[{\"filmVersionId\":1,\"styles\":[{\"styleId\":11}]}]"),
                Map.of("plateId",4L,"plateNo","PL4","sourcesJson","[{\"styles\":[{\"styleId\":11}]}]"));
        var result=service.orderKit(1);
        assertEquals(false,result.get("ok"));
        var gap=((List<?>)result.get("gaps")).stream().map(item->(Map<?,?>)item)
                .filter(item->"SCREEN_PLATE".equals(item.get("resourceType"))).findFirst().orElseThrow();
        assertEquals("VERSION_MISMATCH",gap.get("state"));
        assertEquals(2,gap.get("candidateCount"));assertEquals(1,gap.get("versionMismatchCount"));assertEquals(1,gap.get("versionUnknownCount"));
        assertTrue(String.valueOf(gap.get("reason")).contains("未自动采用"));
        // 021：缺版只提醒不阻断开工，提醒消息指明版本不一致而不是笼统缺版。
        var guard=new PrintKitGuard(service);
        org.springframework.test.util.ReflectionTestUtils.setField(guard,"inks",null);
        org.springframework.test.util.ReflectionTestUtils.setField(guard,"styleGate",null);
        assertDoesNotThrow(()->guard.requireReadyForStart(1));
        var warnings=guard.warningsForStart(1);
        assertTrue(warnings.stream().anyMatch(message->message.contains("其他版本")));
    }

    /** 多候选按「覆盖样式最少、登记最早」固定规则取一张，并回传规则与候选数。 */
    @Test void multipleCandidatesUseDeterministicRule() {
        snapshot("{\"printingItems\":[{\"routingItemId\":10,\"filmId\":5,\"filmStyleJson\":{\"versionId\":2,\"versionNo\":2},\"requirements\":{}}]}");
        when(bindings.frozen(eq(5L),anyString())).thenAnswer(inv->json.readTree(
                "{\"filmNo\":\"F1\",\"versionId\":2,\"versionNo\":2,\"styles\":[{\"styleId\":11,\"styleNo\":\"S1\",\"name\":\"样式一\"}]}"));
        evaluator=(binding,requirements)->List.of(
                Map.of("plateId",9L,"plateNo","PL9","sourcesJson","[{\"filmVersionId\":2,\"styles\":[{\"styleId\":11},{\"styleId\":12}]}]"),
                Map.of("plateId",8L,"plateNo","PL8","sourcesJson","[{\"filmVersionId\":2,\"styles\":[{\"styleId\":11}]}]"));
        var result=service.orderKit(1);
        var screen=((List<?>)result.get("checks")).stream().map(item->(Map<?,?>)item)
                .filter(item->"SCREEN_PLATE".equals(item.get("resourceType"))).findFirst().orElseThrow();
        assertEquals(8L,((Number)screen.get("plateId")).longValue());
        assertEquals("RULE",screen.get("selection"));assertEquals(2,screen.get("candidateCount"));
    }

    /** 历史路线没有冻结版本：按原样式快照解释，仍可采用当前已放行版，不报错也不伪造版本。 */
    @Test void legacyRouteStillExplainsByStyleWithoutVersion() {
        snapshot("{\"printingItems\":[{\"routingItemId\":10,\"filmId\":5,\"filmStyleJson\":{},\"requirements\":{}}]}");
        evaluator=(binding,requirements)->List.of(Map.of("plateId",1L,"plateNo","PL1",
                "sourcesJson","[{\"filmVersionId\":1,\"styles\":[{\"styleId\":11}]}]"));
        var result=service.orderKit(1);
        assertEquals(true,result.get("ok"));
        var screen=((List<?>)result.get("checks")).stream().map(item->(Map<?,?>)item)
                .filter(item->"SCREEN_PLATE".equals(item.get("resourceType"))).findFirst().orElseThrow();
        assertEquals(1,screen.get("available"));assertEquals("LEGACY_BINDING",screen.get("versionSource"));
        assertEquals(null,screen.get("filmVersionId"));
    }

    @Test void productPrecheckIncludesInkAndQueryFailureCannotClaimReady() {
        var inks=mock(com.jjx.engineering.printing.ink.InkKitService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"inks",inks);
        when(films.productBindings(2L)).thenReturn(List.of(Map.of("filmId",5L,"filmStyleJson",Map.of(),"requirements",Map.of())));
        Map<String,Object> gap=Map.of("resourceType","INK","resourceCode","BLUE","gap",1);
        when(inks.checkProduct(2)).thenReturn(new com.jjx.engineering.printing.ink.InkKitService.Result(true,null,List.of(gap),List.of(gap)));
        var missing=service.productPrecheck(2);assertEquals(false,missing.get("ok"));assertEquals(true,missing.get("inkVerified"));
        assertTrue(((List<?>)missing.get("gaps")).contains(gap));
        when(inks.checkProduct(2)).thenReturn(new com.jjx.engineering.printing.ink.InkKitService.Result(false,"查询失败",List.of(),List.of()));
        assertEquals(false,service.productPrecheck(2).get("ok"));assertEquals(false,service.productPrecheck(2).get("inkVerified"));
        when(inks.checkProduct(2)).thenReturn(new com.jjx.engineering.printing.ink.InkKitService.Result(true,null,List.of(),List.of()));
        assertEquals(true,service.productPrecheck(2).get("ok"));
    }
    @Test void borrowedAvailableDieWarnsWithoutBlockingOtherwiseReadyKitAndReturnRemovesWarning() {
        snapshot("{\"printingItems\":[]}");
        when(dieWarnings.byProduct(2)).thenReturn(List.of(new DieUsageWarningQuery.WarningSource("D1","AVAILABLE",
                List.of(new DieUsageWarningQuery.Borrowed("张师傅",java.time.LocalDate.of(2026,12,5))))));
        var result=service.orderKit(1);
        assertEquals(true,result.get("ok"));assertEquals(true,result.get("verified"));
        String warning=result.get("warnings").toString();
        assertTrue(warning.contains("仍在借"));assertTrue(warning.contains("张师傅"));assertTrue(warning.contains("2026-12-05"));
        assertTrue(warning.contains("不拦截网版齐套"));assertTrue(((List<?>)result.get("gaps")).isEmpty());
        when(dieWarnings.byProduct(2)).thenReturn(List.of(new DieUsageWarningQuery.WarningSource("D1","AVAILABLE",List.of())));
        assertTrue(((List<?>)service.orderKit(1).get("warnings")).isEmpty());
    }

    @Test void screenPlateAvailableCoversFilmCopyAndNoScreenGapStillRequiresPlate() {
        snapshot("{\"printingItems\":[{\"routingItemId\":10,\"filmId\":5,\"requirements\":{\"meshMin\":120}}]}");
        when(plates.availableCopies(any())).thenReturn(java.util.Set.of());
        var ok=service.orderKit(1);
        assertEquals(true,ok.get("ok"));
        assertTrue(((List<?>)ok.get("gaps")).isEmpty());
        evaluator=(binding,requirements)->List.of();
        var missing=service.orderKit(1);
        assertEquals(false,missing.get("ok"));
        assertTrue(((List<?>)missing.get("gaps")).stream()
                .anyMatch(item->"SCREEN_PLATE".equals(((Map<?,?>)item).get("resourceType"))));
        assertTrue(((List<?>)missing.get("gaps")).stream()
                .noneMatch(item->"FILM_COPY".equals(((Map<?,?>)item).get("resourceType"))));
    }

    @Test void dieWarningReadModelUsesThreeBatchedSingleTableQueriesAndNoLiveStatusMutation() {
        var query=new DieUsageWarningQuery(db);
        when(db.queryForList(contains("SELECT resource_id FROM engineering_resource_product_rel"),eq(Long.class),eq(2L),eq("DIE")))
                .thenReturn(List.of(11L,12L,11L));
        when(db.queryForList(contains("SELECT die_id,die_no,status FROM engineering_die"),any(Object[].class)))
                .thenReturn(List.of(Map.of("die_id",11L,"die_no","D1","status","AVAILABLE"),Map.of("die_id",12L,"die_no","D2","status","MAINTENANCE")));
        when(db.queryForList(contains("SELECT die_id,borrower,due_date FROM engineering_die_usage"),any(Object[].class)))
                .thenReturn(List.of(Map.of("die_id",11L,"borrower","借用甲","due_date",java.sql.Date.valueOf("2026-12-05"))));
        var rows=query.byProduct(2);
        assertEquals(2,rows.size());assertEquals("借用甲",rows.getFirst().borrowed().getFirst().borrower());assertTrue(rows.get(1).borrowed().isEmpty());
        verify(db).queryForList(contains("SELECT die_id,die_no,status"),eq(11L),eq(12L));
        verify(db).queryForList(contains("return_time IS NULL"),eq(11L),eq(12L),eq("BORROWED"));
        verify(db,never()).update(anyString(),any(Object[].class));
        when(db.queryForList(contains("SELECT resource_id FROM engineering_resource_product_rel"),eq(Long.class),eq(99L),eq("DIE"))).thenReturn(List.of());
        assertTrue(query.byProduct(99).isEmpty());
    }

}
