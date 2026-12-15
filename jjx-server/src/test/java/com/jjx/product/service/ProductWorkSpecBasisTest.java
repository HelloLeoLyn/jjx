package com.jjx.product.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.domain.entity.ProductWorkSpecItem;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.EngineeringRoutingItemMapper;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductWorkSpecItemMapper;
import com.jjx.product.mapper.ProductWorkSpecMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.system.domain.entity.SysAttachment;
import com.jjx.system.mapper.SysAttachmentMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 依据新鲜度（任务码 dev-20261205-012）：定版快照引用只与产品「当前在用」指针比对。
 * 本测试为 H2/Mock 下的字段口径核对，不代表生产库或页面运行态验证。
 */
class ProductWorkSpecBasisTest {

    private ProductWorkSpecVersionService service;
    private final ProductWorkSpecVersionMapper versions = mock(ProductWorkSpecVersionMapper.class);
    private final ProductWorkSpecItemMapper items = mock(ProductWorkSpecItemMapper.class);
    private final ProductMapper products = mock(ProductMapper.class);
    private final SysAttachmentMapper attachments = mock(SysAttachmentMapper.class);
    private final EngineeringRoutingItemMapper routingItems = mock(EngineeringRoutingItemMapper.class);
    private final ProductWorkSpecMapper specs = mock(ProductWorkSpecMapper.class);
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void setUp() {
        service = new ProductWorkSpecVersionService(specs, products, attachments, versions, items,
                null, null, json, routingItems);
        when(specs.read(anyLong())).thenReturn("{}");
        when(attachments.selectList(any())).thenReturn(List.of());
        when(routingItems.selectList(any())).thenReturn(List.of());
    }

    private ProductWorkSpecVersion version() {
        ProductWorkSpecVersion version = new ProductWorkSpecVersion();
        version.setId(10L);
        version.setProductId(1L);
        version.setVersionNo("V1.0");
        return version;
    }

    private Product product(Long bomId, String bomVersion, Long routeId, String routeVersion) {
        Product product = new Product();
        product.setProductId(1L);
        product.setCurrentBomId(bomId);
        product.setCurrentBomVersion(bomVersion);
        product.setCurrentRouteId(routeId);
        product.setCurrentRoutingVersion(routeVersion);
        return product;
    }

    private ProductWorkSpecItem item(String type, String snapshotJson) {
        ProductWorkSpecItem item = new ProductWorkSpecItem();
        item.setResourceType(type);
        item.setSnapshotJson(snapshotJson);
        return item;
    }

    private List<ProductWorkSpecItem> items(String docsetJson) {
        List<ProductWorkSpecItem> rows = new ArrayList<>();
        rows.add(item("SPEC_JSON", "{}"));
        rows.add(item("BOM", "{\"bomId\":5,\"bomVersion\":\"V1.0\"}"));
        rows.add(item("ROUTING", "{\"routingId\":4,\"routingVersion\":\"V1.0\"}"));
        rows.add(item("DOCSET_JSON", docsetJson));
        return rows;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> basis() {
        when(versions.selectById(10L)).thenReturn(version());
        return (Map<String, Object>) service.diff(10L).get("basis");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> basisRow(Map<String, Object> basis, String key) {
        return ((List<Map<String, Object>>) basis.get("items")).stream()
                .filter(row -> key.equals(row.get("key"))).findFirst().orElseThrow();
    }

    @Test
    void currentBomAndRoutingBumpedFlagsOnlyTheChangedBasis() {
        when(products.selectById(1L)).thenReturn(product(6L, "V1.1", 4L, "V1.0"));
        when(items.selectByVersionId(10L)).thenReturn(items("{\"files\":[],\"printingItems\":[]}"));

        Map<String, Object> basis = basis();

        assertEquals(true, basis.get("changed"));
        assertEquals(true, basisRow(basis, "BOM").get("changed"));
        assertEquals("V1.0", basisRow(basis, "BOM").get("thisVersion"));
        assertEquals("V1.1", basisRow(basis, "BOM").get("currentVersion"));
        assertEquals(false, basisRow(basis, "ROUTING").get("changed"));
    }

    @Test
    void newerVersionNotSetCurrentDoesNotAlert() {
        // 反例（卡面）：不得以「最新版本」为基准。产品现行指针仍是定版时的 5/V1.0，
        // 即使库里另有更新的 BOM/路线，本服务也只读 product.current_*，因此不提示。
        when(products.selectById(1L)).thenReturn(product(5L, "V1.0", 4L, "V1.0"));
        when(items.selectByVersionId(10L)).thenReturn(items("{\"files\":[],\"printingItems\":[]}"));

        Map<String, Object> basis = basis();

        assertEquals(false, basis.get("changed"));
        assertTrue(((List<?>) basis.get("items")).stream()
                .noneMatch(row -> Boolean.TRUE.equals(((Map<?, ?>) row).get("changed"))));
    }

    @Test
    void drawingHashAndCurrentMarkUseFrozenBasis() {
        when(products.selectById(1L)).thenReturn(product(5L, "V1.0", 4L, "V1.0"));
        when(items.selectByVersionId(10L)).thenReturn(items("{\"files\":[],\"printingItems\":[],"
                + "\"basis\":{\"files\":[{\"attachmentId\":100,\"sha256\":\"h1\",\"current\":true,"
                + "\"displayName\":\"结构图-A\"}],\"printing\":[]}}"));
        SysAttachment attachment = new SysAttachment();
        attachment.setId(100L);
        attachment.setSha256("h2");
        attachment.setIsCurrent(1);
        when(attachments.selectBatchIds(any())).thenReturn(List.of(attachment));

        Map<String, Object> basis = basis();

        assertEquals(true, basis.get("changed"));
        assertEquals(true, basisRow(basis, "DRAWING").get("changed"));
        assertTrue(String.valueOf(basisRow(basis, "DRAWING").get("detail")).contains("内容变化"));
    }

    @Test
    void statusesListDoesNotRecomputeBasisPerProduct() {
        when(versions.selectLatestPublishedBatch(List.of(1L))).thenReturn(List.of(version()));
        when(versions.countPublishedByProductIds(List.of(1L)))
                .thenReturn(List.of(Map.of("productId", 1L, "versionCount", 1L)));
        when(specs.readBatch(List.of(1L))).thenReturn(List.of(Map.of("productId", 1L, "workSpecJson", "{}")));
        when(specs.readBatchDraftProductIds(List.of(1L))).thenReturn(List.of());

        List<Map<String, Object>> rows = service.statuses(List.of(1L));

        assertEquals(false, rows.get(0).get("hasUnpublishedChanges"));
        assertEquals(1L, ((Number) rows.get(0).get("versionCount")).longValue());
        assertFalse(rows.get(0).containsKey("basisChanged"));
        verify(versions, never()).selectLatestPublished(anyLong());
        verify(items, never()).selectByVersionId(any());
        verify(products, never()).selectBatchIds(any());
    }
}
