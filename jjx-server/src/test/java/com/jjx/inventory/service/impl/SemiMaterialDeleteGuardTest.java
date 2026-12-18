package com.jjx.inventory.service.impl;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jjx.common.exception.BusinessException;
import com.jjx.event.EventPublisher;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryMaterialCategory;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryStockMapper;
import com.jjx.inventory.mapper.InventoryTransactionMapper;
import com.jjx.inventory.service.InventoryMaterialCategoryService;
import com.jjx.purchase.mapper.PurchaseOrderItemMapper;
import com.jjx.sales.mapper.SalesOrderProductMapper;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.system.service.ISysTagService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 半成品删除护栏（dev-20261218-006）：有库存或流水时禁止删除，只能停用。 */
class SemiMaterialDeleteGuardTest {

    private final InventoryMaterialMapper materialMapper = mock(InventoryMaterialMapper.class);
    private final InventoryMaterialCategoryService categoryService = mock(InventoryMaterialCategoryService.class);
    private final InventoryStockMapper stockMapper = mock(InventoryStockMapper.class);
    private final InventoryTransactionMapper transactionMapper = mock(InventoryTransactionMapper.class);
    private final ISysTagService tagService = mock(ISysTagService.class);

    private final InventoryMaterialServiceImpl service = new InventoryMaterialServiceImpl(
            materialMapper, categoryService, mock(EventPublisher.class), stockMapper,
            null, null, null, mock(PurchaseOrderItemMapper.class), mock(SalesOrderProductMapper.class),
            mock(ProductionOrderMapper.class), tagService);

    private InventoryMaterial material(long id, long categoryId, String code) {
        InventoryMaterial material = new InventoryMaterial();
        material.setMaterialId(id);
        material.setCategoryId(categoryId);
        material.setMaterialCode(code);
        material.setMaterialName("半成品");
        return material;
    }

    private InventoryMaterialCategory category(String path) {
        InventoryMaterialCategory category = new InventoryMaterialCategory();
        category.setCategoryId(14L);
        category.setCategoryPath(path);
        return category;
    }

    @BeforeEach
    void setUp() {
        service.setTransactionMapper(transactionMapper);
        when(categoryService.getById(14L)).thenReturn(category("SEMI"));
        when(categoryService.getById(18L)).thenReturn(category("RAW/RAW_BASE"));
    }

    @Test
    void semiWithStockCannotBeDeleted() {
        when(materialMapper.selectById(1L)).thenReturn(material(1L, 14L, "SFG-GF-1-101"));
        when(stockMapper.selectCount(any())).thenReturn(1L);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.deleteWithCheck(1L));
        assertTrue(ex.getMessage().contains("停用"));
    }

    @Test
    void semiWithTransactionCannotBeDeleted() {
        when(materialMapper.selectById(2L)).thenReturn(material(2L, 14L, "SFG-GF-2-101"));
        when(stockMapper.selectCount(any())).thenReturn(0L);
        when(transactionMapper.selectCount(any())).thenReturn(1L);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.deleteWithCheck(2L));
        assertTrue(ex.getMessage().contains("流水"));
    }

    @Test
    void semiWithoutStockOrTransactionCanBeDeleted() {
        when(materialMapper.selectById(3L)).thenReturn(material(3L, 14L, "SFG-GF-3-101"));
        when(stockMapper.selectCount(any())).thenReturn(0L);
        when(transactionMapper.selectCount(any())).thenReturn(0L);
        when(materialMapper.deleteById(3L)).thenReturn(1);
        assertTrue(service.deleteWithCheck(3L));
    }
}
