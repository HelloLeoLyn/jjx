package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 主数据改号后：新草稿刷新号，历史快照不改；仅号变化不触发行级换版。 */
class FilmVersionSnapshotStyleNoTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final FilmVersionSnapshot snapshot = new FilmVersionSnapshot(mapper);

    @Test
    void refreshOnlyWorkingContentAndStyleNoDoesNotChangeRowIdentity() throws Exception {
        var content = mapper.readTree("""
            {"styles":[{"styleId":10,"styleNo":"ST-2612-0001","name":"覆黑","colorNo":"9001"}]}
            """);
        var row = content.path("styles").get(0);
        var sameContentOtherNo = row.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) sameContentOtherNo).put("styleNo", "GF-001-001");

        assertTrue(snapshot.sameStyle(row, sameContentOtherNo));
        assertTrue(snapshot.refreshStyleNos((com.fasterxml.jackson.databind.node.ObjectNode) content,
                Map.of(10L, "GF-001-001")));
        assertEquals("GF-001-001", content.path("styles").get(0).path("styleNo").asText());
        assertFalse(snapshot.refreshStyleNos((com.fasterxml.jackson.databind.node.ObjectNode) content,
                Map.of(10L, "GF-001-001")));
    }
}
