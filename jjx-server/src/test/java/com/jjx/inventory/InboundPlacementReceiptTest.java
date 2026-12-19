package com.jjx.inventory;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.util.UnitCodes;
import com.jjx.inventory.service.impl.InventoryRollServiceImpl;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 隔离H2真实入库调用：米与面积分开，原收货数量与流水保持各自基本单位。 */
class InboundPlacementReceiptTest extends RollFixture {
    @Test void metrePurchaseNoLongerComparesSquareMetresWithMetres(){
        materials.selectById(11L).setUnit(UnitCodes.M);inventoryItems.selectById(31L).setUnit(UnitCodes.M);
        var item=purchaseReceipt("100","100");item.setUnit(UnitCodes.M);item.setRollNo("METRE-ROLL");item.setRollWidthMm(bd("195"));item.setRollLengthM(bd("100"));inItems.updateById(item);
        assertTrue(inbound.confirm(item.getInboundId(),1L,"test"));
        eq("100",balance());eq("100",txs.selectList(null).getFirst().getQuantity());eq("100",inItems.selectById(item.getItemId()).getQuantity());
        assertTrue(ins.selectById(item.getInboundId()).getRemark().contains("实测面积=19.5㎡"));eq("100",jdbc.queryForObject("SELECT SUM(quantity) FROM inventory_transaction",java.math.BigDecimal.class));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_item s LEFT JOIN (SELECT stock_item_id,SUM(quantity) q FROM inventory_transaction GROUP BY stock_item_id) t ON t.stock_item_id=s.item_id WHERE s.quantity<>COALESCE(t.q,0)",Integer.class));
    }
    @Test void realMetreMismatchStillRejectsAndRollsBack(){
        materials.selectById(11L).setUnit(UnitCodes.M);inventoryItems.selectById(31L).setUnit(UnitCodes.M);
        var item=purchaseReceipt("100","100");item.setUnit(UnitCodes.M);item.setRollNo("BAD-LENGTH");item.setRollWidthMm(bd("195"));item.setRollLengthM(bd("80"));inItems.updateById(item);
        var error=assertThrows(BusinessException.class,()->inbound.confirm(item.getInboundId(),1L,"test"));assertTrue(error.getMessage().contains("80M"));
        assertEquals(0,stocks.selectCount(null));assertEquals(0,txs.selectCount(null));eq("0",inItems.selectById(item.getItemId()).getPostedQuantity());
    }
    @Test void squareMetreToleranceBoundaryRemainsFivePercent(){
        assertDoesNotThrow(()->InventoryRollServiceImpl.areaToleranceRemark(bd("95"),bd("100")));
        assertThrows(BusinessException.class,()->InventoryRollServiceImpl.areaToleranceRemark(bd("94.9999"),bd("100")));
        assertTrue(InventoryRollServiceImpl.receiptToleranceRemark(bd("100"),bd("100"),UnitCodes.M).contains("100M"));
    }
    @Test void oneReceiptCanContainMetresAndAreaWithoutAddingTheirUnits(){
        materials.selectById(11L).setUnit(UnitCodes.M);inventoryItems.selectById(31L).setUnit(UnitCodes.M);
        var metre=purchaseReceipt("100","100");metre.setUnit(UnitCodes.M);metre.setRollNo("M-ROW");metre.setRollWidthMm(bd("195"));metre.setRollLengthM(bd("100"));inItems.updateById(metre);
        var material=new com.jjx.inventory.domain.InventoryMaterial();material.setMaterialId(12L);material.setMaterialCode("AREA");material.setUnit(UnitCodes.SQM);material.setWidthMm(bd("300"));
        org.mockito.Mockito.when(materials.selectById(12L)).thenReturn(material);
        var identity=new com.jjx.inventory.domain.InventoryItem();identity.setInventoryItemId(32L);identity.setItemType(com.jjx.inventory.enums.InventoryItemTypeEnum.MATERIAL.getCode());identity.setSourceId(12L);identity.setItemCode("AREA");identity.setUnit(UnitCodes.SQM);
        org.mockito.Mockito.when(inventoryItems.selectById(32L)).thenReturn(identity);
        var area=new com.jjx.inventory.domain.InventoryInboundItem();area.setInboundId(metre.getInboundId());area.setInventoryItemId(32L);area.setMaterialId(12L);area.setMaterialCode("AREA");area.setMaterialName("面积料");area.setUnit(UnitCodes.SQM);area.setQuantity(bd("30"));area.setAcceptedQuantity(bd("30"));area.setPostedQuantity(bd("0"));area.setRollNo("AREA-ROW");area.setRollWidthMm(bd("300"));area.setRollLengthM(bd("100"));area.setBatchNo("AREA-B");area.setUnitPrice(bd("1"));area.setLotId(900L);inItems.insert(area);
        assertTrue(inbound.confirm(metre.getInboundId(),1L,"test"));
        eq("100",stocks.selectList(null).stream().filter(stock->stock.getInventoryItemId()==31L).findFirst().orElseThrow().getQuantity());
        eq("30",stocks.selectList(null).stream().filter(stock->stock.getInventoryItemId()==32L).findFirst().orElseThrow().getQuantity());
        String trace=ins.selectById(metre.getInboundId()).getRemark();assertTrue(trace.contains("100M"));assertTrue(trace.contains("30㎡"));
    }

}
