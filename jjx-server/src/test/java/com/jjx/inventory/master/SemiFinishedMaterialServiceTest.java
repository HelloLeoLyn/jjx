package com.jjx.inventory.master;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jjx.common.exception.BusinessException;
import com.jjx.common.enums.StatusEnum;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryMaterialCategory;
import com.jjx.inventory.domain.InventoryWarehouse;
import com.jjx.inventory.mapper.InventoryMaterialCategoryMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.domain.entity.ProductStandardProcess;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductStandardProcessMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 半成品档案按需建档（dev-20261213-021）：命中复用、未命中新建、停用项目阻断。 */
class SemiFinishedMaterialServiceTest {

    private final ProductMapper productMapper = mock(ProductMapper.class);
    private final ProductStandardProcessMapper processMapper = mock(ProductStandardProcessMapper.class);
    private final InventoryMaterialMapper materialMapper = mock(InventoryMaterialMapper.class);
    private final InventoryMaterialCategoryMapper categoryMapper = mock(InventoryMaterialCategoryMapper.class);
    private final InventoryWarehouseMapper warehouseMapper = mock(InventoryWarehouseMapper.class);

    private final SemiFinishedMaterialService service = new SemiFinishedMaterialService(
            productMapper, processMapper, materialMapper, categoryMapper, warehouseMapper);

    private Product product() {
        Product product = new Product();
        product.setProductId(7L);
        product.setProductCode("GF-187");
        product.setProductName("GF-187 成品");
        return product;
    }

    private ProductStandardProcess process(long id, String code, String name, int enabled) {
        ProductStandardProcess process = new ProductStandardProcess();
        process.setProcessId(id);
        process.setProcessCode(code);
        process.setProcessName(name);
        process.setIsEnabled(enabled);
        return process;
    }

    private void stubCommon(ProductStandardProcess... processes) {
        when(productMapper.selectById(7L)).thenReturn(product());
        when(processMapper.selectBatchIds(anyList())).thenReturn(List.of(processes));
    }

    @Test
    void createsDeterministicCodeWhenAbsent() {
        stubCommon(process(101L, "SP-101", "面板", 1), process(103L, "SP-103", "面板隔片", 1));
        when(materialMapper.selectOne(any())).thenReturn(null);
        InventoryMaterialCategory semi = new InventoryMaterialCategory();
        semi.setCategoryId(14L);
        when(categoryMapper.selectOne(any())).thenReturn(semi);
        InventoryWarehouse semiWh = new InventoryWarehouse();
        semiWh.setWarehouseId(4L);
        semiWh.setWarehouseName("半成品仓库");
        when(warehouseMapper.selectList(any())).thenReturn(List.of(semiWh));

        SemiFinishedMaterialService.EnsureResult result = service.ensure(7L, List.of(103L, 101L));

        assertTrue(result.created());
        assertEquals("SFG-GF-187-101-103", result.materialCode());
        assertEquals("GF-187 面板+面板隔片", result.materialName());

        ArgumentCaptor<InventoryMaterial> captor = ArgumentCaptor.forClass(InventoryMaterial.class);
        verify(materialMapper).insert(captor.capture());
        InventoryMaterial inserted = captor.getValue();
        assertEquals(14L, inserted.getCategoryId());
        assertEquals(4L, inserted.getDefaultWarehouseId(), "半成品默认仓应落半成品仓");
        assertEquals("PCS", inserted.getUnit());
        assertTrue(Boolean.TRUE.equals(inserted.getBatchControl()));
    }

    @Test
    void reusesExistingMaterial() {
        stubCommon(process(101L, "SP-101", "面板", 1));
        InventoryMaterial existing = new InventoryMaterial();
        existing.setMaterialId(88L);
        existing.setMaterialCode("SFG-GF-187-101");
        existing.setMaterialName("GF-187 面板");
        existing.setStatus(StatusEnum.NORMAL.getCode());
        when(materialMapper.selectOne(any())).thenReturn(existing);

        SemiFinishedMaterialService.EnsureResult result = service.ensure(7L, List.of(101L));

        assertFalse(result.created());
        assertEquals(88L, result.materialId());
        verify(materialMapper, never()).insert(any(InventoryMaterial.class));
    }

    @Test
    void rejectsDisabledProject() {
        stubCommon(process(101L, "SP-101", "面板", 0));
        assertThrows(BusinessException.class, () -> service.ensure(7L, List.of(101L)));
    }

    @Test
    void rejectsDisabledExistingMaterialBeforeAnyInboundReferenceCanBeCreated() {
        stubCommon(process(101L, "SP-101", "面板", 1));
        InventoryMaterial existing = new InventoryMaterial();
        existing.setMaterialId(88L);
        existing.setMaterialCode("SFG-GF-187-101");
        existing.setStatus(StatusEnum.DISABLE.getCode());
        when(materialMapper.selectOne(any())).thenReturn(existing);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.ensure(7L, List.of(101L)));

        assertTrue(error.getMessage().contains("启用后再入库"));
        verify(materialMapper, never()).insert(any(InventoryMaterial.class));
        org.mockito.Mockito.verifyNoInteractions(categoryMapper, warehouseMapper);
    }

    @Test
    void rejectsEmptyProjectSet() {
        stubCommon();
        assertThrows(BusinessException.class, () -> service.ensure(7L, List.of()));
    }
}
