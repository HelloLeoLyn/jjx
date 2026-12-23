package com.jjx.engineering.printing.screen;

import com.jjx.engineering.printing.film.FilmService;
import com.jjx.engineering.printing.film.FilmStyleProductQuery;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 网框列表当前网版摘要交给同一个后端占用读模型批量补充，控制器只接线不拼占用规则。 */
class ScreenControllerFrameUsageTest {
    @Test
    void frameListBatchEnrichesCurrentPlateUsage() {
        var service = mock(ScreenService.class);
        var view = mock(ScreenView.class);
        var repository = mock(ScreenRepository.class);
        var plateQuery = mock(ScreenPlateQuery.class);
        var plate = new LinkedHashMap<String, Object>();
        plate.put("plateId", 41L);
        var row = new LinkedHashMap<String, Object>();
        row.put("frameId", 5);
        row.put("currentPlate", plate);
        var page = new LinkedHashMap<String, Object>();
        page.put("records", List.of(row));
        page.put("total", 1);
        when(repository.listFrames(any(), any(), any(), eq(false), eq(1), eq(20))).thenReturn(page);

        var controller = new ScreenController(service, view, repository, plateQuery,
                mock(FilmService.class), mock(FilmStyleProductQuery.class));

        controller.listFrames(null, null, null, false, 1, 20);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Map<String, Object>>> captor = ArgumentCaptor.forClass(List.class);
        verify(plateQuery).enrichUsage(captor.capture());
        assertSame(plate, captor.getValue().getFirst());
    }
}
