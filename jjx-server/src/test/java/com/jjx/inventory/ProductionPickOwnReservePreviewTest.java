package com.jjx.inventory;

import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringBomItem;
import com.jjx.event.EventPublisher;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryOutboundItemMapper;
import com.jjx.inventory.mapper.InventoryOutboundOrderMapper;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import com.jjx.inventory.mapper.InventoryStockMapper;
import com.jjx.inventory.mapper.InventoryTransactionMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import com.jjx.inventory.service.InventoryStockMutationService;
import com.jjx.inventory.service.impl.InventoryOutboundServiceImpl;
import com.jjx.inventory.service.impl.ProductionPickAllocationService;
import com.jjx.product.mapper.EngineeringBomItemMapper;
import com.jjx.product.mapper.EngineeringBomMapper;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.production.service.ProductionBomResolver;
import com.jjx.production.service.impl.ManufacturingRequirementAllocationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * 生产领料预览计入本工单制造需求自有预占；其他工单/订单预占仍不可用。
 * 替身测试，不宣称真实库事务或浏览器验收。
 */
@ExtendWith(MockitoExtension.class)
class ProductionPickOwnReservePreviewTest {
    @Mock InventoryOutboundOrderMapper outboundOrderMapper;
    @Mock InventoryOutboundItemMapper outboundItemMapper;
    @Mock InventoryStockItemMapper stockItemMapper;
    @Mock InventoryStockMapper stockMapper;
    @Mock InventoryMaterialMapper materialMapper;
    @Mock InventoryTransactionMapper transactionMapper;
    @Mock InventoryWarehouseMapper outboundWarehouseMapper;
    @Mock ProductionOrderMapper productionOrderMapper;
    @Mock ProductionBomResolver productionBomResolver;
    @Mock EngineeringBomItemMapper productBomItemMapper;
    @Mock EngineeringBomMapper engineeringBomMapper;
    @Mock RedisSequenceService redisSequenceService;
    @Mock InventoryStockMutationService stockMutationService;
    @Mock EventPublisher eventPublisher;
    @Mock ProductionPickAllocationService pickAllocationService;
    @Mock JdbcTemplate jdbcTemplate;
    @Mock ManufacturingRequirementAllocationService manufacturingAllocations;
    @InjectMocks InventoryOutboundServiceImpl service;

    private ProductionOrder production;
    private EngineeringBom bom;
    private EngineeringBomItem bomItem;
    private InventoryStockItem stock;

    @BeforeEach
    void setup() {
        production = order(20L);
        bom = new EngineeringBom();
        bom.setBomId(22L);
        bom.setBomCode("BOM22");
        bomItem = new EngineeringBomItem();
        bomItem.setItemId(42L);
        bomItem.setBomId(22L);
        bomItem.setMaterialId(2059L);
        bomItem.setMaterialCode("RM2059");
        bomItem.setMaterialName("原料2059");
        bomItem.setSourceType("buy");
        bomItem.setUnit("PCS");
        bomItem.setQuantity(BigDecimal.ONE);
        bomItem.setActualIssueQty(BigDecimal.ONE);
        bomItem.setLossRate(BigDecimal.ZERO);
        stock = new InventoryStockItem();
        stock.setItemId(501L);
        stock.setMaterialId(2059L);
        stock.setInventoryItemId(5051L);
        stock.setWarehouseId(1L);
        stock.setBatchNo("B2059");
        stock.setQuantity(new BigDecimal("167"));
        stock.setReservedQuantity(new BigDecimal("117"));
        stock.setStatus(1);

        lenient().when(productionOrderMapper.selectById(20L)).thenReturn(production);
        lenient().when(productionBomResolver.resolve(production)).thenReturn(bom);
        lenient().when(productBomItemMapper.selectList(any())).thenReturn(List.of(bomItem));
        lenient().when(materialMapper.selectById(anyLong())).thenAnswer(inv -> {
            InventoryMaterial material = new InventoryMaterial();
            material.setMaterialId(inv.getArgument(0));
            material.setMaterialCode("RM2059");
            material.setMaterialName("原料2059");
            material.setUnit("PCS");
            return material;
        });
        lenient().when(stockItemMapper.selectFIFOAvailable(2059L)).thenReturn(List.of(stock));
        lenient().when(outboundOrderMapper.selectList(any())).thenReturn(List.of());
    }

    private ProductionOrder order(Long id) {
        ProductionOrder order = new ProductionOrder();
        order.setOrderId(id);
        order.setOrderType("WORK_ORDER");
        order.setOrderNo("WO-" + id);
        order.setProductCode("GF-TEST");
        order.setPlannedQuantity(new BigDecimal("100"));
        return order;
    }

    private EngineeringBomItem bomItemFor(Long materialId, String sourceType, Long subBomId) {
        EngineeringBomItem item = new EngineeringBomItem();
        item.setItemId(materialId + 1);
        item.setBomId(22L);
        item.setMaterialId(materialId);
        item.setMaterialCode("RM" + materialId);
        item.setMaterialName("原料" + materialId);
        item.setSourceType(sourceType);
        item.setSubBomId(subBomId);
        item.setUnit("PCS");
        item.setQuantity(BigDecimal.ONE);
        item.setActualIssueQty(BigDecimal.ONE);
        item.setLossRate(BigDecimal.ZERO);
        return item;
    }

    private Map<String, Object> onlyRow(List<Map<String, Object>> rows) {
        assertEquals(1, rows.size());
        return rows.getFirst();
    }

    @Test
    void ownManufacturingReservationIsAvailableInPreviewAndPreviewIsReadOnly() {
        when(manufacturingAllocations.ownedStockQuantitiesForWorkOrder(20L))
                .thenReturn(Map.of(501L, new BigDecimal("117")));

        Map<String, Object> row = onlyRow(service.previewPick(20L));

        assertEquals(0, new BigDecimal("167").compareTo((BigDecimal) row.get("available")));
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) row.get("qtyPick")));
        assertFalse((Boolean) row.get("insufficient"));
        verify(manufacturingAllocations).ownedStockQuantitiesForWorkOrder(20L);
        verifyNoMoreInteractions(manufacturingAllocations);
        verify(stockItemMapper, never()).reserveAvailable(anyLong(), any(), any());
        verify(stockItemMapper, never()).releaseReserved(anyLong(), any());
        verify(stockItemMapper, never()).addReserved(anyLong(), any());
        verify(outboundOrderMapper, never()).insert(any(com.jjx.inventory.domain.InventoryOutboundOrder.class));
        verify(outboundItemMapper, never()).insert(any(com.jjx.inventory.domain.InventoryOutboundItem.class));
        verifyNoInteractions(stockMutationService);
    }

    @Test
    void otherWorkOrderReservationStaysUnavailable() {
        when(manufacturingAllocations.ownedStockQuantitiesForWorkOrder(20L)).thenReturn(Map.of());

        Map<String, Object> row = onlyRow(service.previewPick(20L));

        assertEquals(0, new BigDecimal("50").compareTo((BigDecimal) row.get("available")));
        assertEquals(0, new BigDecimal("50").compareTo((BigDecimal) row.get("qtyPick")));
        assertTrue((Boolean) row.get("insufficient"));
    }

    @Test
    void oldOrderReservationIsNotCountedAsOwn() {
        stock.setQuantity(new BigDecimal("200"));
        stock.setReservedQuantity(new BigDecimal("137"));
        when(manufacturingAllocations.ownedStockQuantitiesForWorkOrder(20L))
                .thenReturn(Map.of(501L, new BigDecimal("117")));

        Map<String, Object> row = onlyRow(service.previewPick(20L));

        // 200 - (117 制造需求 + 20 旧订单预留) + 117 本工单自有 = 180；旧订单预留 20 仍不可用。
        assertEquals(0, new BigDecimal("180").compareTo((BigDecimal) row.get("available")));
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) row.get("qtyPick")));
    }

    @Test
    void multipleWorkOrdersSharingMaterialUseOnlyTheirOwnReservation() {
        stock.setQuantity(new BigDecimal("167"));
        stock.setReservedQuantity(new BigDecimal("117"));
        ProductionOrder second = order(21L);
        when(productionOrderMapper.selectById(21L)).thenReturn(second);
        when(productionBomResolver.resolve(second)).thenReturn(bom);
        when(manufacturingAllocations.ownedStockQuantitiesForWorkOrder(20L))
                .thenReturn(Map.of(501L, new BigDecimal("70")));
        when(manufacturingAllocations.ownedStockQuantitiesForWorkOrder(21L))
                .thenReturn(Map.of(501L, new BigDecimal("47")));

        Map<String, Object> first = onlyRow(service.previewPick(20L));
        Map<String, Object> other = onlyRow(service.previewPick(21L));

        assertEquals(0, new BigDecimal("120").compareTo((BigDecimal) first.get("available")));
        assertEquals(0, new BigDecimal("97").compareTo((BigDecimal) other.get("available")));
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) first.get("qtyPick")));
        assertEquals(0, new BigDecimal("97").compareTo((BigDecimal) other.get("qtyPick")));
        verify(manufacturingAllocations).ownedStockQuantitiesForWorkOrder(20L);
        verify(manufacturingAllocations).ownedStockQuantitiesForWorkOrder(21L);
    }

    @Test
    void supplementAndGroupPreviewPathsUseOwnReservation() {
        when(manufacturingAllocations.ownedStockQuantitiesForWorkOrder(20L))
                .thenReturn(Map.of(501L, new BigDecimal("117")));

        Map<String, Object> supplement = onlyRow(service.previewPick(20L, new BigDecimal("10")));
        assertEquals(0, new BigDecimal("10").compareTo((BigDecimal) supplement.get("qtyPick")));
        assertFalse((Boolean) supplement.get("insufficient"));

        List<Map<String, Object>> groups = service.previewPick(20L, null, "GROUP");
        assertEquals(1, groups.size());
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) groups.getFirst().get("qtyPick")));
        assertFalse((Boolean) groups.getFirst().get("insufficient"));
    }

    @Test
    void manufacturingBomChildRowAlsoUsesOwnReservation() {
        EngineeringBomItem parent = bomItemFor(2060L, "make", 21L);
        parent.setBomId(22L);
        EngineeringBomItem child = bomItemFor(2066L, "buy", null);
        child.setBomId(21L);
        EngineeringBom sub = new EngineeringBom();
        sub.setBomId(21L);
        sub.setOutputType("MATERIAL");
        sub.setOutputId(2060L);
        InventoryStockItem childStock = new InventoryStockItem();
        childStock.setItemId(502L);
        childStock.setMaterialId(2066L);
        childStock.setQuantity(new BigDecimal("167"));
        childStock.setReservedQuantity(new BigDecimal("117"));
        childStock.setStatus(1);
        when(productBomItemMapper.selectList(any())).thenReturn(List.of(parent), List.of(child));
        when(engineeringBomMapper.selectById(21L)).thenReturn(sub);
        when(stockItemMapper.selectFIFOAvailable(2060L)).thenReturn(List.of());
        when(stockItemMapper.selectFIFOAvailable(2066L)).thenReturn(List.of(childStock));
        when(manufacturingAllocations.ownedStockQuantitiesForWorkOrder(20L))
                .thenReturn(Map.of(502L, new BigDecimal("117")));

        List<Map<String, Object>> rows = service.previewPick(20L, null, null, true);

        Map<String, Object> childRow = rows.stream()
                .filter(row -> Long.valueOf(2066L).equals(row.get("materialId")))
                .findFirst().orElseThrow();
        assertEquals("MFG_BOM", childRow.get("rowType"));
        assertEquals(0, new BigDecimal("167").compareTo((BigDecimal) childRow.get("available")));
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) childRow.get("qtyPick")));
        assertFalse((Boolean) childRow.get("insufficient"));
    }

    @Test
    void lookupFailureDoesNotLoosenOtherReservations() {
        when(manufacturingAllocations.ownedStockQuantitiesForWorkOrder(20L))
                .thenThrow(new RuntimeException("lookup failed"));

        Map<String, Object> row = onlyRow(service.previewPick(20L));

        assertEquals(0, new BigDecimal("50").compareTo((BigDecimal) row.get("available")));
        assertEquals(0, new BigDecimal("50").compareTo((BigDecimal) row.get("qtyPick")));
        assertTrue((Boolean) row.get("insufficient"));
    }
}
