package com.jjx.inventory;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import com.jjx.inventory.service.impl.InventorySlotNoService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 格内序号规则（dev-20261213-017）：1-99、同格唯一、取号顺延、0 结存不占号。
 * 真实 MySQL 唯一键与移库取号见 InventorySlotNoMysqlTest。
 */
class InventorySlotNoServiceTest {

    @BeforeAll
    static void initTableInfo() {
        // 纯单测没有 MyBatis 会话，LambdaQueryWrapper 需要实体列缓存
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""),
                InventoryStockItem.class);
    }

    private final InventoryStockItemMapper stocks = mock(InventoryStockItemMapper.class);
    private final InventorySlotNoService service = new InventorySlotNoService(stocks);

    private static InventoryStockItem row(Long locationId, Integer slotNo) {
        var row = new InventoryStockItem();
        row.setItemId(100L + (slotNo == null ? 0 : slotNo));
        row.setWarehouseId(1L);
        row.setLocationId(locationId);
        row.setSlotNo(slotNo);
        row.setMaterialCode("M1");
        row.setMaterialName("测试料");
        row.setBatchNo("B1");
        row.setQuantity(new BigDecimal("5"));
        row.setStatus(1);
        return row;
    }

    private void used(InventoryStockItem... rows) {
        when(stocks.selectList(any())).thenReturn(List.of(rows));
    }

    @Test
    void slotMustBeBetweenOneAndNinetyNine() {
        assertEquals(1, service.requireValid(1));
        assertEquals(99, service.requireValid(99));
        assertNull(service.requireValid(null));
        assertThrows(BusinessException.class, () -> service.requireValid(0));
        assertThrows(BusinessException.class, () -> service.requireValid(100));
        assertThrows(BusinessException.class, () -> service.requireValid(-3));
    }

    @Test
    void nextFreeSkipsSlotsAlreadyUsedInSameCell() {
        used(row(5L, 1), row(5L, 3));
        assertEquals(2, service.nextFree(5L, null));
    }

    @Test
    void nextFreeFailsWhenOneToNinetyNineExhausted() {
        List<InventoryStockItem> rows = new ArrayList<>();
        for (int i = 1; i <= 99; i++) rows.add(row(5L, i));
        when(stocks.selectList(any())).thenReturn(rows);
        BusinessException error = assertThrows(BusinessException.class, () -> service.nextFree(5L, null));
        assertTrue(error.getMessage().contains("1-99"));
    }

    @Test
    void duplicateSlotInSameCellIsRejected() {
        used(row(5L, 4));
        BusinessException error = assertThrows(BusinessException.class, () -> service.requireFree(5L, 4, null));
        assertTrue(error.getMessage().contains("已被占用"));
    }

    @Test
    void sameSlotInAnotherCellIsAllowed() {
        when(stocks.selectList(any())).thenReturn(List.of());
        assertEquals(4, service.requireFree(6L, 4, null));
        assertNull(service.requireFree(7L, null, null));
    }

    @Test
    void existingRowKeepsItsSlotAndCannotBeSilentlyRelabelled() {
        var existing = row(5L, 2);
        used();
        service.applyRequested(existing, 5L, 2); // 同号幂等，不写库
        verify(stocks, never()).update(any(), any());
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.applyRequested(existing, 5L, 7));
        assertTrue(error.getMessage().contains("已有格内序号 2"));
    }

    @Test
    void unnumberedRowTakesRequestedSlot() {
        var existing = row(5L, null);
        used();
        when(stocks.update(isNull(), any())).thenReturn(1);
        service.applyRequested(existing, 5L, 3);
        assertEquals(3, existing.getSlotNo());
        verify(stocks).update(isNull(), any());
    }

    @Test
    void cancelRestoreDoesNotStealSlotAlreadyTaken() {
        var row = row(5L, null);
        used(row(5L, 3));
        service.restore(row, 3);
        assertNull(row.getSlotNo());
        verify(stocks, never()).update(any(), any());
    }

    @Test
    void occupancyListsSlotAndBatchForPicker() {
        when(stocks.selectList(any())).thenReturn(List.of(row(5L, 1), row(5L, 2)));
        var rows = service.occupancy(5L);
        assertEquals(2, rows.size());
        assertEquals(1, rows.get(0).get("slotNo"));
        assertEquals("M1", rows.get(0).get("materialCode"));
        assertTrue(service.occupancy(null).isEmpty());
    }
}
