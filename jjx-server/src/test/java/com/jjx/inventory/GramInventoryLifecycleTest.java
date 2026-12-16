package com.jjx.inventory;

import com.jjx.inventory.domain.*;
import com.jjx.inventory.dto.vo.StockVO;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.measurement.*;
import com.jjx.inventory.service.impl.InventoryMeasurementSnapshotService;
import com.jjx.inventory.service.impl.InventoryStockMeasurement;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** 油墨重量物料：库存/实物 G、采购/计价 KG，固定 1 KG=1000 G；入库/出库/余额均按 G 记账。 */
class GramInventoryLifecycleTest extends RollFixture {
    @Test void gramMaterialInboundAndOutboundPostGramsWithKilogramValuation() {
        var material=materials.selectById(11L);material.setUnit("G");
        var ii=inventoryItems.selectById(31L);ii.setUnit("G");
        var policy=new MeasurementPolicy("G","KG",MeasurementPolicy.Mode.GRAM_KILOGRAM,null);
        String snapshot=InventoryMeasurementSnapshotService.freeze(policy,MeasurementCalculator.calculate(policy,
            new MeasurementInput(bd("1000"),null,null,null,null,null,null)));
        var header=new InventoryInboundOrder();
        header.setInboundNo("IN-G-1");header.setInboundType("other");header.setSourceType("other");
        header.setWarehouseId(2L);header.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        header.setInboundDate(LocalDate.now());
        ins.insert(header);
        var inboundItem=new InventoryInboundItem();
        inboundItem.setInboundId(header.getInboundId());inboundItem.setInventoryItemId(31L);inboundItem.setMaterialId(11L);
        inboundItem.setMaterialCode("AUX-TEST");inboundItem.setMaterialName("油墨");
        inboundItem.setUnit("G");inboundItem.setQuantity(bd("1000"));inboundItem.setUnitPrice(bd("0.05"));
        inboundItem.setBatchNo("G-BATCH");inboundItem.setLocationId(20L);inboundItem.setMeasurementSnapshot(snapshot);
        inItems.insert(inboundItem);
        assertTrue(inbound.confirm(header.getInboundId(),1L,"test"));
        var line=inItems.selectByInboundId(header.getInboundId()).get(0);
        assertEquals("G",line.getUnit());eq("1000",line.getQuantity());
        long stockId=jdbc.queryForObject("SELECT item_id FROM inventory_stock_item WHERE inventory_item_id=31",Long.class);
        eq("1000",stocks.selectById(stockId).getQuantity());
        var inboundVo=new StockVO();inboundVo.setUnit("G");inboundVo.setTotalQuantity(bd("1000"));
        InventoryStockMeasurement.enrich(inboundVo,material,List.of(stocks.selectById(stockId)));
        assertEquals("G",inboundVo.getPhysicalUnit());assertEquals("KG",inboundVo.getPriceUnit());
        eq("1000",inboundVo.getPhysicalQuantity());eq("1",inboundVo.getPriceQuantity());
        var outHeader=new InventoryOutboundOrder();
        outHeader.setOutboundNo("OUT-G-1");outHeader.setOutboundType("other");outHeader.setSourceType("other");
        outHeader.setWarehouseId(2L);outHeader.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        outs.insert(outHeader);
        var outLine=new InventoryOutboundItem();
        outLine.setOutboundId(outHeader.getOutboundId());outLine.setInventoryItemId(31L);outLine.setMaterialId(11L);
        outLine.setMaterialCode("AUX-TEST");outLine.setMaterialName("油墨");
        outLine.setUnit("G");outLine.setQuantity(bd("400"));
        outItems.insert(outLine);
        assertTrue(outbound.confirm(outHeader.getOutboundId(),1L,"test"));
        var remaining=stocks.selectById(stockId);eq("600",remaining.getQuantity());
        var afterVo=new StockVO();afterVo.setUnit("G");afterVo.setTotalQuantity(bd("600"));
        InventoryStockMeasurement.enrich(afterVo,material,List.of(remaining));
        assertEquals("G",afterVo.getPhysicalUnit());assertEquals("KG",afterVo.getPriceUnit());
        eq("600",afterVo.getPhysicalQuantity());eq("0.6",afterVo.getPriceQuantity());
        consistent();
    }
}
