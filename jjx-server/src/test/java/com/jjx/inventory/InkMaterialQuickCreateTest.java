package com.jjx.inventory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.master.*;
import com.jjx.inventory.measurement.MeasurementPolicy;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InkMaterialQuickCreateTest {
    private final ObjectMapper json = new ObjectMapper();
    private final MaterialMasterCatalog catalog = mock(MaterialMasterCatalog.class);
    private final InventoryMaterialMapper materials = mock(InventoryMaterialMapper.class);
    private final MaterialMasterMapper masters = mock(MaterialMasterMapper.class);
    private final MaterialMasterService service = new MaterialMasterService(catalog, masters, materials, null, null, null, null, json);

    private MaterialMasterDTO draft() throws Exception {
        var category = new MaterialMasterCatalog.Category(31L, "RAW_INK", "油墨", 13L, 2, "R", "原材料/油墨", true, 1, 1, "INK");
        var schema = MaterialAttributeSchema.parse("""
                {"version":1,"meta_options":["INK"],"default_meta":"INK","default_unit":"KG","fields":[],
                 "measurement_defaults":{"physicalUnit":"KG","priceUnit":"KG","mode":"SAME"},
                 "model_pattern":{"fields":["grammage"],"separator":"","empty":"skip"}}
                """, json);
        var template = new InventoryAttributeTemplate(); template.setTemplateId(14L);
        when(catalog.optionalConfiguration(31L)).thenReturn(new MaterialMasterCatalog.Configuration(category, List.of(category), template, schema));
        when(catalog.dictionaries()).thenReturn(Map.of("unit", List.of(new MaterialMasterCatalog.DictionaryOption("G", "克"), new MaterialMasterCatalog.DictionaryOption("KG", "千克")),
                "material_meta", List.of(new MaterialMasterCatalog.DictionaryOption("INK", "油墨"))));
        var dto = new MaterialMasterDTO();
        dto.setCategoryId(31L); dto.setMaterialMeta("INK"); dto.setMaterialName("白色基料"); dto.setInkQuickCreate(true);
        return dto;
    }
    @Test void quickCreateOverridesOldKilogramTemplateWithoutInventingGrammageModel() throws Exception {
        var dto = draft();
        var saved = service.prepare(dto).material();
        assertEquals("G", saved.getUnit());
        assertEquals(new MeasurementPolicy("G", "G", MeasurementPolicy.Mode.SAME, null), MeasurementPolicy.parse(saved.getMeasurementPolicyJson()));
        assertNull(saved.getModel());
        assertNull(saved.getWidthMm());
        assertNull(saved.getGrammage());
        verifyNoInteractions(materials, masters);
    }
    @Test void kilogramPricingKeepsGramStockAndOriginalPrice() throws Exception {
        var dto = draft(); dto.setUnit("G"); dto.setStandardPrice(new BigDecimal("120"));
        var policy = new MeasurementPolicy("G", "KG", MeasurementPolicy.Mode.GRAM_KILOGRAM, null);
        dto.setMeasurementPolicy(policy);
        var saved = service.prepare(dto).material();
        assertEquals("G", saved.getUnit());
        assertEquals(new BigDecimal("120"), saved.getStandardPrice());
        assertEquals(policy, MeasurementPolicy.parse(saved.getMeasurementPolicyJson()));
    }
    @Test void directApiCannotCreateKilogramStockOrSmuggleDimensionsOrWrongCategory() throws Exception {
        var dto = draft(); dto.setUnit("KG");
        assertThrows(BusinessException.class, () -> service.prepare(dto));
        dto.setUnit("G"); dto.setMeasurementPolicy(new MeasurementPolicy("KG", "KG", MeasurementPolicy.Mode.SAME, null));
        assertThrows(BusinessException.class, () -> service.prepare(dto));
        dto.setMeasurementPolicy(null); dto.setGrammage(BigDecimal.ONE);
        assertThrows(BusinessException.class, () -> service.prepare(dto));
        dto.setGrammage(null); dto.setMaterialMeta("PC");
        assertThrows(BusinessException.class, () -> service.prepare(dto));
    }
    @Test void quickFlagCannotChangeHistoricMaterial() throws Exception {
        var dto = draft(); dto.setMaterialId(90L);
        var old = new com.jjx.inventory.domain.InventoryMaterial(); old.setMaterialId(90L); old.setUnit("KG");
        when(materials.selectById(90L)).thenReturn(old);
        assertThrows(BusinessException.class, () -> service.prepare(dto));
        assertEquals("KG", old.getUnit());
        verifyNoInteractions(masters);
    }
    @Test void existingFullFormStillUsesItsOwnTemplatePolicy() throws Exception {
        var dto = draft(); dto.setInkQuickCreate(false);
        var saved = service.prepare(dto).material();
        assertEquals("KG", saved.getUnit());
        assertEquals("KG", MeasurementPolicy.parse(saved.getMeasurementPolicyJson()).physicalUnit());
    }
    @Test void controllerRejectsQuickCreateOutsideInkScopeAndQuickUpdates() throws Exception {
        var delegate = mock(MaterialMasterService.class);
        var controller = new MaterialMasterController(null, delegate, null, null, null, null);
        var dto = new MaterialMasterDTO(); dto.setInkQuickCreate(true);
        assertThrows(BusinessException.class, () -> controller.create(dto));
        dto.setMaterialId(90L);
        assertThrows(BusinessException.class, () -> controller.update(dto));
        verifyNoInteractions(delegate);
    }

}
