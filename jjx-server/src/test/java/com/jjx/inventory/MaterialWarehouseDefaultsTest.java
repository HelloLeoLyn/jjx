package com.jjx.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.enums.StatusEnum;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryWarehouse;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import com.jjx.inventory.master.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MaterialWarehouseDefaultsTest {
    private final ObjectMapper json = new ObjectMapper();
    private final InventoryWarehouseMapper warehouses = mock(InventoryWarehouseMapper.class);
    private final MaterialWarehouseDefaults defaults = new MaterialWarehouseDefaults(warehouses);

    private MaterialMasterCatalog.Configuration configuration(String categoryCode, String type, boolean inkParent) {
        var category = new MaterialMasterCatalog.Category(18L, categoryCode, "材料", 1L, 3,
                type, "原材料/基材/材料", true, 1, StatusEnum.NORMAL.getCode());
        var parent = new MaterialMasterCatalog.Category(1L, "RAW_INK", "油墨", 0L, 1,
                MaterialMasterCatalog.ROOT_TYPES.get("RAW"), "原材料/油墨", false, 1, StatusEnum.NORMAL.getCode());
        var schema = MaterialAttributeSchema.parse("{\"version\":1,\"meta_options\":[],\"fields\":[],\"default_unit\":\"PCS\"}", json);
        var template = new InventoryAttributeTemplate(); template.setTemplateId(71L);
        return new MaterialMasterCatalog.Configuration(category,
                inkParent ? List.of(parent, category) : List.of(category), template, schema);
    }

    private InventoryWarehouse warehouse(String code, long id, StatusEnum status) {
        var row = new InventoryWarehouse(); row.setWarehouseId(id); row.setWarehouseCode(code);
        row.setStatus(status.getCode().toString()); return row;
    }

    @ParameterizedTest
    @CsvSource({"RAW_BASE_PC,RAW,WH-RAW", "RAW_BASE_PET,RAW,WH-RAW", "RAW_INK,RAW_INK,WH-INK",
            "SEMI_PART,SEMI,WH-SEMI", "FINISHED_PRODUCT,FINISHED,WH-FG"})
    void routesEachMaterialFamilyToItsEnabledWarehouse(String category, String root, String code) {
        when(warehouses.selectAllEnabled()).thenReturn(List.of(warehouse("WH-OTHER", 8L, StatusEnum.NORMAL),
                warehouse(code, 2L, StatusEnum.NORMAL)));
        assertEquals(2L, defaults.resolve(configuration(category, MaterialMasterCatalog.ROOT_TYPES.get(root), false)));
    }

    @Test void inkAncestorTakesPriorityOverRawMaterialType() {
        when(warehouses.selectAllEnabled()).thenReturn(List.of(warehouse("WH-RAW", 2L, StatusEnum.NORMAL),
                warehouse("WH-INK", 3L, StatusEnum.NORMAL)));
        assertEquals(3L, defaults.resolve(configuration("INK_BASE", MaterialMasterCatalog.ROOT_TYPES.get("RAW"), true)));
    }

    @Test void missingDisabledOrAmbiguousWarehouseDoesNotFallBackElsewhere() {
        var configuration = configuration("RAW_BASE_PC", MaterialMasterCatalog.ROOT_TYPES.get("RAW"), false);
        when(warehouses.selectAllEnabled()).thenReturn(List.of(warehouse("WH-FG", 8L, StatusEnum.NORMAL)));
        assertNull(defaults.resolve(configuration));
        when(warehouses.selectAllEnabled()).thenReturn(List.of(warehouse("WH-RAW", 2L, StatusEnum.DISABLE)));
        assertNull(defaults.resolve(configuration));
        when(warehouses.selectAllEnabled()).thenReturn(List.of(warehouse("WH-RAW", 2L, StatusEnum.NORMAL),
                warehouse("WH-RAW", 3L, StatusEnum.NORMAL)));
        assertNull(defaults.resolve(configuration));
    }

    @Test void unclassifiedMaterialsHaveNoInventedWarehouse() {
        assertNull(defaults.resolve(null));
        assertNull(defaults.resolve(configuration("OTHER", "unknown", false)));
        verifyNoInteractions(warehouses);
    }

    private MaterialMasterService service(MaterialMasterCatalog catalog, InventoryMaterialMapper materials) {
        var service = new MaterialMasterService(catalog, mock(MaterialMasterMapper.class), materials,
                null, null, null, null, json);
        ReflectionTestUtils.setField(service, "warehouseDefaults", defaults);
        when(catalog.optionalConfiguration(18L)).thenReturn(configuration("RAW_BASE_PET", MaterialMasterCatalog.ROOT_TYPES.get("RAW"), false));
        when(catalog.dictionaries()).thenReturn(Map.of("unit", List.of(new MaterialMasterCatalog.DictionaryOption("PCS", "片"))));
        return service;
    }

    private MaterialMasterDTO draft() {
        var dto = new MaterialMasterDTO(); dto.setCategoryId(18L); dto.setMaterialName("导入PET"); return dto;
    }

    @Test void sharedPrepareUsedByExcelImportSuppliesWarehouseForNewMaterial() {
        var service = service(mock(MaterialMasterCatalog.class), mock(InventoryMaterialMapper.class));
        when(warehouses.selectAllEnabled()).thenReturn(List.of(warehouse("WH-RAW", 2L, StatusEnum.NORMAL)));
        assertEquals(2L, service.prepare(draft()).material().getDefaultWarehouseId());
    }

    @Test void officialExcelPreviewAlsoReceivesTheWarehouseDefault() throws Exception {
        var catalog = mock(MaterialMasterCatalog.class);
        var materials = mock(InventoryMaterialMapper.class);
        var service = spy(service(catalog, materials));
        when(catalog.configuration(18L)).thenReturn(configuration("RAW_BASE_PET", MaterialMasterCatalog.ROOT_TYPES.get("RAW"), false));
        when(warehouses.selectAllEnabled()).thenReturn(List.of(warehouse("WH-RAW", 2L, StatusEnum.NORMAL)));
        var captured = new java.util.concurrent.atomic.AtomicReference<InventoryMaterial>();
        doAnswer(invocation -> {
            var prepared = (MaterialMasterService.Prepared) invocation.callRealMethod();
            captured.set(prepared.material()); return prepared;
        }).when(service).prepare(any(MaterialMasterDTO.class));
        byte[] bytes;
        try (var book = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
             var out = new java.io.ByteArrayOutputStream()) {
            var sheet = book.createSheet(); var header = sheet.createRow(0); var row = sheet.createRow(1);
            String[] headers = {"物料名称", "宽(mm)", "长(mm)", "厚(mm)", "尺寸单位"};
            String[] values = {"PET导入", "300", "200", "0.125", "mm"};
            for (int i = 0; i < headers.length; i++) {
                header.createCell(i).setCellValue(headers[i]); row.createCell(i).setCellValue(values[i]);
            }
            book.write(out); bytes = out.toByteArray();
        }
        var excel = new MaterialMasterExcelService(catalog, service, materials, json,
                mock(com.jjx.inventory.classify.MaterialClassifyService.class));
        var result = excel.importExcel(new org.springframework.mock.web.MockMultipartFile(
                "file", "PET.xlsx", "application/octet-stream", bytes), 18L, true, "test", false);
        assertEquals(List.of(), result.errors()); assertEquals(1, result.successCount());
        assertEquals(2L, captured.get().getDefaultWarehouseId());
    }

    @Test void explicitWarehouseIsPreservedOnCreate() {
        var service = service(mock(MaterialMasterCatalog.class), mock(InventoryMaterialMapper.class));
        var dto = draft(); dto.setDefaultWarehouseId(9L);
        assertEquals(9L, service.prepare(dto).material().getDefaultWarehouseId());
        verifyNoInteractions(warehouses);
    }

    @Test void editingHistoryDoesNotSilentlyAddOrReplaceWarehouse() {
        var materials = mock(InventoryMaterialMapper.class);
        var service = service(mock(MaterialMasterCatalog.class), materials);
        var old = new InventoryMaterial(); old.setMaterialId(12L); old.setUnit("PCS");
        when(materials.selectById(12L)).thenReturn(old);
        var dto = draft(); dto.setMaterialId(12L);
        assertNull(service.prepare(dto).material().getDefaultWarehouseId());
        dto.setDefaultWarehouseId(9L);
        assertEquals(9L, service.prepare(dto).material().getDefaultWarehouseId());
        verifyNoInteractions(warehouses);
    }
}
