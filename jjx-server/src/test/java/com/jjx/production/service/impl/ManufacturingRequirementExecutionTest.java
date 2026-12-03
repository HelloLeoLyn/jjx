package com.jjx.production.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.production.domain.dto.*;
import com.jjx.production.enums.ManufacturingRequirementEnums.*;
import com.jjx.purchase.domain.entity.PurchaseOrderItem;
import com.jjx.purchase.domain.entity.PurchaseSupplier;
import com.jjx.purchase.domain.dto.*;
import com.jjx.purchase.mapper.*;
import com.jjx.purchase.service.impl.PurchaseOrderServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 真实需求聚合/事务，原开单服务用替身写隔离单据；不冒充原审批或真实生产验收。 */
class ManufacturingRequirementExecutionTest extends AbstractManufacturingRequirementConfirmationTest {
    ProductionOrderServiceImpl production;
    PurchaseOrderServiceImpl purchasing;
    PurchaseOrderItemMapper purchaseItems;
    PurchaseSupplierMapper suppliers;
    ManufacturingRequirementExecutionService executions;
    @BeforeEach void setupExecution() {
        production=mock(ProductionOrderServiceImpl.class);purchasing=mock(PurchaseOrderServiceImpl.class);
        purchaseItems=mock(PurchaseOrderItemMapper.class);suppliers=mock(PurchaseSupplierMapper.class);
        executions=proxy(new ManufacturingRequirementExecutionService(confirmations,repository,mapper,production,purchasing,purchaseItems,suppliers,allocations));
        when(production.createOrder(any())).thenAnswer(inv->{
            ProductionOrderCreateDTO dto=inv.getArgument(0);
            db.update("INSERT INTO production_order(order_id,order_no,order_type,order_status,approval_status,bom_id,product_unit,planned_quantity,finished_quantity,plan_end_date) VALUES(9000,?,'WORK_ORDER',0,0,?,?,?,0,?)",
                    dto.getOrderNo(),dto.getBomId(),dto.getProductUnit(),dto.getPlannedQuantity(),dto.getPlanEndDate());return 9000L;
        });
    }
    RequirementExecutionRequest productionRequest() {
        var result=new RequirementExecutionRequest();result.setActionKey("production-action");result.setNodeKey("NODE:1");
        var dto=new ProductionOrderCreateDTO();dto.setOrderNo("WO-TEST");dto.setPlanStartDate(DEMAND_DATE.minusDays(2));dto.setPlanEndDate(DEMAND_DATE);
        dto.setPlannedQuantity(new BigDecimal("60"));dto.setProductId(999L);result.setProduction(dto);return result;
    }
    @Test void createsProduction80OnceWithoutDeductingFinished20Again() {
        var confirmed=confirmations.confirm(request("execute-production"));var command=productionRequest();
        var first=executions.create(confirmed.request().getId(),DocumentType.PRODUCTION,command);
        var replay=executions.create(confirmed.request().getId(),DocumentType.PRODUCTION,command);
        assertEquals(first.getId(),replay.getId());assertEquals(0,first.getQuantity().compareTo(new BigDecimal("80")));
        verify(production,times(1)).createOrder(argThat(dto->dto.getPlannedQuantity().compareTo(new BigDecimal("80"))==0&&dto.getProductId()==1L&&dto.getBomId()==10L));
        assertEquals(1,count("manufacturing_requirement_execution"));
        assertEquals(RequirementStatus.CONFIRMED,confirmations.revalidate(confirmed.request().getId()).request().getStatus());
        assertEquals(confirmed.request().getId(),executions.source(DocumentType.PRODUCTION,9000L).getRequirementId());
        assertTrue(repository.allocations(confirmed.request().getId()).stream().anyMatch(a->a.getSupplyType()==SupplyType.PRODUCTION&&"FULFILLMENT".equals(a.getNodeKey())));
    }
    @Test void failedLinkInsertRollsBackDocumentAndFutureAllocation() {
        var confirmed=confirmations.confirm(request("execute-rollback"));int before=count("manufacturing_requirement_allocation");
        db.execute("ALTER TABLE manufacturing_requirement_execution ADD CONSTRAINT ck_test_link CHECK(document_id<>9000)");
        assertThrows(RuntimeException.class,()->executions.create(confirmed.request().getId(),DocumentType.PRODUCTION,productionRequest()));
        assertEquals(0,count("production_order"));assertEquals(0,count("manufacturing_requirement_execution"));assertEquals(before,count("manufacturing_requirement_allocation"));
    }
    @Test void changedBomAndCancelledRequirementCannotGenerateOrders() {
        var confirmed=confirmations.confirm(request("execute-invalid"));
        db.update("UPDATE engineering_bom_item SET base_qty=2 WHERE item_id=101");
        assertThrows(BusinessException.class,()->executions.create(confirmed.request().getId(),DocumentType.PRODUCTION,productionRequest()));
        db.update("UPDATE engineering_bom_item SET base_qty=1 WHERE item_id=101");confirmations.cancel(confirmed.request().getId(),"业务取消");
        assertThrows(BusinessException.class,()->executions.create(confirmed.request().getId(),DocumentType.PRODUCTION,productionRequest()));verifyNoInteractions(production);
    }
    @Test void createsPurchaseFromFrozenGapAndLinksDraftWithoutClaimingApprovedSupply() {
        db.update("UPDATE inventory_stock_item SET quantity=0 WHERE item_id=2");stockSummary.refreshSummaryByInventoryItemId(1100L);
        var confirmed=confirmations.confirm(request("execute-purchase"));
        var supplier=new PurchaseSupplier();supplier.setSupplierId(7L);supplier.setSupplierName("供方");supplier.setStatus(1);when(suppliers.selectById(7L)).thenReturn(supplier);
        when(purchasing.insertOrder(any())).thenAnswer(inv->{
            PurchaseOrderDTO dto=inv.getArgument(0);dto.setOrderId(9001L);dto.setOrderNo("PO-TEST");
            db.update("INSERT INTO purchase_order(order_id,order_no,approval_status,receipt_status,expected_delivery_date) VALUES(9001,'PO-TEST',1,1,?)",DEMAND_DATE);
            var item=dto.getItems().getFirst();db.update("INSERT INTO purchase_order_item(item_id,order_id,material_id,quantity,received_quantity,unit) VALUES(9002,9001,?,?,0,?)",item.getMaterialId(),item.getQuantity(),item.getUnit());return 1;
        });
        var item=new PurchaseOrderItem();item.setItemId(9002L);item.setQuantity(new BigDecimal("80"));item.setUnit("PCS");when(purchaseItems.selectItemsByOrderId(9001L)).thenReturn(List.of(item));
        var command=new RequirementExecutionRequest();command.setActionKey("purchase-action");command.setNodeKey("BUY:100");
        var dto=new PurchaseOrderDTO();dto.setSupplierId(7L);dto.setOrderDate(DEMAND_DATE.minusDays(1));dto.setExpectedDeliveryDate(DEMAND_DATE);
        var inputItem=new PurchaseOrderItemDTO();inputItem.setQuantity(BigDecimal.ONE);dto.setItems(List.of(inputItem));command.setPurchase(dto);
        var linked=executions.create(confirmed.request().getId(),DocumentType.PURCHASE,command);
        assertEquals(0,linked.getQuantity().compareTo(new BigDecimal("80")));assertEquals(9001L,linked.getDocumentId());
        var line=line(preview(1L,null),100L);assertEquals(0,line.getPurchaseSupply().signum());assertEquals(0,line.getPlannedPurchaseSupply().compareTo(new BigDecimal("80")));
        allocations.invalidateSourceOrder(SupplyType.PURCHASE,9001L,"来源采购草稿取消");
        assertEquals(RequirementStatus.INVALIDATED,repository.request(confirmed.request().getId()).getStatus());assertEquals(0,reserved(1).signum());
    }
}
