package com.jjx.inventory.location;
import com.jjx.common.util.UnitCodes;
import com.jjx.inventory.domain.*;
import com.jjx.inventory.mapper.*;
import com.jjx.inventory.service.InventoryRollService;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InboundPlacementPreviewTest {
    @Test void quantityAndUnitComeFromReceiptAndMetresAreNotArea(){
        var orders=mock(InventoryInboundOrderMapper.class);var items=mock(InventoryInboundItemMapper.class);var rolls=mock(InventoryRollService.class);var placement=mock(LocationPlacementService.class);
        var order=new InventoryInboundOrder();order.setInboundId(1L);order.setWarehouseId(2L);order.setSourceType("PURCHASE");order.setSourceId(9L);when(orders.selectById(1L)).thenReturn(order);
        var item=new InventoryInboundItem();item.setItemId(3L);item.setMaterialCode("M1");item.setUnit(UnitCodes.M);item.setQuantity(new BigDecimal("100"));item.setAcceptedQuantity(new BigDecimal("100"));item.setRollNo("R1");item.setRollWidthMm(new BigDecimal("310"));item.setRollLengthM(new BigDecimal("100"));when(items.selectByInboundId(1L)).thenReturn(List.of(item));when(rolls.area(item.getRollWidthMm(),item.getRollLengthM())).thenReturn(new BigDecimal("31"));
        when(placement.check(anyList())).thenReturn(new LocationPlacementService.PlanCheck(true,List.of(),null));
        var service=new InboundPlacementPreview(orders,items,rolls,placement);
        var result=service.preview(List.of(new InboundPlacementPreview.Selection(1L,List.of(new InboundPlacementPreview.ItemLocation(3L,4L)))));
        assertEquals(new BigDecimal("100"),result.incoming().getFirst().quantity());assertEquals("M",result.incoming().getFirst().unit());assertEquals(4L,result.incoming().getFirst().locationId());
        assertEquals(new BigDecimal("31"),result.measurements().getFirst().area());assertEquals("",result.measurements().getFirst().problem());
        verify(orders).selectById(1L);verify(items).selectByInboundId(1L);verify(rolls,never()).receiptStocks(any(),any(),any());
    }
    @Test void genuineMeasurementProblemIsAttachedToOriginalLineAndNoReceiptIsWritten(){
        var orders=mock(InventoryInboundOrderMapper.class);var items=mock(InventoryInboundItemMapper.class);var rolls=mock(InventoryRollService.class);var placement=mock(LocationPlacementService.class);
        var order=new InventoryInboundOrder();order.setWarehouseId(2L);order.setSourceType("PURCHASE");order.setSourceId(9L);when(orders.selectById(1L)).thenReturn(order);
        var item=new InventoryInboundItem();item.setItemId(3L);item.setUnit(UnitCodes.SQM);item.setRollNo("R");item.setQuantity(new BigDecimal("100"));item.setAcceptedQuantity(new BigDecimal("100"));item.setRollWidthMm(new BigDecimal("500"));item.setRollLengthM(new BigDecimal("100"));
        when(items.selectByInboundId(1L)).thenReturn(List.of(item));when(rolls.area(any(),any())).thenReturn(new BigDecimal("50"));when(placement.check(anyList())).thenReturn(new LocationPlacementService.PlanCheck(false,List.of(),null));
        var result=new InboundPlacementPreview(orders,items,rolls,placement).preview(List.of(new InboundPlacementPreview.Selection(1L,List.of())));
        assertEquals("1:3",result.measurements().getFirst().key());assertTrue(result.measurements().getFirst().problem().contains("±5%"));verify(rolls,never()).receiptStocks(any(),any(),any());
    }
    @Test void partialAcceptedReceiptUsesSameSourceRuleAndNetQuantityAsPosting(){
        var order=new InventoryInboundOrder();order.setSourceType("other");order.setInboundType("PURCHASE");order.setSourceId(9L);
        var item=new InventoryInboundItem();item.setQuantity(new BigDecimal("100"));item.setAcceptedQuantity(new BigDecimal("40"));item.setPostedQuantity(new BigDecimal("10"));
        assertTrue(com.jjx.inventory.service.impl.InventoryInboundServiceImpl.isPurchaseInbound(order));
        assertEquals(new BigDecimal("30"),com.jjx.inventory.service.impl.InventoryInboundServiceImpl.pendingReceiptQuantity(order,item));
    }

}
