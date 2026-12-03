package com.jjx.product.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.film.FilmEngineeringService;
import com.jjx.engineering.printing.screen.ScreenService;
import com.jjx.product.domain.dto.EngineeringRoutingItemDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 一道印刷工序只允许一个菲林样式（任务码 dev-20261203-020）。 */
class RoutingPrintSingleStyleTest {
    final ObjectMapper json = new ObjectMapper();
    EngineeringRoutingServiceImpl service;
    FilmEngineeringService bindings;

    @BeforeEach
    void setUp() {
        service = new EngineeringRoutingServiceImpl(null, null, null, null, null, null);
        bindings = mock(FilmEngineeringService.class);
        ReflectionTestUtils.setField(service, "filmBindings", bindings);
        ReflectionTestUtils.setField(service, "screenService", new ScreenService(null, json));
    }

    private ObjectNode snapshot(int styles) {
        ObjectNode node = json.createObjectNode();
        node.put("model", "FILM");
        node.put("filmId", 10L);
        ArrayNode array = node.putArray("styles");
        for (int i = 0; i < styles; i++) {
            array.addObject().put("styleId", 20L + i).put("styleNo", "ST2" + i).put("inkColor", "RED");
        }
        return node;
    }

    private EngineeringRoutingItemDTO printRow() {
        EngineeringRoutingItemDTO dto = new EngineeringRoutingItemDTO();
        dto.setMajorCategory("PRINT");
        dto.setProcessName("面板印刷");
        dto.setFilmId(10L);
        dto.setFilmStyleJson("{}");
        return dto;
    }

    @Test
    void twoStylesInOnePrintProcessAreRejectedBeforeSaving() {
        var captured = snapshot(2);
        when(bindings.capture(eq(10L), any(), any())).thenReturn(captured);
        var error = assertThrows(BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "validateArtworkVersion", printRow()));
        assertTrue(error.getMessage().contains("只能绑定一个菲林样式"));
    }

    @Test
    void singleStyleIsAcceptedAndSnapshotIsFrozenOnTheRow() throws Exception {
        when(bindings.capture(eq(10L), any(), any())).thenReturn(snapshot(1));
        when(bindings.requirements(any(), any())).thenReturn("{\"styles\":[{\"styleId\":20,\"styleNo\":\"ST20\",\"inkColor\":\"RED\"}]}");
        var dto = printRow();
        ReflectionTestUtils.invokeMethod(service, "validateArtworkVersion", dto);
        assertEquals(20L, json.readTree(dto.getFilmStyleJson()).path("styles").get(0).path("styleId").asLong());
        assertNull(dto.getArtworkVersionId());
        assertTrue(dto.getPrintRequirements().contains("\"styleId\":20"));
    }
}
