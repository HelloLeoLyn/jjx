package com.jjx.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.master.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MaterialMasterRequiredFieldsTest {
    private final ObjectMapper json = new ObjectMapper();
    private final MaterialMasterCatalog catalog = mock(MaterialMasterCatalog.class);
    private final InventoryMaterialMapper materials = mock(InventoryMaterialMapper.class);
    private final MaterialMasterService service = new MaterialMasterService(catalog, mock(MaterialMasterMapper.class), materials, null, null, null, null, json);

    private MaterialMasterDTO draft() {
        var dto = new MaterialMasterDTO(); dto.setCategoryId(22L);
        dto.setMaterialName("其他基材名称"); dto.setSupplierMaterialName("供应商料号ABC");
        return dto;
    }
    private void configure() throws Exception {
        var category = new MaterialMasterCatalog.Category(22L,"RAW_BASE_OTHER","其他基材",1L,3,"R","原材料/基材/其他基材",true,1,1);
        var schema = MaterialAttributeSchema.parse("{\"version\":1,\"meta_options\":[\"PU\",\"PP\"],\"meta_required\":false,\"default_unit\":\"PCS\",\"fields\":[]}",json);
        var template = new InventoryAttributeTemplate(); template.setTemplateId(5L);
        when(catalog.optionalConfiguration(22L)).thenReturn(new MaterialMasterCatalog.Configuration(category, List.of(category), template, schema));
        when(catalog.dictionaries()).thenReturn(Map.of("unit",List.of(new MaterialMasterCatalog.DictionaryOption("PCS","片"))));
    }
    @Test void legacyGradeRequiredSettingDoesNotBlockNewMaterialWithoutMetaOrForm() throws Exception {
        configure(); when(materials.selectRequiredFields("RAW_BASE_OTHER")).thenReturn(List.of("material_grade"));
        var material = service.prepare(draft()).material();
        assertEquals("其他基材名称",material.getMaterialName());
        assertEquals("供应商料号ABC",material.getSupplierMaterialName());
        assertTrue(material.getMaterialGrade()==null || material.getMaterialGrade().isBlank());
    }
    @Test void otherRequiredFieldsAndMaterialNameRemainEnforced() throws Exception {
        configure(); when(materials.selectRequiredFields("RAW_BASE_OTHER")).thenReturn(List.of("material_grade","color"));
        assertTrue(assertThrows(BusinessException.class,()->service.prepare(draft())).getMessage().contains("颜色不能为空"));
        var blank = draft(); blank.setMaterialName(" ");
        assertTrue(assertThrows(BusinessException.class,()->service.prepare(blank)).getMessage().contains("物料名称"));
    }

    private void configureWithColors(boolean multi) throws Exception {
        var category = new MaterialMasterCatalog.Category(22L, "RAW_BASE_OTHER", "其他基材", 1L, 3, "R",
                "原材料/基材/其他基材", true, 1, 1, null, multi);
        var schema = MaterialAttributeSchema.parse("{\"version\":1,\"meta_options\":[\"PU\",\"PP\"],\"default_unit\":\"PCS\",\"fields\":[]}", json);
        var template = new InventoryAttributeTemplate(); template.setTemplateId(5L);
        when(catalog.optionalConfiguration(22L)).thenReturn(new MaterialMasterCatalog.Configuration(category, List.of(category), template, schema));
        when(catalog.dictionaries()).thenReturn(Map.of(
                "unit", List.of(new MaterialMasterCatalog.DictionaryOption("PCS", "片")),
                "color", List.of(
                        new MaterialMasterCatalog.DictionaryOption("RED", "红"),
                        new MaterialMasterCatalog.DictionaryOption("YELLOW_GREEN", "黄绿"),
                        new MaterialMasterCatalog.DictionaryOption("BLUE", "蓝"),
                        new MaterialMasterCatalog.DictionaryOption("BLACK", "黑"),
                        new MaterialMasterCatalog.DictionaryOption("WHITE", "白"),
                        new MaterialMasterCatalog.DictionaryOption("GREEN", "绿"))));
        when(materials.selectRequiredFields("RAW_BASE_OTHER")).thenReturn(List.of());
    }

    @Test void existingMaterialCanClearOptionalMetaButInvalidMetaIsStillRejected() throws Exception {
        configure();
        when(materials.selectRequiredFields("RAW_BASE_OTHER")).thenReturn(List.of());
        var old = new InventoryMaterial();
        old.setMaterialId(2052L);
        old.setCategoryId(22L);
        old.setMaterialName("3M9080");
        old.setMaterialMeta("PE");
        old.setUnit("PCS");
        old.setSpecification("1000mm");
        old.setStatus(1);
        when(materials.selectById(2052L)).thenReturn(old);
        var dto = draft();
        dto.setMaterialId(2052L);
        dto.setMaterialMeta("");
        var prepared = service.prepare(dto);
        assertNull(prepared.material().getMaterialMeta());
        dto.setMaterialMeta("NOT_ALLOWED");
        assertTrue(assertThrows(BusinessException.class, () -> service.prepare(dto))
                .getMessage().contains("材质"));
    }

    @Test void existingRequiredMetaCannotBeCleared() throws Exception {
        configure();
        var category = new MaterialMasterCatalog.Category(22L,"RAW_BASE_OTHER","其他基材",1L,3,"R","原材料/基材/其他基材",true,1,1);
        var schema = MaterialAttributeSchema.parse("{\"version\":1,\"meta_options\":[\"PU\",\"PP\"],\"meta_required\":true,\"default_unit\":\"PCS\",\"fields\":[]}",json);
        var template = new InventoryAttributeTemplate(); template.setTemplateId(5L);
        when(catalog.optionalConfiguration(22L)).thenReturn(new MaterialMasterCatalog.Configuration(category, List.of(category), template, schema));
        var old = new InventoryMaterial();
        old.setMaterialId(2052L); old.setCategoryId(22L); old.setMaterialName("3M9080"); old.setMaterialMeta("PE");
        old.setUnit("PCS"); old.setSpecification("1000mm"); old.setStatus(1);
        when(materials.selectById(2052L)).thenReturn(old);
        var dto = draft(); dto.setMaterialId(2052L); dto.setMaterialMeta("");
        assertTrue(assertThrows(BusinessException.class, () -> service.prepare(dto))
                .getMessage().contains("请选择材质"));
    }

    @Test void multiColorCategoryAllowsFiveRejectsSixAndSortsDeduplicates() throws Exception {
        configureWithColors(true);
        var dto = draft();
        dto.setColor("[\"黄绿\",\"红\",\"红\"]");
        assertEquals("[\"红\",\"黄绿\"]", service.prepare(dto).material().getColor());
        dto.setColor("[\"红\",\"黄绿\",\"蓝\",\"黑\",\"白\",\"绿\"]");
        assertTrue(assertThrows(BusinessException.class, () -> service.prepare(dto)).getMessage().contains("颜色最多选择5个"));
    }

    @Test void singleColorCategoryRejectsSecondColor() throws Exception {
        configureWithColors(false);
        var dto = draft();
        dto.setColor("[\"红\",\"黄绿\"]");
        assertTrue(assertThrows(BusinessException.class, () -> service.prepare(dto)).getMessage().contains("当前品类颜色只能选择一个"));
    }
}
