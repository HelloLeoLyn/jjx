package com.jjx.inventory.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jjx.event.EventPublisher;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryStocktakeItem;
import com.jjx.inventory.mapper.InventoryInboundItemMapper;
import com.jjx.inventory.mapper.InventoryInboundOrderMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryOutboundItemMapper;
import com.jjx.inventory.mapper.InventoryOutboundOrderMapper;
import com.jjx.inventory.mapper.InventoryStockMapper;
import com.jjx.inventory.mapper.InventoryStocktakeItemMapper;
import com.jjx.inventory.mapper.InventoryStocktakeOrderMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 盘点按仓预载（dev-20261213-033）：半成品仓只列该仓有库存的物料，数量取该仓合计。 */
class StocktakePreloadByWarehouseTest {

    private final InventoryStocktakeOrderMapper orderMapper = mock(InventoryStocktakeOrderMapper.class);
    private final EventPublisher eventPublisher = mock(EventPublisher.class);
    private final InventoryStocktakeItemMapper itemMapper = mock(InventoryStocktakeItemMapper.class);
    private final InventoryMaterialMapper materialMapper = mock(InventoryMaterialMapper.class);
    private final InventoryStockMapper stockMapper = mock(InventoryStockMapper.class);
    private final RedisSequenceService sequenceService = mock(RedisSequenceService.class);
    private final InventoryInboundOrderMapper inboundOrderMapper = mock(InventoryInboundOrderMapper.class);
    private final InventoryInboundItemMapper inboundItemMapper = mock(InventoryInboundItemMapper.class);
    private final InventoryOutboundOrderMapper outboundOrderMapper = mock(InventoryOutboundOrderMapper.class);
    private final InventoryOutboundItemMapper outboundItemMapper = mock(InventoryOutboundItemMapper.class);
    private final InventoryWarehouseMapper warehouseMapper = mock(InventoryWarehouseMapper.class);

    private final InventoryStocktakeServiceImpl service = new InventoryStocktakeServiceImpl(
            orderMapper, eventPublisher, itemMapper, materialMapper, stockMapper, sequenceService,
            inboundOrderMapper, inboundItemMapper, outboundOrderMapper, outboundItemMapper, warehouseMapper);

    private InventoryMaterial material(long id, String code) {
        InventoryMaterial material = new InventoryMaterial();
        material.setMaterialId(id);
        material.setMaterialCode(code);
        material.setMaterialName("半成品" + id);
        material.setStatus(1);
        material.setStandardPrice(new BigDecimal("2"));
        return material;
    }

    @BeforeEach
    void setUp() {
        when(sequenceService.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenReturn("ST261218001");
    }

    @Test
    void semiWarehouseStocktakePreloadsOnlyMaterialsInThatWarehouse() {
        Map<String, Object> row = new HashMap<>();
        row.put("material_id", 2014L);
        row.put("total_quantity", new BigDecimal("100"));
        when(stockMapper.selectMaterialTotalsByWarehouse(4L)).thenReturn(List.of(row));
        when(materialMapper.selectBatchIds(anyCollection())).thenReturn(List.of(material(2014L, "SFG-GF-001-MEOO-101")));

        Map<String, Object> params = new HashMap<>();
        params.put("warehouseId", 4L);
        params.put("stocktakeType", "full");
        service.create(params);

        ArgumentCaptor<InventoryStocktakeItem> captor = ArgumentCaptor.forClass(InventoryStocktakeItem.class);
        verify(itemMapper).insert(captor.capture());
        InventoryStocktakeItem item = captor.getValue();
        assertEquals(2014L, item.getMaterialId());
        assertEquals(0, new BigDecimal("100").compareTo(item.getSystemQuantity()));
        verify(materialMapper, never()).selectList(any());
        verify(stockMapper, never()).selectByMaterialId(anyLong());
    }
}
