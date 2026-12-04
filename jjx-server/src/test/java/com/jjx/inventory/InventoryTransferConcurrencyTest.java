package com.jjx.inventory;

import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.*;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.location.*;
import com.jjx.inventory.mapper.*;
import com.jjx.inventory.service.impl.*;
import com.jjx.system.domain.entity.SysOperLog;
import com.jjx.system.mapper.SysOperLogMapper;
import org.junit.jupiter.api.*;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import java.lang.reflect.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** H2多连接事务竞争验证；MySQL语义由独立临时表集验证，不冒充正式库并发验收。 */
class InventoryTransferConcurrencyTest {
    private JdbcTemplate jdbc;
    private InventoryTransferServiceImpl service;
    @BeforeEach void setup() throws Exception {
        var ds=new DriverManagerDataSource("jdbc:h2:mem:transfer"+UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000","sa","");
        jdbc=new JdbcTemplate(ds);
        for(Class<?> type:List.of(InventoryWarehouse.class,InventoryStorageLocation.class,InventoryItem.class,InventoryStockItem.class,
                InventoryStock.class,InventoryTransaction.class,InventoryTransferOrder.class,InventoryTransferItem.class,InventoryInboundItem.class,SysOperLog.class))table(type);
        var config=new MybatisConfiguration();config.setMapUnderscoreToCamelCase(true);
        for(Class<?> mapper:List.of(InventoryTransferOrderMapper.class,InventoryTransferItemMapper.class,InventoryStockItemMapper.class,
                InventoryStorageLocationMapper.class,InventoryWarehouseMapper.class,InventoryItemMapper.class,InventoryTransactionMapper.class,LocationHierarchyMapper.class,SysOperLogMapper.class)) config.addMapper(mapper);
        var bean=new MybatisSqlSessionFactoryBean();bean.setDataSource(ds);bean.setConfiguration(config);bean.setGlobalConfig(new GlobalConfig().setBanner(false));
        var session=new SqlSessionTemplate(bean.getObject());var tx=new DataSourceTransactionManager(ds);
        var orders=session.getMapper(InventoryTransferOrderMapper.class);var lines=session.getMapper(InventoryTransferItemMapper.class);
        var stocks=session.getMapper(InventoryStockItemMapper.class);var identities=session.getMapper(InventoryItemMapper.class);
        var locations=session.getMapper(InventoryStorageLocationMapper.class);var queries=session.getMapper(LocationHierarchyMapper.class);
        var summary=mock(InventoryStockMapper.class);var flows=session.getMapper(InventoryTransactionMapper.class);
        var policy=new LocationHierarchyPolicy(queries,locations,identities);
        var mutations=new InventoryStockMutationServiceImpl(stocks,summary,flows);mutations.setLocationPolicy(policy);
        var transferStocks=new InventoryTransferStockService(stocks,identities,locations,orders,lines,proxy(mutations,tx),policy,queries,new ObjectMapper().findAndRegisterModules(),session.getMapper(SysOperLogMapper.class));
        service=proxy(new InventoryTransferServiceImpl(orders,transferStocks,mock(com.jjx.event.EventPublisher.class),lines,stocks,summary,flows,mutations,session.getMapper(InventoryWarehouseMapper.class),locations),tx);
        jdbc.update("INSERT INTO inventory_warehouse(warehouse_id) VALUES (1)");
        jdbc.update("INSERT INTO inventory_storage_location(location_id,warehouse_id,status,location_name,capacity_enabled) VALUES (1,1,'0','A',false),(2,1,'0','B',false)");
        jdbc.update("INSERT INTO inventory_item(inventory_item_id,unit) VALUES (1,'PCS')");
        jdbc.update("INSERT INTO inventory_stock_item(item_id,inventory_item_id,warehouse_id,location_id,batch_no,material_code,material_name,quantity,reserved_quantity,status,lineage_key,source_inbound_item_id) VALUES (1,1,1,1,'B1','P1','成品',10,0,1,'',100)");
        jdbc.update("INSERT INTO inventory_inbound_item(item_id,lot_id) VALUES (100,777)");
    }
    @AfterEach void close(){jdbc.execute("SHUTDOWN");}
    private void table(Class<?> entity) {
        var cols=new LinkedHashMap<String,String>();
        for(Class<?> type=entity;type!=Object.class;type=type.getSuperclass()) for(var f:type.getDeclaredFields()) {
            if(Modifier.isStatic(f.getModifiers()) || f.isSynthetic() || cols.containsKey(f.getName()))continue;
            var field=f.getAnnotation(TableField.class);if(field!=null && !field.exist())continue;
            var kind=f.getType(); if(Map.class.isAssignableFrom(kind)||List.class.isAssignableFrom(kind))continue;
            String name=field!=null&&!field.value().isBlank()?field.value():f.getName().replaceAll("([A-Z])","_$1").toLowerCase(Locale.ROOT);
            String sql=f.isAnnotationPresent(TableId.class)?"BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY":
                    kind==Long.class?"BIGINT":kind==Integer.class?"INT":kind==Boolean.class?"BOOLEAN":kind==BigDecimal.class?"DECIMAL(18,4)":
                    kind==java.time.LocalDate.class?"DATE":kind==java.time.LocalDateTime.class?"TIMESTAMP":"VARCHAR(20000)";
            cols.put(f.getName(),name+" "+sql);
        }
        jdbc.execute("CREATE TABLE "+entity.getAnnotation(TableName.class).value()+"("+String.join(",",cols.values())+")");
    }
    @SuppressWarnings("unchecked") private static <T>T proxy(T target,DataSourceTransactionManager tx){var f=new ProxyFactory(target);f.setProxyTargetClass(true);f.addAdvice(new TransactionInterceptor(tx,new AnnotationTransactionAttributeSource()));return (T)f.getProxy();}
    private long approved(String quantity) {
        long id=service.create(Map.of("fromWarehouseId",1,"toWarehouseId",1,"fromLocationId",1,"toLocationId",2,
                "items",List.of(Map.of("sourceStockItemId",1,"quantity",quantity))));
        service.submitApprove(id);service.approve(id,9L,"test","批准");return id;
    }
    private List<Boolean> race(Callable<Boolean> a, Callable<Boolean> b) throws Exception {
        try(var pool=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);
            var first=pool.submit(()->{start.await();try{return a.call();}catch(BusinessException e){return false;}});
            var second=pool.submit(()->{start.await();try{return b.call();}catch(BusinessException e){return false;}});
            start.countDown();return List.of(first.get(10,TimeUnit.SECONDS),second.get(10,TimeUnit.SECONDS));
        }
    }
    @Test void concurrentOutAndInEachPostExactlyOnce() throws Exception {
        long id=approved("3");
        assertEquals(1,race(()->service.confirmOut(id,9L,"A"),()->service.confirmOut(id,9L,"B")).stream().filter(Boolean::booleanValue).count());
        assertEquals(1,race(()->service.confirmIn(id,9L,"A"),()->service.confirmIn(id,9L,"B")).stream().filter(Boolean::booleanValue).count());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_transaction",Integer.class));
        assertEquals(0,new BigDecimal("7").compareTo(jdbc.queryForObject("SELECT quantity FROM inventory_stock_item WHERE item_id=1",BigDecimal.class)));
        assertEquals(0,new BigDecimal("10").compareTo(jdbc.queryForObject("SELECT SUM(quantity) FROM inventory_stock_item",BigDecimal.class)));
        assertEquals(InventoryOrderStatusEnum.COMPLETED.getValue(),jdbc.queryForObject("SELECT order_status FROM inventory_transfer_order WHERE transfer_id=?",Integer.class,id));
    }
    @Test void differentOrdersCompetingForSameSourceCannotBorrowOrOverdraw() throws Exception {
        long a=approved("3"),b=approved("8");
        assertEquals(1,race(()->service.confirmOut(a,9L,"A"),()->service.confirmOut(b,9L,"B")).stream().filter(Boolean::booleanValue).count());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_transaction",Integer.class));
        assertTrue(jdbc.queryForObject("SELECT quantity FROM inventory_stock_item WHERE item_id=1",BigDecimal.class).signum()>0);
    }
}
