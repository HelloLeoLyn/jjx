package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FilmStyleBindingServiceTest {
    final ObjectMapper json = new ObjectMapper();
    final FilmQuery filmQuery = mock(FilmQuery.class);
    final FilmEngineeringRepository repository = mock(FilmEngineeringRepository.class);
    final FilmEngineeringService bindings = new FilmEngineeringService(filmQuery, repository, json);
    final FilmEngineeringQuery query = mock(FilmEngineeringQuery.class);
    final FilmStyleBindingService service = new FilmStyleBindingService(bindings, query, repository, json);

    void style(String status) {
        when(query.styles(List.of(20L))).thenReturn(List.of(Map.of(
                "styleId", 20L, "styleNo", "ST20", "name", "正面", "colorNo", "RED",
                "printSide", "正面", "printOptions", "{\"direction\":\"正印\"}", "finish", "亮光", "mesh", 200)));
        when(query.stylesByIds(List.of(20L))).thenReturn(List.of(Map.of(
                "styleId", 20L, "styleNo", "ST20", "status", status)));
    }

    String raw(String... styles) {
        return "{\"model\":\"STYLE\",\"styles\":[" + String.join(",", styles) + "]}";
    }

    @Test void capturesAuthoritativeSingleStyleAndRequirementsColorOverride() {
        style("ACTIVE");
        ObjectNode snapshot = service.capture(
                raw("{\"styleId\":20,\"styleNo\":\"FAKE\",\"name\":\"篡改\",\"inkColor\":\"RED\"}"),
                "{\"styles\":[{\"styleId\":20,\"inkColor\":\"BLUE\"}],\"meshMin\":100}");
        assertEquals("STYLE", snapshot.path("model").asText());
        assertEquals(1, snapshot.path("styles").size());
        assertEquals("ST20", snapshot.path("styles").get(0).path("styleNo").asText());
        assertEquals("正面", snapshot.path("styles").get(0).path("name").asText());
        assertEquals("BLUE", snapshot.path("styles").get(0).path("inkColor").asText());
        assertEquals(200, snapshot.path("styles").get(0).path("mesh").asInt());
        assertEquals("{\"direction\":\"正印\"}", snapshot.path("styles").get(0).path("printOptions").asText());
        verify(repository).lockStyles(List.of(20L));
    }

    @Test void rejectsDisabledStyleForeignOverrideMultipleStylesAndMissingIdentity() {
        style("DISABLED");
        assertThrows(BusinessException.class, () -> service.capture(raw("{\"styleId\":20}"), null));
        style("ACTIVE");
        assertThrows(BusinessException.class, () -> service.capture(
                raw("{\"styleId\":20}"), "{\"styles\":[{\"styleId\":21,\"inkColor\":\"BLUE\"}]}"));
        assertThrows(BusinessException.class, () -> service.capture(
                raw("{\"styleId\":20}", "{\"styleId\":21}"), null));
        assertThrows(BusinessException.class, () -> service.capture("{}", null));
        assertThrows(BusinessException.class, () -> service.frozen(raw("{\"styleId\":20,\"styleNo\":\"\"}")));
        assertThrows(BusinessException.class, () -> service.frozen(raw("{\"styleId\":20,\"styleNo\":\"ST20\"}")));
        assertThrows(BusinessException.class, () -> service.frozen("{\"model\":\"FILM\",\"filmId\":10}"));
        assertThrows(BusinessException.class, () -> service.frozen(
                raw("{\"styleId\":20,\"styleNo\":\"ST20\",\"inkColor\":\"RED\"}",
                        "{\"styleId\":21,\"styleNo\":\"ST21\",\"inkColor\":\"BLUE\"}")));
    }

    @Test void frozenReadsStoredSnapshotWithoutQueryingCurrentStyle() {
        style("ACTIVE");
        ObjectNode snapshot = service.capture(raw("{\"styleId\":20}"), null);
        clearInvocations(query, repository, filmQuery);
        assertEquals(snapshot.toString(), service.frozen(snapshot.toString()).toString());
        verifyNoInteractions(query, repository, filmQuery);
        assertTrue(service.isStandalone(snapshot.toString()));
        assertFalse(service.isStandalone(null));
        assertFalse(service.isStandalone("{\"model\":\"FILM\",\"filmId\":10,\"styles\":[]}"));
    }
}
