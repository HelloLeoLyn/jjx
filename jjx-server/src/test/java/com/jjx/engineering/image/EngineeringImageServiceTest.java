package com.jjx.engineering.image;

import org.junit.jupiter.api.Test;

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
                rule("EXPLODED_VIEW", "爆炸图", 1, "REQUIRED", "ATLAS", null),
                rule("STRUCTURE_DRAWING", "结构图", 8, "REQUIRED", "WORK_SPEC", null),
                rule("CUSTOMER_SOURCE_IMAGE", "客供资料图", 9, "REQUIRED", "CUSTOMER", null),
                rule("FRONT_VIEW_PANEL", "正视图·面板", 11, "GROUP_ANY", "ATLAS", "面板"),
                rule("REVERSE_VIEW_PANEL", "反视图·面板", 11, "GROUP_ANY", "ATLAS", "面板")));
        when(query.routeCategories(7L)).thenReturn(List.of("PANEL"));
        when(query.refs(7L)).thenReturn(List.of(
                Map.of("attachmentId", 1L, "documentType", "STRUCTURE_DRAWING",
                        "refSource", "work_spec", "fileName", "结构图.png", "fileType", "image/png"),
                Map.of("attachmentId", 2L, "documentType", "FRONT_VIEW",
                        "refSource", "work_spec", "fileName", "正视图.pdf", "fileType", "application/pdf")));
        when(query.styles(7L)).thenReturn(List.of());
        when(query.dies(7L, "M1")).thenReturn(List.of());
        EngineeringImageService service = new EngineeringImageService(query);

        Map<String, Object> filtered = service.list(7L, "DIE_DRAWING", null, null, 1, 20);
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
                rule("EXPLODED_VIEW", "爆炸图", 1, "REQUIRED", "ATLAS", null),
                rule("STRUCTURE_DRAWING", "结构图", 8, "REQUIRED", "WORK_SPEC", null),
                rule("PRINT_MAIN_UP_LINE", "印刷主图", 14, "REQUIRED", "PRINT_SPEC", "上线")));
        when(query.routeCategories(7L)).thenReturn(List.of());
        when(query.refs(7L)).thenReturn(List.of(
                Map.of("attachmentId", 1L, "documentType", "STRUCTURE_DRAWING",
                        "refSource", "work_spec", "fileName", "结构图.png", "fileType", "image/png")));
        when(query.styles(7L)).thenReturn(List.of());
        when(query.dies(7L, "M1")).thenReturn(List.of());
        EngineeringImageService service = new EngineeringImageService(query);

        Map<String, Object> result = service.list(7L, null, null, null, 1, 20);
        // 产品没有上线组：上线印刷主图不提示，只剩爆炸图。
        assertEquals(List.of("爆炸图"), result.get("missingRequired"));
    }
}
