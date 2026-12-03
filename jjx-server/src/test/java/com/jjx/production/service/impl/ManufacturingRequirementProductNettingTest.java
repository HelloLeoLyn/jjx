package com.jjx.production.service.impl;

import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

/** 真实试算与MyBatis SQL，隔离H2；不声称验证了正式业务库或MySQL并发。 */
class ManufacturingRequirementProductNettingTest extends AbstractManufacturingRequirementTest {
    private void productStock(String quantity, String reserved) {
        db.update("INSERT INTO inventory_item VALUES(1001,'PRODUCT',1,'PCS',1,0)");
        db.update("INSERT INTO inventory_stock_item(inventory_item_id,warehouse_id,quantity,reserved_quantity,status) VALUES(1001,1,?,?,1)", quantity, reserved);
    }
    @Test void netsFinishedBeforeExpandingSemiAndRaw() {
        productStock("20", "0");
        addRootLine(101L,200L,"2","make",20L);
        db.update("UPDATE engineering_bom_item SET base_qty=3 WHERE item_id=201");
        db.update("INSERT INTO inventory_stock VALUES(200,70,20)");
        db.update("INSERT INTO inventory_stock VALUES(300,300,50)");
        production(50L,"WO50",20L,"20","0",4,3,DEMAND_DATE,null,null,"PCS");
        purchase(60L,"PO60",3,1,DEMAND_DATE);
        purchaseItem(61L,60L,300L,"40","0","PCS");
        var summary=preview(100L,null);
        assertEquals("80/1",summary.getProductRequirement().getProductionQtyExact());
        assertEquals("80/1",summary.getNodes().getFirst().getExpandQtyExact());
        assertEquals("160/1",line(summary,200L).getLossAppliedQtyExact());
        assertEquals("90/1",line(summary,200L).getMakeGapQtyExact());
        assertEquals("270/1",line(summary,300L).getLossAppliedQtyExact());
        assertEquals("0/1",line(summary,300L).getPurchaseGapQtyExact());
    }
    @Test void occupiedFinishedStockIsNotDeductedTwiceAndAllStockCoverDoesNotCreateRawDemand() {
        productStock("120", "30");
        addRootLine(101L,200L,"2","make",20L);
        var summary=preview(100L,null);
        assertEquals("10/1",summary.getProductRequirement().getProductionQtyExact());
        assertEquals("20/1",line(summary,200L).getLossAppliedQtyExact());
        db.update("UPDATE inventory_stock_item SET quantity=150");
        var covered=preview(100L,null);
        assertEquals("0/1",covered.getProductRequirement().getProductionQtyExact());
        assertTrue(covered.getLines().stream().allMatch(l->l.getGapQtyApprox().signum()==0));
        assertEquals(1,covered.getNodes().size());
    }
    @Test void productAndMaterialNumericIdsCannotShareStock() {
        addRootLine(101L,100L,"1","buy",null);
        db.update("INSERT INTO inventory_item VALUES(1001,'MATERIAL',1,'PCS',1,0)");
        db.update("INSERT INTO inventory_stock_item(inventory_item_id,material_id,warehouse_id,quantity,reserved_quantity,status) VALUES(1001,1,1,999,0,1)");
        assertEquals("100/1",preview(100L,null).getProductRequirement().getProductionQtyExact());
    }
    @Test void warehouseExpiryAndInactiveStockCannotInflateFinishedSupply() {
        productStock("20","0"); addRootLine(101L,100L,"1","buy",null);
        db.update("INSERT INTO inventory_stock_item(inventory_item_id,warehouse_id,quantity,reserved_quantity,status,expiry_date) VALUES(1001,1,300,0,1,DATE '2025-01-01')");
        db.update("INSERT INTO inventory_stock_item(inventory_item_id,warehouse_id,quantity,reserved_quantity,status) VALUES(1001,1,300,0,0),(1001,2,10,0,1)");
        assertEquals("80/1",preview(100L,1L).getProductRequirement().getProductionQtyExact());
        assertEquals("70/1",preview(100L,null).getProductRequirement().getProductionQtyExact());
    }
    @Test void productUnitMismatchAndDisabledIdentityFailClosed() {
        productStock("20","0"); addRootLine(101L,100L,"1","buy",null);
        db.update("UPDATE inventory_item SET unit='KG'");
        assertThrows(BusinessException.class,()->preview(100L,null));
        db.update("UPDATE inventory_item SET unit='PCS',status=0");
        assertThrows(BusinessException.class,()->preview(100L,null));
    }
    @Test void preservesSafeStockAndRepeatedPreviewDoesNotReserve() {
        productStock("20","0"); addRootLine(101L,100L,"1","buy",null);
        db.update("UPDATE inventory_item SET safe_stock=5");
        assertEquals("85/1",preview(100L,null).getProductRequirement().getProductionQtyExact());
        assertEquals("85/1",preview(100L,null).getProductRequirement().getProductionQtyExact());
        assertEquals(0,db.queryForObject("SELECT reserved_quantity FROM inventory_stock_item",BigDecimal.class).signum());
    }
    @Test void mixedMakeAndBuyGapsStaySeparate() {
        addRootLine(101L,200L,"1","make",20L);addRootLine(102L,200L,"2","buy",null);
        var result=line(preview(10L,null),200L);
        assertEquals("10/1",result.getMakeGapQtyExact());
        assertEquals("20/1",result.getPurchaseGapQtyExact());
    }
}
