package com.jjx.engineering.service;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.dto.DieImportDTO;
import com.jjx.engineering.repository.EngineeringDieModelRepository;
import com.jjx.engineering.query.EngineeringDieModelQuery;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** 独立随机MySQL schema验证真事务，绝不写正式业务表。 */
@EnabledIfEnvironmentVariable(named="JJX_DIE_MYSQL_TEST",matches="1")
class DieRegisterMysqlTest {
    JdbcTemplate admin,db;DriverManagerDataSource source;String schema;TransactionTemplate tx;
    EngineeringDieModelRepository repository;DieRegisterImportService importer;
    @BeforeEach void setup() {
        String pass=System.getenv().getOrDefault("DB_PASS","123456");
        admin=new JdbcTemplate(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/?serverTimezone=Asia/Shanghai","root",pass));
        schema="jjx_die003_test_"+UUID.randomUUID().toString().replace("-","");
        admin.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        source=new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?serverTimezone=Asia/Shanghai&allowMultiQueries=true","root",pass);db=new JdbcTemplate(source);
        for(String table:List.of("product","engineering_die","engineering_die_usage","engineering_resource_maintenance","engineering_resource_product_rel","sys_attachment","sys_attachment_ref","inventory_warehouse","inventory_storage_location"))db.execute("CREATE TABLE "+table+" LIKE jjx_erp_db."+table);
        // 标准模板导入需要刀模仓标准库位（dev-20261215-022）。
        db.update("INSERT INTO inventory_warehouse(warehouse_id,warehouse_code,warehouse_name,code_prefix,status) VALUES(5,'WH-DIE','刀模仓','D','0')");
        db.update("INSERT INTO inventory_storage_location(location_id,warehouse_id,parent_id,location_code,location_name,status) VALUES(118,5,NULL,'DA','A区','0'),(119,5,118,'DA-R01','A区-01架','0'),(120,5,119,'DA-R01L01','A区-01架-01层','0'),(121,5,120,'DA-R01L01B01','A区-01架-01层-01格','0')");
        tx=new TransactionTemplate(new DataSourceTransactionManager(source));repository=new EngineeringDieModelRepository(db);importer=new DieRegisterImportService(repository);
    }
    @AfterEach void close(){if(schema!=null)admin.execute("DROP DATABASE "+schema);}
    DieRegisterPlanner.Plan plan() {
        return new DieRegisterPlanner().plan(List.of(
            new DieRegisterPlanner.Row(2,"AD-005","共用AD-010",1,null,"错误来源位置",null,null),
            new DieRegisterPlanner.Row(3,"AD-010","报废",3,java.time.LocalDate.of(2020,1,2),"A-Fc1","原备注","外形刀")));
    }
    @Test void clearAndImportMatchPlanAndUnknownProductsStayNull() {
        db.update("INSERT INTO engineering_die(die_no,die_name) VALUES('OLD','旧刀模')");
        var result=tx.execute(s->importer.apply(plan(),true,"test"));
        assertEquals(1,result.get("cleared"));assertEquals(1,result.get("groups"));assertEquals(2,result.get("relations"));
        var die=db.queryForMap("SELECT die_no,detail,quantity,stock_in_date,location,status FROM engineering_die");
        assertEquals("DM-000001",die.get("die_no"));assertEquals("报废；明细：外形刀",die.get("detail"));assertEquals(3,((Number)die.get("quantity")).intValue());assertEquals("A-Fc1",die.get("location"));assertEquals("SCRAPPED",die.get("status"));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM engineering_resource_product_rel WHERE product_id IS NULL",Integer.class));
        var links=new EngineeringDieModelQuery(db).products("DIE",db.queryForObject("SELECT die_id FROM engineering_die",Long.class));assertEquals(2,links.size());
        db.update("INSERT INTO product(product_code,product_name,machine_model) VALUES('AD-010-PWOO','后建产品','AD-010')");
        long product=db.queryForObject("SELECT product_id FROM product",Long.class);
        assertEquals(1,new EngineeringDieModelQuery(db).byProduct(product).size());
    }
    @Test void dependencyGuardStopsBeforeDeleting() {
        db.update("INSERT INTO engineering_die(die_no,die_name) VALUES('OLD','旧刀模')");
        db.update("INSERT INTO engineering_resource_product_rel(resource_type,resource_id,machine_model) VALUES('DIE',1,'AD-010')");
        assertThrows(BusinessException.class,()->tx.execute(s->importer.apply(plan(),true,"test")));
        assertEquals("OLD",db.queryForObject("SELECT die_no FROM engineering_die",String.class));
    }
    @Test void failureAfterClearRollsBackOldRows() {
        db.update("INSERT INTO engineering_die(die_no,die_name) VALUES('OLD','旧刀模')");
        assertThrows(IllegalStateException.class,()->tx.execute(s->{importer.apply(plan(),true,"test");throw new IllegalStateException("模拟事务后续失败");}));
        assertEquals("OLD",db.queryForObject("SELECT die_no FROM engineering_die",String.class));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM engineering_resource_product_rel",Integer.class));
    }
    @Test void generatedDataMigrationUsesSamePlanAndRefusesDestructiveReplay() throws Exception {
        db.update("INSERT INTO engineering_die(die_no,die_name) VALUES('OLD','旧刀模')");
        String script=new DieRegisterMigrationWriter().sql(plan(),"test-hash",1)
                .replace("DELIMITER $$", "").replace("DELIMITER ;", "").replace("$$", ";");
        db.execute(script);
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM engineering_die",Integer.class));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM engineering_resource_product_rel",Integer.class));
        assertEquals("SCRAPPED",db.queryForObject("SELECT status FROM engineering_die",String.class));
        assertThrows(org.springframework.dao.DataAccessException.class,()->db.execute(script));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM engineering_die",Integer.class));
    }
    @Test void standardTemplateImporterStillUpsertsWithoutUsingRegisterPlanner() {
        var dto=new DieImportDTO();dto.setDieNo("STANDARD-001");dto.setDieName("标准模板");dto.setQuantity(2);dto.setStatus("可用");
        dto.setLocation("A区-01架-01层-01格");dto.setSlotNo(2);
        var service=new EngineeringResourceService(db);
        assertEquals(1,service.importDies(List.of(dto)).get("inserted"));dto.setQuantity(4);
        assertEquals(1,service.importDies(List.of(dto)).get("updated"));assertEquals(4,db.queryForObject("SELECT quantity FROM engineering_die",Integer.class));
    }
}
