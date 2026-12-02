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
        var version=new HashMap<String,Object>();version.put("drawing_file_id",1L);version.put("version_id",2L);
        // 当前样式事实来自 print_style；版本历史 JSON 已不参与快照生成。
        var style=new HashMap<String,Object>();style.put("style_no","A");style.put("name","正面");style.put("color_no","C001");
        when(db.queryForList(contains("FROM print_style"),eq(2L))).thenReturn(List.of(style));
        var legacy=ArtworkContentSnapshot.capture(db,json,".",version);
        assertEquals("film-content-v2",legacy.path("algorithm").asText());
        style.put("ink_no","黑墨");style.put("ink_material_id",501L);
        var ink=ArtworkContentSnapshot.capture(db,json,".",version);
        assertEquals("film-content-v3",ink.path("algorithm").asText());
        assertNotEquals(legacy.path("contentDigest"),ink.path("contentDigest"));
        style.put("ink_no","白墨");
        assertNotEquals(ink.path("contentDigest"),ArtworkContentSnapshot.capture(db,json,".",version).path("contentDigest"));
        assertEquals("黑墨",ink.path("styles").get(0).path("inkNo").asText());
    }
}
