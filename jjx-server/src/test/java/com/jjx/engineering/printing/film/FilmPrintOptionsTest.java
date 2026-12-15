package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FilmPrintOptionsTest {
    @Test void normalizesDirectionAndMultipleTags() {
        assertEquals("{\"direction\":\"反印\",\"tags\":[\"打底\",\"遮光\"]}",
            FilmPrintOptions.normalize("{\"tags\":[\"遮光\",\"打底\",\"打底\"],\"direction\":\"反印\"}"));
        assertNull(FilmPrintOptions.normalize(null));
    }
    @Test void rejectsBothDirectionsAndUnknownTags() {
        for (String raw : new String[]{"{\"direction\":\"正印/反印\"}", "{\"tags\":[\"未知\"]}", "[]", "{\"tags\":\"打底\"}"})
            assertThrows(BusinessException.class, () -> FilmPrintOptions.normalize(raw));
    }
    @Test void requirementChangesTriggerNewVersionWhileJsonWhitespaceDoesNot() throws Exception {
        var mapper = new ObjectMapper();
        var snapshot = new FilmVersionSnapshot(mapper);
        var before = mapper.createObjectNode().put("styleNo", "ST-1").put("printSide", "丝印");
        var unchanged = before.deepCopy();
        assertTrue(snapshot.sameStyle(before, unchanged));
        before.put("printOptions", "{\"direction\":\"反印\",\"tags\":[\"打底\"]}");
        unchanged.put("printOptions", "{ \"tags\": [\"打底\"], \"direction\": \"反印\" }");
        assertTrue(snapshot.sameStyle(before, unchanged));
        unchanged.put("printOptions", "{\"direction\":\"正印\",\"tags\":[\"打底\"]}");
        assertFalse(snapshot.sameStyle(before, unchanged));
    }
}
