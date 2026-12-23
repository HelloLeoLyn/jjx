package com.jjx.product.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.utils.Sha256Utils;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.domain.entity.ProductWorkSpecItem;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.EngineeringRoutingItemMapper;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductWorkSpecItemMapper;
import com.jjx.product.mapper.ProductWorkSpecMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.system.mapper.SysAttachmentMapper;
import com.jjx.system.mapper.SysAttachmentRefMapper;
import com.jjx.system.service.ProductCustomerDocumentService;
import com.jjx.system.utils.SecurityUtils;
import com.jjx.sales.confirmation.SignedConfirmationPublishGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 定版两步审核（任务码 dev-20261205-014）：
 * 提交生成 PENDING 并冻结快照、审核通过才 PUBLISHED、驳回置 REJECTED 并恢复草稿可编辑；
 * 无现行 BOM/工艺路线时提交被硬拦。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProductWorkSpecVersionReviewTest {

    @Mock ProductWorkSpecMapper workSpecMapper;
    @Mock ProductMapper productMapper;
    @Mock SysAttachmentMapper attachmentMapper;
    @Mock ProductWorkSpecVersionMapper versionMapper;
    @Mock ProductWorkSpecItemMapper itemMapper;
    @Mock WorkSpecDocsetSnapshotService docsetSnapshotService;
    @Mock SysAttachmentRefMapper attachmentRefMapper;
    @Mock ProductWorkSpecService draftService;
    @Mock com.jjx.engineering.image.EngineeringImageService images;
    @Mock SignedConfirmationPublishGuard confirmationPublishGuard;
    @Mock ProductCustomerDocumentService customerDocuments;

    ProductWorkSpecVersionService service;
    MockedStatic<SecurityUtils> actor;
    ObjectMapper json = new ObjectMapper();

    @AfterEach void closeActor() { actor.close(); }

    @BeforeEach
    void setUp() {
        actor = mockStatic(SecurityUtils.class);
        actor.when(SecurityUtils::getUserId).thenReturn(7L);
        actor.when(SecurityUtils::getRealName).thenReturn("审核员甲");
        actor.when(() -> SecurityUtils.hasRole(anyString()))
                .thenAnswer(inv -> "engineering:review".equals(inv.getArgument(0)));
        service = new ProductWorkSpecVersionService(workSpecMapper, productMapper, attachmentMapper,
                versionMapper, itemMapper, docsetSnapshotService, attachmentRefMapper, json,
                mock(EngineeringRoutingItemMapper.class));
        ReflectionTestUtils.setField(service, "draftService", draftService);
        when(images.atlasChecks(anyLong())).thenReturn(List.of(atlasCheck("warning", "爆炸图")));
        ReflectionTestUtils.setField(service, "engineeringImages", images);
        ReflectionTestUtils.setField(service, "confirmationPublishGuard", confirmationPublishGuard);
    }

    private Product product(boolean withRoute) {
        Product product = new Product();
        product.setProductId(3L);
        product.setProductCode("YL1025PWOO");
        product.setProductName("面膜异形提手");
        product.setCurrentBomId(1L);
        product.setCurrentBomVersion("V1.0");
        if (withRoute) {
            product.setCurrentRouteId(2L);
            product.setCurrentRoutingVersion("V1.0");
        }
        return product;
    }

    private void stubSnapshot() {
        when(docsetSnapshotService.build(any(), anyString(), any(), any(), any())).thenReturn(
                new WorkSpecDocsetSnapshotService.DocsetSnapshot("{\"schemaVersion\":1}", "manifest-hash",
                        List.of(), List.of(), 0, 0));
    }

    private String draftRaw(boolean withPending) {
        String base = "{\"preparedById\":7,\"preparedByName\":\"工程甲\",\"draftManaged\":true,"
                + "\"issueUnit\":\"工程部\",\"issueDate\":\"2026-12-05\"";
        return withPending
                ? base + ",\"pendingVersionId\":11,\"pendingVersionNo\":\"V1.0\",\"pendingRevision\":\"rev-1\"}"
                : base + "}";
    }

    private void stubSubmitBase(boolean withRoute) {
        when(workSpecMapper.lock(3L)).thenReturn(new HashMap<>(Map.of("product_id", 3L)));
        when(productMapper.selectById(3L)).thenReturn(product(withRoute));
        when(attachmentMapper.selectList(any())).thenReturn(List.of());
        when(versionMapper.selectCount(any())).thenReturn(0L);
        stubSnapshot();
    }

    @Test
    void submitCreatesPendingVersionAndFreezesDraft() {
        stubSubmitBase(true);
        String raw = draftRaw(false);
        when(workSpecMapper.read(3L)).thenReturn(raw);

        ProductWorkSpecVersion version = service.submit(3L, "冲型压力 80→85", Sha256Utils.ofText(raw));

        assertEquals("PENDING", version.getStatus());
        assertNull(version.getPublishedAt());
        assertEquals("审核员甲", version.getPublishedBy());
        ArgumentCaptor<String> written = ArgumentCaptor.forClass(String.class);
        verify(workSpecMapper).write(eq(3L), written.capture());
        assertTrue(written.getValue().contains("\"pendingVersionId\""));
        assertFalse(written.getValue().contains("finalizedVersionId"));
        verify(itemMapper, atLeastOnce()).insert(any(ProductWorkSpecItem.class));
    }

    @Test
    void submitRejectedWhenProductHasNoCurrentRoute() {
        stubSubmitBase(false);
        String raw = draftRaw(false);
        when(workSpecMapper.read(3L)).thenReturn(raw);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(3L, "冲型压力 80→85", Sha256Utils.ofText(raw)));
        assertTrue(error.getMessage().contains("工艺路线"));
        verify(versionMapper, never()).insert(any(ProductWorkSpecVersion.class));
    }

    @Test
    void submitRejectsMissingRequiredImageAndOptionalImagesOnlyWarn() {
        stubSubmitBase(true);
        String raw = draftRaw(false);
        when(workSpecMapper.read(3L)).thenReturn(raw);
        when(images.atlasChecks(anyLong())).thenReturn(List.of(
                atlasCheck("blocker", "正视图"), atlasCheck("warning", "爆炸图")));

        Map<String, Object> check = service.precheck(3L);
        assertTrue(((List<?>) check.get("blockers")).toString().contains("正视图"));
        assertEquals(1, ((List<?>) check.get("warnings")).size());
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(3L, "补工程图片", Sha256Utils.ofText(raw)));
        assertTrue(error.getMessage().contains("正视图"));
        verify(versionMapper, never()).insert(any(ProductWorkSpecVersion.class));
    }

    @Test
    void approvePublishesPendingVersionAndFinalizesDraft() {
        ProductWorkSpecVersion pending = new ProductWorkSpecVersion();
        pending.setId(11L);
        pending.setProductId(3L);
        pending.setVersionNo("V1.0");
        pending.setStatus("PENDING");
        when(versionMapper.selectById(11L)).thenReturn(pending);
        when(workSpecMapper.lock(3L)).thenReturn(new HashMap<>(Map.of("product_id", 3L)));
        String raw = draftRaw(true);
        when(workSpecMapper.read(3L)).thenReturn(raw);
        ProductWorkSpecItem item = new ProductWorkSpecItem();
        item.setResourceType("SPEC_JSON");
        item.setSnapshotJson("{\"preparedById\":7,\"preparedByName\":\"工程甲\"}");
        when(itemMapper.selectByVersionId(11L)).thenReturn(List.of(item));

        ProductWorkSpecVersion approved = service.approve(11L);

        assertEquals("PUBLISHED", approved.getStatus());
        assertEquals("审核员甲", approved.getReviewedBy());
        assertNotNull(approved.getPublishedAt());
        verify(confirmationPublishGuard).requireMatchesSignedImages(approved);
        ArgumentCaptor<String> written = ArgumentCaptor.forClass(String.class);
        verify(workSpecMapper).write(eq(3L), written.capture());
        assertTrue(written.getValue().contains("\"finalizedVersionId\":11"));
        assertFalse(written.getValue().contains("pendingVersionId"));
    }

    @Test
    void rejectRestoresDraftAndKeepsReason() {
        ProductWorkSpecVersion pending = new ProductWorkSpecVersion();
        pending.setId(11L);
        pending.setProductId(3L);
        pending.setVersionNo("V1.0");
        pending.setStatus("PENDING");
        when(versionMapper.selectById(11L)).thenReturn(pending);
        when(workSpecMapper.lock(3L)).thenReturn(new HashMap<>(Map.of("product_id", 3L)));
        when(workSpecMapper.read(3L)).thenReturn(draftRaw(true));

        ProductWorkSpecVersion rejected = service.reject(11L, "BOM 尚未设为现行");

        assertEquals("REJECTED", rejected.getStatus());
        assertEquals("BOM 尚未设为现行", rejected.getRejectReason());
        ArgumentCaptor<String> written = ArgumentCaptor.forClass(String.class);
        verify(workSpecMapper).write(eq(3L), written.capture());
        assertTrue(written.getValue().contains("BOM 尚未设为现行"));
        assertFalse(written.getValue().contains("pendingVersionId"));
    }

    @Test
    void approveRequiresReviewerRole() {
        actor.when(() -> SecurityUtils.hasRole(anyString())).thenReturn(false);
        BusinessException error = assertThrows(BusinessException.class, () -> service.approve(11L));
        assertTrue(error.getMessage().contains("审核人"));
    }

    /** dev-20261210-026：版本视图圆点只按快照判定，不读草稿、不套负责人/待审核检查。 */
    @Test
    void versionReadinessUsesSnapshotAndSkipsDraftOwnerChecks() {
        String snapshot = "{\"schemaVersion\":2,"
                + "\"spec\":{\"structureFileId\":12,\"projectMaterials\":[{\"materials\":[{\"materialId\":1}]}],"
                + "\"issueUnit\":\"工程部\",\"issueDate\":\"2026-12-09\"},"
                + "\"bom\":{\"items\":[{\"itemId\":1}]},\"routing\":{\"items\":[{\"processCategory\":\"PANEL\"}]},"
                + "\"files\":["
                + "{\"section\":\"customer\",\"documentType\":\"CUSTOMER_SOURCE_IMAGE\",\"mime\":\"image/png\",\"printSelected\":true},"
                + "{\"section\":\"atlas\",\"documentType\":\"ENG_STR\",\"mime\":\"image/png\"}]}";
        when(workSpecMapper.versionSnapshot(99L)).thenReturn(snapshot);
        when(images.missingRequiredForSnapshot(anyList(), anySet(), eq(false), eq(false))).thenReturn(List.of());

        Map<String, Object> result = service.versionReadiness(99L);

        assertEquals(List.of(), result.get("blockers"));
        assertEquals(0, ((com.fasterxml.jackson.databind.node.ArrayNode) result.get("checks")).size());
        verify(workSpecMapper, never()).read(anyLong());
    }

    /** dev-20261210-026：快照内容缺项时按页签标红，客户/规范/图集各自落位。 */
    @Test
    void versionReadinessFlagsSnapshotContentAndKeepsTabMapping() {
        String snapshot = "{\"schemaVersion\":2,"
                + "\"spec\":{\"issueUnit\":\"\",\"issueDate\":\"\"},"
                + "\"bom\":{\"items\":[]},\"routing\":{\"items\":[]},"
                + "\"files\":[{\"section\":\"customer\",\"documentType\":\"CUSTOMER_SOURCE_IMAGE\","
                + "\"mime\":\"image/png\",\"printSelected\":false}]}";
        when(workSpecMapper.versionSnapshot(100L)).thenReturn(snapshot);
        when(images.missingRequiredForSnapshot(anyList(), anySet(), eq(false), eq(false)))
                .thenReturn(List.of("正视图·面板"));

        Map<String, Object> result = service.versionReadiness(100L);

        String blockers = String.valueOf(result.get("blockers"));
        assertTrue(blockers.contains("客供资料未勾选定版打印"));
        assertTrue(blockers.contains("缺结构图"));
        assertTrue(blockers.contains("该版本没有 BOM"));
        assertTrue(blockers.contains("作业流程为空"));
        assertTrue(blockers.contains("正视图·面板"));
        var checks = (com.fasterxml.jackson.databind.node.ArrayNode) result.get("checks");
        List<String> tabs = new java.util.ArrayList<>();
        checks.forEach(node -> tabs.add(node.path("tab").asText("")));
        assertTrue(tabs.contains("customer"));
        assertTrue(tabs.contains("spec"));
        assertTrue(tabs.contains("atlas"));
        assertFalse(tabs.contains("owner"));
    }

    /** dev-20261211-016：不再单独校验“客供资料图”，客户资料页签只按资料+勾选判定。 */
    @Test
    void precheckDoesNotRequireCustomerSourceImage() {
        stubSubmitBase(true);
        when(workSpecMapper.read(3L)).thenReturn(draftRaw(false));
        when(images.atlasChecks(anyLong())).thenReturn(List.of());

        Map<String, Object> check = service.precheck(3L);
        var checks = (com.fasterxml.jackson.databind.node.ArrayNode) check.get("checks");
        for (var node : checks) {
            assertFalse("customer.image".equals(node.path("key").asText()));
            assertFalse(node.path("message").asText().contains("客供资料图"));
        }
        assertFalse(String.valueOf(check.get("blockers")).contains("客供资料图"));
    }

    /** dev-20261211-020：有现行 BOM 即视为有料，项目材料为空不再阻断。 */
    @Test
    void precheckDoesNotBlockOnEmptyProjectMaterialsWhenCurrentBomExists() {
        stubSubmitBase(true);
        when(workSpecMapper.read(3L)).thenReturn(draftRaw(false));

        Map<String, Object> check = service.precheck(3L);

        assertFalse(String.valueOf(check.get("blockers")).contains("项目材料未建立"));
        var checks = (com.fasterxml.jackson.databind.node.ArrayNode) check.get("checks");
        for (var node : checks) assertFalse("spec.materials".equals(node.path("key").asText()));
        verify(draftService, never()).requireProjectMaterialsAcknowledged(anyLong(), any(), anyString());
    }

    /** dev-20261211-020：没有现行 BOM 时仍报 spec.bom 阻断。 */
    @Test
    void precheckStillBlocksWhenProductHasNoCurrentBom() {
        Product noBom = product(true);
        noBom.setCurrentBomId(null);
        when(productMapper.selectById(3L)).thenReturn(noBom);
        when(workSpecMapper.read(3L)).thenReturn(draftRaw(false));

        Map<String, Object> check = service.precheck(3L);

        assertTrue(String.valueOf(check.get("blockers")).contains("该产品没有现行 BOM"));
    }

    /** dev-20261211-020：刀模设计组缺图在预检里是 warning（黄色），不进 blockers。 */
    @Test
    void precheckShowsDieDesignGroupAsWarning() {
        stubSubmitBase(true);
        when(workSpecMapper.read(3L)).thenReturn(draftRaw(false));
        when(images.atlasChecks(anyLong())).thenReturn(List.of(atlasCheck("warning", "刀模设计组内图片至少一张")));

        Map<String, Object> check = service.precheck(3L);

        var checks = (com.fasterxml.jackson.databind.node.ArrayNode) check.get("checks");
        boolean seen = false;
        for (var node : checks) {
            if (node.path("message").asText().contains("刀模设计组内图片至少一张")) {
                seen = true;
                assertEquals("warning", node.path("severity").asText());
            }
        }
        assertTrue(seen);
        assertFalse(String.valueOf(check.get("blockers")).contains("刀模设计组"));
    }

    /** 项目材料缺少刀模关联时只给出可继续提交的 warning，不进入 blockers。 */
    @Test
    void precheckWarnsUnlinkedProjectMaterialDieRowsWithoutBlocking() {
        stubSubmitBase(true);
        String raw = "{\"preparedById\":7,\"preparedByName\":\"工程甲\",\"draftManaged\":true,"
                + "\"issueUnit\":\"工程部\",\"issueDate\":\"2026-12-05\","
                + "\"projectMaterials\":[{\"groupKey\":\"1|面板|1\",\"materials\":["
                + "{\"materialCode\":\"M1\",\"materialName\":\"面材\",\"quantity\":1,\"layer\":\"\",\"processName\":\"面板\"},"
                + "{\"materialCode\":\"M2\",\"materialName\":\"胶\",\"quantity\":1,\"layer\":\"\",\"processName\":\"面板\"}]}],"
                + "\"dieRowRefs\":{\"M1||面板\":{\"dieId\":4,\"dieNo\":\"DM-004\"}}}";
        when(workSpecMapper.read(3L)).thenReturn(raw);
        when(draftService.missingDieRows(eq(3L), any())).thenReturn(1);

        Map<String, Object> check = service.precheck(3L);

        var checks = (com.fasterxml.jackson.databind.node.ArrayNode) check.get("checks");
        boolean seen = false;
        for (var node : checks) {
            if ("spec.materialDie".equals(node.path("key").asText())) {
                seen = true;
                assertEquals("warning", node.path("severity").asText());
                assertEquals("spec", node.path("tab").asText());
                assertTrue(node.path("message").asText().contains("1 行未关联刀模"));
                assertTrue(node.path("message").asText().contains("可继续提交定版"));
            }
        }
        assertTrue(seen);
        assertFalse(String.valueOf(check.get("blockers")).contains("未关联刀模"));
    }

    /** dev-20261211-031：两版比较给出依据对照；仅派生 params 不同不算正文差异。 */
    @Test
    void compareShowsBasisRowsAndIgnoresDerivedMaterialParams() {
        ProductWorkSpecVersion a = new ProductWorkSpecVersion();
        a.setId(1L); a.setProductId(3L); a.setVersionNo("V1.0"); a.setStatus("PUBLISHED");
        ProductWorkSpecVersion b = new ProductWorkSpecVersion();
        b.setId(2L); b.setProductId(3L); b.setVersionNo("V2.0"); b.setStatus("DRAFT");
        when(versionMapper.selectById(1L)).thenReturn(a);
        when(versionMapper.selectById(2L)).thenReturn(b);
        when(productMapper.selectById(3L)).thenReturn(product(true));
        String materialsA = "{\"projectMaterials\":[{\"groupKey\":\"1\",\"materials\":[{\"materialId\":1975,"
                + "\"specification\":\"450*225mm\",\"moduleQty\":6,\"unit\":\"PCS\",\"baseQty\":1,\"params\":\"\"}]}]}";
        String materialsB = "{\"projectMaterials\":[{\"groupKey\":\"1\",\"materials\":[{\"materialId\":1975,"
                + "\"specification\":\"450*225mm\",\"moduleQty\":6,\"unit\":\"PCS\",\"baseQty\":1,\"params\":\"450*225mm=6PCS\"}]}]}";
        when(itemMapper.selectByVersionId(1L)).thenReturn(List.of(
                item("SPEC_JSON", materialsA), item("BOM", "{\"bomId\":3,\"bomVersion\":\"V1.0\"}"),
                item("ROUTING", "{\"routingId\":2,\"routingVersion\":\"V1.1\"}")));
        when(itemMapper.selectByVersionId(2L)).thenReturn(List.of(
                item("SPEC_JSON", materialsB), item("BOM", "{\"bomId\":4,\"bomVersion\":\"V2.0\"}"),
                item("ROUTING", "{\"routingId\":2,\"routingVersion\":\"V1.1\"}")));
        when(draftService.projectMaterialParams(any())).thenReturn("450*225mm=6PCS");

        Map<String, Object> result = service.compare(1L, 2L);

        assertEquals(List.of(), result.get("fields"), "派生 params 不应算正文差异");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> basis = (List<Map<String, Object>>) result.get("basis");
        assertEquals(4, basis.size());
        assertTrue((Boolean) basis.get(0).get("changed"), "BOM 两版不同");
        assertFalse((Boolean) basis.get(1).get("changed"), "工艺路线两版相同");
    }

    @Test
    void precheckAndSubmitBlockMissingCurrentCustomerDocs() {
        stubSubmitBase(true);
        String raw = draftRaw(false);
        when(workSpecMapper.read(3L)).thenReturn(raw);
        ReflectionTestUtils.setField(service, "customerDocuments", customerDocuments);
        when(customerDocuments.list(3L)).thenReturn(List.of());

        Map<String, Object> check = service.precheck(3L);

        assertTrue(String.valueOf(check.get("blockers")).contains("缺少客供资料"));
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(3L, "补客户图片", Sha256Utils.ofText(raw)));
        assertTrue(error.getMessage().contains("缺少客供资料"));
        verify(versionMapper, never()).insert(any(ProductWorkSpecVersion.class));
    }

    @Test
    void precheckAndSubmitBlockUnselectedCustomerPrint() {
        stubSubmitBase(true);
        String raw = draftRaw(false);
        when(workSpecMapper.read(3L)).thenReturn(raw);
        ReflectionTestUtils.setField(service, "customerDocuments", customerDocuments);
        when(customerDocuments.list(3L)).thenReturn(List.of(Map.of("id", 55L)));

        Map<String, Object> check = service.precheck(3L);

        assertTrue(String.valueOf(check.get("blockers")).contains("客供资料未勾选定版打印"));
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.submit(3L, "客户资料未选打印", Sha256Utils.ofText(raw)));
        assertTrue(error.getMessage().contains("客供资料未勾选定版打印"));
        verify(versionMapper, never()).insert(any(ProductWorkSpecVersion.class));
    }

    @Test
    void precheckShowsUnsignedOrderBlockerWithOrderNumber() {
        stubSubmitBase(true);
        when(workSpecMapper.read(3L)).thenReturn(draftRaw(false));
        when(confirmationPublishGuard.unsignedOrderBlockers(3L)).thenReturn(List.of(
                "订单SO261218002客户尚未回签，请先完成客户回签后再定版发布作业规范版本"));

        Map<String, Object> check = service.precheck(3L);

        assertTrue(String.valueOf(check.get("blockers")).contains("SO261218002"));
        var checks = (com.fasterxml.jackson.databind.node.ArrayNode) check.get("checks");
        boolean seen = false;
        for (var node : checks) {
            if ("customer.receipt".equals(node.path("key").asText())) {
                seen = true;
                assertEquals("blocker", node.path("severity").asText());
                assertTrue(node.path("message").asText().contains("SO261218002"));
            }
        }
        assertTrue(seen);
    }

    @Test
    void approveBlocksWhenCurrentCustomerDocsMissing() {
        ProductWorkSpecVersion pending = new ProductWorkSpecVersion();
        pending.setId(11L);
        pending.setProductId(3L);
        pending.setVersionNo("V1.0");
        pending.setStatus("PENDING");
        when(versionMapper.selectById(11L)).thenReturn(pending);
        when(workSpecMapper.lock(3L)).thenReturn(new HashMap<>(Map.of("product_id", 3L)));
        String raw = draftRaw(true);
        when(workSpecMapper.read(3L)).thenReturn(raw);
        ProductWorkSpecItem item = new ProductWorkSpecItem();
        item.setResourceType("SPEC_JSON");
        item.setSnapshotJson("{\"preparedById\":7,\"preparedByName\":\"工程甲\"}");
        when(itemMapper.selectByVersionId(11L)).thenReturn(List.of(item));
        ReflectionTestUtils.setField(service, "customerDocuments", customerDocuments);
        when(customerDocuments.list(3L)).thenReturn(List.of());

        BusinessException error = assertThrows(BusinessException.class, () -> service.approve(11L));

        assertTrue(error.getMessage().contains("缺少客供资料"));
        verify(workSpecMapper, never()).write(eq(3L), anyString());
        verify(versionMapper, never()).updateById(any(ProductWorkSpecVersion.class));
    }

    private Map<String, Object> atlasCheck(String severity, String message) {
        Map<String, Object> check = new java.util.LinkedHashMap<>();
        check.put("key", "blocker".equals(severity) ? "atlas.required" : "atlas.optional");
        check.put("severity", severity);
        check.put("message", message);
        return check;
    }

    private ProductWorkSpecItem item(String type, String json) {
        ProductWorkSpecItem item = new ProductWorkSpecItem();
        item.setResourceType(type);
        item.setSnapshotJson(json);
        return item;
    }
}
