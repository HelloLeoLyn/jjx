package com.jjx.inventory.location;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.util.UnitCodes;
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
 * 2026-12-13（dev-20261213-016）：新增库位一律按 区-架-层-格 标准段命名/编码，本集用例同步为标准名。
 */
@EnabledIfEnvironmentVariable(named="JJX_TEST_MYSQL",matches="1")
class LocationHierarchyMysqlTest {
    private SingleConnectionDataSource ds;
    private JdbcTemplate jdbc;
    private LocationHierarchyService service;
    private LocationHierarchyPolicy policy;
    private InventoryStockMutationServiceImpl mutations;
    private InventoryStockItemMapper stockRows;
    private SysOperLogMapper logRows;
    private LocationHierarchyMapper queryMapper;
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
        jdbc.update("INSERT INTO inventory_warehouse(warehouse_id,warehouse_code,warehouse_name,warehouse_type,code_prefix,status) VALUES (1,'WH02','原料仓','raw','R','0'),(2,'WH01','成品仓','finished','F','0')");
        jdbc.update("INSERT INTO inventory_item(inventory_item_id,item_type,source_id,item_code,item_name,unit) VALUES (1,'material',1,'AUX001929','原料','M'),(2,'material',2,'PCS001','零件','PCS')");
        var configuration=new MybatisConfiguration();configuration.setMapUnderscoreToCamelCase(true);
        for(Class<?> type:List.of(LocationHierarchyMapper.class,InventoryStorageLocationMapper.class,InventoryWarehouseMapper.class,InventoryStockItemMapper.class,InventoryItemMapper.class,InventoryTransactionMapper.class,InventoryStockMapper.class,InventoryTransferOrderMapper.class,InventoryTransferItemMapper.class,SysOperLogMapper.class))configuration.addMapper(type);
        var bean=new MybatisSqlSessionFactoryBean();bean.setDataSource(ds);bean.setConfiguration(configuration);bean.setGlobalConfig(new GlobalConfig().setBanner(false));
        var session=new SqlSessionTemplate(bean.getObject());var tx=new DataSourceTransactionManager(ds);
        var locations=session.getMapper(InventoryStorageLocationMapper.class);var items=session.getMapper(InventoryItemMapper.class);
        var queries=session.getMapper(LocationHierarchyMapper.class);queryMapper=queries;stockRows=session.getMapper(InventoryStockItemMapper.class);
        policy=new LocationHierarchyPolicy(queries,locations,items);
        var summary=session.getMapper(InventoryStockMapper.class);
        var mutationTarget=new InventoryStockMutationServiceImpl(stockRows,summary,session.getMapper(InventoryTransactionMapper.class));mutationTarget.setLocationPolicy(policy);mutations=proxy(mutationTarget,tx);
        // Mockito inline 无法 spy JDK 代理的 MyBatis mapper（jdk.proxy2）；改用接口 mock 委托真实 mapper，
        // 保留真实写入，同时允许回滚用例用 doThrow 覆盖 insert。
        logRows=mock(SysOperLogMapper.class,org.mockito.AdditionalAnswers.delegatesTo(session.getMapper(SysOperLogMapper.class)));
        service=proxy(new LocationHierarchyService(queries,policy,locations,session.getMapper(InventoryWarehouseMapper.class),stockRows,items,mutations,session.getMapper(InventoryTransferOrderMapper.class),session.getMapper(InventoryTransferItemMapper.class),logRows,new ObjectMapper().findAndRegisterModules()),tx);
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
        row.setMeasurementSnapshot("{\"locationRegression\":true}");row.setIqcBatchId(552L);row.setProductionDate(java.time.LocalDate.of(2026,11,1));row.setExpiryDate(java.time.LocalDate.of(2027,11,1));
        var tx=new InventoryTransaction();tx.setLotId(777L);tx.setTransactionType("inbound");tx.setSourceType("INVENTORY_INBOUND");tx.setSourceItemId(889L);
        return mutations.applyDelta(row,n(quantity),tx);
    }
    private LocationHierarchyService.Subdivision request(List<InventoryStorageLocation> children,LocationHierarchyService.Allocation... rows){return new LocationHierarchyService.Subdivision(children,List.of(rows),true);}
    private LocationHierarchyService.Allocation allocation(InventoryStockItem row,int child,String quantity){return new LocationHierarchyService.Allocation(row.getItemId(),child,n(quantity));}
    private long count(String table){return jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Long.class);}
    private void quantity(String expected,String sql){assertEquals(0,n(expected).compareTo(jdbc.queryForObject(sql,BigDecimal.class)));}

    @Test void unknownCapacityDisplaysAndStandardCodesFollowSegments(){
        var area=node("A区",null);var shelf=node("A区-01架",area.getLocationId());
        assertNull(service.tree(1L).getFirst().getCapacity());assertNull(service.tree(1L).getFirst().getUsedCapacity());
        assertEquals("A区",service.tree(1L).getFirst().getLocationName());
        assertEquals("RA-R01",shelf.getLocationCode());
        assertEquals("A区 / A区-01架",service.tree(1L).getFirst().children.getFirst().path);
        var stock=inbound(shelf.getLocationId(),1,"1",false);
        var itemService=new com.jjx.inventory.service.impl.InventoryStockItemServiceImpl(stockRows,mock(InventoryStorageLocationMapper.class),org.mapstruct.factory.Mappers.getMapper(com.jjx.inventory.converter.StockItemConverter.class),policy);
        assertEquals("A区 / A区-01架",itemService.getById(stock.getItemId()).getLocationName());
        shelf.setCapacityEnabled(false);var changed=service.saveNode(shelf,"Codex-test");
        assertEquals("RA-R01",changed.getLocationCode());assertEquals("A区-01架",changed.getLocationName());
    }
    @Test void rejectsCyclesCrossWarehouseAndDuplicateCodes(){
        var a=node("A区",null);var b=node("A区-01架",a.getLocationId());
        a.setParentId(b.getLocationId());assertThrows(BusinessException.class,()->service.saveNode(a,"test"));
        var cross=draft("B区",a.getLocationId());cross.setWarehouseId(2L);assertThrows(BusinessException.class,()->service.saveNode(cross,"test"));
        var duplicate=draft("A区-01架",null);assertThrows(BusinessException.class,()->service.saveNode(duplicate,"test"));assertEquals(2,count("inventory_storage_location"));
    }
    @Test void onlyEnabledLeavesAcceptInventoryAndOccupiedLeafRequiresAllocation(){
        var root=node("A区",null);var leaf=node("A区-01架",root.getLocationId());
        assertThrows(BusinessException.class,()->inbound(root.getLocationId(),1,"5",false));
        inbound(leaf.getLocationId(),1,"5",false);
        assertThrows(BusinessException.class,()->node("A区-01架-01层",leaf.getLocationId()));
        assertThrows(BusinessException.class,()->service.status(root.getLocationId(),StorageLocationStatusEnum.DISABLED.getCode(),"test"));
        var empty=node("B区",null);service.status(empty.getLocationId(),StorageLocationStatusEnum.DISABLED.getCode(),"test");
        assertThrows(BusinessException.class,()->inbound(empty.getLocationId(),1,"1",false));
    }
    @Test void aggregatesReceivingIssuingBalanceSeparatelyByUnit(){
        var root=node("A区",null);var a=node("A区-01架",root.getLocationId());var b=node("A区-02架",root.getLocationId());
        inbound(a.getLocationId(),1,"194",false);inbound(b.getLocationId(),2,"3",false);
        var balances=service.tree(1L).getFirst().balances;assertEquals(2,balances.size());
        var m=balances.stream().filter(row->row.unit().equals("M")).findFirst().orElseThrow();assertEquals(0,n("194").compareTo(m.quantity()));assertEquals(0,n("194").compareTo(m.received()));assertEquals(0,BigDecimal.ZERO.compareTo(m.issued()));
    }
    @Test void optionalCapacityValidatesUnitAndAncestorTotals(){
        var root=node("A区",null);var leaf=node("A区-01架",root.getLocationId());
        root.setCapacityEnabled(true);root.setCapacityUnit("M");root.setCapacity(n("5"));service.saveNode(root,"test");
        inbound(leaf.getLocationId(),1,"5",false);
        assertThrows(BusinessException.class,()->inbound(leaf.getLocationId(),1,"0.01",false));
        assertThrows(BusinessException.class,()->inbound(leaf.getLocationId(),2,"1",false));
        root.setCapacityEnabled(false);service.saveNode(root,"test");inbound(leaf.getLocationId(),2,"1",false);
        root.setCapacityEnabled(true);assertThrows(BusinessException.class,()->service.saveNode(root,"test"));
        quantity("6","SELECT SUM(quantity) FROM inventory_stock_item");
    }
    @Test void occupiedOrHistoricallyUsedLocationsCannotBeDeleted(){
        var parent=node("A区",null);var leaf=node("A区-01架",parent.getLocationId());var stock=inbound(leaf.getLocationId(),1,"4",false);
        assertThrows(BusinessException.class,()->service.delete(parent.getLocationId()));assertThrows(BusinessException.class,()->service.delete(leaf.getLocationId()));
        var tx=new InventoryTransaction();tx.setTransactionType("outbound");mutations.applyDelta(stock,n("-4"),tx);
        service.status(leaf.getLocationId(),StorageLocationStatusEnum.DISABLED.getCode(),"test");assertThrows(BusinessException.class,()->service.delete(leaf.getLocationId()));
        var empty=node("B区",null);service.delete(empty.getLocationId());assertEquals(2,count("inventory_storage_location"));
    }
    @Test void subdividesAtomicallyWithPairedLedgerAndPreservedBatchLineage(){
        var parent=node("A区",null);var stock=inbound(parent.getLocationId(),1,"10",false);
        var result=service.subdivide(parent.getLocationId(),request(List.of(draft("暂存分区A",null),draft("暂存分区B",null)),allocation(stock,0,"3"),allocation(stock,1,"7")),"Codex-test",1L,"Codex");
        assertNotNull(result.transferNo());assertEquals(3,count("inventory_storage_location"));assertEquals(5,count("inventory_transaction"));assertEquals(1,count("sys_oper_log"));assertEquals(2,count("inventory_transfer_item"));
        quantity("10","SELECT SUM(quantity) FROM inventory_stock_item");quantity("10","SELECT SUM(quantity) FROM inventory_transaction");quantity("10","SELECT SUM(total_quantity) FROM inventory_stock");
        quantity("0","SELECT quantity FROM inventory_stock_item WHERE item_id="+stock.getItemId());
        var destinations=jdbc.queryForList("SELECT * FROM inventory_stock_item WHERE quantity>0");assertEquals(2,destinations.size());
        for(var destination:destinations){assertEquals(stock.getBatchNo(),destination.get("batch_no"));assertEquals(889L,((Number)destination.get("source_inbound_item_id")).longValue());assertEquals(552L,((Number)destination.get("iqc_batch_id")).longValue());assertEquals(0,n("2.5").compareTo((BigDecimal)destination.get("unit_cost")));assertTrue(destination.get("measurement_snapshot").toString().contains("locationRegression"));assertNotNull(destination.get("production_date"));assertNotNull(destination.get("expiry_date"));}
        var root=service.tree(1L).getFirst();assertFalse(root.leaf);assertEquals(2,root.children.size());
        assertEquals("A区-01架",root.children.getFirst().getLocationName());
        assertEquals(4,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_transaction WHERE source_type='INVENTORY_TRANSFER' AND lot_id=777",Integer.class));
        quantity("10","SELECT total_quantity FROM inventory_transfer_order");
    }
    @Test void incompleteDuplicateReservedAndUnconfirmedAllocationsDoNotWrite(){
        var parent=node("A区",null);var stock=inbound(parent.getLocationId(),1,"10",false);var children=List.of(draft("新位",null));
        assertThrows(BusinessException.class,()->service.subdivide(parent.getLocationId(),request(children,allocation(stock,0,"9")),"test",1L,"test"));
        assertThrows(BusinessException.class,()->service.subdivide(parent.getLocationId(),request(children,allocation(stock,0,"5"),allocation(stock,0,"5")),"test",1L,"test"));
        assertThrows(BusinessException.class,()->service.subdivide(parent.getLocationId(),new LocationHierarchyService.Subdivision(children,List.of(allocation(stock,0,"10")),false),"test",1L,"test"));
        jdbc.update("UPDATE inventory_stock_item SET reserved_quantity=1 WHERE item_id=?",stock.getItemId());
        assertThrows(BusinessException.class,()->service.subdivide(parent.getLocationId(),request(children,allocation(stock,0,"10")),"test",1L,"test"));
        assertEquals(1,count("inventory_storage_location"));assertEquals(1,count("inventory_transaction"));assertEquals(0,count("inventory_transfer_order"));
    }
    @Test void physicalRollMovesWholeAndKeepsOriginalSourceAndMeasurements(){
        jdbc.update("UPDATE inventory_item SET unit='㎡' WHERE inventory_item_id=1");
        var parent=node("A区",null);var stock=inbound(parent.getLocationId(),1,"10",true);
        assertThrows(BusinessException.class,()->service.subdivide(parent.getLocationId(),request(List.of(draft("A",null),draft("B",null)),allocation(stock,0,"5"),allocation(stock,1,"5")),"test",1L,"test"));
        var result=service.subdivide(parent.getLocationId(),request(List.of(draft("整卷区",null)),allocation(stock,0,"10")),"test",1L,"test");
        var target=stockRows.selectList(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<InventoryStockItem>().eq(InventoryStockItem::getLocationId,result.childIds().getFirst())).getFirst();
        assertEquals(stock.getRollNo(),target.getRollNo());assertEquals(stock.getSourceInboundItemId(),target.getSourceInboundItemId());assertEquals(0,stock.getRollWidthMm().compareTo(target.getRollWidthMm()));assertEquals(0,stock.getOriginalRollLengthM().compareTo(target.getOriginalRollLengthM()));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_item WHERE quantity>0 AND roll_no=?",Integer.class,stock.getRollNo()));
    }
    @Test void failureAfterMovementRollsBackChildrenDocumentsLedgerBalancesAndAudit(){
        var parent=node("A区",null);var stock=inbound(parent.getLocationId(),1,"10",false);
        doThrow(new BusinessException("日志失败")).when(logRows).insert(any(com.jjx.system.domain.entity.SysOperLog.class));
        assertThrows(BusinessException.class,()->service.subdivide(parent.getLocationId(),request(List.of(draft("回滚子位",null)),allocation(stock,0,"10")),"test",1L,"test"));
        assertEquals(1,count("inventory_storage_location"));assertEquals(1,count("inventory_transaction"));assertEquals(1,count("inventory_stock_item"));assertEquals(0,count("inventory_transfer_order"));assertEquals(0,count("inventory_transfer_item"));assertEquals(0,count("sys_oper_log"));
        quantity("10","SELECT quantity FROM inventory_stock_item");quantity("10","SELECT SUM(total_quantity) FROM inventory_stock");
    }

    @Test void batchStatusIsAtomicAndDefaultOrSummaryReferencesAreRetained(){
        var empty=node("A区",null);var occupied=node("B区",null);inbound(occupied.getLocationId(),1,"3",false);
        assertThrows(BusinessException.class,()->service.batchStatus(List.of(empty.getLocationId(),occupied.getLocationId()),StorageLocationStatusEnum.DISABLED.getCode(),"test"));
        assertEquals(StorageLocationStatusEnum.NORMAL.getCode(),jdbc.queryForObject("SELECT status FROM inventory_storage_location WHERE location_id=?",String.class,empty.getLocationId()));
        jdbc.update("UPDATE inventory_item SET default_location_id=? WHERE inventory_item_id=1",empty.getLocationId());
        assertThrows(BusinessException.class,()->service.delete(empty.getLocationId()));
    }

    @Test void productInventoryCanBeMovedWithoutFabricatingMaterialIdentityAndMixedUnitsAreNotAdded(){
        jdbc.update("UPDATE inventory_item SET item_type='product' WHERE inventory_item_id=2");
        var parent=node("A区",null);var material=inbound(parent.getLocationId(),1,"10",false);var product=inbound(parent.getLocationId(),2,"2",false);
        jdbc.update("UPDATE inventory_stock_item SET material_id=NULL WHERE item_id=?",product.getItemId());
        service.subdivide(parent.getLocationId(),request(List.of(draft("米位",null),draft("成品位",null)),allocation(material,0,"10"),allocation(product,1,"2")),"test",1L,"test");
        assertNull(jdbc.queryForObject("SELECT total_quantity FROM inventory_transfer_order",BigDecimal.class));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_transfer_item WHERE inventory_item_id=2 AND material_id IS NULL",Integer.class));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_transfer_item WHERE status=1",Integer.class));
    }

    @Test void lazyChildrenReturnsOnlyRequestedLayerWithFlags(){
        var a=node("A区",null);var b=node("B区",null);var c=node("C区",null);var d=node("D区",null);
        var a1=node("A区-01架",a.getLocationId());var a11=node("A区-01架-01层",a1.getLocationId());
        var roots=service.children(1L,null);
        assertEquals(4,roots.size());
        assertEquals(List.of("A区","B区","C区","D区"),roots.stream().map(InventoryStorageLocation::getLocationName).toList());
        var rootA=roots.stream().filter(row->"A区".equals(row.getLocationName())).findFirst().orElseThrow();
        assertTrue(rootA.hasChildren);assertFalse(rootA.leaf);assertTrue(rootA.children.isEmpty());
        assertEquals(StorageLocationStatusEnum.NORMAL.getCode(),rootA.getStatus());
        var shelves=service.children(1L,a.getLocationId());
        assertEquals(1,shelves.size());assertEquals("A区-01架",shelves.getFirst().getLocationName());assertTrue(shelves.getFirst().hasChildren);
        var levels=service.children(1L,a1.getLocationId());
        assertEquals(1,levels.size());assertFalse(levels.getFirst().hasChildren);assertTrue(levels.getFirst().leaf);assertTrue(levels.getFirst().children.isEmpty());
        assertTrue(service.children(1L,a11.getLocationId()).isEmpty());
        assertThrows(BusinessException.class,()->service.children(1L,999L));
        assertTrue(b.getLocationId()>0 && c.getLocationId()>0 && d.getLocationId()>0);
    }

    @Test void leafSearchReturnsOnlyEnabledLeavesMatchingKeywordAndLimit(){
        var rootA=node("A区",null);var rootB=node("B区",null);
        var shelfA=node("A区-01架",rootA.getLocationId());var shelfB=node("B区-01架",rootB.getLocationId());
        var leafA1=node("A区-01架-01层",shelfA.getLocationId());var leafA2=node("A区-01架-02层",shelfA.getLocationId());
        var leafB1=node("B区-01架-01层",shelfB.getLocationId());
        service.status(leafA2.getLocationId(),StorageLocationStatusEnum.DISABLED.getCode(),"test");
        service.status(rootB.getLocationId(),StorageLocationStatusEnum.DISABLED.getCode(),"test");
        var matched=service.searchLeaves(1L,"01层",null);
        assertEquals(List.of(leafA1.getLocationId()),matched.stream().map(InventoryStorageLocation::getLocationId).toList());
        assertEquals(List.of(leafA1.getLocationId()),service.searchLeaves(1L,"01架",null).stream().map(InventoryStorageLocation::getLocationId).toList());
        assertEquals(1,service.searchLeaves(1L,"A区",1).size());
        service.generate(1L,"Z",1,2,1,3,1,9,"test");
        assertEquals(50,service.searchLeaves(1L,null,null).size());
        assertTrue(leafB1.getLocationId()>0);
    }

    @Test void generateCartesianRangesReusesParentsSkipsExistingAndIsIdempotent(){
        var first=service.generate(1L,"F",1,2,1,2,1,2,"test");
        assertEquals(8,first.size());
        assertEquals(1+2+4+8,count("inventory_storage_location"));
        var leafIds=String.join(",",first.stream().map(String::valueOf).toList());
        var createdNames=jdbc.queryForList("SELECT location_name FROM inventory_storage_location WHERE location_id IN ("+leafIds+")",String.class);
        assertEquals(8,createdNames.size());
        assertTrue(createdNames.stream().allMatch(name->name.endsWith("格")));
        var names=jdbc.queryForList("SELECT location_name FROM inventory_storage_location ORDER BY location_name",String.class);
        assertTrue(names.containsAll(List.of("F区","F区-01架","F区-02架-02层","F区-02架-02层-02格")));
        var codes=jdbc.queryForList("SELECT location_code FROM inventory_storage_location",String.class);
        assertTrue(codes.containsAll(List.of("RF","RF-R01","RF-R01L01","RF-R01L01B01","RF-R02L02B02")));
        var second=service.generate(1L,"F",1,2,1,2,1,3,"test");
        assertEquals(4,second.size());
        assertEquals(1+2+4+12,count("inventory_storage_location"));
        assertTrue(service.generate(1L,"F",1,2,1,2,1,3,"test").isEmpty());
        assertEquals(1+2+4+12,count("inventory_storage_location"));
        assertEquals(12,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_storage_location WHERE location_name LIKE 'F区-%格'",Integer.class));
    }

    @Test void generateRejectsRangesOutside01To09OrReversedAndAcceptsBoundary(){
        assertThrows(BusinessException.class,()->service.generate(1L,"F",0,1,1,1,1,1,"test"));
        assertThrows(BusinessException.class,()->service.generate(1L,"F",1,10,1,1,1,1,"test"));
        assertThrows(BusinessException.class,()->service.generate(1L,"F",1,1,0,1,1,1,"test"));
        assertThrows(BusinessException.class,()->service.generate(1L,"F",1,1,1,1,1,10,"test"));
        assertThrows(BusinessException.class,()->service.generate(1L,"F",2,1,1,1,1,1,"test"));
        assertThrows(BusinessException.class,()->service.generate(1L,"F",1,1,3,2,1,1,"test"));
        assertThrows(BusinessException.class,()->service.generate(1L,"F",1,1,1,1,4,3,"test"));
        assertThrows(BusinessException.class,()->service.generate(1L,"f",1,1,1,1,1,1,"test"));
        assertThrows(BusinessException.class,()->service.generate(1L,"F",null,1,1,1,1,1,"test"));
        assertEquals(0,count("inventory_storage_location"));
        var boundary=service.generate(1L,"F",9,9,9,9,9,9,"test");
        assertEquals(1,boundary.size());
        assertEquals(4,count("inventory_storage_location"));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_storage_location WHERE location_code='RF-R09L09B09'",Integer.class));
    }

    @Test void treeAggregatesMatchLegacySubtreeSumByUnit(){
        var rootA=node("A区",null);var shelfA=node("A区-01架",rootA.getLocationId());
        var leafA1=node("A区-01架-01层",shelfA.getLocationId());var leafA2=node("A区-01架-02层",shelfA.getLocationId());
        var rootB=node("B区",null);var leafB=node("B区-01架",rootB.getLocationId());
        var stock=inbound(leafA1.getLocationId(),1,"10",false);
        inbound(leafA2.getLocationId(),2,"4",false);
        inbound(leafA1.getLocationId(),1,"6",false);
        inbound(leafB.getLocationId(),2,"9",false);
        var tx=new InventoryTransaction();tx.setTransactionType("outbound");mutations.applyDelta(stock,n("-3"),tx);
        var roots=service.tree(1L);
        assertEquals(2,roots.size());
        assertTreeMatchesLegacyAggregation(roots);
    }

    private void assertTreeMatchesLegacyAggregation(List<LocationHierarchyService.Node> roots){
        var locations=queryMapper.locations(1L);
        var index=new LinkedHashMap<Long,InventoryStorageLocation>();
        locations.forEach(row->index.put(row.getLocationId(),row));
        var balances=queryMapper.balances(1L);var flows=queryMapper.flows(1L);
        var pending=new ArrayDeque<LocationHierarchyService.Node>();
        roots.forEach(pending::add);
        while(!pending.isEmpty()){
            var node=pending.removeFirst();pending.addAll(node.children);
            var ids=policy.subtree(node.getLocationId(),index);
            var expected=new TreeMap<String,BigDecimal[]>();
            for(var row:balances) if(inScope(row,ids)){
                var values=expected.computeIfAbsent(Objects.toString(UnitCodes.normalize(Objects.toString(row.get("unit"),"")),"未设单位"),key->new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO});
                values[2]=values[2].add(new BigDecimal(row.get("quantity").toString()));
                values[3]=values[3].add(new BigDecimal(row.get("reserved").toString()));
            }
            for(var row:flows) if(inScope(row,ids)){
                var values=expected.computeIfAbsent(Objects.toString(UnitCodes.normalize(Objects.toString(row.get("unit"),"")),"未设单位"),key->new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO});
                values[0]=values[0].add(new BigDecimal(row.get("received").toString()));
                values[1]=values[1].add(new BigDecimal(row.get("issued").toString()));
            }
            var actual=new TreeMap<String,LocationHierarchyService.Balance>();
            node.balances.forEach(value->actual.put(value.unit(),value));
            assertEquals(expected.keySet(),actual.keySet(),"单位集合须与改前一致："+node.getLocationName());
            for(var entry:expected.entrySet()){
                var value=actual.get(entry.getKey());
                assertEquals(0,entry.getValue()[0].compareTo(value.received()),"收："+node.getLocationName()+" "+entry.getKey());
                assertEquals(0,entry.getValue()[1].compareTo(value.issued()),"发："+node.getLocationName()+" "+entry.getKey());
                assertEquals(0,entry.getValue()[2].compareTo(value.quantity()),"存："+node.getLocationName()+" "+entry.getKey());
                assertEquals(0,entry.getValue()[3].compareTo(value.reserved()),"预留："+node.getLocationName()+" "+entry.getKey());
            }
            boolean hasChildren=index.values().stream().anyMatch(row->node.getLocationId().equals(row.getParentId()));
            assertEquals(hasChildren,node.hasChildren);
            assertEquals(!hasChildren,node.leaf);
        }
    }
    private static boolean inScope(Map<String,Object> row,Set<Long> ids){return row.get("location_id") instanceof Number id && ids.contains(id.longValue());}
}
