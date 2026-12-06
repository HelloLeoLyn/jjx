package com.jjx.engineering.image;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EngineeringImageServiceTest {
    @Test
    void imageCompletenessUsesWholeProductAndDoesNotCountNonImages() {
        EngineeringImageQuery query = mock(EngineeringImageQuery.class);
        when(query.product(7L)).thenReturn(Map.of("productId", 7L, "productCode", "P7", "machineModel", "M1"));
        when(query.documentTypes()).thenReturn(List.of());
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
        assertEquals(List.of("正视图", "刀模图", "菲林样式图"), filtered.get("missingRequired"));
        assertEquals(List.of("爆炸图", "客供资料图"), filtered.get("missingOptional"));
    }
}
