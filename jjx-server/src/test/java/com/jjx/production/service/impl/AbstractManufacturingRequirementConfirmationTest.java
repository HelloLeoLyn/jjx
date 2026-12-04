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
abstract class AbstractManufacturingRequirementConfirmationTest extends AbstractManufacturingRequirementTest {
    ManufacturingRequirementRepository repository;
    ManufacturingRequirementConfirmationService confirmations;
    ManufacturingRequirementAllocationService allocations;
    InventoryStockItemMapper stocks;
    InventoryStockMapper stockSummary;
    DataSourceTransactionManager transactions;
    MockedStatic<SecurityUtils> security;
    protected boolean mysql() { return false; }

    @BeforeEach void setupConfirmation() throws Exception {
        security=mockStatic(SecurityUtils.class);security.when(SecurityUtils::getUsername).thenReturn("bom023-test");
        Path migration=Path.of("/home/administrator/jjx/jjx-docs/sql/migrations/433_manufacturing_requirement_confirmation.sql");
        if(!Files.exists(migration))migration=Path.of("/home/administrator/jjx/jjx-docs/sql/migrations/applied/433_manufacturing_requirement_confirmation.sql");
        String sql=Files.readString(migration);
        sql=sql.replaceAll("(?m)^--.*$","");
        if(!mysql())sql=sql.replaceAll("(?i) JSON", " VARCHAR(1000000)").replaceAll("(?s) ENGINE=InnoDB[^;]*", "");
        for(String statement:sql.split(";"))if(!statement.isBlank())db.execute(statement);
        for(String column:List.of("inventory_item_id BIGINT","material_code VARCHAR(50)","material_name VARCHAR(200)","earliest_expiry DATE","location_id BIGINT","last_update_time TIMESTAMP","UNIQUE(inventory_item_id,location_id)"))db.execute("ALTER TABLE inventory_stock ADD "+column);
        db.execute("ALTER TABLE inventory_stock_item ADD material_code VARCHAR(50)");db.execute("ALTER TABLE inventory_stock_item ADD material_name VARCHAR(200)");
        var config=new MybatisConfiguration();config.setMapUnderscoreToCamelCase(true);
        config.setEnvironment(new Environment("confirm",new SpringManagedTransactionFactory(),requirementDataSource));
        config.addMapper(ManufacturingRequirementRepository.class);config.addMapper(ManufacturingSupplySnapshotMapper.class);
        config.addMapper(InventoryStockItemMapper.class);config.addMapper(InventoryStockMapper.class);
        var session=new SqlSessionTemplate(new MybatisSqlSessionFactoryBuilder().build(config));
        mapper=session.getMapper(ManufacturingSupplySnapshotMapper.class);repository=session.getMapper(ManufacturingRequirementRepository.class);
        stocks=session.getMapper(InventoryStockItemMapper.class);stockSummary=session.getMapper(InventoryStockMapper.class);
        transactions=new DataSourceTransactionManager(requirementDataSource);
        allocations=proxy(new ManufacturingRequirementAllocationService(repository,stocks,stockSummary,mapper));
        service=new ManufacturingRequirementServiceImpl(mapper,new ManufacturingSupplySnapshotProviderImpl(mapper,repository),
                new com.jjx.product.service.BomVersionRules(mock(com.jjx.product.mapper.EngineeringBomMapper.class)));
        confirmations=proxy(new ManufacturingRequirementConfirmationService(repository,mapper,service,allocations));
        addRootLine(101L,100L,"1","buy",null);
        db.update("INSERT INTO inventory_item VALUES(1001,'PRODUCT',1,'PCS',1,0),(1100,'MATERIAL',100,'PCS',1,0)");
        db.update("INSERT INTO inventory_stock_item(item_id,inventory_item_id,material_id,warehouse_id,location_id,batch_no,material_code,material_name,quantity,reserved_quantity,status) VALUES(1,1001,NULL,1,1,'FG','P1','成品',20,0,1),(2,1100,100,1,1,'RM','RM100','原料',200,0,1)");
        stockSummary.refreshSummaryByInventoryItemId(1001L);stockSummary.refreshSummaryByInventoryItemId(1100L);
        assertEquals(3,repository.installedTables());
    }
    @SuppressWarnings("unchecked") <T> T proxy(T target) {
        ProxyFactory factory=new ProxyFactory(target);factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(transactions,new AnnotationTransactionAttributeSource()));
        return (T)factory.getProxy();
    }
    @AfterEach void closeSecurity() { if(security!=null)security.close(); }
    RequirementConfirmRequest request(String key) {
        var preview=preview(100L,null);var request=new RequirementConfirmRequest();
        request.setIdempotencyKey(key);request.setPreviewToken(preview.getPreviewToken());request.setProductId(1L);
        request.setQuantity(new BigDecimal("100"));request.setDemandDate(DEMAND_DATE);return request;
    }
    BigDecimal reserved(long id) {return db.queryForObject("SELECT reserved_quantity FROM inventory_stock_item WHERE item_id=?",BigDecimal.class,id);}
}
