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
}
