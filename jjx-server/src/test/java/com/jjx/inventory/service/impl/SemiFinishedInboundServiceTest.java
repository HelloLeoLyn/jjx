package com.jjx.inventory.service.impl;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.mapper.InventoryInboundItemMapper;
import com.jjx.inventory.mapper.InventoryInboundOrderMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.master.SemiFinishedMaterialService;
import com.jjx.inventory.mapper.InventoryMaterialCategoryMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductStandardProcessMapper;
import com.jjx.inventory.service.InventoryItemService;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.mapper.ProductionOrderMapper;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 半成品入库入参/状态守卫（dev-20261213-025）：不合法工单与数量在写库前阻断。 */
class SemiFinishedInboundServiceTest {

    private final ProductionOrderMapper productionOrderMapper = mock(ProductionOrderMapper.class);
    private final InventoryInboundOrderMapper inboundOrderMapper = mock(InventoryInboundOrderMapper.class);
    private final InventoryInboundItemMapper inboundItemMapper = mock(InventoryInboundItemMapper.class);
    private final InventoryMaterialMapper materialMapper = mock(InventoryMaterialMapper.class);
    private final InventoryItemService inventoryItemService = mock(InventoryItemService.class);
    // Java 25 + ByteBuddy 无法内联 mock 具体类，这里用真实服务 + mock 仓储（本用例不会调用 ensure 内部）
    private final SemiFinishedMaterialService semiMaterialService = new SemiFinishedMaterialService(
            mock(ProductMapper.class), mock(ProductStandardProcessMapper.class),
            mock(InventoryMaterialMapper.class), mock(InventoryMaterialCategoryMapper.class),
            mock(InventoryWarehouseMapper.class));

    private final SemiFinishedInboundService service = new SemiFinishedInboundService(
            productionOrderMapper, inboundOrderMapper, inboundItemMapper, materialMapper,
            inventoryItemService, semiMaterialService);

    private ProductionOrder order(int status) {
        ProductionOrder order = new ProductionOrder();
        order.setOrderId(11L);
        order.setOrderNo("WO-20261213-001");
        order.setProductId(7L);
        order.setOrderStatus(status);
        return order;
    }

    @Test
    void rejectsOrderNotStarted() {
        when(productionOrderMapper.selectById(11L)).thenReturn(order(0));
        assertThrows(BusinessException.class,
                () -> service.createFromProduction(11L, List.of(101L), BigDecimal.TEN, null));
    }

    @Test
    void rejectsNonPositiveQuantity() {
        when(productionOrderMapper.selectById(11L)).thenReturn(order(7));
        assertThrows(BusinessException.class,
                () -> service.createFromProduction(11L, List.of(101L), BigDecimal.ZERO, null));
    }

    @Test
    void rejectsMissingOrder() {
        when(productionOrderMapper.selectById(99L)).thenReturn(null);
        assertThrows(BusinessException.class,
                () -> service.createFromProduction(99L, List.of(101L), BigDecimal.ONE, null));
    }
}
