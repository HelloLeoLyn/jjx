package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.event.PrintingEventDelivery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 印刷链读服务：样式主表展开为「网版/菲林/样式」行（任务码 dev-20261203-020）。 */
@ExtendWith(MockitoExtension.class)
class PrintChainServiceTest {
    @Mock PrintChainQuery chains;
    @Mock FilmEngineeringQuery engineering;
    @InjectMocks PrintChainService service;

    private Map<String, Object> style(long id, String no) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("styleId", id);
        row.put("styleNo", no);
        row.put("name", "正面");
        row.put("colorNo", "RED");
        row.put("mesh", 200);
        row.put("status", "DRAFT");
        return row;
    }

    private Map<String, Object> film(long styleId, long id) {
        return new LinkedHashMap<>(Map.of("styleId", styleId, "filmId", id, "filmNo", "FL" + id, "filmName", "档案", "filmStatus", "ACTIVE"));
    }

    private Map<String, Object> plate(long id, long filmId, String status) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("styleId", 20L);
        row.put("plateId", id);
        row.put("plateNo", "PL" + id);
        row.put("status", status);
        row.put("frameId", 1L);
        row.put("stretchId", 2L);
        row.put("filmId", filmId);
        row.put("position", "面板");
        return row;
    }

    @Test
    void styleWithReleasedPlateBecomesOneChainRowWithFilmAndAvailability() {
        when(chains.styleIdsByPlateKeyword(any())).thenReturn(List.of());
        when(chains.stylePage(eq(1L), isNull(), anyCollection(), anyInt(), anyInt())).thenReturn(List.of(style(20, "ST20")));
        when(chains.styleCount(eq(1L), isNull(), anyCollection())).thenReturn(1L);
        when(chains.filmsOfStyles(anyCollection())).thenReturn(List.of(film(20L, 10)));
        when(chains.platesOfStyles(anyCollection())).thenReturn(List.of(plate(40, 10, "RELEASED")));
        when(engineering.frames(anyCollection())).thenReturn(List.of(Map.of("frameId", 1L, "status", "READY", "delFlag", "0")));
        when(engineering.stretches(anyCollection())).thenReturn(List.of(Map.of("stretchId", 2L, "qualified", true)));

        var result = service.page(1L, null, 1, 20);
        @SuppressWarnings("unchecked")
        var records = (List<Map<String, Object>>) result.get("records");
        assertEquals(1, records.size());
        assertEquals(20L, ((Number) records.get(0).get("styleId")).longValue());
        assertEquals(40L, ((Number) records.get(0).get("plateId")).longValue());
        assertEquals(10L, ((Number) records.get(0).get("filmId")).longValue());
        assertEquals(Boolean.TRUE, records.get(0).get("plateUsable"));
        assertEquals("面板", records.get(0).get("platePosition"));
        assertEquals(1L, result.get("total"));
    }

    @Test
    void styleWithoutPlateButWithFilmStillReturnsSelectableFilmRow() {
        when(chains.styleIdsByPlateKeyword(any())).thenReturn(List.of());
        when(chains.stylePage(eq(1L), isNull(), anyCollection(), anyInt(), anyInt())).thenReturn(List.of(style(21, "ST21")));
        when(chains.styleCount(eq(1L), isNull(), anyCollection())).thenReturn(1L);
        when(chains.filmsOfStyles(anyCollection())).thenReturn(List.of(film(21L, 10)));
        when(chains.platesOfStyles(anyCollection())).thenReturn(List.of());

        var records = (List<Map<String, Object>>) service.page(1L, null, 1, 20).get("records");
        assertEquals(1, records.size());
        assertNull(records.get(0).get("plateId"));
        assertEquals(10L, ((Number) records.get(0).get("filmId")).longValue());
        assertNull(records.get(0).get("plateUsable"));
    }

    @Test
    void deadPlateIsHiddenAndPendingPlateShowsNotReady() {
        when(chains.styleIdsByPlateKeyword(any())).thenReturn(List.of());
        when(chains.stylePage(eq(1L), isNull(), anyCollection(), anyInt(), anyInt())).thenReturn(List.of(style(20, "ST20")));
        when(chains.styleCount(eq(1L), isNull(), anyCollection())).thenReturn(1L);
        when(chains.filmsOfStyles(anyCollection())).thenReturn(List.of(film(20L, 10)));
        when(chains.platesOfStyles(anyCollection())).thenReturn(List.of(plate(41, 10, "WASHED"), plate(42, 10, "PENDING")));
        when(engineering.frames(anyCollection())).thenReturn(List.of());
        when(engineering.stretches(anyCollection())).thenReturn(List.of());

        var records = (List<Map<String, Object>>) service.page(1L, null, 1, 20).get("records");
        assertEquals(1, records.size());
        assertEquals(42L, ((Number) records.get(0).get("plateId")).longValue());
        assertEquals("PENDING", records.get(0).get("plateStatus"));
        assertEquals(Boolean.FALSE, records.get(0).get("plateUsable"));
    }

    @Test
    void styleWithNoFilmAndNoPlateReturnsUnselectableRow() {
        when(chains.styleIdsByPlateKeyword(any())).thenReturn(List.of());
        when(chains.stylePage(eq(1L), isNull(), anyCollection(), anyInt(), anyInt())).thenReturn(List.of(style(22, "ST22")));
        when(chains.styleCount(eq(1L), isNull(), anyCollection())).thenReturn(1L);
        when(chains.filmsOfStyles(anyCollection())).thenReturn(List.of());
        when(chains.platesOfStyles(anyCollection())).thenReturn(List.of());

        var records = (List<Map<String, Object>>) service.page(1L, null, 1, 20).get("records");
        assertEquals(1, records.size());
        assertNull(records.get(0).get("filmId"));
        assertNull(records.get(0).get("plateId"));
        assertEquals("DRAFT", records.get(0).get("status"));
    }
}
