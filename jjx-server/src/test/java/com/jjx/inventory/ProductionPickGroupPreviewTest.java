package com.jjx.inventory;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringBomItem;
import com.jjx.event.EventPublisher;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryOutboundItem;
import com.jjx.inventory.domain.InventoryOutboundOrder;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.domain.InventoryWarehouse;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryOutboundItemMapper;
import com.jjx.inventory.mapper.InventoryOutboundOrderMapper;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import com.jjx.inventory.mapper.InventoryStockMapper;
import com.jjx.inventory.mapper.InventoryTransactionMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import com.jjx.inventory.service.InventoryStockMutationService;
import com.jjx.inventory.service.impl.InventoryOutboundServiceImpl;
import com.jjx.product.mapper.EngineeringBomItemMapper;
import com.jjx.product.mapper.EngineeringBomMapper;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.production.service.ProductionBomResolver;
import org.apache.ibatis.builder.MapperBuilderAssistant;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/** 领料预览组合/制造BOM展开口径：父行只作分组/需生产行，下级原料计入合计。 */
@ExtendWith(MockitoExtension.class)
class ProductionPickGroupPreviewTest {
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
    @Mock com.jjx.inventory.service.impl.ProductionPickAllocationService pickAllocationService;
    @Mock JdbcTemplate jdbcTemplate;
    @InjectMocks InventoryOutboundServiceImpl service;

    private ProductionOrder production;
    private EngineeringBom bom;
    private EngineeringBomItem parent;
    private EngineeringBomItem child;

    @BeforeEach
    void setup() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> entity : List.of(InventoryOutboundOrder.class, InventoryOutboundItem.class,
                EngineeringBomItem.class, InventoryWarehouse.class, ProductionOrder.class)) {
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        production = new ProductionOrder();
        production.setOrderId(20L);
        production.setOrderType("WORK_ORDER");
        production.setOrderNo("TEST-MAKE");
        production.setProductCode("GF-TEST");
        production.setPlannedQuantity(new BigDecimal("700"));
        lenient().when(productionOrderMapper.selectById(20L)).thenReturn(production);
        bom = new EngineeringBom();
        bom.setBomId(22L);
        bom.setBomCode("BOM22");
        lenient().when(productionBomResolver.resolve(production)).thenReturn(bom);

        parent = new EngineeringBomItem();
        parent.setItemId(42L);
        parent.setBomId(22L);
        parent.setMaterialId(2060L);
        parent.setMaterialCode("AUX000002");
        parent.setMaterialName("3M9080");
        parent.setSourceType("make");
        parent.setSubBomId(21L);
        parent.setProcessId(20L);
        parent.setProcessName("面板背胶");
        parent.setUnit("PCS");
        parent.setQuantity(BigDecimal.ONE);
        parent.setActualIssueQty(BigDecimal.ONE);

        child = new EngineeringBomItem();
        child.setItemId(40L);
        child.setBomId(21L);
        child.setMaterialId(2066L);
        child.setMaterialCode("AUX000008");
        child.setMaterialName("3M9080原料");
        child.setSourceType("buy");
        child.setUnit("M");
        child.setQuantity(new BigDecimal("0.08"));

        lenient().when(materialMapper.selectById(anyLong())).thenAnswer(inv -> {
            InventoryMaterial material = new InventoryMaterial();
            material.setMaterialId(inv.getArgument(0));
            material.setUnit("PCS");
            return material;
        });
        lenient().when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        lenient().when(productBomItemMapper.selectList(any())).thenReturn(List.of(parent), List.of(child));
        lenient().when(engineeringBomMapper.selectById(21L)).thenReturn(subBom());
        lenient().when(stockItemMapper.selectFIFOAvailable(2060L)).thenReturn(List.of());
        lenient().when(stockItemMapper.selectFIFOAvailable(2066L)).thenReturn(List.of(stock("300", "100")));
    }

    private EngineeringBom subBom() {
        EngineeringBom sub = new EngineeringBom();
        sub.setBomId(21L);
        sub.setOutputType("MATERIAL");
        sub.setOutputId(2060L);
        return sub;
    }

    private InventoryStockItem stock(String quantity, String reserved) {
        InventoryStockItem item = new InventoryStockItem();
        item.setItemId(31L);
        item.setMaterialId(2066L);
        item.setQuantity(new BigDecimal(quantity));
        item.setReservedQuantity(new BigDecimal(reserved));
        item.setBatchNo("TEST");
        return item;
    }

    private Map<String, Object> findMaterial(List<Map<String, Object>> rows, Long materialId) {
        return rows.stream().filter(row -> materialId.equals(row.get("materialId"))).findFirst().orElseThrow();
    }

    @Test
    void groupPreviewExpandsMfgRawMaterialAndCountsOnlyClaimableRows() {
        List<Map<String, Object>> groups = service.previewPick(20L, null, "GROUP");
        assertEquals(1, groups.size());
        Map<String, Object> group = groups.get(0);
        assertEquals("面板背胶", group.get("processName"));
        assertEquals(0, new BigDecimal("56").compareTo((BigDecimal) group.get("qtyPick")));
        assertEquals(1, group.get("materialCount"));
        assertFalse((Boolean) group.get("insufficient"));

        List<Map<String, Object>> children = children(group);
        assertEquals(2, children.size());
        Map<String, Object> parentRow = findMaterial(children, 2060L);
        Map<String, Object> childRow = findMaterial(children, 2066L);
        assertTrue((Boolean) parentRow.get("needsProduction"));
        assertTrue((Boolean) parentRow.get("expanded"));
        assertFalse((Boolean) parentRow.get("claimable"));
        assertFalse((Boolean) parentRow.get("insufficient"));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) parentRow.get("qtyPick")));
        assertEquals("MFG_BOM", childRow.get("rowType"));
        assertTrue((Boolean) childRow.get("claimable"));
        assertFalse((Boolean) childRow.get("insufficient"));
        assertEquals(0, new BigDecimal("56").compareTo((BigDecimal) childRow.get("qtyPick")));
    }

    @Test
    void flatPreviewWithMfgExpansionMarksParentWithoutRawShortage() {
        List<Map<String, Object>> rows = service.previewPick(20L, null, null, true);
        assertEquals(2, rows.size());
        Map<String, Object> parentRow = findMaterial(rows, 2060L);
        Map<String, Object> childRow = findMaterial(rows, 2066L);
        assertTrue((Boolean) parentRow.get("needsProduction"));
        assertTrue((Boolean) parentRow.get("expanded"));
        assertFalse((Boolean) parentRow.get("claimable"));
        assertFalse((Boolean) parentRow.get("insufficient"));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) parentRow.get("qtyPick")));
        assertEquals("22:42", childRow.get("parentRowKey"));
        assertEquals(0, new BigDecimal("56").compareTo((BigDecimal) childRow.get("qtyPick")));
        assertFalse((Boolean) childRow.get("insufficient"));
    }

    @Test
    void defaultFlatPreviewWithoutMfgFlagKeepsLegacyParentRow() {
        List<Map<String, Object>> rows = service.previewPick(20L);
        assertEquals(1, rows.size());
        Map<String, Object> parentRow = rows.get(0);
        assertTrue((Boolean) parentRow.get("needsProduction"));
        assertFalse((Boolean) parentRow.get("expanded"));
        assertFalse((Boolean) parentRow.get("claimable"));
        assertTrue((Boolean) parentRow.get("insufficient"));
        assertEquals(0, BigDecimal.ZERO.compareTo((BigDecimal) parentRow.get("qtyPick")));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> children(Map<String, Object> group) {
        return (List<Map<String, Object>>) group.get("children");
    }
}
