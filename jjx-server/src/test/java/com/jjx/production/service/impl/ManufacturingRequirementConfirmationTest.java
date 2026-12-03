package com.jjx.production.service.impl;

import com.baomidou.mybatisplus.core.*;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryOutboundOrder;
import com.jjx.inventory.mapper.*;
import com.jjx.production.domain.dto.RequirementConfirmRequest;
import com.jjx.production.enums.ManufacturingRequirementEnums.*;
import com.jjx.production.mapper.*;
import com.jjx.system.utils.SecurityUtils;
import org.apache.ibatis.mapping.Environment;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 真实Mapper+确认/分配实现+Spring事务。默认隔离H2，MySQL子类复用相同行为断言。 */
class ManufacturingRequirementConfirmationTest extends AbstractManufacturingRequirementConfirmationTest {
    @Test void confirmAndReplayPersistOneResultAndReserveActualStock() {
        var input=request("confirm-replay");var first=confirmations.confirm(input);var replay=confirmations.confirm(input);
        assertEquals(first.request().getId(),replay.request().getId());assertEquals(1,count("manufacturing_requirement"));
        assertEquals(2,count("manufacturing_requirement_allocation"));assertEquals("80/1",first.summary().getProductRequirement().getProductionQtyExact());
        assertEquals(0,reserved(1).compareTo(new BigDecimal("20")));assertEquals(0,reserved(2).compareTo(new BigDecimal("80")));
        assertEquals(0,db.queryForObject("SELECT quantity FROM inventory_stock_item WHERE item_id=2",BigDecimal.class).compareTo(new BigDecimal("200")));
    }
    @Test void sameKeyDifferentBodyIsRejectedWithoutChangingOriginal() {
        var input=request("confirm-body");confirmations.confirm(input);input.setQuantity(new BigDecimal("101"));
        assertThrows(BusinessException.class,()->confirmations.confirm(input));assertEquals(1,count("manufacturing_requirement"));assertEquals(2,count("manufacturing_requirement_allocation"));
    }
    @Test void staleSupplyRejectsAndRollsBackProvisionalHeader() {
        var input=request("confirm-stale");db.update("UPDATE inventory_stock_item SET reserved_quantity=1 WHERE item_id=2");stockSummary.refreshSummaryByInventoryItemId(1100L);
        assertThrows(BusinessException.class,()->confirmations.confirm(input));assertEquals(0,count("manufacturing_requirement"));assertEquals(0,reserved(1).signum());
    }
    @Test void allocationInsertFailureRollsBackAllStockAndHeader() {
        var input=request("confirm-rollback");db.execute("ALTER TABLE manufacturing_requirement_allocation ADD CONSTRAINT ck_test_fail CHECK(inventory_item_id<>1100)");
        assertThrows(RuntimeException.class,()->confirmations.confirm(input));assertEquals(0,count("manufacturing_requirement"));assertEquals(0,count("manufacturing_requirement_allocation"));
        assertEquals(0,reserved(1).signum());assertEquals(0,reserved(2).signum());
    }
    @Test void cancellationReleasesOnlyUnconsumedAndKeepsAudit() {
        var detail=confirmations.confirm(request("confirm-cancel"));
        var outbound=new InventoryOutboundOrder();outbound.setSourceType("manufacturing_requirement");outbound.setSourceId(detail.request().getId());
        new TransactionTemplate(transactions).execute(status->{allocations.beforeIssue(outbound,stocks.selectByIdForUpdate(1L),new BigDecimal("5"));return null;});
        confirmations.cancel(detail.request().getId(),"业务取消");confirmations.cancel(detail.request().getId(),"重复取消");
        assertEquals(0,reserved(1).signum());assertEquals(0,reserved(2).signum());
        var row=repository.allocations(detail.request().getId()).stream().filter(a->a.getSourceId()==1L).findFirst().orElseThrow();
        assertEquals(0,row.getConsumedQty().compareTo(new BigDecimal("5")));assertEquals(0,row.getReleasedQty().compareTo(new BigDecimal("15")));
        assertEquals(RequirementStatus.CANCELLED,repository.request(detail.request().getId()).getStatus());
    }
    @Test void differentRequestsCompeteWithoutOverReservation() throws Exception {
        var first=request("concurrent-a");var second=request("concurrent-b");
        var results=parallel(first,second);
        assertEquals(1,results.stream().filter(Boolean::booleanValue).count());assertEquals(1,count("manufacturing_requirement"));
        assertEquals(0,reserved(1).compareTo(new BigDecimal("20")));assertEquals(0,reserved(2).compareTo(new BigDecimal("80")));
    }
    @Test void sameKeyConcurrentReplayHasOneAllocation() throws Exception {
        var input=request("same-key-race");var results=parallel(input,input);
        assertTrue(results.stream().allMatch(Boolean::booleanValue));assertEquals(1,count("manufacturing_requirement"));assertEquals(2,count("manufacturing_requirement_allocation"));
    }
    @Test void sourceCanBeSharedByQuantityAndReceiptsTransferWithoutDoubleCounting() {
        db.update("UPDATE inventory_stock_item SET quantity=0");stockSummary.refreshSummaryByInventoryItemId(1001L);stockSummary.refreshSummaryByInventoryItemId(1100L);
        purchase(50L,"PO50",3,1,DEMAND_DATE);purchaseItem(51L,50L,100L,"100","0","PCS");
        var first=requestForQuantity("share-key-a",30);var firstResult=confirmations.confirm(first);
        var second=requestForQuantity("share-key-b",40);var secondResult=confirmations.confirm(second);
        assertEquals(0,repository.allocated(SupplyType.PURCHASE,51L,AllocationStatus.ACTIVE).compareTo(new BigDecimal("70")));
        db.update("UPDATE purchase_order_item SET received_quantity=40 WHERE item_id=51");
        db.update("INSERT INTO inventory_stock_item(item_id,inventory_item_id,material_id,warehouse_id,location_id,batch_no,material_code,material_name,quantity,reserved_quantity,status) VALUES(3,1100,100,1,1,'RECEIPT','RM100','原料',40,0,1)");
        new TransactionTemplate(transactions).execute(status->{allocations.afterReceipt(SupplyType.PURCHASE,51L,stocks.selectByIdForUpdate(3L),new BigDecimal("40"));return null;});
        assertEquals(0,reserved(3).compareTo(new BigDecimal("40")));
        assertEquals(0,repository.allocated(SupplyType.PURCHASE,51L,AllocationStatus.ACTIVE).compareTo(new BigDecimal("30")));
        var supplies=line(preview(10L,null),100L);
        assertEquals(0,supplies.getPurchaseSupply().compareTo(new BigDecimal("30")));
        assertEquals(0,supplies.getAvailableForDemand().signum());
        assertTrue(repository.allocations(firstResult.request().getId()).stream().anyMatch(a->a.getStatus()==AllocationStatus.TRANSFERRED));
        assertTrue(repository.allocations(secondResult.request().getId()).stream().anyMatch(a->a.getSupplyType()==SupplyType.STOCK&&a.getParentAllocationId()!=null));
    }
    RequirementConfirmRequest requestForQuantity(String key,long qty) {
        var input=request(key);input.setQuantity(BigDecimal.valueOf(qty));input.setPreviewToken(preview(qty,null).getPreviewToken());return input;
    }
    @Test void sourceInvalidationReleasesUnconsumedStockAndCannotConfirmMissingStorage() {
        var detail=confirmations.confirm(request("invalidate-stock"));
        db.update("UPDATE engineering_bom_item SET base_qty=2 WHERE item_id=101");
        var invalid=confirmations.revalidate(detail.request().getId());
        assertEquals(RequirementStatus.INVALIDATED,invalid.request().getStatus());assertEquals(0,reserved(1).signum());assertEquals(0,reserved(2).signum());
        db.execute("DROP TABLE manufacturing_requirement_execution");
        assertThrows(BusinessException.class,()->confirmations.confirm(request("without-storage")));
    }
    @Test void receiptWrongIdentityRollsBackWithoutMovingSupply() {
        db.update("UPDATE inventory_stock_item SET quantity=0");stockSummary.refreshSummaryByInventoryItemId(1001L);stockSummary.refreshSummaryByInventoryItemId(1100L);
        purchase(50L,"PO50",3,1,DEMAND_DATE);purchaseItem(51L,50L,100L,"100","0","PCS");
        confirmations.confirm(requestForQuantity("wrong-identity",30));
        db.update("UPDATE inventory_stock_item SET quantity=30 WHERE item_id=1");
        assertThrows(BusinessException.class,()->new TransactionTemplate(transactions).execute(status->{allocations.afterReceipt(SupplyType.PURCHASE,51L,stocks.selectByIdForUpdate(1L),new BigDecimal("30"));return null;}));
        assertEquals(0,reserved(1).signum());assertEquals(0,repository.allocated(SupplyType.PURCHASE,51L,AllocationStatus.ACTIVE).compareTo(new BigDecimal("30")));
    }

    private List<Boolean> parallel(RequirementConfirmRequest first,RequirementConfirmRequest second) throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(2);CountDownLatch start=new CountDownLatch(1);
        try {
            List<Future<Boolean>> jobs=new ArrayList<>();
            for(var request:List.of(first,second))jobs.add(pool.submit(()->{
                try(var identity=mockStatic(SecurityUtils.class)) {
                    identity.when(SecurityUtils::getUsername).thenReturn("bom023-concurrent");start.await();
                    try {confirmations.confirm(request);return true;} catch(BusinessException e){return false;}
                }
            }));
            start.countDown();return List.of(jobs.get(0).get(15,TimeUnit.SECONDS),jobs.get(1).get(15,TimeUnit.SECONDS));
        } finally {pool.shutdownNow();}
    }
}
