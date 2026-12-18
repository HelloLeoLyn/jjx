package com.jjx.product.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.domain.entity.ProductWorkSpecItem;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductWorkSpecItemMapper;
import com.jjx.product.mapper.ProductWorkSpecMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.system.mapper.SysAttachmentMapper;
import com.jjx.sales.confirmation.SignedConfirmationPublishGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.mockito.MockedStatic;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 发布链的原子性与条目组成（dev-20261013-010）：
 * 完整快照随发布写入；快照构建失败时不留任何可见半版本。
 */
@ExtendWith(MockitoExtension.class)
class ProductWorkSpecVersionPublishTest {

    @Mock ProductWorkSpecMapper workSpecMapper;
    @Mock ProductMapper productMapper;
    @Mock SysAttachmentMapper attachmentMapper;
    @Mock ProductWorkSpecVersionMapper versionMapper;
    @Mock ProductWorkSpecItemMapper itemMapper;
    @Mock WorkSpecDocsetSnapshotService docsetSnapshotService;
    @Mock com.jjx.system.mapper.SysAttachmentRefMapper attachmentRefMapper;

    ProductWorkSpecVersionService service;
    MockedStatic<SecurityUtils> actor;
    @AfterEach void closeActor() { actor.close(); }

    @BeforeEach
    void setUp() {
        actor = mockStatic(SecurityUtils.class);
        actor.when(SecurityUtils::getUserId).thenReturn(7L);
        service = new ProductWorkSpecVersionService(workSpecMapper, productMapper, attachmentMapper,
                versionMapper, itemMapper, docsetSnapshotService, attachmentRefMapper, new ObjectMapper(),
                mock(com.jjx.product.mapper.EngineeringRoutingItemMapper.class));
    }

    private Product product() {
        Product product = new Product();
        product.setProductId(3L);
        product.setProductCode("YL1025PWOO");
        product.setProductName("面膜异形提手");
        product.setCurrentBomId(1L);
        product.setCurrentBomVersion("V1.0");
        return product;
    }

    private void stubBase() {
        Map<String, Object> lock = new HashMap<>();
        lock.put("product_id", 3L);
        when(workSpecMapper.lock(3L)).thenReturn(lock);
        when(productMapper.selectById(3L)).thenReturn(product());
        when(workSpecMapper.read(3L)).thenReturn("{\"preparedById\":7,\"preparedByName\":\"工程甲\"}");
        when(versionMapper.selectCount(any())).thenReturn(0L);
        when(attachmentMapper.selectList(any())).thenReturn(List.of());
    }

    @Test
    void publishPersistsFullSnapshotAndRetentionRows() {
        stubBase();
        var snapshot = new WorkSpecDocsetSnapshotService.DocsetSnapshot(
                "{\"schemaVersion\":1}", "manifest-hash",
                List.of(new WorkSpecDocsetSnapshotService.SnapshotFile(40L, "atlas", "结构图", "ENG_STR",
                        "a.jpg", null, null, null, "PRINT", "image/jpeg", 1L, "abc", "product-library", null, 0)),
                List.of(), 0, 0);
        when(docsetSnapshotService.build(any(), anyString(), any(), any(), any())).thenReturn(snapshot);

        ProductWorkSpecVersion version = service.publish(3L, "新增印刷工艺");

        assertEquals("V1.0", version.getVersionNo());
        verify(versionMapper, times(1)).insert(any(ProductWorkSpecVersion.class));

        ArgumentCaptor<ProductWorkSpecItem> captor = ArgumentCaptor.forClass(ProductWorkSpecItem.class);
        verify(itemMapper, times(4)).insert(captor.capture());
        List<String> types = captor.getAllValues().stream().map(ProductWorkSpecItem::getResourceType).toList();
        assertTrue(types.contains("SPEC_JSON"));
        assertTrue(types.contains("BOM"));
        assertTrue(types.contains("DOCSET_FILE"));
        assertTrue(types.contains("DOCSET_JSON"));
        // 快照与文件保留条目都绑定到同一版本
        ProductWorkSpecItem docset = captor.getAllValues().stream()
                .filter(i -> "DOCSET_JSON".equals(i.getResourceType())).findFirst().orElseThrow();
        assertEquals("manifest-hash", docset.getContentHash());
        assertTrue(docset.getSnapshotJson().contains("schemaVersion"));
        ProductWorkSpecItem retention = captor.getAllValues().stream()
                .filter(i -> "DOCSET_FILE".equals(i.getResourceType())).findFirst().orElseThrow();
        assertEquals(40L, retention.getSourceId());
    }

    @Test
    void newPublicationStripsTanksFromBothSnapshotsAndRehashesWithoutChangingSource() throws Exception {
        stubBase();
        String original = "{\"preparedById\":7,\"inkBatches\":[{\"batchId\":9,\"tankNo\":\"OLD\"}],\"printRemarks\":{\"PANEL\":\"色号C1\"}}";
        when(workSpecMapper.read(3L)).thenReturn(original);
        String full = "{\"schemaVersion\":2,\"spec\":" + original + ",\"printingItems\":[{\"requirements\":{\"styles\":[{\"inkColor\":\"C1\"}]}}],\"manifestHash\":\"old-hash\"}";
        when(docsetSnapshotService.build(any(), anyString(), any(), any(), any())).thenReturn(
                new WorkSpecDocsetSnapshotService.DocsetSnapshot(full,"old-hash",List.of(),List.of(),0,1));
        service.publish(3L,"只定版色号");
        var captor=ArgumentCaptor.forClass(ProductWorkSpecItem.class);
        verify(itemMapper,times(3)).insert(captor.capture());
        var json=new ObjectMapper();
        var spec=captor.getAllValues().stream().filter(i->"SPEC_JSON".equals(i.getResourceType())).findFirst().orElseThrow();
        assertFalse(json.readTree(spec.getSnapshotJson()).has("inkBatches"));
        assertEquals(com.jjx.common.utils.Sha256Utils.ofText(spec.getSnapshotJson()),spec.getContentHash());
        var doc=captor.getAllValues().stream().filter(i->"DOCSET_JSON".equals(i.getResourceType())).findFirst().orElseThrow();
        var body=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(doc.getSnapshotJson());
        assertFalse(body.path("spec").has("inkBatches"));
        assertEquals("C1",body.path("printingItems").get(0).path("requirements").path("styles").get(0).path("inkColor").asText());
        String hash=body.remove("manifestHash").asText();
        assertEquals(com.jjx.common.utils.Sha256Utils.ofText(json.writeValueAsString(body)),hash);
        assertEquals(hash,doc.getContentHash());
        assertTrue(json.readTree(original).has("inkBatches"));
        verify(workSpecMapper,never()).write(any(),anyString());
    }

    @Test
    void publishChecksSignedConfirmationImageGuard() {
        stubBase();
        var snapshot = new WorkSpecDocsetSnapshotService.DocsetSnapshot(
                "{\"schemaVersion\":1}", "manifest-hash", List.of(), List.of(), 0, 0);
        when(docsetSnapshotService.build(any(), anyString(), any(), any(), any())).thenReturn(snapshot);
        var guard = mock(SignedConfirmationPublishGuard.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "confirmationPublishGuard", guard);

        service.publish(3L, "确认图发布");

        verify(guard).requireMatchesSignedImages(any(ProductWorkSpecVersion.class));
    }

    @Test
    void publishFailsAtomicallyWhenSnapshotBuildFails() {
        stubBase();
        when(docsetSnapshotService.build(any(), anyString(), any(), any(), any()))
                .thenThrow(new BusinessException("发布失败：附件文件缺失（id=40）"));

        assertThrows(BusinessException.class, () -> service.publish(3L, null));
        verify(versionMapper, never()).insert(any(ProductWorkSpecVersion.class));
        verify(itemMapper, never()).insert(any(ProductWorkSpecItem.class));
    }

    @Test
    void publishBlocksWhenCurrentCustomerDocsMissing() {
        when(workSpecMapper.lock(3L)).thenReturn(new HashMap<>(Map.of("product_id", 3L)));
        when(productMapper.selectById(3L)).thenReturn(product());
        when(workSpecMapper.read(3L)).thenReturn("{\"preparedById\":7,\"preparedByName\":\"工程甲\"}");
        var customerDocuments = mock(com.jjx.system.service.ProductCustomerDocumentService.class);
        when(customerDocuments.list(3L)).thenReturn(List.of());
        org.springframework.test.util.ReflectionTestUtils.setField(service, "customerDocuments", customerDocuments);

        BusinessException error = assertThrows(BusinessException.class, () -> service.publish(3L, "缺客户图片"));

        assertTrue(error.getMessage().contains("缺少客供资料"));
        verify(versionMapper, never()).insert(any(ProductWorkSpecVersion.class));
    }

    @Test
    void publishBlocksWhenCustomerPrintNotSelected() {
        when(workSpecMapper.lock(3L)).thenReturn(new HashMap<>(Map.of("product_id", 3L)));
        when(productMapper.selectById(3L)).thenReturn(product());
        when(workSpecMapper.read(3L)).thenReturn(
                "{\"preparedById\":7,\"preparedByName\":\"工程甲\",\"customerPrintAttachmentIds\":[]}");
        var customerDocuments = mock(com.jjx.system.service.ProductCustomerDocumentService.class);
        when(customerDocuments.list(3L)).thenReturn(List.of(Map.of("id", 55L)));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "customerDocuments", customerDocuments);

        BusinessException error = assertThrows(BusinessException.class, () -> service.publish(3L, "客户资料未选打印"));

        assertTrue(error.getMessage().contains("客供资料未勾选定版打印"));
        verify(versionMapper, never()).insert(any(ProductWorkSpecVersion.class));
    }

    @Test
    void publishAllowsSelectedCustomerPrint() {
        stubBase();
        when(workSpecMapper.read(3L)).thenReturn(
                "{\"preparedById\":7,\"preparedByName\":\"工程甲\",\"customerPrintAttachmentIds\":[55]}");
        var customerDocuments = mock(com.jjx.system.service.ProductCustomerDocumentService.class);
        when(customerDocuments.list(3L)).thenReturn(List.of(Map.of("id", 55L)));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "customerDocuments", customerDocuments);
        var snapshot = new WorkSpecDocsetSnapshotService.DocsetSnapshot(
                "{\"schemaVersion\":1}", "manifest-hash", List.of(), List.of(), 0, 0);
        when(docsetSnapshotService.build(any(), anyString(), any(), any(), any())).thenReturn(snapshot);

        ProductWorkSpecVersion version = service.publish(3L, "客户资料已纳入");

        assertNotNull(version);
        verify(versionMapper).insert(any(ProductWorkSpecVersion.class));
    }

    @Test
    void customerExclusionDependsOnWhetherVersionHasFullSnapshot() {
        ProductWorkSpecVersion version = new ProductWorkSpecVersion();
        version.setId(2L);
        version.setProductId(3L);
        when(versionMapper.selectById(2L)).thenReturn(version);
        when(itemMapper.selectByVersionId(2L)).thenReturn(List.of());
        assertTrue(((List<?>) service.diff(2L).get("notIncluded")).contains("客供资料"));

        ProductWorkSpecItem full = new ProductWorkSpecItem();
        full.setResourceType("DOCSET_JSON");
        when(itemMapper.selectByVersionId(2L)).thenReturn(List.of(full));
        List<?> excluded = (List<?>) service.diff(2L).get("notIncluded");
        assertFalse(excluded.contains("客供资料"));
        assertTrue(excluded.contains("领料单"));
    }

    @Test
    void listStatusIncludesPreparedOwnerAndFinalizedDraft() {
        when(versionMapper.selectLatestPublishedBatch(List.of(1L))).thenReturn(List.of());
        when(versionMapper.countPublishedByProductIds(List.of(1L))).thenReturn(List.of());
        when(workSpecMapper.readBatch(List.of(1L))).thenReturn(List.of(Map.of("productId", 1L,
                "workSpecJson", "{\"preparedById\":7,\"preparedByName\":\"工程甲\",\"finalizedVersionId\":12}")));
        when(workSpecMapper.readBatchDraftProductIds(List.of(1L))).thenReturn(List.of());

        Map<String, Object> row = service.statuses(List.of(1L)).get(0);

        assertEquals(7L, ((Number) row.get("preparedById")).longValue());
        assertEquals("工程甲", row.get("preparedByName"));
        assertEquals(12L, ((Number) row.get("finalizedVersionId")).longValue());
        assertNull(row.get("latestVersionNo"));
    }
}
