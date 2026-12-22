package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 共版组只影响资源读取/匹配，不改底片、网版来源记录（任务码 dev-20261222-010）。 */
class FilmPlateCoPlateTest {
    @Test
    void requiredStyleCanMatchAResourceCoveringAnotherGroupMember() throws Exception {
        var query = mock(FilmEngineeringQuery.class);
        var repository = mock(FilmEngineeringRepository.class);
        var json = new ObjectMapper();
        var service = new FilmPlateService(query, repository,
                new FilmEngineeringService(mock(FilmQuery.class), repository, json), json);
        var groups = mock(FilmStyleCoPlateQuery.class);
        when(groups.expand(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            Set<Long> result = new LinkedHashSet<>(ids);
            if (ids.contains(1L) || ids.contains(2L)) result.addAll(Set.of(1L, 2L));
            return result;
        });
        ReflectionTestUtils.setField(service, "coPlateQuery", groups);

        var plate = Map.<String, Object>of(
                "plateId", 40L,
                "sourcesJson", "[{\"model\":\"FILM\",\"styles\":[{\"styleId\":1}]}]");
        when(query.plates(anyLong())).thenReturn(List.of(plate));
        var snapshot = json.readTree("{\"model\":\"FILM\",\"styles\":[{\"styleId\":2}]}");

        assertDoesNotThrow(() -> service.requireCovers(40L, snapshot));
    }

    @Test
    void availableCopiesExpandTheGroupCoverage() {
        var query = mock(FilmEngineeringQuery.class);
        var repository = mock(FilmEngineeringRepository.class);
        var json = new ObjectMapper();
        var service = new FilmPlateService(query, repository,
                new FilmEngineeringService(mock(FilmQuery.class), repository, json), json);
        var groups = mock(FilmStyleCoPlateQuery.class);
        when(groups.expand(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            Set<Long> result = new LinkedHashSet<>(ids);
            if (ids.contains(1L) || ids.contains(2L)) result.addAll(Set.of(1L, 2L));
            return result;
        });
        ReflectionTestUtils.setField(service, "coPlateQuery", groups);
        when(query.copyStyles(any())).thenReturn(List.of(Map.of("copyId", 10L, "styleId", 1L)));
        when(query.copies(any())).thenReturn(List.of(Map.of("copyId", 10L, "status", "AVAILABLE")));

        assertEquals(Set.of(1L, 2L), service.availableCopies(Set.of(1L)));
    }
}
