package com.jjx.inventory.location;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.mapper.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.TransactionDefinition;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** 独立临时 schema 中验证真实 MySQL 当前读；不触碰业务表，结束删除本测试 schema。 */
@EnabledIfEnvironmentVariable(named="JJX_TEST_MYSQL",matches="1")
class LocationPlacementMysqlTest {
    DriverManagerDataSource source, isolated; JdbcTemplate admin,jdbc; String schema; LocationHierarchyPolicy policy; LocationPlacementService placement;
    @BeforeEach void setup() throws Exception {
        String url=System.getenv().getOrDefault("JJX_TEST_MYSQL_URL","jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai");
        String user=System.getenv().getOrDefault("DB_USER","root"), password=System.getenv().getOrDefault("DB_PASS","123456");
        source=new DriverManagerDataSource(url,user,password);admin=new JdbcTemplate(source);
        String original;try(var connection=source.getConnection()){original=connection.getCatalog();}
        schema="jjx_test_place_"+UUID.randomUUID().toString().replace("-","");admin.execute("CREATE DATABASE `"+schema+"` CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci");
        String isolatedUrl=url.replace("/"+original+"?","/"+schema+"?");isolated=new DriverManagerDataSource(isolatedUrl,user,password);jdbc=new JdbcTemplate(isolated);
        for(String table:List.of("inventory_warehouse","inventory_storage_location","inventory_item","inventory_stock_item"))jdbc.execute("CREATE TABLE `"+table+"` LIKE `"+original+"`.`"+table+"`");
        jdbc.update("INSERT INTO inventory_warehouse(warehouse_id,warehouse_code,warehouse_name,warehouse_type,code_prefix,status) VALUES(1,'WH-TEST','测试仓','raw','R','0')");
        jdbc.update("INSERT INTO inventory_item(inventory_item_id,item_type,source_id,item_code,item_name,unit) VALUES(1,'material',1,'M1','测试材料','M')");
        jdbc.update("INSERT INTO inventory_storage_location(location_id,warehouse_id,location_code,location_name,status,capacity_enabled,capacity,capacity_unit) VALUES(1,1,'RA','A区','0',1,10,'M')");
        jdbc.update("INSERT INTO inventory_storage_location(location_id,warehouse_id,parent_id,location_code,location_name,status,capacity_enabled) VALUES(2,1,1,'RA-R01','A区-01架','0',0),(3,1,1,'RA-R02','A区-02架','0',0)");
        var config=new MybatisConfiguration();config.setMapUnderscoreToCamelCase(true);
        for(var type:List.of(LocationHierarchyMapper.class,LocationPlacementQuery.class,InventoryStorageLocationMapper.class,InventoryItemMapper.class))config.addMapper(type);
        var factory=new MybatisSqlSessionFactoryBean();factory.setDataSource(isolated);factory.setConfiguration(config);var session=new SqlSessionTemplate(factory.getObject());
        var queries=session.getMapper(LocationHierarchyMapper.class);
        policy=new LocationHierarchyPolicy(queries,session.getMapper(InventoryStorageLocationMapper.class),session.getMapper(InventoryItemMapper.class));
        placement=new LocationPlacementService(policy,queries,session.getMapper(LocationPlacementQuery.class));
    }
    @AfterEach void cleanup(){if(schema!=null){assertTrue(schema.matches("jjx_test_place_[0-9a-f]{32}"));admin.execute("DROP DATABASE `"+schema+"`");}}
    void insert(String batch,String qty){jdbc.update("INSERT INTO inventory_stock_item(inventory_item_id,material_id,material_code,material_name,warehouse_id,location_id,batch_no,quantity,reserved_quantity,unit_cost,status) VALUES(1,1,'M1','测试材料',1,2,?,?,0,1,1)",batch,new BigDecimal(qty));}
    @Test void readModelShowsExistingMaterialsAndAncestorCapacityWithoutWriting(){
        insert("B1","3");insert("B2","2");
        var row=new LocationPlacementService.Incoming("one",1L,2L,"M1","M",new BigDecimal("4"),null,null);
        var option=placement.options(new LocationPlacementService.OptionRequest(1L,List.of(row),"one",null,"all",0,30,null)).records().getFirst();
        assertTrue(option.sameMaterial());assertTrue(option.occupancyText().contains("2批"));assertTrue(option.capacityText().contains("剩余 5M"));assertFalse(option.disabled());
        var over=new LocationPlacementService.Incoming("two",1L,3L,"M1","M",new BigDecimal("2"),null,null);
        assertFalse(placement.check(List.of(row,over)).valid());assertEquals(new BigDecimal("5.0000"),jdbc.queryForObject("SELECT SUM(quantity) FROM inventory_stock_item",BigDecimal.class));
    }
    @Test void concurrentReceiptsWithOldSnapshotsCannotOverfillParent() throws Exception {
        var ready=new CountDownLatch(2);var go=new CountDownLatch(1);var executor=Executors.newFixedThreadPool(2);
        try {
            var work=new Callable<Boolean>(){public Boolean call(){
                var tx=new TransactionTemplate(new DataSourceTransactionManager(isolated));tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
                try{return tx.execute(status->{
                    assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_stock_item",Integer.class));ready.countDown();
                    try{if(!go.await(5,TimeUnit.SECONDS))throw new IllegalStateException("barrier timeout");}catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException(ex);}
                    policy.lockWarehouse(1L);var stock=new InventoryStockItem();stock.setWarehouseId(1L);stock.setLocationId(2L);stock.setInventoryItemId(1L);
                    policy.validateIncoming(stock,new BigDecimal("6"));insert(UUID.randomUUID().toString(),"6");return true;
                });}catch(BusinessException ex){assertTrue(ex.getMessage().contains("容量"));return false;}
            }};
            var first=executor.submit(work);var second=executor.submit(work);assertTrue(ready.await(5,TimeUnit.SECONDS));go.countDown();
            assertNotEquals(first.get(15,TimeUnit.SECONDS),second.get(15,TimeUnit.SECONDS));
            assertEquals(new BigDecimal("6.0000"),jdbc.queryForObject("SELECT SUM(quantity) FROM inventory_stock_item",BigDecimal.class));
        }finally{go.countDown();executor.shutdownNow();assertTrue(executor.awaitTermination(5,TimeUnit.SECONDS));}
    }
}
