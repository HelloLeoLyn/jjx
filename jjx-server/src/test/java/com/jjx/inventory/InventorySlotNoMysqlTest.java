package com.jjx.inventory;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.domain.InventoryTransaction;
import com.jjx.inventory.dto.query.StockItemQueryDTO;
import com.jjx.inventory.dto.vo.StockItemVO;
import com.jjx.inventory.location.LocationHierarchyMapper;
import com.jjx.inventory.location.LocationHierarchyPolicy;
import com.jjx.inventory.mapper.*;
import com.jjx.inventory.service.impl.*;
import com.jjx.system.mapper.SysOperLogMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 格内序号（dev-20261213-017）真实 MySQL 会话临时表验收：
 * 1）同格 3 样物料序号 1/2/3 各自可查；2）同格重复序号被拒；
 * 3）移库到目标格重新取号、源格释放；4）反例：同格两条相同序号写不进库。
 * 正式库的库位/批次/流水由前后指纹核对保持不变；不启动服务。
 */
@EnabledIfEnvironmentVariable(named = "JJX_TEST_MYSQL", matches = "1")
class InventorySlotNoMysqlTest {

    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private InventoryStockMutationServiceImpl mutations;
    private InventorySlotNoService slotNos;
    private InventoryStockItemServiceImpl stockItems;
    private InventoryTransferServiceImpl transfers;
    private InventoryTransferStockService transferStocks;
    private InventoryTransferOrderMapper orderRows;
    private InventoryTransferItemMapper lineRows;
    private static Map<String, Object> original;

    private static DriverManagerDataSource source() {
        return new DriverManagerDataSource(
                System.getenv().getOrDefault("JJX_TEST_MYSQL_URL",
                        "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"),
                System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456"));
    }

    private static Map<String, Object> fingerprint() {
        return new JdbcTemplate(source()).queryForMap(
                "SELECT (SELECT COUNT(*) FROM inventory_storage_location) locations,"
                        + "(SELECT BIT_XOR(CRC32(CONCAT(location_id,':',location_code,':',location_name,':',COALESCE(parent_id,'NULL')))) FROM inventory_storage_location) names,"
                        + "(SELECT COUNT(*) FROM inventory_stock_item) batches,"
                        + "(SELECT SUM(quantity) FROM inventory_stock_item) quantity,"
                        + "(SELECT COUNT(*) FROM inventory_transaction) flows");
    }

    @BeforeAll static void before() { original = fingerprint(); }

    @AfterAll static void after() { assertEquals(original, fingerprint(), "真实业务库的库位、批次和流水须保持不变"); }

    @BeforeEach void setup() throws Exception {
        ds = new SingleConnectionDataSource(source().getConnection(), true);
        jdbc = new JdbcTemplate(ds);
        for (String table : List.of("inventory_warehouse", "inventory_storage_location", "inventory_item",
                "inventory_stock_item", "inventory_stock", "inventory_transaction",
                "inventory_transfer_order", "inventory_transfer_item", "inventory_inbound_item", "sys_oper_log")) {
            temporary(table);
        }
        jdbc.update("INSERT INTO inventory_warehouse(warehouse_id,warehouse_code,warehouse_name,status) "
                + "VALUES (1,'RAW','原料仓','0')");
        jdbc.update("INSERT INTO inventory_storage_location(location_id,warehouse_id,parent_id,location_code,location_name,status,capacity_enabled) "
                + "VALUES (11,1,NULL,'F-01-03-02','F区-01架-03层-02格','0',0),(12,1,NULL,'F-01-03-03','F区-01架-03层-03格','0',0)");
        jdbc.update("INSERT INTO inventory_item(inventory_item_id,item_type,source_id,item_code,item_name,unit) "
                + "VALUES (1,'material',1,'M1','物料1','M'),(2,'material',2,'M2','物料2','M'),(3,'material',3,'M3','物料3','M')");

        var configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        for (Class<?> type : List.of(LocationHierarchyMapper.class, InventoryStorageLocationMapper.class,
                InventoryWarehouseMapper.class, InventoryStockItemMapper.class, InventoryItemMapper.class,
                InventoryTransactionMapper.class, InventoryStockMapper.class, InventoryTransferOrderMapper.class,
                InventoryTransferItemMapper.class, SysOperLogMapper.class)) {
            configuration.addMapper(type);
        }
        var bean = new MybatisSqlSessionFactoryBean();
        bean.setDataSource(ds);
        bean.setConfiguration(configuration);
        bean.setGlobalConfig(new GlobalConfig().setBanner(false));
        var session = new SqlSessionTemplate(bean.getObject());
        var tx = new DataSourceTransactionManager(ds);

        var stocks = session.getMapper(InventoryStockItemMapper.class);
        var identities = session.getMapper(InventoryItemMapper.class);
        var locations = session.getMapper(InventoryStorageLocationMapper.class);
        var queries = session.getMapper(LocationHierarchyMapper.class);
        var summary = session.getMapper(InventoryStockMapper.class);
        var flows = session.getMapper(InventoryTransactionMapper.class);
        var orders = session.getMapper(InventoryTransferOrderMapper.class);
        var lines = session.getMapper(InventoryTransferItemMapper.class);

        var policy = new LocationHierarchyPolicy(queries, locations, identities);
        var mutationTarget = new InventoryStockMutationServiceImpl(stocks, summary, flows);
        mutationTarget.setLocationPolicy(policy);
        mutations = proxy(mutationTarget, tx);
        slotNos = new InventorySlotNoService(stocks);
        var stockItemTarget = new InventoryStockItemServiceImpl(stocks, locations,
                org.mapstruct.factory.Mappers.getMapper(com.jjx.inventory.converter.StockItemConverter.class), policy);
        stockItemTarget.setSlotNoService(slotNos);
        stockItems = proxy(stockItemTarget, tx);

        orderRows = orders;
        lineRows = lines;
        transferStocks = new InventoryTransferStockService(stocks, identities, locations, orders, lines,
                mutations, policy, queries, new ObjectMapper().findAndRegisterModules(),
                session.getMapper(SysOperLogMapper.class));
        transferStocks.setSlotNos(slotNos);
        transfers = proxy(new InventoryTransferServiceImpl(orders, transferStocks,
                mock(com.jjx.event.EventPublisher.class), lines, stocks, summary, flows, mutations,
                session.getMapper(InventoryWarehouseMapper.class), locations), tx);
        transfers.setSlotNos(slotNos);
    }

    @AfterEach void close() { if (ds != null) ds.destroy(); }

    private void temporary(String table) {
        String ddl = jdbc.queryForMap("SHOW CREATE TABLE " + table).get("Create Table").toString()
                .replaceFirst("CREATE TABLE", "CREATE TEMPORARY TABLE")
                .replaceAll("(?m)^\\s*CONSTRAINT[^\\n]*\\n", "")
                .replaceAll(",\\s*\\) ENGINE", "\n) ENGINE");
        jdbc.execute(ddl);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(T target, DataSourceTransactionManager tx) {
        var factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(tx, new AnnotationTransactionAttributeSource()));
        return (T) factory.getProxy();
    }

    private InventoryStockItem inbound(Long location, long item, String quantity) {
        var row = new InventoryStockItem();
        row.setInventoryItemId(item);
        row.setMaterialId(item);
        row.setMaterialCode("M" + item);
        row.setMaterialName("物料" + item);
        row.setWarehouseId(1L);
        row.setLocationId(location);
        row.setBatchNo("B" + UUID.randomUUID());
        row.setQuantity(BigDecimal.ZERO);
        row.setReservedQuantity(BigDecimal.ZERO);
        row.setUnitCost(new BigDecimal("2.5"));
        row.setSourceInboundItemId(889L);
        row.setIqcBatchId(552L);
        row.setStatus(1);
        var tx = new InventoryTransaction();
        tx.setLotId(777L);
        tx.setTransactionType("inbound");
        tx.setSourceType("INVENTORY_INBOUND");
        tx.setSourceItemId(889L);
        return mutations.applyDelta(row, new BigDecimal(quantity), tx);
    }

    private long approvedTransfer(InventoryStockItem source, Long toLocation, String quantity) {
        long id = transfers.create(Map.of("fromWarehouseId", 1L, "toWarehouseId", 1L,
                "fromLocationId", source.getLocationId(), "toLocationId", toLocation,
                "items", List.of(Map.of("sourceStockItemId", source.getItemId(), "quantity", quantity))));
        assertTrue(transfers.submitApprove(id));
        assertTrue(transfers.approve(id, 9L, "test", "批准"));
        return id;
    }

    private Integer slotOf(long itemId) {
        return jdbc.queryForObject("SELECT slot_no FROM inventory_stock_item WHERE item_id=?", Integer.class, itemId);
    }

    @Test
    void threeMaterialsInOneCellKeepSlotsOneTwoThreeAndAreQueryable() {
        var first = inbound(11L, 1L, "5");
        var second = inbound(11L, 2L, "6");
        var third = inbound(11L, 3L, "7");
        stockItems.updateSlotNo(first.getItemId(), 1);
        stockItems.updateSlotNo(second.getItemId(), 2);
        stockItems.updateSlotNo(third.getItemId(), 3);

        var query = new StockItemQueryDTO();
        query.setWarehouseId(1L);
        query.setLocationId(11L);
        query.setCurrent(1);
        query.setPageSize(20);
        var page = stockItems.page(query);
        var found = page.getRecords().stream().map(StockItemVO::getSlotNo).filter(Objects::nonNull).toList();
        assertEquals(3, page.getRecords().size());
        assertEquals(Set.of(1, 2, 3), new HashSet<>(found));
        assertEquals(3, slotNos.occupancy(11L).size());
    }

    @Test
    void duplicateSlotInSameCellIsRejectedByServiceAndByDatabase() {
        var first = inbound(11L, 1L, "5");
        stockItems.updateSlotNo(first.getItemId(), 1);
        var second = inbound(11L, 2L, "6");
        BusinessException error = assertThrows(BusinessException.class,
                () -> stockItems.updateSlotNo(second.getItemId(), 1));
        assertTrue(error.getMessage().contains("已被占用"));
        // 反例：绕过接口直写同一格的相同序号，必须被唯一键拒绝
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "INSERT INTO inventory_stock_item(item_id,inventory_item_id,material_id,warehouse_id,location_id,"
                        + "batch_no,material_code,material_name,quantity,reserved_quantity,status,lineage_key,slot_no) "
                        + "VALUES (901,3,3,1,11,'BX','M3','物料3',1,0,1,'',1)"));
        Integer other = inbound(12L, 2L, "6").getSlotNo();
        assertNull(other, "新建批次默认不编号，旧数据不回填");
    }

    @Test
    void transferRegeneratesTargetSlotAndReleasesSourceCell() {
        var source = inbound(11L, 1L, "5");
        stockItems.updateSlotNo(source.getItemId(), 1);
        var occupiedInTarget = inbound(12L, 2L, "6");
        stockItems.updateSlotNo(occupiedInTarget.getItemId(), 1);

        long id = approvedTransfer(source, 12L, "5");
        assertTrue(transfers.confirmOut(id, 9L, "test"));
        assertNull(slotOf(source.getItemId()), "源格序号在调出后释放");
        assertEquals(1, slotNos.nextFree(11L, null), "源格释放后 1 号可再次使用");

        var preview = transfers.slotPreview(id);
        assertEquals(2, preview.get(0).get("suggestedSlot"));
        assertEquals(List.of(1), preview.get(0).get("usedSlots"));

        assertTrue(transfers.confirmIn(id, 9L, "test"));
        Integer targetSlot = jdbc.queryForObject(
                "SELECT slot_no FROM inventory_stock_item WHERE location_id=12 AND inventory_item_id=1 AND quantity>0",
                Integer.class);
        assertEquals(2, targetSlot, "移库到目标格重新取号：同格最小空闲号");

        // 第二件从已释放的 1 号格移入同一目标格，重新取号得 3
        var second = inbound(11L, 3L, "4");
        stockItems.updateSlotNo(second.getItemId(), 1);
        long again = approvedTransfer(second, 12L, "4");
        assertTrue(transfers.confirmOut(again, 9L, "test"));
        assertTrue(transfers.confirmIn(again, 9L, "test"));
        assertEquals(3, jdbc.queryForObject(
                "SELECT MAX(slot_no) FROM inventory_stock_item WHERE location_id=12", Integer.class));
    }

    @Test
    void manualSlotAtConfirmInIsAcceptedButDuplicateIsRejected() {
        var source = inbound(11L, 1L, "5");
        var occupiedInTarget = inbound(12L, 2L, "6");
        stockItems.updateSlotNo(occupiedInTarget.getItemId(), 4);
        long id = approvedTransfer(source, 12L, "5");
        assertTrue(transfers.confirmOut(id, 9L, "test"));
        Long itemId = jdbc.queryForObject(
                "SELECT item_id FROM inventory_transfer_item WHERE transfer_id=? ORDER BY item_id LIMIT 1",
                Long.class, id);
        assertThrows(BusinessException.class,
                () -> transfers.confirmIn(id, 9L, "test", Map.of(itemId, 4)));
        assertTrue(transfers.confirmIn(id, 9L, "test", Map.of(itemId, 9)));
        assertEquals(9, jdbc.queryForObject(
                "SELECT slot_no FROM inventory_stock_item WHERE location_id=12 AND inventory_item_id=1 AND quantity>0",
                Integer.class));
    }

    @Test
    void cancelAfterOutRestoresSourceSlotWhenStillFree() {
        var source = inbound(11L, 1L, "5");
        stockItems.updateSlotNo(source.getItemId(), 2);
        long id = approvedTransfer(source, 12L, "5");
        assertTrue(transfers.confirmOut(id, 9L, "test"));
        assertNull(slotOf(source.getItemId()));
        // 取消回补入口：按冻结来源回补并恢复原位序号（cancel() 另需登录上下文，此处直接调用回补入口）
        var order = orderRows.selectById(id);
        var line = lineRows.selectByTransferId(id).get(0);
        transferStocks.in(order, line, 9L, "test", true);
        assertEquals(2, slotOf(source.getItemId()), "取消回补回原位序号");
    }
}
