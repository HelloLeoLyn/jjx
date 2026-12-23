package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.service.ISysAttachmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 工作台发布预检：只读条件、摘要与按钮判定依据。 */
class FilmDraftPublishPrecheckTest {
    private FilmVersionRepository versions;
    private FilmVersionQuery query;
    private FilmDraftService service;

    @BeforeEach
    void setUp() {
        versions = mock(FilmVersionRepository.class);
        query = mock(FilmVersionQuery.class);
        var snapshots = new FilmVersionSnapshot(new ObjectMapper());
        service = new FilmDraftService(mock(FilmProductArchiveRepository.class), versions, query, snapshots,
                mock(ISysAttachmentService.class), mock(RedisSequenceService.class), mock(FilmAffectedRouteQuery.class));
    }

    @Test
    void publishableDraftReturnsRevisionAndAddedChangedRemovedSummary() {
        String published = versionContent(style(1, "GF-001-001", "旧色", 101),
                style(3, "GF-001-003", "旧行", 103));
        String draft = versionContent(style(1, "GF-001-001", "新色", 101),
                style(2, "GF-001-002", "新增行", 102));
        when(versions.master(1L, false)).thenReturn(new FilmVersionModels.Master(1, 1, 1));
        when(versions.draft(1L)).thenReturn(new FilmVersionModels.Version(21, 1, 2,
                FilmVersionModels.Status.DRAFT, draft, 7));
        when(versions.current(1L)).thenReturn(new FilmVersionModels.Version(20, 1, 1,
                FilmVersionModels.Status.PUBLISHED, published, 1));
        when(query.styles(List.of(1L, 2L))).thenReturn(List.of(
                Map.of("styleId", 1L, "status", "DRAFT", "productId", 1L),
                Map.of("styleId", 2L, "status", "DRAFT", "productId", 1L)));

        Map<String, Object> result = service.publishPrecheck(1L);

        assertEquals(true, result.get("publishable"));
        assertEquals(7, result.get("revision"));
        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertEquals(List.of("GF-001-002"), summary.get("added"));
        assertEquals(List.of("GF-001-001"), summary.get("changed"));
        assertEquals(List.of("GF-001-003"), summary.get("removed"));
    }

    @Test
    void missingDraftIsNotPublishable() {
        when(versions.master(1L, false)).thenReturn(null);
        Map<String, Object> result = service.publishPrecheck(1L);
        assertEquals(false, result.get("publishable"));
        assertEquals(List.of("当前没有可发布的草稿"), result.get("blockers"));
    }

    @Test
    void staleStyleRevisionBlocksPublish() {
        String draft = versionContent(style(1, "GF-001-001", "新色", 101)
                .replace("\"mesh\":300}", "\"mesh\":300,\"revision\":1}"));
        when(versions.master(1L, false)).thenReturn(new FilmVersionModels.Master(1, 1, 1));
        when(versions.draft(1L)).thenReturn(new FilmVersionModels.Version(21, 1, 2,
                FilmVersionModels.Status.DRAFT, draft, 7));
        when(versions.current(1L)).thenReturn(new FilmVersionModels.Version(20, 1, 1,
                FilmVersionModels.Status.PUBLISHED, versionContent(style(1, "GF-001-001", "旧色", 101)), 1));
        when(query.styles(List.of(1L))).thenReturn(List.of(
                Map.of("styleId", 1L, "status", "DRAFT", "productId", 1L, "revision", 2)));

        Map<String, Object> result = service.publishPrecheck(1L);

        assertEquals(false, result.get("publishable"));
        assertTrue(((List<?>) result.get("blockers")).stream()
                .anyMatch(item -> item.toString().contains("已被其他操作修改")));
    }

    @Test
    void missingStyleImageBlocksPublish() {
        String draft = versionContent(style(1, "GF-001-001", "新色", 0));
        when(versions.master(1L, false)).thenReturn(new FilmVersionModels.Master(1, 1, 1));
        when(versions.draft(1L)).thenReturn(new FilmVersionModels.Version(21, 1, 2,
                FilmVersionModels.Status.DRAFT, draft, 7));
        when(versions.current(1L)).thenReturn(new FilmVersionModels.Version(20, 1, 1,
                FilmVersionModels.Status.PUBLISHED, versionContent(style(1, "GF-001-001", "旧色", 101)), 1));
        when(query.styles(List.of(1L))).thenReturn(List.of(Map.of("styleId", 1L, "status", "DRAFT", "productId", 1L)));

        Map<String, Object> result = service.publishPrecheck(1L);

        assertEquals(false, result.get("publishable"));
        assertTrue(((List<?>) result.get("blockers")).stream().anyMatch(item -> item.toString().contains("缺少图案")));
    }

    private static String versionContent(String... styles) {
        return "{\"schemaVersion\":1,\"productId\":1,"
                + "\"sourceFilm\":{\"filmId\":10,\"filmNo\":\"PF-1\",\"designFileId\":900},"
                + "\"styles\":[" + String.join(",", styles) + "]}";
    }

    private static String style(long styleId, String styleNo, String name, long image) {
        return "{\"styleId\":" + styleId + ",\"styleNo\":\"" + styleNo + "\",\"productId\":1,"
                + "\"name\":\"" + name + "\",\"colorNo\":\"C" + styleId + "\","
                + (image > 0 ? "\"imageFileId\":" + image + "," : "")
                + "\"mesh\":300}";
    }
}
