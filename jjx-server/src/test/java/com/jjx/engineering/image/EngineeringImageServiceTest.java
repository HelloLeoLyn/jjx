package com.jjx.engineering.image;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.product.mapper.ProductWorkSpecMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EngineeringImageServiceTest {
    private static Map<String, Object> rule(String code, String label, Integer group, String level,
                                            String module, String category) {
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("itemKey", code);
        rule.put("label", label);
        rule.put("hidden", 0);
        rule.put("categoryName", category);
        rule.put("subTypeName", category == null ? null : label);
        rule.put("groupNo", group);
        rule.put("requiredLevel", level);
        rule.put("allowMulti", 0);
        rule.put("dupPolicy", "NONE");
        rule.put("defaultPrint", 1);
        rule.put("printModule", module);
        rule.put("printPosition", 1);
        rule.put("legacy", 0);
        return rule;
    }

    @Test
    void imageCompletenessUsesWholeProductAndDoesNotCountNonImages() {
        EngineeringImageQuery query = mock(EngineeringImageQuery.class);
        when(query.product(7L)).thenReturn(Map.of("productId", 7L, "productCode", "P7", "machineModel", "M1"));
        when(query.documentTypes()).thenReturn(List.of(
                rule("ENG_EXP", "爆炸图", 1, "REQUIRED", "ATLAS", null),
                rule("ENG_STR", "结构图", 8, "REQUIRED", "WORK_SPEC", null),
                rule("CUSTOMER_SOURCE_IMAGE", "客供资料图", 9, "REQUIRED", "CUSTOMER", null),
                rule("FRONT_VIEW_PANEL", "正视图·面板", 11, "GROUP_ANY", "ATLAS", "面板"),
                rule("REVERSE_VIEW_PANEL", "反视图·面板", 11, "GROUP_ANY", "ATLAS", "面板")));
        when(query.routeCategories(7L)).thenReturn(List.of("PANEL"));
        when(query.refs(7L)).thenReturn(List.of(
                Map.of("attachmentId", 1L, "documentType", "ENG_STR",
                        "refSource", "work_spec", "fileName", "结构图.png", "fileType", "image/png"),
                Map.of("attachmentId", 2L, "documentType", "FRONT_VIEW",
                        "refSource", "work_spec", "fileName", "正视图.pdf", "fileType", "application/pdf")));
        when(query.styles(7L)).thenReturn(List.of());
        when(query.dies(7L, "M1")).thenReturn(List.of());
        EngineeringImageService service = new EngineeringImageService(query, mock(ProductWorkSpecMapper.class), new ObjectMapper());

        Map<String, Object> filtered = service.list(7L, "ENG_DIE", null, null, 1, 20);
        assertEquals(0, filtered.get("total"));
        // 结构图已传；爆炸图缺失；面板组存在但正/反视图都没有；客供图不在本页缺项里。
        assertEquals(List.of("爆炸图", "面板组内图片至少一张"), filtered.get("missingRequired"));
        assertEquals(List.of(), filtered.get("missingOptional"));
    }

    @Test
    void groupRequirementSkipsWhenPrintGroupDoesNotExist() {
        EngineeringImageQuery query = mock(EngineeringImageQuery.class);
        when(query.product(7L)).thenReturn(Map.of("productId", 7L, "productCode", "P7", "machineModel", "M1"));
        when(query.documentTypes()).thenReturn(List.of(
                rule("ENG_EXP", "爆炸图", 1, "REQUIRED", "ATLAS", null),
                rule("ENG_STR", "结构图", 8, "REQUIRED", "WORK_SPEC", null),
                rule("ENG_UPR_PM", "印刷主图", 14, "REQUIRED", "PRINT_SPEC", "上线")));
        when(query.routeCategories(7L)).thenReturn(List.of());
        when(query.refs(7L)).thenReturn(List.of(
                Map.of("attachmentId", 1L, "documentType", "ENG_STR",
                        "refSource", "work_spec", "fileName", "结构图.png", "fileType", "image/png")));
        when(query.styles(7L)).thenReturn(List.of());
        when(query.dies(7L, "M1")).thenReturn(List.of());
        EngineeringImageService service = new EngineeringImageService(query, mock(ProductWorkSpecMapper.class), new ObjectMapper());

        Map<String, Object> result = service.list(7L, null, null, null, 1, 20);
        // 产品没有上线组：上线印刷主图不提示，只剩爆炸图。
        assertEquals(List.of("爆炸图"), result.get("missingRequired"));
    }

    /**
     * dev-20261211-012：组存在口径 = 重新组装（ASSEMBLY，含历史 NULL）或印刷（PRINT）任一有该组行；
     * 其它大类与非现行路线不计入。用 H2 真实执行读模型 SQL。
     */
    @Test
    void routeGroupsExistWhenAssemblyOrDefaultOrPrintHasTheCategory() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:route-" + java.util.UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        JdbcTemplate db = new JdbcTemplate(ds);
        db.execute("CREATE TABLE engineering_routing(routing_id BIGINT PRIMARY KEY,product_id BIGINT,is_current TINYINT)");
        db.execute("CREATE TABLE engineering_routing_item(detail_id BIGINT PRIMARY KEY,"
                + "routing_id BIGINT,major_category VARCHAR(20),process_category VARCHAR(20))");
        db.update("INSERT INTO engineering_routing VALUES (1,7,1)");
        db.update("INSERT INTO engineering_routing VALUES (2,7,0)");
        db.update("INSERT INTO engineering_routing_item VALUES (1,1,'ASSEMBLY','PANEL')");
        db.update("INSERT INTO engineering_routing_item VALUES (2,1,'PRINT','PANEL')");
        db.update("INSERT INTO engineering_routing_item VALUES (3,1,NULL,'UP_LINE')");
        db.update("INSERT INTO engineering_routing_item VALUES (4,1,'PACKAGING','DOWN_LINE')");
        db.update("INSERT INTO engineering_routing_item VALUES (5,2,'ASSEMBLY','DOWN_LINE')");
        var query = new EngineeringImageQuery(db);
        List<String> categories = query.routeCategories(7L);
        categories = new java.util.ArrayList<>(categories);
        java.util.Collections.sort(categories);
        // 面板（组装+印刷都有）、上线（历史 NULL 按组装算）存在；下线只出现在 PACKAGING 大类和非现行路线，不算。
        assertEquals(List.of("PANEL", "UP_LINE"), categories);
    }

    /** dev-20261211-013：印刷主图是 WARNING，缺了进提示、不进阻断。 */
    @Test
    void warningLevelGoesToOptionalInsteadOfRequired() {
        EngineeringImageQuery query = mock(EngineeringImageQuery.class);
        when(query.product(7L)).thenReturn(Map.of("productId", 7L, "productCode", "P7", "machineModel", "M1"));
        when(query.documentTypes()).thenReturn(List.of(
                rule("ENG_STR", "结构图", 8, "REQUIRED", "WORK_SPEC", null),
                rule("PRINT_MAIN_PANEL", "印刷主图", 10, "WARNING", "PRINT_SPEC", "面板")));
        when(query.routeCategories(7L)).thenReturn(List.of("PANEL"));
        when(query.refs(7L)).thenReturn(List.of(
                Map.of("attachmentId", 1L, "documentType", "ENG_STR",
                        "refSource", "work_spec", "fileName", "结构图.png", "fileType", "image/png")));
        when(query.styles(7L)).thenReturn(List.of());
        when(query.dies(7L, "M1")).thenReturn(List.of());
        EngineeringImageService service = new EngineeringImageService(query, mock(ProductWorkSpecMapper.class), new ObjectMapper());

        Map<String, Object> result = service.list(7L, null, null, null, 1, 20);

        assertEquals(List.of(), result.get("missingRequired"));
        assertEquals(List.of("面板·印刷主图"), result.get("missingOptional"));
    }

    /** dev-20261211-020：刀模设计组 GROUP_ANY_WARN 缺图只进 missingOptional，不进阻断。 */
    @Test
    void dieDesignGroupMissingOnlyWarns() {
        EngineeringImageQuery query = mock(EngineeringImageQuery.class);
        when(query.product(7L)).thenReturn(Map.of("productId", 7L, "productCode", "P7", "machineModel", "M1"));
        when(query.documentTypes()).thenReturn(List.of(
                rule("ENG_DD_FE", "刀模设计·正面刀锋图", 3, "GROUP_ANY_WARN", "ATLAS", "刀模设计"),
                rule("ENG_DD_FB", "刀模设计·正面刀背图", 3, "GROUP_ANY_WARN", "ATLAS", "刀模设计")));
        when(query.routeCategories(7L)).thenReturn(List.of());
        when(query.refs(7L)).thenReturn(List.of(
                Map.of("attachmentId", 1L, "documentType", "ENG_DIE",
                        "refSource", "work_spec", "fileName", "刀模图.png", "fileType", "image/png")));
        when(query.styles(7L)).thenReturn(List.of());
        // 刀模设计组“存在”看产品是否关联刀模（hasDies），与组内是否有图无关。
        when(query.dies(7L, "M1")).thenReturn(List.of(Map.of("dieId", 5L, "dieNo", "D1")));
        EngineeringImageService service = new EngineeringImageService(query, mock(ProductWorkSpecMapper.class), new ObjectMapper());

        Map<String, Object> result = service.list(7L, null, null, null, 1, 20);

        assertEquals(List.of(), result.get("missingRequired"));
        assertEquals(List.of("刀模设计组内图片至少一张"), result.get("missingOptional"));
    }

    /** dev-20261211-020：刀模设计组有任一张图，警示消失。 */
    @Test
    void dieDesignGroupPresentShowsNoWarning() {
        EngineeringImageQuery query = mock(EngineeringImageQuery.class);
        when(query.product(7L)).thenReturn(Map.of("productId", 7L, "productCode", "P7", "machineModel", "M1"));
        when(query.documentTypes()).thenReturn(List.of(
                rule("ENG_DD_FE", "刀模设计·正面刀锋图", 3, "GROUP_ANY_WARN", "ATLAS", "刀模设计"),
                rule("ENG_DD_FB", "刀模设计·正面刀背图", 3, "GROUP_ANY_WARN", "ATLAS", "刀模设计")));
        when(query.routeCategories(7L)).thenReturn(List.of());
        when(query.refs(7L)).thenReturn(List.of(
                Map.of("attachmentId", 1L, "documentType", "ENG_DIE",
                        "refSource", "work_spec", "fileName", "刀模图.png", "fileType", "image/png"),
                Map.of("attachmentId", 2L, "documentType", "ENG_DD_FE",
                        "refSource", "work_spec", "fileName", "正面刀锋图.png", "fileType", "image/png")));
        when(query.styles(7L)).thenReturn(List.of());
        when(query.dies(7L, "M1")).thenReturn(List.of(Map.of("dieId", 5L, "dieNo", "D1")));
        EngineeringImageService service = new EngineeringImageService(query, mock(ProductWorkSpecMapper.class), new ObjectMapper());

        Map<String, Object> result = service.list(7L, null, null, null, 1, 20);

        assertEquals(List.of(), result.get("missingRequired"));
        assertEquals(List.of(), result.get("missingOptional"));
    }

    /** dev-20261212-005：单项保存用 atlasChecks 只算图片规则，不拼图片列表。 */
    @Test
    void atlasChecksReturnsOnlyImageRulesFromLightweightData() {
        EngineeringImageQuery query = mock(EngineeringImageQuery.class);
        when(query.product(7L)).thenReturn(Map.of("productId", 7L, "productCode", "P7", "machineModel", "M1"));
        Map<String, Object> panelRule = rule("ENG_PNL_PM", "印刷主图·面板", 10, "WARNING", "PRINT_SPEC", "面板");
        panelRule.put("subTypeName", "印刷主图");
        when(query.documentTypes()).thenReturn(List.of(
                rule("ENG_STR", "结构图", 8, "REQUIRED", "WORK_SPEC", null), panelRule));
        when(query.routeCategories(7L)).thenReturn(List.of("PANEL"));
        when(query.refs(7L)).thenReturn(List.of(
                Map.of("attachmentId", 1L, "documentType", "ENG_STR",
                        "refSource", "work_spec", "fileName", "结构图.png", "fileType", "image/png")));
        when(query.styles(7L)).thenReturn(List.of());
        when(query.films(List.of())).thenReturn(List.of());
        EngineeringImageService service = new EngineeringImageService(query,
                mock(ProductWorkSpecMapper.class), new ObjectMapper());

        List<Map<String, Object>> checks = service.atlasChecks(7L);

        assertEquals(1, checks.size());
        assertEquals("atlas.optional", checks.get(0).get("key"));
        assertEquals("warning", checks.get(0).get("severity"));
        assertEquals("面板·印刷主图", checks.get(0).get("message"));
    }

    /** dev-20261211-022：作业规范来源读草稿清单 print，其它来源为 null。 */
    @Test
    @SuppressWarnings("unchecked")
    void workSpecRowsCarryDraftPrintFlag() {
        EngineeringImageQuery query = mock(EngineeringImageQuery.class);
        when(query.product(7L)).thenReturn(Map.of("productId", 7L, "productCode", "P7", "machineModel", "M1"));
        when(query.documentTypes()).thenReturn(List.of(
                rule("ENG_STR", "结构图", 8, "REQUIRED", "WORK_SPEC", null)));
        when(query.routeCategories(7L)).thenReturn(List.of());
        when(query.refs(7L)).thenReturn(List.of(
                Map.of("attachmentId", 1L, "documentType", "ENG_STR", "refSource", "work_spec",
                        "fileName", "结构图.png", "fileType", "image/png"),
                Map.of("attachmentId", 2L, "documentType", "ENG_STR", "refSource", "work_spec",
                        "fileName", "色版.png", "fileType", "image/png")));
        when(query.styles(7L)).thenReturn(List.of());
        when(query.dies(7L, "M1")).thenReturn(List.of(Map.of("dieId", 5L, "dieNo", "D1")));
        when(query.attachmentsByBiz("engineering_die", List.of(5L))).thenReturn(List.of(
                Map.of("id", 3L, "bizId", 5L, "fileName", "刀模.png", "fileType", "image/png")));
        ProductWorkSpecMapper workSpecMapper = mock(ProductWorkSpecMapper.class);
        when(workSpecMapper.readDraft(7L)).thenReturn(
                "{\"draftAttachments\":[{\"attachmentId\":1,\"print\":false},{\"attachmentId\":2}]}");
        EngineeringImageService service = new EngineeringImageService(query, workSpecMapper, new ObjectMapper());

        Map<String, Object> result = service.list(7L, null, null, null, 1, 20);
        Map<Long, Boolean> prints = new LinkedHashMap<>();
        for (EngineeringImageVO row : (List<EngineeringImageVO>) result.get("rows"))
            prints.put(row.attachmentId(), row.print());
        // 显式 false 保留；清单里缺 print 的按现有默认 true；刀模台账来源没有清单标记。
        assertEquals(Boolean.FALSE, prints.get(1L));
        assertEquals(Boolean.TRUE, prints.get(2L));
        assertEquals(null, prints.get(3L));
    }

    private static Map<String, Object> dieFile(long id, long dieId, String drawingNo, String role, String name) {
        return Map.of("id", id, "bizId", dieId, "drawingNo", drawingNo, "fileRole", role,
                "fileName", name, "fileType", name.endsWith(".png") ? "image/png" : "image/emf",
                "fileSize", id * 100, "imageWidth", 400, "imageHeight", 300);
    }

    private static EngineeringImageService dieService(List<Map<String, Object>> files,
                                                       List<Map<String, Object>> refs) {
        EngineeringImageQuery query = mock(EngineeringImageQuery.class);
        when(query.product(7L)).thenReturn(Map.of("productId", 7L, "productCode", "P7", "machineModel", "M1"));
        when(query.dies(7L, "M1")).thenReturn(List.of(
                Map.of("dieId", 5L, "dieNo", "DM-000005"),
                Map.of("dieId", 6L, "dieNo", "DM-000006")));
        when(query.attachmentsByBiz("engineering_die", List.of(5L, 6L))).thenReturn(files);
        when(query.refs(7L)).thenReturn(refs);
        return new EngineeringImageService(query, mock(ProductWorkSpecMapper.class), new ObjectMapper());
    }

    @SuppressWarnings("unchecked")
    private static List<EngineeringImageVO> imageRows(Map<String, Object> result) {
        return (List<EngineeringImageVO>) result.get("rows");
    }

    @Test
    void dieOriginalAndPreviewBecomeOneRowBeforeSearchAndPaging() {
        var service = dieService(List.of(
                dieFile(12, 5, "drawing-A", "PRINT", "展示_预览.png"),
                dieFile(11, 5, "drawing-A", "ORIGINAL", "源文件.emf")), List.of());

        var result = service.list(7L, null, null, null, 1, 1);
        assertEquals(1, result.get("total"));
        var row = imageRows(result).get(0);
        assertEquals(12L, row.attachmentId());
        assertEquals("展示_预览.png", row.name());
        assertEquals("DM-000005", row.assocNo());
        assertEquals(11L, row.originalAttachmentId());
        assertEquals("源文件.emf", row.originalName());
        assertEquals("image/png", row.fileType());
        assertEquals(true, row.image());
        assertEquals(1200L, row.fileSize());
        assertEquals(400, row.width());
        assertEquals(null, row.print());
        assertEquals(1, service.list(7L, "ENG_DIE", "die", "源文件", 1, 20).get("total"));
        assertEquals(1, service.list(7L, null, null, "展示", 1, 20).get("total"));
        assertEquals(1, service.list(7L, null, null, "DM-000005", 1, 20).get("total"));
        assertEquals(0, service.list(7L, null, "film", null, 1, 20).get("total"));
        var secondPage = service.list(7L, null, null, null, 2, 1);
        assertEquals(1, secondPage.get("total"));
        assertEquals(List.of(), imageRows(secondPage));
    }

    @Test
    void pairingKeepsDifferentDiesAndDrawingNumbersSeparate() {
        var service = dieService(List.of(
                dieFile(11, 5, "shared", "ORIGINAL", "同名.emf"),
                dieFile(12, 5, "shared", "PRINT", "同名.png"),
                dieFile(13, 6, "shared", "ORIGINAL", "同名.emf"),
                dieFile(14, 6, "shared", "PRINT", "同名.png"),
                dieFile(15, 5, "other", "ORIGINAL", "同名.emf"),
                dieFile(16, 5, "third", "PRINT", "同名.png")), List.of());
        var result = service.list(7L, null, null, null, 1, 20);
        assertEquals(4, result.get("total"));
        Map<Long, Long> pairs = new LinkedHashMap<>();
        for (var row : imageRows(result)) pairs.put(row.attachmentId(), row.originalAttachmentId());
        assertEquals(11L, pairs.get(12L));
        assertEquals(13L, pairs.get(14L));
        assertEquals(null, pairs.get(15L));
        assertEquals(null, pairs.get(16L));
    }

    @Test
    void missingMetadataOrMissingPreviewNeverHidesAFile() {
        var service = dieService(List.of(
                dieFile(11, 5, "", "ORIGINAL", "same.emf"),
                dieFile(12, 5, "", "PRINT", "same.png"),
                dieFile(13, 5, "alone", "ORIGINAL", "only-original.emf"),
                dieFile(14, 5, "legacy", "", "legacy.png"),
                dieFile(15, 5, "preview-only", "PRINT", "only-preview.png"),
                Map.of("id", 16L, "bizId", 5L, "fileName", "legacy.emf", "fileType", "image/emf")), List.of());
        var result = service.list(7L, null, null, null, 1, 20);
        assertEquals(6, result.get("total"));
        for (var row : imageRows(result)) assertEquals(null, row.originalAttachmentId());
        assertEquals(true, imageRows(result).stream().anyMatch(row -> row.attachmentId().equals(13L)));
    }

    @Test
    void ambiguousPairsAndNonPngPrintFilesRemainSeparate() {
        var service = dieService(List.of(
                dieFile(11, 5, "ambiguous", "ORIGINAL", "one.emf"),
                dieFile(12, 5, "ambiguous", "ORIGINAL", "two.emf"),
                dieFile(13, 5, "ambiguous", "PRINT", "preview.png"),
                dieFile(14, 5, "pdf", "ORIGINAL", "source.emf"),
                dieFile(15, 5, "pdf", "PRINT", "print.pdf")), List.of());
        var result = service.list(7L, null, null, null, 1, 20);
        assertEquals(5, result.get("total"));
        for (var row : imageRows(result)) assertEquals(null, row.originalAttachmentId());
    }

    @Test
    void groupingDoesNotConsumeEditableWorkSpecReferences() {
        for (long referencedId : List.of(11L, 12L)) {
            var service = dieService(List.of(
                    dieFile(11, 5, "drawing-A", "ORIGINAL", "source.emf"),
                    dieFile(12, 5, "drawing-A", "PRINT", "preview.png")),
                    List.of(Map.of("attachmentId", referencedId, "documentType", "ENG_DIE",
                            "refSource", "work_spec", "fileName", "引用自定义名.png", "fileType", "image/png")));
            var result = service.list(7L, null, null, null, 1, 20);
            assertEquals(2, result.get("total"));
            assertEquals(1L, imageRows(result).stream().filter(row -> "work_spec".equals(row.sourceType())).count());
            for (var row : imageRows(result)) assertEquals(null, row.originalAttachmentId());
        }
    }
}
