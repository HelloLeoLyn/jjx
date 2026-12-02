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
    final ScreenService screen=mock(ScreenService.class);
    final InventoryAlertService materials=mock(InventoryAlertService.class);
    final PrintKitService service=new PrintKitService(db,new ObjectMapper(),screen,materials,null);
    {
        when(screen.usablePlateCounter(anyList())).thenAnswer(inv -> (java.util.function.BiFunction<Long,String,Integer>)
                (id,requirements)->screen.countUsablePlate(id,requirements));
        when(db.queryForList(contains("FROM production_order"),eq(1L)))
                .thenReturn(List.of(Map.of("orderId",1L,"orderNo","MO1","productId",2L,"specVersionId",3L)));
        when(db.queryForList(contains("FROM engineering_resource_product_rel r"),eq(2L)))
                .thenReturn(List.of(Map.of("die_no","D1","status","MAINTENANCE")));
        // dev-20261201-018：缺片按「该版本图案是否已有覆盖它的可用实体片」判断，默认夹具给一张可用片。
        when(db.queryForList(contains("FROM print_artwork_version WHERE version_id IN"),any(Object[].class)))
                .thenReturn(List.of(Map.of("versionId",5L,"artworkId",7L)));
        when(db.queryForList(contains("FROM print_film_copy_pattern"),any(Object[].class)))
                .thenReturn(List.of(Map.of("artworkId",7L,"copyId",100L)));
        when(db.queryForList(contains("FROM print_film_copy WHERE film_id IN"),eq(Long.class),any(Object[].class)))
                .thenReturn(List.of(100L));
    }

    void snapshot(String raw) {
        when(db.queryForList(contains("FROM product_work_spec_item"),eq(3L)))
                .thenReturn(List.of(Map.of("snapshot_json",raw)));
    }

    @Test void requiredPlateGapBlocksButDieOnlyWarnsAndChecksFrozenRequirements() {
        snapshot("""
            {"printingItems":[{"routingItemId":10,"artworkVersionId":5,"artworkNo":"A1","requirements":{"meshMin":120}}]}
            """);
        when(screen.countUsablePlate(5,"{\"meshMin\":120}")).thenReturn(0);
        assertEquals(false,service.orderKit(1).get("ok"));
        when(screen.countUsablePlate(5,"{\"meshMin\":120}")).thenReturn(1);
        var result=service.orderKit(1);
        assertEquals(true,result.get("ok"));
        assertEquals(true,result.get("verified"));
        assertFalse(((List<?>)result.get("warnings")).isEmpty());
        verify(screen,times(2)).countUsablePlate(5,"{\"meshMin\":120}");
        verify(screen,never()).countUsablePlate(anyLong());
        verify(screen,times(2)).usablePlateCounter(List.of(5L));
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
        for(int i=1;i<=20;i++) items.add("{\"routingItemId\":"+i+",\"artworkVersionId\":5,\"requirements\":{\"meshMin\":"+(i<=10?120:300)+"}}");
        snapshot(items.toString());
        when(screen.usablePlateCounter(anyList())).thenReturn((id,requirements)->requirements.contains("300")?0:1);
        var result=service.orderKit(1);
        assertEquals(20,((List<?>)result.get("checks")).size());
        assertEquals(10,((List<?>)result.get("gaps")).size());
        assertEquals(false,result.get("ok"));
        verify(screen,times(1)).usablePlateCounter(anyList());
        verify(screen,never()).countUsablePlate(anyLong(),anyString());
    }

    @Test void shortageRegistersDurableBusinessIdentityAndDoesNotClaimNotificationSucceeded() {
        snapshot("{\"printingItems\":[{\"routingItemId\":10,\"artworkVersionId\":5,\"requirements\":{}}]}");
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
        when(db.queryForList(contains("SELECT a.artwork_id"),eq(2L))).thenReturn(List.of());
        assertEquals(false,service.productPrecheck(2).get("ok"));
        assertEquals(false,service.productPrecheck(2).get("verified"));
        when(db.queryForList(contains("FROM engineering_resource_product_rel r"),eq(2L))).thenReturn(List.of());
        assertTrue(((List<?>)service.orderKit(1).get("warnings")).isEmpty());
    }

    @Test void missingCoveringCopyBecomesFilmCopyGap() {
        snapshot("{\"printingItems\":[{\"routingItemId\":10,\"artworkVersionId\":5,\"artworkNo\":\"A1\",\"requirements\":{\"meshMin\":120}}]}");
        when(screen.countUsablePlate(5,"{\"meshMin\":120}")).thenReturn(1);
        when(db.queryForList(contains("FROM print_film_copy WHERE film_id IN"),eq(Long.class),any(Object[].class)))
                .thenReturn(List.of());
        var result=service.orderKit(1);
        var gaps=(List<?>)result.get("gaps");
        assertEquals(false,result.get("ok"));
        assertTrue(gaps.stream().anyMatch(item->"FILM_COPY".equals(((Map<?,?>)item).get("resourceType"))));
    }

    @Test void productPrecheckIncludesInkAndQueryFailureCannotClaimReady() {
        var inks=mock(com.jjx.engineering.printing.ink.InkKitService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"inks",inks);
        when(db.queryForList(contains("SELECT a.artwork_id"),eq(2L))).thenReturn(List.of(Map.of("versionId",5L,"artworkNo","A1")));
        when(screen.countUsablePlate(5,null)).thenReturn(1);
        Map<String,Object> gap=Map.of("resourceType","INK","resourceCode","BLUE","gap",1);
        when(inks.checkProduct(2)).thenReturn(new com.jjx.engineering.printing.ink.InkKitService.Result(true,null,List.of(gap),List.of(gap)));
        var missing=service.productPrecheck(2);assertEquals(false,missing.get("ok"));assertEquals(true,missing.get("inkVerified"));
        assertTrue(((List<?>)missing.get("gaps")).contains(gap));
        when(inks.checkProduct(2)).thenReturn(new com.jjx.engineering.printing.ink.InkKitService.Result(false,"查询失败",List.of(),List.of()));
        assertEquals(false,service.productPrecheck(2).get("ok"));assertEquals(false,service.productPrecheck(2).get("inkVerified"));
        when(inks.checkProduct(2)).thenReturn(new com.jjx.engineering.printing.ink.InkKitService.Result(true,null,List.of(),List.of()));
        assertEquals(true,service.productPrecheck(2).get("ok"));
    }
}
