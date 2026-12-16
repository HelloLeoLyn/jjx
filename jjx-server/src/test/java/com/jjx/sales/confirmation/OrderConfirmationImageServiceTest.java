package com.jjx.sales.confirmation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderConfirmationImageServiceTest {
    @Mock OrderConfirmationQuery query;
    OrderConfirmationImageService service;

    @BeforeEach void setup() {
        service = new OrderConfirmationImageService(query, new com.fasterxml.jackson.databind.ObjectMapper());
    }

    private Map<String, Object> attachment(String sha) {
        return Map.of("sha256", sha, "deleted", false, "uploadState", "BOUND",
                "fileType", "image/png", "version", "V1");
    }

    @Test void draftEngCfmIsAvailableBeforePublish() {
        when(query.order(1L)).thenReturn(Map.of("orderId", 1L));
        when(query.items(1L)).thenReturn(List.of(
                Map.of("itemId", 11L, "productId", 100L, "productCode", "P100", "productName", "产品100")));
        when(query.activeVersion(100L)).thenReturn(Map.of("versionId", 10L, "productId", 100L,
                "versionNo", "V2.0", "status", "DRAFT"));
        when(query.spec(10L)).thenReturn(List.of(Map.of("resourceType", "SPEC_JSON", "snapshot",
                "{\"draftAttachments\":[{\"attachmentId\":501,\"documentType\":\"ENG_CFM\",\"displayName\":\"confirm.png\",\"sha256\":\""
                        + "a".repeat(64) + "\"},{\"attachmentId\":502,\"documentType\":\"ENG_STR\"}]}")));
        when(query.attachment(501L)).thenReturn(attachment("a".repeat(64)));
        var lines = service.list(1L);
        assertEquals(1, lines.size());
        assertEquals(10L, lines.getFirst().versionId());
        assertEquals("V2.0", lines.getFirst().versionNo());
        assertEquals("DRAFT", lines.getFirst().versionStatus());
        assertEquals(1, lines.getFirst().files().size());
        assertEquals(501L, lines.getFirst().files().getFirst().attachmentId());
        assertEquals("confirm.png", lines.getFirst().files().getFirst().fileName());
    }

    @Test void unboundLineUsesLatestPublishedVersionEngCfmFilesOnly() {
        when(query.order(1L)).thenReturn(Map.of("orderId", 1L));
        when(query.items(1L)).thenReturn(List.of(
                Map.of("itemId", 11L, "productId", 100L, "productCode", "P100", "productName", "产品100")));
        when(query.latestPublished(100L)).thenReturn(Map.of("versionId", 9L, "productId", 100L,
                "versionNo", "V2.0", "status", "PUBLISHED"));
        when(query.spec(9L)).thenReturn(List.of(
                Map.of("resourceType", "DOCSET_FILE", "snapshot",
                        "{\"attachmentId\":5,\"fileName\":\"cfm.pdf\",\"documentType\":\"ENG_CFM\",\"sha256\":\"" + "b".repeat(64) + "\"}"),
                Map.of("resourceType", "DOCSET_FILE", "snapshot",
                        "{\"attachmentId\":6,\"fileName\":\"str.pdf\",\"documentType\":\"ENG_STR\"}"),
                Map.of("resourceType", "SPEC_JSON", "snapshot", "{}")));
        when(query.attachment(5L)).thenReturn(attachment("b".repeat(64)));
        var lines = service.list(1L);
        assertEquals(1, lines.size());
        assertEquals(9L, lines.getFirst().versionId());
        assertEquals("V2.0", lines.getFirst().versionNo());
        assertEquals(1, lines.getFirst().files().size());
        assertEquals(5L, lines.getFirst().files().getFirst().attachmentId());
        assertEquals("cfm.pdf", lines.getFirst().files().getFirst().fileName());
    }

    @Test void boundHistoricalVersionIsUsedWhenItHasConfirmationImage() {
        when(query.order(1L)).thenReturn(Map.of("orderId", 1L));
        when(query.items(1L)).thenReturn(List.of(
                Map.of("itemId", 11L, "productId", 100L, "productCode", "P100", "productName", "产品100",
                        "specVersionId", 3L)));
        when(query.version(3L)).thenReturn(Map.of("versionId", 3L, "productId", 100L,
                "versionNo", "V1.0", "status", "PUBLISHED"));
        when(query.spec(3L)).thenReturn(List.of(Map.of("resourceType", "DRAWING", "snapshot",
                "{\"attachmentId\":7,\"fileName\":\"legacy.pdf\",\"documentType\":\"ENG_CFM\",\"sha256\":\"" + "c".repeat(64) + "\"}")));
        when(query.attachment(7L)).thenReturn(attachment("c".repeat(64)));
        var lines = service.list(1L);
        assertEquals(3L, lines.getFirst().versionId());
        assertEquals(7L, lines.getFirst().files().getFirst().attachmentId());
    }
}
