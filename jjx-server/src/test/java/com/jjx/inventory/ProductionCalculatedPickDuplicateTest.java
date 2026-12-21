package com.jjx.inventory;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringBomItem;
import com.jjx.event.EventPublisher;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryOutboundItem;
import com.jjx.inventory.domain.InventoryOutboundOrder;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.domain.InventoryWarehouse;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryOutboundItemMapper;
import com.jjx.inventory.mapper.InventoryOutboundOrderMapper;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import com.jjx.inventory.mapper.InventoryStockMapper;
import com.jjx.inventory.mapper.InventoryStorageLocationMapper;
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
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用料计算生成领料单的重复防护/二级原料累计校验。
 * 仓储全部为替身：验证调用顺序、拦截与错误信息；真实数据库行锁与运行态由真实验收验证。
 */
@ExtendWith(MockitoExtension.class)
class ProductionCalculatedPickDuplicateTest {

    @Mock InventoryOutboundOrderMapper outboundOrderMapper;
    @Mock InventoryOutboundItemMapper outboundItemMapper;
    @Mock InventoryStockItemMapper stockItemMapper;
    @Mock InventoryStockMapper stockMapper;
    @Mock InventoryMaterialMapper materialMapper;
    @Mock InventoryTransactionMapper transactionMapper;
    @Mock InventoryWarehouseMapper outboundWarehouseMapper;
    @Mock InventoryStorageLocationMapper storageLocationMapper;
    @Mock ProductionOrderMapper productionOrderMapper;
    @Mock ProductionBomResolver productionBomResolver;
    @Mock EngineeringBomItemMapper productBomItemMapper;
    @Mock EngineeringBomMapper engineeringBomMapper;
    @Mock RedisSequenceService redisSequenceService;
    @Mock EventPublisher eventPublisher;
    @Mock ProductionPickAllocationService pickAllocationService;
    @Mock InventoryStockMutationService stockMutationService;
    @Mock JdbcTemplate jdbcTemplate;
    @Mock ManufacturingRequirementAllocationService manufacturingAllocations;
    @InjectMocks InventoryOutboundServiceImpl service;

    private ProductionOrder production;
    private EngineeringBom bom;
    private EngineeringBomItem topBuy;
    private EngineeringBomItem makeParent;
    private EngineeringBomItem child;
    private Map<Long, InventoryOutboundOrder> insertedById;
    private List<InventoryOutboundOrder> createdOrders;
    private AtomicLong nextOutboundId;

    @BeforeEach
    void setup() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> entity : List.of(InventoryOutboundOrder.class, InventoryOutboundItem.class,
                EngineeringBomItem.class, InventoryWarehouse.class)) {
            TableInfoHelper.initTableInfo(assistant, entity);
        }
        production = new ProductionOrder();
        production.setOrderId(20L);
        production.setOrderType("WORK_ORDER");
        production.setOrderNo("WO-TEST");
        production.setPlannedQuantity(new BigDecimal("10"));
        production.setMaterialStatus(0);
        bom = new EngineeringBom();
        bom.setBomId(4L);
        topBuy = bomItem(1L, 101L, "RM1", "buy", null, "PCS", "1");
        makeParent = bomItem(2L, 201L, "SFG", "make", 99L, "PCS", "1");
        child = bomItem(3L, 301L, "AUX", "buy", null, "M", "0.5");
        insertedById = new ConcurrentHashMap<>();
        createdOrders = new CopyOnWriteArrayList<>();
        nextOutboundId = new AtomicLong(1L);

        lenient().when(productionOrderMapper.selectForUpdate(20L)).thenReturn(production);
        lenient().when(productionOrderMapper.selectById(20L)).thenReturn(production);
        lenient().when(productionBomResolver.resolve(production)).thenReturn(bom);
        lenient().when(materialMapper.selectById(anyLong())).thenAnswer(inv -> material(inv.getArgument(0)));
        lenient().when(stockItemMapper.selectFIFOAvailable(anyLong())).thenAnswer(inv -> List.of(stock(inv.getArgument(0))));
        lenient().when(outboundWarehouseMapper.selectOne(any())).thenReturn(warehouse());
        lenient().when(redisSequenceService.generateBusinessNumberByType(eq("outbound_pick"), eq("PICK"), eq("yyMMdd"), eq(3)))
                .thenReturn("PICK-TEST-001");
        lenient().when(outboundOrderMapper.updateById(any(InventoryOutboundOrder.class))).thenReturn(1);
        lenient().when(productionOrderMapper.updateById(any(ProductionOrder.class))).thenReturn(1);
        lenient().when(outboundItemMapper.insert(any(InventoryOutboundItem.class))).thenReturn(1);
        lenient().when(pickAllocationService.allocate(anyLong())).thenReturn(new HashMap<>());
        lenient().when(outboundOrderMapper.insert(any(InventoryOutboundOrder.class))).thenAnswer(inv -> {
            InventoryOutboundOrder order = inv.getArgument(0);
            if (order.getOutboundId() == null) order.setOutboundId(nextOutboundId.getAndIncrement());
            insertedById.put(order.getOutboundId(), order);
            createdOrders.add(order);
            return 1;
        });
        lenient().when(outboundOrderMapper.selectById(anyLong())).thenAnswer(inv -> insertedById.get(inv.getArgument(0)));
    }

    @Test
    void firstCalculatedPickSucceedsAndLocksWorkOrderBeforeChecking() {
        stubBom(true);
        boolean[] locked = {false};
        when(productionOrderMapper.selectForUpdate(20L)).thenAnswer(inv -> {
            locked[0] = true;
            return production;
        });
        when(outboundOrderMapper.selectList(any())).thenAnswer(inv -> {
            assertTrue(locked[0], "应先在事务内锁定工单行再检查已有领料单");
            return List.of();
        });
        List<Map<String, Object>> items = List.of(
                pickItem(1L, 101L, "RM1", "10", "10"),
                pickItem(3L, 301L, "AUX", "5", "5"));

        Long outboundId = service.createCalculatedProductionPick(20L, items);

        assertEquals(1L, outboundId);
        ArgumentCaptor<InventoryOutboundOrder> orderCaptor = ArgumentCaptor.forClass(InventoryOutboundOrder.class);
        verify(outboundOrderMapper).insert(orderCaptor.capture());
        InventoryOutboundOrder created = orderCaptor.getValue();
        assertEquals(InventoryOrderStatusEnum.PENDING.getValue(), created.getOrderStatus());
        assertEquals("work_order", created.getSourceType());
        assertEquals(20L, created.getSourceId());
        assertEquals(0, new BigDecimal("15").compareTo(created.getTotalQuantity()));
        verify(pickAllocationService).allocate(1L);
        verify(productionOrderMapper).selectForUpdate(20L);
    }

    @Test
    void calculatedPickAcceptsOwnManufacturingReservation() {
        stubBom(false);
        InventoryStockItem reserved = stock(101L);
        reserved.setQuantity(new BigDecimal("10"));
        reserved.setReservedQuantity(new BigDecimal("10"));
        when(stockItemMapper.selectFIFOAvailable(101L)).thenReturn(List.of(reserved));
        when(manufacturingAllocations.ownedStockQuantitiesForWorkOrder(20L))
                .thenReturn(Map.of(reserved.getItemId(), new BigDecimal("10")));

        Long outboundId = service.createCalculatedProductionPick(20L,
                List.of(pickItem(1L, 101L, "RM1", "10", "10")));

        assertEquals(1L, outboundId);
        verify(pickAllocationService).allocate(1L);
        verify(stockItemMapper, never()).reserveAvailable(anyLong(), any(), any());
        verify(stockItemMapper, never()).addReserved(anyLong(), any());
        verify(stockItemMapper, never()).releaseReserved(anyLong(), any());
    }

    @Test
    void calculatedPickRejectsReservationOwnedByAnotherWorkOrder() {
        stubBom(false);
        InventoryStockItem reserved = stock(101L);
        reserved.setQuantity(new BigDecimal("10"));
        reserved.setReservedQuantity(new BigDecimal("10"));
        when(stockItemMapper.selectFIFOAvailable(101L)).thenReturn(List.of(reserved));
        when(manufacturingAllocations.ownedStockQuantitiesForWorkOrder(20L)).thenReturn(Map.of());

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createCalculatedProductionPick(20L,
                        List.of(pickItem(1L, 101L, "RM1", "10", "10"))));

        assertTrue(error.getMessage().contains("可用库存不足"));
        verify(pickAllocationService, never()).allocate(anyLong());
        verify(outboundOrderMapper, never()).insert(any(InventoryOutboundOrder.class));
    }

    @Test
    void expandedPickAcceptsOwnManufacturingReservation() {
        InventoryStockItem reserved = stock(101L);
        reserved.setQuantity(new BigDecimal("10"));
        reserved.setReservedQuantity(new BigDecimal("10"));
        when(stockItemMapper.selectFIFOAvailable(101L)).thenReturn(List.of(reserved));
        when(manufacturingAllocations.ownedStockQuantitiesForWorkOrder(20L))
                .thenReturn(Map.of(reserved.getItemId(), new BigDecimal("10")));
        Map<String, Object> item = new HashMap<>();
        item.put("materialId", 101L);
        item.put("quantity", new BigDecimal("10"));
        item.put("bomItemId", 1L);

        Long outboundId = service.createFromProductionExpanded(20L, List.of(item), null);

        assertEquals(1L, outboundId);
        verify(pickAllocationService).allocate(1L);
    }

    @Test
    void activePendingPickRejectsAndReportsExistingOutboundNo() {
        stubBom(false);
        when(outboundOrderMapper.selectList(any()))
                .thenReturn(List.of(outbound(50L, "PICK261219001", InventoryOrderStatusEnum.PENDING)));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createCalculatedProductionPick(20L, List.of(pickItem(1L, 101L, "RM1", "10", "10"))));

        assertTrue(error.getMessage().contains("PICK261219001"));
        assertTrue(error.getMessage().contains("未完成"));
        verify(outboundOrderMapper, never()).insert(any(InventoryOutboundOrder.class));
        verify(pickAllocationService, never()).allocate(anyLong());
    }

    @ParameterizedTest
    @EnumSource(value = InventoryOrderStatusEnum.class, names = {"REJECTED", "CANCELLED"})
    void rejectedOrCancelledPickDoesNotBlockRegeneration(InventoryOrderStatusEnum status) {
        stubBom(false);
        when(outboundOrderMapper.selectList(any()))
                .thenReturn(List.of(), List.of(outbound(50L, "PICK-OLD", status)));

        Long outboundId = service.createCalculatedProductionPick(20L,
                List.of(pickItem(1L, 101L, "RM1", "10", "10")));

        assertEquals(1L, outboundId);
        verify(outboundItemMapper, never()).selectByOutboundId(50L);
        verify(outboundOrderMapper).insert(any(InventoryOutboundOrder.class));
    }

    @Test
    void duplicateChildRawMaterialIsBlockedByCumulativeCoverage() {
        stubBom(true);
        when(outboundOrderMapper.selectList(any()))
                .thenReturn(List.of(), List.of(outbound(50L, "PICK-DONE", InventoryOrderStatusEnum.COMPLETED)));
        InventoryOutboundItem oldChild = new InventoryOutboundItem();
        oldChild.setOutboundId(50L);
        oldChild.setMaterialId(301L);
        oldChild.setSourceBomItemId(3L);
        oldChild.setCoverageQuantity(new BigDecimal("5"));
        when(outboundItemMapper.selectByOutboundId(50L)).thenReturn(List.of(oldChild));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createCalculatedProductionPick(20L,
                        List.of(pickItem(3L, 301L, "AUX", "5", "5"))));

        assertTrue(error.getMessage().contains("二级原料[AUX]"));
        assertTrue(error.getMessage().contains("剩余需求 0"));
        verify(outboundOrderMapper, never()).insert(any(InventoryOutboundOrder.class));
    }

    @Test
    void duplicateChildRawMaterialIsAlsoBlockedWhenDrawnAsPartOfFullOrder() {
        stubBom(true);
        when(outboundOrderMapper.selectList(any()))
                .thenReturn(List.of(), List.of(outbound(50L, "PICK-DONE", InventoryOrderStatusEnum.COMPLETED)));
        InventoryOutboundItem oldChild = new InventoryOutboundItem();
        oldChild.setOutboundId(50L);
        oldChild.setMaterialId(301L);
        oldChild.setSourceBomItemId(3L);
        oldChild.setCoverageQuantity(new BigDecimal("5"));
        when(outboundItemMapper.selectByOutboundId(50L)).thenReturn(List.of(oldChild));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.createCalculatedProductionPick(20L,
                        List.of(pickItem(1L, 101L, "RM1", "10", "10"),
                                pickItem(3L, 301L, "AUX", "5", "5"))));

        assertTrue(error.getMessage().contains("二级原料[AUX]"));
        verify(outboundOrderMapper, never()).insert(any(InventoryOutboundOrder.class));
    }

    @Test
    void concurrentDuplicateRequestsCreateOnlyOnePick() throws Exception {
        stubBom(false);
        Object lock = new Object();
        boolean[] held = {false};
        when(productionOrderMapper.selectForUpdate(20L)).thenAnswer(inv -> {
            synchronized (lock) {
                while (held[0]) lock.wait();
                held[0] = true;
            }
            return production;
        });
        when(outboundOrderMapper.updateById(any(InventoryOutboundOrder.class))).thenAnswer(inv -> {
            synchronized (lock) {
                held[0] = false;
                lock.notifyAll();
            }
            return 1;
        });
        when(outboundOrderMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(createdOrders));
        List<Map<String, Object>> items = List.of(pickItem(1L, 101L, "RM1", "10", "10"));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        java.util.concurrent.Callable<Object> request = () -> {
            start.await();
            try {
                return service.createCalculatedProductionPick(20L, items);
            } catch (BusinessException e) {
                return e;
            }
        };
        Future<Object> first = pool.submit(request);
        Future<Object> second = pool.submit(request);
        start.countDown();
        Object firstResult;
        Object secondResult;
        try {
            firstResult = first.get(10, TimeUnit.SECONDS);
            secondResult = second.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
            synchronized (lock) {
                held[0] = false;
                lock.notifyAll();
            }
        }

        long successes = Stream.of(firstResult, secondResult).filter(result -> result instanceof Long).count();
        long rejections = Stream.of(firstResult, secondResult)
                .filter(result -> result instanceof BusinessException
                        && ((BusinessException) result).getMessage().contains("未完成"))
                .count();
        assertEquals(1, successes);
        assertEquals(1, rejections);
        assertEquals(1, createdOrders.size());
        verify(outboundOrderMapper, times(1)).insert(any(InventoryOutboundOrder.class));
    }

    @Test
    void appendPickRemainsAllowedWhileActivePickExists() {
        stubBom(false);
        when(outboundOrderMapper.selectList(any()))
                .thenReturn(List.of(outbound(50L, "PICK-ACTIVE", InventoryOrderStatusEnum.PENDING)));
        when(outboundItemMapper.selectByOutboundId(50L)).thenReturn(List.of());

        Long outboundId = service.createProductionPick(20L,
                List.of(pickItem(1L, 101L, "RM1", "10", "10")));

        assertEquals(1L, outboundId);
        verify(outboundOrderMapper).insert(any(InventoryOutboundOrder.class));
        verify(productionOrderMapper, never()).selectForUpdate(anyLong());
    }

    private void stubBom(boolean withChild) {
        List<EngineeringBomItem> top = withChild ? List.of(topBuy, makeParent) : List.of(topBuy);
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        lenient().when(productBomItemMapper.selectList(any())).thenAnswer(inv -> {
            // 领料单生成先取产品BOM顶层行，再按 make 件展开其子BOM二级行。
            if (withChild && calls.getAndIncrement() == 1) return List.of(child);
            return top;
        });
    }

    private static EngineeringBomItem bomItem(Long itemId, Long materialId, String code, String sourceType,
                                              Long subBomId, String unit, String quantity) {
        EngineeringBomItem item = new EngineeringBomItem();
        item.setItemId(itemId);
        item.setBomId(subBomId == null ? 4L : (itemId.equals(3L) ? 99L : 4L));
        item.setMaterialId(materialId);
        item.setMaterialCode(code);
        item.setMaterialName(code + "-name");
        item.setSourceType(sourceType);
        item.setSubBomId(subBomId);
        item.setUnit(unit);
        item.setQuantity(new BigDecimal(quantity));
        item.setActualIssueQty(new BigDecimal(quantity));
        item.setLossRate(BigDecimal.ZERO);
        item.setMinIssueQty(null);
        return item;
    }

    private static Map<String, Object> pickItem(Long bomItemId, Long materialId, String code, String quantity,
                                                String coverage) {
        Map<String, Object> item = new HashMap<>();
        item.put("bomItemId", bomItemId);
        item.put("materialId", materialId);
        item.put("materialCode", code);
        item.put("materialName", code + "-name");
        item.put("quantity", new BigDecimal(quantity));
        item.put("coverageQuantity", new BigDecimal(coverage));
        item.put("allocationRatio", BigDecimal.ONE);
        item.put("allocationLossRate", BigDecimal.ZERO);
        return item;
    }

    private static InventoryOutboundOrder outbound(Long id, String outboundNo, InventoryOrderStatusEnum status) {
        InventoryOutboundOrder order = new InventoryOutboundOrder();
        order.setOutboundId(id);
        order.setOutboundNo(outboundNo);
        order.setSourceType("work_order");
        order.setSourceId(20L);
        order.setOutboundType("production");
        order.setOrderStatus(status.getValue());
        return order;
    }

    private static InventoryMaterial material(Long id) {
        InventoryMaterial material = new InventoryMaterial();
        material.setMaterialId(id);
        material.setMaterialCode(id == 301L ? "AUX" : (id == 201L ? "SFG" : "RM1"));
        material.setMaterialName(material.getMaterialCode() + "-name");
        material.setSpecification("spec");
        material.setUnit(id == 301L ? "M" : "PCS");
        return material;
    }

    private static InventoryStockItem stock(Long materialId) {
        InventoryStockItem stock = new InventoryStockItem();
        stock.setItemId(1000L + materialId);
        stock.setMaterialId(materialId);
        stock.setQuantity(new BigDecimal("100"));
        stock.setReservedQuantity(BigDecimal.ZERO);
        stock.setLocationId(5L);
        return stock;
    }

    private static InventoryWarehouse warehouse() {
        InventoryWarehouse warehouse = new InventoryWarehouse();
        warehouse.setWarehouseId(1L);
        return warehouse;
    }
}
