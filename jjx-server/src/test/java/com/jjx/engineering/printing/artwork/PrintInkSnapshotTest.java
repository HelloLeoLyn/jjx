package com.jjx.engineering.printing.artwork;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PrintInkSnapshotTest {
    @Test void defaultInkIsControlledContentAndLegacyAlgorithmRemainsStable() {
        var db=mock(JdbcTemplate.class);
        when(db.queryForList(anyString(),eq(1L))).thenReturn(List.of(Map.of("sha256","a".repeat(64))));
        var json=new ObjectMapper();
        var version=new HashMap<String,Object>();version.put("drawing_file_id",1L);
        version.put("styles_json","[{\"name\":\"正面\",\"inkColor\":\"C001\"}]");
        var legacy=ArtworkContentSnapshot.capture(db,json,".",version);
        assertEquals("film-content-v2",legacy.path("algorithm").asText());
        version.put("styles_json","[{\"name\":\"正面\",\"inkColor\":\"C001\",\"inkNo\":\"黑墨\",\"inkMaterialId\":501}]");
        var ink=ArtworkContentSnapshot.capture(db,json,".",version);
        assertEquals("film-content-v3",ink.path("algorithm").asText());
        assertNotEquals(legacy.path("contentDigest"),ink.path("contentDigest"));
        version.put("styles_json",version.get("styles_json").toString().replace("黑墨","白墨"));
        assertNotEquals(ink.path("contentDigest"),ArtworkContentSnapshot.capture(db,json,".",version).path("contentDigest"));
        assertEquals("黑墨",ink.path("styles").get(0).path("inkNo").asText());
    }
}
