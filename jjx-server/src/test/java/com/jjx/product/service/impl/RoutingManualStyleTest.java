package com.jjx.product.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.film.FilmService;
import com.jjx.product.domain.dto.EngineeringRoutingItemDTO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RoutingManualStyleTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void manualRowCreatesDraftBindingAndReusesItOnNextSave() throws Exception {
        var service = new EngineeringRoutingServiceImpl(null, null, null, null, null, null);
        var films = mock(FilmService.class);
        ReflectionTestUtils.setField(service, "filmService", films);
        var row = new EngineeringRoutingItemDTO();
        row.setMajorCategory("PRINT");
        row.setProcessName("面板印刷");
        row.setCustomProcessParams("{\"colorNo\":\"RED\"}");
        when(films.ensureRouteDraftStyle(0L, 7L, "面板印刷", "RED", null, null, null, null, null))
                .thenReturn(Map.of("styleId", 21L, "styleNo", "ST21", "name", "面板印刷", "colorNo", "RED", "revision", 0));
        ReflectionTestUtils.invokeMethod(service, "ensureManualPrintStyle", row, 7L, Set.of());
        assertEquals("ROUTE_DRAFT", json.readTree(row.getFilmStyleJson()).path("model").asText());
        assertEquals(21L, json.readTree(row.getFilmStyleJson()).path("styles").get(0).path("styleId").asLong());

        row.setProcessName("面板丝印");
        when(films.ensureRouteDraftStyle(21L, 7L, "面板丝印", "RED", null, null, null, null, 0))
                .thenReturn(Map.of("styleId", 21L, "styleNo", "ST21", "name", "面板丝印", "colorNo", "RED", "revision", 1));
        ReflectionTestUtils.invokeMethod(service, "ensureManualPrintStyle", row, 7L, Set.of(21L));
        assertEquals(1, json.readTree(row.getFilmStyleJson()).path("styles").get(0).path("revision").asInt());
        verify(films, times(2)).ensureRouteDraftStyle(any(), eq(7L), anyString(), eq("RED"), any(), any(), any(), any(), any());
    }

    @Test
    void manualRowForwardsPrintFieldsToDraftStyle() {
        var service = new EngineeringRoutingServiceImpl(null, null, null, null, null, null);
        var films = mock(FilmService.class);
        ReflectionTestUtils.setField(service, "filmService", films);
        var row = new EngineeringRoutingItemDTO();
        row.setMajorCategory("PRINT");
        row.setProcessName("面板丝印");
        row.setRemark("亮光备注");
        row.setCustomProcessParams("{\"colorNo\":\"RED\",\"printMethod\":\"丝印\","
                + "\"printOptions\":\"{\\\"direction\\\":\\\"反印\\\",\\\"tags\\\":[\\\"遮光\\\"]}\","
                + "\"mesh\":350}");
        when(films.ensureRouteDraftStyle(0L, 7L, "面板丝印", "RED", "丝印",
                "{\"direction\":\"反印\",\"tags\":[\"遮光\"]}", "亮光备注", 350, null))
                .thenReturn(Map.of("styleId", 22L, "styleNo", "ST22", "name", "面板丝印",
                        "colorNo", "RED", "revision", 0));
        ReflectionTestUtils.invokeMethod(service, "ensureManualPrintStyle", row, 7L, Set.of());
        verify(films).ensureRouteDraftStyle(0L, 7L, "面板丝印", "RED", "丝印",
                "{\"direction\":\"反印\",\"tags\":[\"遮光\"]}", "亮光备注", 350, null);
    }

    @Test
    void manualRowFallsBackToPrintRequirementsMeshAndLegacyRemarkKey() {
        var service = new EngineeringRoutingServiceImpl(null, null, null, null, null, null);
        var films = mock(FilmService.class);
        ReflectionTestUtils.setField(service, "filmService", films);
        var row = new EngineeringRoutingItemDTO();
        row.setMajorCategory("PRINT");
        row.setProcessName("面板柯印");
        row.setCustomProcessParams("{\"colorNo\":\"BLUE\",\"printMethod\":\"柯印\",\"printRemark\":\"旧备注\"}");
        row.setPrintRequirements("{\"meshMin\":280,\"meshMax\":320}");
        when(films.ensureRouteDraftStyle(0L, 7L, "面板柯印", "BLUE", "柯印", null, "旧备注", 280, null))
                .thenReturn(Map.of("styleId", 23L, "styleNo", "ST23", "name", "面板柯印",
                        "colorNo", "BLUE", "revision", 0));
        ReflectionTestUtils.invokeMethod(service, "ensureManualPrintStyle", row, 7L, Set.of());
        verify(films).ensureRouteDraftStyle(0L, 7L, "面板柯印", "BLUE", "柯印", null, "旧备注", 280, null);
    }

    @Test
    void selectedFilmStyleDoesNotCreateAnotherStyle() {
        var service = new EngineeringRoutingServiceImpl(null, null, null, null, null, null);
        var films = mock(FilmService.class);
        ReflectionTestUtils.setField(service, "filmService", films);
        var row = new EngineeringRoutingItemDTO();
        row.setMajorCategory("PRINT");
        row.setFilmId(10L);
        ReflectionTestUtils.invokeMethod(service, "ensureManualPrintStyle", row, 7L, Set.of());
        verifyNoInteractions(films);
        row.setFilmId(null);
        ReflectionTestUtils.invokeMethod(service, "ensureManualPrintStyle", row, null, Set.of());
        verifyNoInteractions(films);
    }

    @Test
    void clientCannotClaimAnotherRoutesDraftStyle() {
        var service = new EngineeringRoutingServiceImpl(null, null, null, null, null, null);
        var films = mock(FilmService.class);
        ReflectionTestUtils.setField(service, "filmService", films);
        var row = new EngineeringRoutingItemDTO();
        row.setMajorCategory("PRINT");
        row.setFilmStyleJson("{\"model\":\"ROUTE_DRAFT\",\"styles\":[{\"styleId\":21,\"revision\":0}]}");
        assertThrows(BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "ensureManualPrintStyle", row, 7L, Set.of()));
        verifyNoInteractions(films);
    }
}
