package com.jjx.production.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.*;
import com.jjx.inventory.mapper.*;
import com.jjx.inventory.service.impl.InventoryStockMutationServiceImpl;
import com.jjx.production.domain.model.ManufacturingRequirementState.*;
import com.jjx.production.enums.ManufacturingRequirementEnums.*;
import com.jjx.production.mapper.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 统一库存写入口保护的反例；Mapper为替身，不替代MySQL事务验收。 */
class ManufacturingRequirementAllocationTest {
    @Test void mutationEntryRejectsOtherConsumersBeforeWritingStockOrLedger() {
        var repository=mock(ManufacturingRequirementRepository.class);var stocks=mock(InventoryStockItemMapper.class);
        var summaries=mock(InventoryStockMapper.class);var ledger=mock(InventoryTransactionMapper.class);
        var allocations=new ManufacturingRequirementAllocationService(repository,stocks,summaries,mock(ManufacturingSupplySnapshotMapper.class));
        when(repository.installedTables()).thenReturn(3);when(repository.allocated(SupplyType.STOCK,1L,AllocationStatus.ACTIVE)).thenReturn(new BigDecimal("80"));
        var stock=stock();when(stocks.selectByIdForUpdate(1L)).thenReturn(stock);
        var service=new InventoryStockMutationServiceImpl(stocks,summaries,ledger);service.setManufacturingAllocations(allocations);
        var tx=new InventoryTransaction();tx.setTransactionType("OUTBOUND");
        assertThrows(BusinessException.class,()->service.applyDelta(stock,new BigDecimal("-30"),tx));
        verify(stocks,never()).updateById(any(InventoryStockItem.class));verifyNoInteractions(ledger);
    }
    @Test void ownWorkOrderConsumesReservationThenUsesSameLedgerMutationEntry() {
        var repository=mock(ManufacturingRequirementRepository.class);var stocks=mock(InventoryStockItemMapper.class);
        var summaries=mock(InventoryStockMapper.class);var ledger=mock(InventoryTransactionMapper.class);
        var allocations=new ManufacturingRequirementAllocationService(repository,stocks,summaries,mock(ManufacturingSupplySnapshotMapper.class));
        when(repository.installedTables()).thenReturn(3);
        var owner=new Execution();owner.setRequirementId(7L);owner.setNodeKey("NODE:1");when(repository.executionOwner(DocumentType.PRODUCTION,50L)).thenReturn(owner);
        var header=new Request();header.setId(7L);header.setStatus(RequirementStatus.CONFIRMED);when(repository.request(7L)).thenReturn(header);
        var row=new Allocation();row.setId(9L);row.setRequirementId(7L);row.setNodeKey("NODE:1");row.setSourceId(1L);
        row.setOccupiedQty(new BigDecimal("80"));row.setConsumedQty(BigDecimal.ZERO);row.setReleasedQty(BigDecimal.ZERO);row.setStatus(AllocationStatus.ACTIVE);
        when(repository.activeOnSource(SupplyType.STOCK,1L,AllocationStatus.ACTIVE)).thenReturn(List.of(row));
        when(repository.allocated(SupplyType.STOCK,1L,AllocationStatus.ACTIVE)).thenAnswer(inv->row.getOccupiedQty().subtract(row.getConsumedQty()));
        var stock=stock();when(stocks.selectByIdForUpdate(1L)).thenReturn(stock);
        when(stocks.releaseReserved(eq(1L),any())).thenAnswer(inv->{stock.setReservedQuantity(stock.getReservedQuantity().subtract(inv.getArgument(1)));return 1;});
        var order=new InventoryOutboundOrder();order.setSourceType("work_order");order.setSourceId(50L);
        try(var identity=mockStatic(com.jjx.system.utils.SecurityUtils.class)) {
            identity.when(com.jjx.system.utils.SecurityUtils::getUsername).thenReturn("tester");
            allocations.beforeIssue(order,stock,new BigDecimal("30"));
            var service=new InventoryStockMutationServiceImpl(stocks,summaries,ledger);service.setManufacturingAllocations(allocations);
            var tx=new InventoryTransaction();tx.setTransactionType("OUTBOUND");service.applyDelta(stock,new BigDecimal("-30"),tx);
            assertEquals(0,row.getConsumedQty().compareTo(new BigDecimal("30")));assertEquals(0,stock.getReservedQuantity().compareTo(new BigDecimal("50")));
            assertEquals(0,tx.getBeforeQuantity().compareTo(new BigDecimal("100")));assertEquals(0,tx.getAfterQuantity().compareTo(new BigDecimal("70")));
            verify(ledger,times(1)).insert(tx);
        }
    }
    @Test
    void semiCoverageReservesStockThroughItsOwnSupplies() {
        var repository = mock(ManufacturingRequirementRepository.class);
        var stocks = mock(InventoryStockItemMapper.class);
        var summaries = mock(InventoryStockMapper.class);
        var allocations = new ManufacturingRequirementAllocationService(repository, stocks, summaries,
                mock(ManufacturingSupplySnapshotMapper.class));
        var header = new Request();
        header.setId(7L);
        header.setDemandDate(java.time.LocalDate.of(2026, 12, 18));
        header.setWarehouseId(1L);
        var supply = new com.jjx.production.domain.vo.RequirementSupplyVO();
        supply.setType(SupplyType.STOCK);
        supply.setItemType("MATERIAL");
        supply.setItemSourceId(2014L);
        supply.setInventoryItemId(100L);
        supply.setSourceId(1L);
        supply.setWarehouseId(1L);
        supply.setLocationId(1L);
        supply.setBatchNo("LOT");
        supply.setUnit("PCS");
        supply.setSourceUnitFactor(BigDecimal.ONE);
        supply.setOnHand(new BigDecimal("20"));
        supply.setReserved(new BigDecimal("0"));
        supply.setAvailableQty(new BigDecimal("20"));
        var semi = new com.jjx.production.domain.vo.SemiCoverageRowVO();
        semi.setMaterialId(2014L);
        semi.setAllocatedQty(new BigDecimal("10"));
        semi.setSupplies(List.of(supply));
        var summary = new com.jjx.production.domain.vo.RequirementSummaryVO();
        summary.setSemiCoverage(List.of(semi));
        var stock = stock();
        stock.setReservedQuantity(BigDecimal.ZERO);
        stock.setMaterialId(2014L);
        stock.setStatus(1);
        when(stocks.selectByIdForUpdate(1L)).thenReturn(stock);
        when(stocks.reserveAvailable(1L, new BigDecimal("10"), 1)).thenReturn(1);

        try (var identity = mockStatic(com.jjx.system.utils.SecurityUtils.class)) {
            identity.when(com.jjx.system.utils.SecurityUtils::getUsername).thenReturn("tester");
            allocations.reserve(header, summary);
        }

        verify(stocks).reserveAvailable(1L, new BigDecimal("10"), 1);
        verify(repository).insertAllocation(argThat(row -> row.getRequirementId() == 7L
                && row.getSourceId() == 1L && "SEMI:2014".equals(row.getNodeKey())
                && row.getOccupiedQty().compareTo(new BigDecimal("10")) == 0));
        verify(summaries).refreshSummaryByInventoryItemId(100L);
    }

    private InventoryStockItem stock() {
        var stock=new InventoryStockItem();stock.setItemId(1L);stock.setInventoryItemId(100L);stock.setWarehouseId(1L);stock.setLocationId(1L);
        stock.setBatchNo("LOT");stock.setQuantity(new BigDecimal("100"));stock.setReservedQuantity(new BigDecimal("80"));return stock;
    }
}
