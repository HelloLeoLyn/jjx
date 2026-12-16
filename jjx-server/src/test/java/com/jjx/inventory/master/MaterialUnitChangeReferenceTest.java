package com.jjx.inventory.master;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MaterialUnitChangeReferenceTest {
    private final MaterialMasterMapper masters = mock(MaterialMasterMapper.class);
    private final MaterialMasterService service = new MaterialMasterService(
            mock(MaterialMasterCatalog.class), masters, mock(InventoryMaterialMapper.class), null, null, null, null, new ObjectMapper());

    private InventoryMaterial old() {
        var m = new InventoryMaterial(); m.setMaterialId(50L); m.setUnit("M"); return m;
    }

    @Test void otherReferencesBlockUnitChangeEvenWhenConfirmed() {
        when(masters.otherMaterialReferences(50L)).thenReturn(List.of(Map.of("tableName", "purchase_order_item", "cnt", 2L)));
        var error = assertThrows(BusinessException.class, () -> service.validateUnitChangeReferences(old(), "㎡", true, "u"));
        assertTrue(error.getMessage().contains("采购订单明细"));
        verify(masters, never()).syncBomUnits(anyLong(), anyString(), anyString());
    }

    @Test void bomReferenceNeedsConfirmationThenSyncsUnitOnly() {
        when(masters.otherMaterialReferences(50L)).thenReturn(List.of());
        when(masters.bomReferences(50L)).thenReturn(List.of(Map.of("itemId", 7L, "bomId", 6L, "unit", "M")));
        var error = assertThrows(BusinessException.class, () -> service.validateUnitChangeReferences(old(), "㎡", false, "u"));
        assertTrue(error.getMessage().contains("BOM #6"));
        verify(masters, never()).syncBomUnits(anyLong(), anyString(), anyString());
        service.validateUnitChangeReferences(old(), "㎡", true, "u");
        verify(masters).syncBomUnits(50L, "㎡", "u");
    }

    @Test void mismatchedBomUnitIsNotAutoSynced() {
        when(masters.otherMaterialReferences(50L)).thenReturn(List.of());
        when(masters.bomReferences(50L)).thenReturn(List.of(Map.of("itemId", 7L, "bomId", 6L, "unit", "㎡")));
        assertThrows(BusinessException.class, () -> service.validateUnitChangeReferences(old(), "PCS", true, "u"));
        verify(masters, never()).syncBomUnits(anyLong(), anyString(), anyString());
    }
}
