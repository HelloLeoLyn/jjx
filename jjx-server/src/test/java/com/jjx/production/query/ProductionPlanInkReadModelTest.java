package com.jjx.production.query;
import com.jjx.engineering.printing.ink.InkDemandQuery;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ProductionPlanInkReadModelTest {
    final InkDemandQuery demands=mock(InkDemandQuery.class);
    final ProductionPlanInkReadModel read=new ProductionPlanInkReadModel(demands);
    @Test void frozenColoursDeduplicateAcrossProcessesAndUseSharedBalanceRead() {
        var kit=Map.<String,Object>of("inkVerified",true,"checks",List.of(Map.of("resourceType","INK","resourceCode","RAL 3007","processName","反印"),Map.of("resourceType","INK","resourceCode","RAL 3007","processName","盖面"),Map.of("resourceType","SCREEN_PLATE","resourceCode","ST1")));
        when(demands.availability(Set.of("RAL 3007"))).thenReturn(List.of(Map.of("colorNo","RAL 3007","availableGrams",0)));
        var result=read.fromKit(kit);assertEquals(true,result.get("verified"));assertEquals(true,result.get("required"));
        assertEquals(1,((List<?>)result.get("rows")).size());verify(demands).availability(Set.of("RAL 3007"));
    }
    @Test void knownEmptySnapshotMeansNoInkButUnknownOrFailedReadNeverPasses() {
        when(demands.availability(Set.of())).thenReturn(List.of());
        var result=read.fromKit(Map.of("inkVerified",true,"checks",List.of()));assertEquals(false,result.get("required"));
        assertEquals(false,read.fromKit(Map.of("inkVerified",false,"inkMessage","缺少规范")).get("verified"));
        when(demands.availability(Set.of("C1"))).thenThrow(new IllegalStateException("offline"));
        assertEquals(false,read.fromKit(Map.of("inkVerified",true,"checks",List.of(Map.of("resourceType","INK","resourceCode","C1")))).get("verified"));
    }
}
