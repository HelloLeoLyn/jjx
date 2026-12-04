package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 建议网版保存前结构核对：版位、目数、张力（任务码 dev-20261203-029）。 */
@ExtendWith(MockitoExtension.class)
class FilmPlateCompatibilityTest {
    @Mock FilmEngineeringQuery query;
    @Mock FilmEngineeringRepository repository;
    @Mock FilmQuery filmQuery;
    final ObjectMapper json = new ObjectMapper();
    FilmPlateService service;

    @BeforeEach
    void setUp() {
        service = new FilmPlateService(query, repository, new FilmEngineeringService(filmQuery, repository, json), json);
    }

    private JsonNode snapshot() throws Exception {
        return json.readTree("{\"model\":\"FILM\",\"filmId\":10,\"styles\":[{\"styleId\":20,\"styleNo\":\"ST20\"}]}");
    }

    private Map<String, Object> plate(String position) {
        Map<String, Object> plate = new LinkedHashMap<>();
        plate.put("plateId", 40L);
        plate.put("plateNo", "PL40");
        plate.put("position", position);
        plate.put("stretchId", 9L);
        plate.put("status", "RELEASED");
        plate.put("sourcesJson", "[{\"model\":\"FILM\",\"filmId\":10,\"styles\":[{\"styleId\":20}]}]");
        return plate;
    }

    private void givenPlate(String position) {
        when(query.plates(anyLong())).thenReturn(List.of(plate(position)));
    }

    private void givenStretch(Integer mesh, String tension) {
        Map<String, Object> stretch = new LinkedHashMap<>();
        stretch.put("stretchId", 9L);
        stretch.put("mesh", mesh);
        stretch.put("tensionNcm", tension);
        when(query.stretches(anyCollection())).thenReturn(List.of(stretch));
    }

    @Test
    void positionMismatchIsRejectedBeforeSaving() throws Exception {
        givenPlate("上线");
        var error = assertThrows(BusinessException.class,
                () -> service.requireEngineeringCompatible(40L, snapshot(), json.readTree("{}"), "面板"));
        assertTrue(error.getMessage().contains("版位"), error.getMessage());
        verify(query, never()).stretches(anyCollection());
    }

    @Test
    void meshBelowRequirementIsRejected() throws Exception {
        givenPlate("面板");
        givenStretch(180, "20");
        var error = assertThrows(BusinessException.class,
                () -> service.requireEngineeringCompatible(40L, snapshot(), json.readTree("{\"meshMin\":200}"), "面板"));
        assertTrue(error.getMessage().contains("目数"), error.getMessage());
    }

    @Test
    void tensionOutOfRangeIsRejected() throws Exception {
        givenPlate("面板");
        givenStretch(200, "26");
        var error = assertThrows(BusinessException.class,
                () -> service.requireEngineeringCompatible(40L, snapshot(),
                        json.readTree("{\"tensionMin\":18,\"tensionMax\":24}"), "面板"));
        assertTrue(error.getMessage().contains("张力"), error.getMessage());
    }

    @Test
    void matchingPlatePasses() throws Exception {
        givenPlate("面板");
        givenStretch(200, "20");
        assertDoesNotThrow(() -> service.requireEngineeringCompatible(40L, snapshot(),
                json.readTree("{\"meshMin\":200,\"meshMax\":220,\"tensionMin\":18,\"tensionMax\":24}"), "面板"));
    }

    @Test
    void noConstraintSkipsStretchRead() throws Exception {
        givenPlate("面板");
        assertDoesNotThrow(() -> service.requireEngineeringCompatible(40L, snapshot(), json.readTree("{}"), null));
        verify(query, never()).stretches(anyCollection());
    }
}
