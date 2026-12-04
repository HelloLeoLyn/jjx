package com.jjx.product.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.enums.ApproveStatusEnum;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.screen.ScreenService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PrintingSpecSnapshotTest {
    final ObjectMapper json=new ObjectMapper();
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final ScreenService screen=new ScreenService(null,json);
    final WorkSpecDocsetSnapshotService service=new WorkSpecDocsetSnapshotService(null,null,null,null,null,db,json,null);
    {
        ReflectionTestUtils.setField(service,"screenService",screen);
    }
    @Test void newFilmSnapshotPublishesWithoutLegacyVersionOrPlateAndStaysFrozen() throws Exception {
        var bindings=new com.jjx.engineering.printing.film.FilmEngineeringService(mock(com.jjx.engineering.printing.film.FilmQuery.class),mock(com.jjx.engineering.printing.film.FilmEngineeringRepository.class),json);
        ReflectionTestUtils.setField(service,"filmBindings",bindings);
        var snapshot="{\"model\":\"FILM\",\"filmId\":10,\"filmNo\":\"FL10\",\"filmName\":\"设计档案\",\"styles\":[{\"styleId\":20,\"styleNo\":\"ST20\",\"name\":\"正面\",\"inkColor\":\"RED\"}]}";
        var routing=json.createObjectNode().put("routingId",7).put("routingVersion","V2").put("approveStatus",ApproveStatusEnum.APPROVED.getValue());
        routing.putArray("items").addObject().put("itemId",901).put("majorCategory","PRINT").put("filmId",10).put("filmStyleJson",snapshot);
        var frozen=service.freezePrinting(routing);
        assertEquals(10,frozen.get(0).path("filmId").asInt());assertFalse(frozen.get(0).has("artworkVersionId"));
        assertEquals("FL10",frozen.get(0).path("filmNo").asText());
        verifyNoInteractions(db);
    }

}
