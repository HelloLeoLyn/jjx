package com.jjx.sales.confirmation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.product.domain.entity.ProductWorkSpecItem;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.ProductWorkSpecItemMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.product.service.WorkSpecBindingService;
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
    @Mock WorkSpecBindingService binding;
    @Mock ProductWorkSpecVersionMapper versions;
    @Mock ProductWorkSpecItemMapper items;
    OrderConfirmationImageService service;

    @BeforeEach void setup() {
        service = new OrderConfirmationImageService(query, binding, versions, items, new ObjectMapper());
    }

    private ProductWorkSpecItem item(long id, Long versionId, String resourceType, String snapshot) {
        var item = new ProductWorkSpecItem();
        item.setId(id);
        item.setSpecVersionId(versionId);
        item.setResourceType(resourceType);
        item.setSnapshotJson(snapshot);
        return item;
    }

    @Test void unboundLineUsesLatestPublishedVersionEngCfmFilesOnly() {
        when(query.order(1L)).thenReturn(Map.of("orderId", 1L));
        when(query.items(1L)).thenReturn(List.of(
                Map.of("itemId", 11L, "productId", 100L, "productCode", "P100", "productName", "产品100")));
        var latest = new ProductWorkSpecVersion();
        latest.setId(9L);
        latest.setProductId(100L);
        latest.setVersionNo("V2.0");
        when(binding.latestPublished(100L)).thenReturn(latest);
        when(items.selectByVersionId(9L)).thenReturn(List.of(
                item(1L, 9L, "DOCSET_FILE", "{\"attachmentId\":5,\"fileName\":\"cfm.pdf\",\"documentType\":\"ENG_CFM\",\"sha256\":\"a\"}"),
                item(2L, 9L, "DOCSET_FILE", "{\"attachmentId\":6,\"fileName\":\"str.pdf\",\"documentType\":\"ENG_STR\"}"),
                item(3L, 9L, "SPEC_JSON", "{}")));
        var lines = service.list(1L);
        assertEquals(1, lines.size());
        assertEquals(9L, lines.getFirst().versionId());
        assertEquals("V2.0", lines.getFirst().versionNo());
        assertEquals(1, lines.getFirst().files().size());
        assertEquals(5L, lines.getFirst().files().getFirst().attachmentId());
        assertEquals("cfm.pdf", lines.getFirst().files().getFirst().fileName());
    }

    @Test void boundHistoricalVersionIsUsedWithoutLookingUpLatest() {
        when(query.order(1L)).thenReturn(Map.of("orderId", 1L));
        when(query.items(1L)).thenReturn(List.of(
                Map.of("itemId", 11L, "productId", 100L, "productCode", "P100", "productName", "产品100",
                        "specVersionId", 3L)));
        var bound = new ProductWorkSpecVersion();
        bound.setId(3L);
        bound.setProductId(100L);
        bound.setVersionNo("V1.0");
        when(versions.selectById(3L)).thenReturn(bound);
        when(items.selectByVersionId(3L)).thenReturn(List.of(
                item(1L, 3L, "DRAWING",
                        "{\"attachmentId\":7,\"fileName\":\"legacy.pdf\",\"documentType\":\"ENG_CFM\"}")));
        var lines = service.list(1L);
        assertEquals(3L, lines.getFirst().versionId());
        assertEquals(7L, lines.getFirst().files().getFirst().attachmentId());
        verify(binding, never()).latestPublished(anyLong());
    }
}
