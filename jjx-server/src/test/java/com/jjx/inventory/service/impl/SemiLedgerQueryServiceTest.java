package com.jjx.inventory.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jjx.inventory.domain.InventoryItem;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryMaterialCategory;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.domain.InventoryTransaction;
import com.jjx.inventory.dto.vo.SemiLedgerRowVO;
import com.jjx.inventory.mapper.InventoryItemMapper;
import com.jjx.inventory.mapper.InventoryMaterialCategoryMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import com.jjx.inventory.mapper.InventoryStorageLocationMapper;
import com.jjx.inventory.mapper.InventoryTransactionMapper;
import com.jjx.product.mapper.ProductMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 半成品台账（dev-20261213-026）：期初 = 结存 − 收 + 发。 */
class SemiLedgerQueryServiceTest {

    private final InventoryMaterialCategoryMapper categoryMapper = mock(InventoryMaterialCategoryMapper.class);
    private final InventoryMaterialMapper materialMapper = mock(InventoryMaterialMapper.class);
    private final InventoryItemMapper itemMapper = mock(InventoryItemMapper.class);
    private final InventoryStockItemMapper stockItemMapper = mock(InventoryStockItemMapper.class);
    private final InventoryTransactionMapper transactionMapper = mock(InventoryTransactionMapper.class);
    private final InventoryStorageLocationMapper locationMapper = mock(InventoryStorageLocationMapper.class);
    private final ProductMapper productMapper = mock(ProductMapper.class);

    private final SemiLedgerQueryService service = new SemiLedgerQueryService(
            categoryMapper, materialMapper, itemMapper, stockItemMapper, transactionMapper,
            locationMapper, productMapper);

    private InventoryTransaction tx(String qty, LocalDateTime time) {
        InventoryTransaction tx = new InventoryTransaction();
        tx.setInventoryItemId(500L);
        tx.setQuantity(new BigDecimal(qty));
        tx.setTransactionTime(time);
        return tx;
    }

    @Test
    void openingIsClosingMinusInboundPlusOutbound() {
        InventoryMaterialCategory category = new InventoryMaterialCategory();
        category.setCategoryId(14L);
        category.setCategoryPath("SEMI");
        when(categoryMapper.selectList(any())).thenReturn(List.of(category));

        InventoryMaterial material = new InventoryMaterial();
        material.setMaterialId(77L);
        material.setMaterialCode("SFG-GF-187-101");
        material.setMaterialName("GF-187 面板");
        material.setUnit("PCS");
        when(materialMapper.selectList(any())).thenReturn(List.of(material));

        InventoryItem item = new InventoryItem();
        item.setInventoryItemId(500L);
        item.setItemType("MATERIAL");
        item.setSourceId(77L);
        when(itemMapper.selectList(any())).thenReturn(List.of(item));

        InventoryStockItem stock = new InventoryStockItem();
        stock.setInventoryItemId(500L);
        stock.setQuantity(new BigDecimal("100"));
        stock.setStatus(1);
        when(stockItemMapper.selectList(any())).thenReturn(List.of(stock));

        when(transactionMapper.selectList(any())).thenReturn(List.of(
                tx("30", LocalDateTime.now().minusDays(2)),
                tx("-10", LocalDateTime.now().minusDays(1))));
        when(productMapper.selectBatchIds(any())).thenReturn(List.of());

        List<SemiLedgerRowVO> rows = service.ledger(LocalDate.now().minusDays(30), LocalDate.now(), null);

        assertEquals(1, rows.size());
        SemiLedgerRowVO row = rows.get(0);
        assertEquals(0, new BigDecimal("100").compareTo(row.getClosing()));
        assertEquals(0, new BigDecimal("30").compareTo(row.getInboundQuantity()));
        assertEquals(0, new BigDecimal("10").compareTo(row.getOutboundQuantity()));
        assertEquals(0, new BigDecimal("80").compareTo(row.getOpening()));
    }

    @Test
    void emptyWhenNoSemiCategory() {
        when(categoryMapper.selectList(any())).thenReturn(List.of());
        assertEquals(0, service.ledger(null, null, null).size());
    }
}
