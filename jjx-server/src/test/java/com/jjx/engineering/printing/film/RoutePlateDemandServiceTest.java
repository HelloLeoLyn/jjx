package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.event.PrintingEventDelivery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 路线待晒版提醒：按样式重算缺口，同周期去重由事件投递负责（任务码 dev-20261203-020）。 */
@ExtendWith(MockitoExtension.class)
class RoutePlateDemandServiceTest {
    @Mock FilmEngineeringQuery queries;
    @Mock FilmPlateService plates;
    @Mock PrintChainQuery chains;
    @Mock PrintingEventDelivery delivery;
    final ObjectMapper json = new ObjectMapper();
    FilmEngineeringService bindings;
    RoutePlateDemandService service;

    @BeforeEach
    void setUp() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        bindings = new FilmEngineeringService(mock(FilmQuery.class), mock(FilmEngineeringRepository.class), json);
        service = new RoutePlateDemandService(queries, bindings, plates, chains, delivery, json);
    }

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    String binding() {
        return "{\"model\":\"FILM\",\"filmId\":10,\"filmNo\":\"FL10\",\"styles\":[{\"styleId\":20,\"styleNo\":\"ST20\",\"name\":\"正面\",\"inkColor\":\"RED\"}]}";
    }

    BiFunction<com.fasterxml.jackson.databind.JsonNode, com.fasterxml.jackson.databind.JsonNode, List<Map<String, Object>>> evaluator(List<Map<String, Object>> result) {
        return (snapshot, requirements) -> result;
    }

    private Map<String, Object> printRow(long itemId, String processName, long filmId, String snapshot) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("routingItemId", itemId);
        row.put("processName", processName);
        row.put("filmId", filmId);
        row.put("filmStyleJson", snapshot);
        row.put("printRequirements", "{}");
        return row;
    }

    @Test
    void missingPlateQueuesRouteReminderWithStyleList() {
        when(queries.routing(7L)).thenReturn(Map.of("routingCode", "RT7", "routingVersion", "V1"));
        when(queries.routingPrintRows(7L)).thenReturn(List.of(printRow(1L, "正面", 10L, binding())));
        when(plates.evaluator()).thenReturn(evaluator(List.of()));
        when(chains.platesOfStyles(anyCollection())).thenReturn(List.of());

        service.notify(7L, "submit");

        verify(delivery).queue(eq(RoutePlateDemandService.EVENT), eq(7L), contains("route:7:V1:"), argThat(body ->
                body.get("count").equals(1) && "ST20".equals(body.get("styleNos")) && "submit".equals(body.get("source"))));
    }

    @Test
    void availablePlateCompletesExistingReminderInsteadOfQueueing() {
        when(queries.routing(7L)).thenReturn(Map.of("routingCode", "RT7", "routingVersion", "V1"));
        when(queries.routingPrintRows(7L)).thenReturn(List.of(printRow(1L, "正面", 10L, binding())));
        when(plates.evaluator()).thenReturn(evaluator(List.of(Map.of("plateId", 40L))));

        service.notify(7L, "publish");

        verify(delivery, never()).queue(anyString(), anyLong(), anyString(), anyMap());
        verify(delivery).complete(eq(List.of(RoutePlateDemandService.EVENT)), eq(7L), anyString());
    }

    @Test
    void plateReleaseClosesRoutesWhoseStylesAreFullyCovered() {
        when(plates.evaluator()).thenReturn((snapshot, requirements) ->
                snapshot.path("styles").get(0).path("styleId").asLong() == 20L ? List.of(Map.of("plateId", 40L)) : List.of());
        when(queries.routingIdsByStyles(anyCollection())).thenReturn(List.of(7L, 8L));
        when(queries.routingPrintRows(7L)).thenReturn(List.of(printRow(1L, "正面", 10L, binding())));
        when(queries.routingPrintRows(8L)).thenReturn(List.of(printRow(2L, "背面", 11L,
                "{\"model\":\"FILM\",\"filmId\":11,\"filmNo\":\"FL11\",\"styles\":[{\"styleId\":21,\"styleNo\":\"ST21\",\"inkColor\":\"BLUE\"}]}")));

        service.closedForStyles(List.of(20L), "operator");

        verify(delivery).complete(eq(List.of(RoutePlateDemandService.EVENT)), eq(7L), eq("operator"));
        verify(delivery, never()).complete(eq(List.of(RoutePlateDemandService.EVENT)), eq(8L), anyString());
    }

    @Test
    void disposalRequeuesWithResourceCycle() {
        when(queries.routingIdsByStyles(anyCollection())).thenReturn(List.of(7L));
        when(queries.routing(7L)).thenReturn(Map.of("routingCode", "RT7", "routingVersion", "V1"));
        when(queries.routingPrintRows(7L)).thenReturn(List.of(printRow(1L, "正面", 10L, binding())));
        when(plates.evaluator()).thenReturn(evaluator(List.of()));
        when(chains.platesOfStyles(anyCollection())).thenReturn(List.of());

        service.resourceChanged(List.of(20L), 40L, "wash", "operator");

        verify(delivery).queue(eq(RoutePlateDemandService.EVENT), eq(7L), contains(":res:40:wash"), anyMap());
        verify(delivery, never()).complete(anyList(), anyLong(), anyString());
    }

    @Test
    void summaryListsApprovedRouteGapsWithStyleAndFilmLabels() {
        Map<String, Object> route = new LinkedHashMap<>();
        route.put("routingId", 7L);
        route.put("routingCode", "RT7");
        route.put("routingVersion", "V1");
        route.put("productCode", "P1");
        route.put("productName", "面板");
        when(queries.routesForPlateGaps(any(), any())).thenReturn(List.of(route));
        when(queries.routingPrintRows(7L)).thenReturn(List.of(printRow(1L, "正面", 10L, binding())));
        when(plates.evaluator()).thenReturn(evaluator(List.of()));
        when(chains.platesOfStyles(anyCollection())).thenReturn(List.of());

        var result = service.summary(null, null, 1, 20);

        assertEquals(1, result.get("total"));
        @SuppressWarnings("unchecked")
        var records = (List<Map<String, Object>>) result.get("records");
        assertEquals(1, records.size());
        assertEquals("ST20", records.get(0).get("styleNo"));
        assertEquals("正面", records.get(0).get("styleName"));
        assertEquals("FL10", records.get(0).get("filmNo"));
        assertEquals("NO_PLATE", records.get(0).get("state"));
        assertEquals("RT7", records.get(0).get("routingCode"));
    }

    @Test
    void publishSnapshotOnlyNotifiesEachRouteOnce() {
        when(queries.routing(7L)).thenReturn(Map.of("routingCode", "RT7", "routingVersion", "V1"));
        when(queries.routingPrintRows(7L)).thenReturn(List.of());
        when(plates.evaluator()).thenReturn(evaluator(List.of()));

        service.notifySnapshot("{\"printingItems\":[{\"routingId\":7},{\"routingId\":7},{\"routingId\":0}]}");

        verify(queries, times(1)).routingPrintRows(7L);
        verify(delivery).complete(eq(List.of(RoutePlateDemandService.EVENT)), eq(7L), anyString());
    }
}
