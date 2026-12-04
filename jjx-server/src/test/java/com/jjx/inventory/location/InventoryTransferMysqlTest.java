package com.jjx.inventory.location;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.*;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import com.jjx.inventory.mapper.*;
import com.jjx.inventory.service.impl.InventoryStockMutationServiceImpl;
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
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 真 MySQL 会话临时表：正式位置、库存和流水均不写入；不启动服务。
 * 汇总已按物品+库位维护；本集使用真实汇总 mapper 单次扫描SQL。
 * 位置、批次、汇总、流水、移库单据、日志及事务回滚均执行真实 mapper SQL。
 */
@EnabledIfEnvironmentVariable(named="JJX_TEST_MYSQL",matches="1")
class InventoryTransferMysqlTest {
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private LocationHierarchyService service;
    private com.jjx.inventory.service.impl.InventoryTransferServiceImpl transfers;
    private InventoryTransferOrderMapper orderRows;
    private InventoryTransferItemMapper transferRows;
    private LocationHierarchyPolicy policy;
    private InventoryStockMutationServiceImpl mutations;
    private InventoryStockItemMapper stockRows;
    private SysOperLogMapper logRows;
    private static Map<String,Object> original;
    private static DriverManagerDataSource source(){return new DriverManagerDataSource(
            System.getenv().getOrDefault("JJX_TEST_MYSQL_URL","jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"),
            System.getenv().getOrDefault("DB_USER","root"),System.getenv().getOrDefault("DB_PASS","123456"));}
    private static Map<String,Object> fingerprint(){return new JdbcTemplate(source()).queryForMap("SELECT (SELECT COUNT(*) FROM inventory_storage_location) locations,(SELECT BIT_XOR(CRC32(CONCAT(location_id,':',location_code,':',location_name,':',COALESCE(parent_id,'NULL')))) FROM inventory_storage_location) names,(SELECT COUNT(*) FROM inventory_stock_item) batches,(SELECT SUM(quantity) FROM inventory_stock_item) quantity,(SELECT COUNT(*) FROM inventory_transaction) flows");}
    @BeforeAll static void before(){original=fingerprint();}
    @AfterAll static void after(){assertEquals(original,fingerprint(),"真实业务库的库位、批次和流水须保持不变");}

    @BeforeEach void setup() throws Exception {
        ds=new SingleConnectionDataSource(source().getConnection(),true);jdbc=new JdbcTemplate(ds);
        for(String table:List.of("inventory_warehouse","inventory_storage_location","inventory_item","inventory_stock_item","inventory_stock","inventory_transaction","inventory_transfer_order","inventory_transfer_item","inventory_inbound_item","inventory_outbound_item","sys_oper_log"))temporary(table);
        if (jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='inventory_transfer_item' AND COLUMN_NAME='source_stock_item_id'", Integer.class)==0)
            jdbc.execute("ALTER TABLE inventory_transfer_item ADD source_stock_item_id BIGINT NULL, ADD outbound_snapshot JSON NULL");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='inventory_stock_item' AND COLUMN_NAME='lineage_key'", Integer.class)==0) {
            jdbc.execute("ALTER TABLE inventory_stock_item ADD lineage_key VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT ''");
            jdbc.execute("ALTER TABLE inventory_stock_item DROP INDEX uk_item_position_batch_roll, ADD UNIQUE INDEX uk_item_position_batch_roll(inventory_item_id,warehouse_id,location_id,batch_no,roll_scope,lineage_key)");
        }
        jdbc.update("INSERT INTO inventory_warehouse(warehouse_id,warehouse_code,warehouse_name,status) VALUES (1,'RAW','原料仓','0'),(2,'TMP','临时仓','0')");
        jdbc.update("INSERT INTO inventory_item(inventory_item_id,item_type,source_id,item_code,item_name,unit) VALUES (1,'material',1,'AUX001929','原料','M'),(2,'material',2,'PCS001','零件','PCS')");
        var configuration=new MybatisConfiguration();configuration.setMapUnderscoreToCamelCase(true);
        for(Class<?> type:List.of(LocationHierarchyMapper.class,InventoryStorageLocationMapper.class,InventoryWarehouseMapper.class,InventoryStockItemMapper.class,InventoryItemMapper.class,InventoryTransactionMapper.class,InventoryStockMapper.class,InventoryTransferOrderMapper.class,InventoryTransferItemMapper.class,SysOperLogMapper.class))configuration.addMapper(type);
        var bean=new MybatisSqlSessionFactoryBean();bean.setDataSource(ds);bean.setConfiguration(configuration);bean.setGlobalConfig(new GlobalConfig().setBanner(false));
        var session=new SqlSessionTemplate(bean.getObject());var tx=new DataSourceTransactionManager(ds);
        var locations=session.getMapper(InventoryStorageLocationMapper.class);var items=session.getMapper(InventoryItemMapper.class);
        var queries=session.getMapper(LocationHierarchyMapper.class);stockRows=session.getMapper(InventoryStockItemMapper.class);
        policy=new LocationHierarchyPolicy(queries,locations,items);
        var summary=session.getMapper(InventoryStockMapper.class);
        var mutationTarget=new InventoryStockMutationServiceImpl(stockRows,summary,session.getMapper(InventoryTransactionMapper.class));mutationTarget.setLocationPolicy(policy);mutations=proxy(mutationTarget,tx);
        logRows=spy(session.getMapper(SysOperLogMapper.class));
        service=proxy(new LocationHierarchyService(queries,policy,locations,session.getMapper(InventoryWarehouseMapper.class),stockRows,items,mutations,session.getMapper(InventoryTransferOrderMapper.class),session.getMapper(InventoryTransferItemMapper.class),logRows,new ObjectMapper().findAndRegisterModules()),tx);
        orderRows=session.getMapper(InventoryTransferOrderMapper.class);
        transferRows=session.getMapper(InventoryTransferItemMapper.class);
        var transferStocks=new com.jjx.inventory.service.impl.InventoryTransferStockService(stockRows,items,locations,orderRows,transferRows,mutations,policy,queries,new ObjectMapper().findAndRegisterModules(),logRows);
        transfers=proxy(new com.jjx.inventory.service.impl.InventoryTransferServiceImpl(orderRows,transferStocks,mock(com.jjx.event.EventPublisher.class),transferRows,stockRows,summary,session.getMapper(InventoryTransactionMapper.class),mutations,session.getMapper(InventoryWarehouseMapper.class),locations),tx);

    }
    @AfterEach void close(){if(ds!=null)ds.destroy();}
    private void temporary(String table){String ddl=jdbc.queryForMap("SHOW CREATE TABLE "+table).get("Create Table").toString().replaceFirst("CREATE TABLE","CREATE TEMPORARY TABLE").replaceAll("(?m)^\\s*CONSTRAINT[^\\n]*\\n","").replaceAll(",\\s*\\) ENGINE","\n) ENGINE");jdbc.execute(ddl);}
    @SuppressWarnings("unchecked") private static <T>T proxy(T target,DataSourceTransactionManager tx){var factory=new ProxyFactory(target);factory.setProxyTargetClass(true);factory.addAdvice(new TransactionInterceptor(tx,new AnnotationTransactionAttributeSource()));return (T)factory.getProxy();}
    private static BigDecimal n(String value){return new BigDecimal(value);}
    private InventoryStorageLocation draft(String name,Long parent){var node=new InventoryStorageLocation();node.setWarehouseId(1L);node.setLocationName(name);node.setParentId(parent);return node;}
    private InventoryStorageLocation node(String name,Long parent){return service.saveNode(draft(name,parent),"Codex-test");}
    private InventoryStockItem inbound(Long location,long item,String quantity,boolean roll){
        var row=new InventoryStockItem();row.setInventoryItemId(item);row.setMaterialId(item);row.setMaterialCode(item==1?"AUX001929":"PCS001");row.setMaterialName("测试原料");row.setWarehouseId(1L);row.setLocationId(location);row.setBatchNo("B"+UUID.randomUUID());row.setQuantity(BigDecimal.ZERO);row.setReservedQuantity(BigDecimal.ZERO);row.setUnitCost(n("2.5"));row.setSourceInboundItemId(889L);
        if(roll){row.setRollNo("R"+UUID.randomUUID());row.setRollWidthMm(n("100"));row.setOriginalRollLengthM(n("100"));}
        var measurement=new com.jjx.inventory.measurement.MeasurementPolicy("M","M",com.jjx.inventory.measurement.MeasurementPolicy.Mode.SAME,null);
        row.setMeasurementSnapshot(com.jjx.inventory.service.impl.InventoryMeasurementSnapshotService.freeze(measurement,com.jjx.inventory.measurement.MeasurementCalculator.calculate(measurement,new com.jjx.inventory.measurement.MeasurementInput(n("10"),null,null,null,null,null,null))));row.setIqcBatchId(552L);row.setProductionDate(java.time.LocalDate.of(2026,11,1));row.setExpiryDate(java.time.LocalDate.of(2027,11,1));
        var tx=new InventoryTransaction();tx.setLotId(777L);tx.setTransactionType("inbound");tx.setSourceType("INVENTORY_INBOUND");tx.setSourceItemId(889L);
        return mutations.applyDelta(row,n(quantity),tx);
    }
    private LocationHierarchyService.Subdivision request(List<InventoryStorageLocation> children,LocationHierarchyService.Allocation... rows){return new LocationHierarchyService.Subdivision(children,List.of(rows),true);}
    private LocationHierarchyService.Allocation allocation(InventoryStockItem row,int child,String quantity){return new LocationHierarchyService.Allocation(row.getItemId(),child,n(quantity));}
    private long count(String table){return jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Long.class);}
    private void quantity(String expected,String sql){assertEquals(0,n(expected).compareTo(jdbc.queryForObject(sql,BigDecimal.class)));}


    private long create(InventoryStockItem row, Long targetWarehouse, Long targetLocation, String quantity) {
        return transfers.create(Map.of("fromWarehouseId",row.getWarehouseId(),"toWarehouseId",targetWarehouse,
                "fromLocationId",row.getLocationId(),"toLocationId",targetLocation,"items",List.of(Map.of("sourceStockItemId",row.getItemId(),"quantity",quantity))));
    }
    private long approved(InventoryStockItem row, Long targetWarehouse, Long targetLocation, String quantity) {
        long id=create(row,targetWarehouse,targetLocation,quantity);
        assertTrue(transfers.submitApprove(id)); assertTrue(transfers.approve(id,9L,"test","批准")); return id;
    }
    private BigDecimal quantity(long row){return jdbc.queryForObject("SELECT quantity FROM inventory_stock_item WHERE item_id=?",BigDecimal.class,row);}
    private InventoryStockItem at(InventoryStockItem source,Long warehouse,Long location,String quantity,Long inbound,Long lot){
        var row=new InventoryStockItem();org.springframework.beans.BeanUtils.copyProperties(source,row);
        row.setItemId(null);row.setWarehouseId(warehouse);row.setLocationId(location);row.setQuantity(BigDecimal.ZERO);row.setSourceInboundItemId(inbound);
        var tx=new InventoryTransaction();tx.setTransactionType("inbound");tx.setSourceItemId(inbound);tx.setLotId(lot);
        return mutations.applyDelta(row,n(quantity),tx);
    }
    @Test void exactSourceSameWarehouseMergeKeepsOtherStockAndTrace() {
        var a=node("A",null);var b=node("临时堆放",null);var source=inbound(a.getLocationId(),1,"10",false);
        var target=at(source,1L,b.getLocationId(),"5",889L,777L);
        var unrelated=inbound(a.getLocationId(),1,"99",false);
        long id=approved(source,1L,b.getLocationId(),"3");
        assertTrue(transfers.confirmOut(id,9L,"test"));assertFalse(transfers.confirmOut(id,9L,"test"));
        assertTrue(transfers.confirmIn(id,9L,"test"));assertFalse(transfers.confirmIn(id,9L,"test"));
        assertEquals(0,n("7").compareTo(quantity(source.getItemId())));assertEquals(0,n("8").compareTo(quantity(target.getItemId())));
        assertEquals(0,n("99").compareTo(quantity(unrelated.getItemId())));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_transaction WHERE source_type='INVENTORY_TRANSFER' AND source_id=? AND lot_id=777 AND source_item_id IS NOT NULL",Integer.class,id));
        assertEquals(0,n("114").compareTo(jdbc.queryForObject("SELECT SUM(total_quantity) FROM inventory_stock",BigDecimal.class)));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM sys_oper_log WHERE biz_type='transfer'",Integer.class));
        assertEquals(com.jjx.inventory.enums.InventoryOrderStatusEnum.COMPLETED.getValue(),orderRows.selectById(id).getOrderStatus());
    }
    @Test void sameBatchDifferentSourceCostAndMeasurementStaySeparate() throws Exception {
        var a=node("A",null);var b=node("B",null);var source=inbound(a.getLocationId(),1,"10",false);
        var target=at(source,1L,b.getLocationId(),"5",990L,778L);
        jdbc.update("UPDATE inventory_stock_item SET unit_cost=8,measurement_snapshot='{\"other\":true}' WHERE item_id=?",target.getItemId());
        long id=approved(source,1L,b.getLocationId(),"3");transfers.confirmOut(id,9L,"test");transfers.confirmIn(id,9L,"test");
        assertEquals(0,n("5").compareTo(quantity(target.getItemId())));
        var moved=jdbc.queryForMap("SELECT * FROM inventory_stock_item WHERE location_id=? AND source_inbound_item_id=889",b.getLocationId());
        assertEquals(0,n("3").compareTo((BigDecimal)moved.get("quantity")));assertEquals(source.getIqcBatchId(),((Number)moved.get("iqc_batch_id")).longValue());
        var frozen=com.jjx.inventory.service.impl.InventoryMeasurementSnapshotService.read(moved.get("measurement_snapshot").toString());
        assertEquals("M",frozen.policy().physicalUnit());assertEquals(0,n("10").compareTo(frozen.result().physicalQuantity()));
        assertEquals(0,n("10").compareTo(frozen.result().priceQuantity()));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_item WHERE location_id=? AND batch_no=?",Integer.class,b.getLocationId(),source.getBatchNo()));
    }
    @Test void finishedGoodsWithNullMaterialAndUnknownCostCanMoveAcrossWarehouses() {
        var a=node("A",null);var target=draft("接收位",null);target.setWarehouseId(2L);target=service.saveNode(target,"test");
        var source=inbound(a.getLocationId(),1,"10",false);
        jdbc.update("UPDATE inventory_item SET item_type='product',source_id=99 WHERE inventory_item_id=1");
        jdbc.update("UPDATE inventory_stock_item SET material_id=NULL,unit_cost=NULL WHERE item_id=?",source.getItemId());
        long id=approved(source,2L,target.getLocationId(),"3");assertFalse(transfers.confirmIn(id,9L,"test"));
        assertTrue(transfers.confirmOut(id,9L,"test"));assertTrue(transfers.confirmIn(id,9L,"test"));
        var moved=jdbc.queryForMap("SELECT material_id,unit_cost FROM inventory_stock_item WHERE warehouse_id=2");
        assertNull(moved.get("material_id"));assertNull(moved.get("unit_cost"));
    }
    @Test void reservationAndRollCannotBePartiallyMoved() {
        var a=node("A",null);var b=node("B",null);var source=inbound(a.getLocationId(),1,"10",false);
        jdbc.update("UPDATE inventory_stock_item SET reserved_quantity=8 WHERE item_id=?",source.getItemId());
        assertThrows(BusinessException.class,()->create(source,1L,b.getLocationId(),"3"));
        var roll=inbound(a.getLocationId(),1,"10",true);
        assertThrows(BusinessException.class,()->create(roll,1L,b.getLocationId(),"3"));
        long id=approved(roll,1L,b.getLocationId(),"10");transfers.confirmOut(id,9L,"test");transfers.confirmIn(id,9L,"test");
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_item WHERE roll_no=? AND quantity>0",Integer.class,roll.getRollNo()));
        assertEquals(0,n("0").compareTo(quantity(roll.getItemId())));
    }
    @Test void capacityFailureRollsBackInboundAndCanRetryAfterCapacityCorrection() {
        var a=node("A",null);var b=node("B",null);var source=inbound(a.getLocationId(),1,"10",false);
        long id=approved(source,1L,b.getLocationId(),"3");transfers.confirmOut(id,9L,"test");
        jdbc.update("UPDATE inventory_storage_location SET capacity_enabled=1,capacity=2,capacity_unit='M' WHERE location_id=?",b.getLocationId());
        int count=jdbc.queryForObject("SELECT COUNT(*) FROM inventory_transaction",Integer.class);
        assertThrows(BusinessException.class,()->transfers.confirmIn(id,9L,"test"));
        assertEquals(count,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_transaction",Integer.class));
        assertEquals(com.jjx.inventory.enums.InventoryOrderStatusEnum.OUT_CONFIRM.getValue(),orderRows.selectById(id).getOrderStatus());
        jdbc.update("UPDATE inventory_storage_location SET capacity=3 WHERE location_id=?",b.getLocationId());
        assertTrue(transfers.confirmIn(id,9L,"test"));
    }
    @Test void auditFailureRollsBackSourceSnapshotQuantityAndOrderTogether() {
        var a=node("A",null);var b=node("B",null);var source=inbound(a.getLocationId(),1,"10",false);
        long id=approved(source,1L,b.getLocationId(),"3");
        doThrow(new IllegalStateException("audit fail")).when(logRows).insert(any(com.jjx.system.domain.entity.SysOperLog.class));
        assertThrows(IllegalStateException.class,()->transfers.confirmOut(id,9L,"test"));
        assertEquals(0,n("10").compareTo(quantity(source.getItemId())));
        assertNull(transferRows.selectByTransferId(id).get(0).getOutboundSnapshot());
        assertEquals(com.jjx.inventory.enums.InventoryOrderStatusEnum.APPROVED.getValue(),orderRows.selectById(id).getOrderStatus());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_transaction WHERE source_type='INVENTORY_TRANSFER'",Integer.class));
    }
    @Test void cancellationRestoresExactSourceAndCannotCompensateTwiceOrCancelCompleted() {
        var a=node("A",null);var b=node("B",null);var source=inbound(a.getLocationId(),1,"10",false);
        long id=approved(source,1L,b.getLocationId(),"3");transfers.confirmOut(id,9L,"test");
        try(var security=mockStatic(com.jjx.system.utils.SecurityUtils.class)){
            security.when(com.jjx.system.utils.SecurityUtils::getUserId).thenReturn(9L);
            security.when(com.jjx.system.utils.SecurityUtils::getDisplayName).thenReturn("test");
            assertTrue(transfers.cancel(id,"取消"));assertFalse(transfers.cancel(id,"重复"));
            assertEquals(0,n("10").compareTo(quantity(source.getItemId())));
            long finished=approved(source,1L,b.getLocationId(),"3");transfers.confirmOut(finished,9L,"test");transfers.confirmIn(finished,9L,"test");
            assertFalse(transfers.cancel(finished,"不能取消"));
        }
    }
    @Test void incomingUsesFrozenSourceEvenIfOriginalMetadataChangesAfterOut() {
        var a=node("A",null);var b=node("B",null);var source=inbound(a.getLocationId(),1,"10",false);
        long id=approved(source,1L,b.getLocationId(),"3");transfers.confirmOut(id,9L,"test");
        jdbc.update("UPDATE inventory_stock_item SET source_inbound_item_id=990,unit_cost=8 WHERE item_id=?",source.getItemId());
        assertTrue(transfers.confirmIn(id,9L,"test"));
        var moved=jdbc.queryForMap("SELECT source_inbound_item_id,unit_cost FROM inventory_stock_item WHERE location_id=?",b.getLocationId());
        assertEquals(889L,((Number)moved.get("source_inbound_item_id")).longValue());assertEquals(0,n("2.5").compareTo((BigDecimal)moved.get("unit_cost")));
    }
    @Test void mixedUnitsAndUnknownCostsAreNotAddedOrFabricated() {
        var a=node("A",null);var b=node("B",null);var source=inbound(a.getLocationId(),1,"10",false);
        var piece=inbound(a.getLocationId(),2,"5",false);
        jdbc.update("UPDATE inventory_stock_item SET unit_cost=NULL WHERE item_id=?",piece.getItemId());
        long id=transfers.create(Map.of("fromWarehouseId",1,"toWarehouseId",1,"fromLocationId",a.getLocationId(),"toLocationId",b.getLocationId(),
                "items",List.of(Map.of("sourceStockItemId",source.getItemId(),"quantity","3"),Map.of("sourceStockItemId",piece.getItemId(),"quantity","2"))));
        assertNull(orderRows.selectById(id).getTotalQuantity());assertNull(orderRows.selectById(id).getTotalAmount());
    }
    @Test void disabledNonLeafAndWrongWarehouseTargetsRejected() {
        var a=node("A",null);var b=node("B",null);node("子位",b.getLocationId());var source=inbound(a.getLocationId(),1,"10",false);
        assertThrows(BusinessException.class,()->create(source,1L,b.getLocationId(),"3"));
        assertThrows(BusinessException.class,()->create(source,2L,a.getLocationId(),"3"));
        jdbc.update("UPDATE inventory_storage_location SET status='1' WHERE location_id=?",a.getLocationId());
        assertThrows(BusinessException.class,()->create(source,1L,b.getLocationId(),"3"));
    }
    @Test void oldUnboundOrderFailsClosedAndNoDirectStateBypass() {
        var a=node("A",null);var b=node("B",null);var source=inbound(a.getLocationId(),1,"10",false);
        long id=approved(source,1L,b.getLocationId(),"3");
        jdbc.update("UPDATE inventory_transfer_item SET source_stock_item_id=NULL WHERE transfer_id=?",id);
        assertThrows(BusinessException.class,()->transfers.confirmOut(id,9L,"test"));
        assertThrows(BusinessException.class,()->transfers.updateStatus(id,com.jjx.inventory.enums.InventoryOrderStatusEnum.DRAFT.getValue()));
        assertEquals(0,n("10").compareTo(quantity(source.getItemId())));
    }
}
