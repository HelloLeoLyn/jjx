package com.jjx.engineering.service;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.controller.EngineeringResourceController;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieStatus;
import com.jjx.engineering.enums.EngineeringResourceEnums.DieUsageStatus;
import com.jjx.engineering.repository.EngineeringDieUsageRepository;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import java.sql.DriverManager;
import java.io.ByteArrayInputStream;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 随机隔离schema复制真实结构，执行派生、计数、分页与Excel导出；不写正式业务行。 */
@EnabledIfEnvironmentVariable(named="JJX_DIE_MYSQL_TEST",matches="1")
class EngineeringDieListTest {
    SingleConnectionDataSource source;JdbcTemplate db,admin;String schema;EngineeringResourceService service;TransactionTemplate tx;
    @BeforeEach void setup() throws Exception {
        String password=System.getenv().getOrDefault("DB_PASS","123456");
        admin=new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true","root",password));
        schema="jjx_die012_test_"+UUID.randomUUID().toString().replace("-","");
        admin.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        source=new SingleConnectionDataSource(DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/"+schema+"?useSSL=false&allowPublicKeyRetrieval=true","root",password),true);
        db=new JdbcTemplate(source);
        for(String table:List.of("engineering_die","engineering_die_usage","engineering_resource_maintenance","inventory_warehouse","inventory_storage_location"))
            db.execute("CREATE TABLE "+table+" LIKE jjx_erp_db."+table);
        DieSetTestSchema.isolated(db);
        // 刀模库位（dev-20261215-022）：WH-DIE 与一条标准末级格；测试 schema 只建本测试需要的表。
        db.update("INSERT INTO inventory_warehouse(warehouse_id,warehouse_code,warehouse_name,code_prefix,status) VALUES(5,'WH-DIE','刀模仓','D','0')");
        db.update("INSERT INTO inventory_storage_location(location_id,warehouse_id,parent_id,location_code,location_name,status) VALUES(118,5,NULL,'DA','A区','0'),(119,5,118,'DA-R01','A区-01架','0'),(120,5,119,'DA-R01L01','A区-01架-01层','0'),(121,5,120,'DA-R01L01B01','A区-01架-01层-01格','0')");
        db.execute("CREATE TABLE product(product_id BIGINT PRIMARY KEY,product_code VARCHAR(64),product_name VARCHAR(100),machine_model VARCHAR(50))");
        db.execute("CREATE TABLE engineering_resource_product_rel(resource_type VARCHAR(32),resource_id BIGINT,product_id BIGINT,purpose VARCHAR(200),machine_model VARCHAR(50),is_active INT,create_by VARCHAR(64),update_by VARCHAR(64),update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,UNIQUE KEY uk_resource_machine(resource_type,resource_id,machine_model))");
        db.update("INSERT INTO engineering_die(die_id,die_no,die_name,status,quantity,del_flag) VALUES(1,'D01','刀模甲',?,3,'0'),(2,'D02','刀模乙',?,3,'0'),(3,'D03','刀模丙',?,3,'0'),(4,'D04','删除刀模',?,3,'1')",DieStatus.AVAILABLE.name(),DieStatus.AVAILABLE.name(),DieStatus.STOPPED.name(),DieStatus.AVAILABLE.name());
        db.update("INSERT INTO product VALUES(11,'P11','产品甲','P-011'),(12,'P12','产品乙','P-012')");
        db.update("INSERT INTO engineering_resource_product_rel(resource_type,resource_id,product_id,machine_model,is_active) VALUES('DIE',1,11,'P-011',1),('DIE',1,12,'P-012',1)");
        service=new EngineeringResourceService(db);ReflectionTestUtils.setField(service,"dieUsages",new EngineeringDieUsageRepository(db));
        tx=new TransactionTemplate(new DataSourceTransactionManager(source));
    }
    @AfterEach void close(){
        if(source!=null)source.destroy();
        if(admin!=null && schema!=null && schema.matches("jjx_die012_test_[0-9a-f]{32}"))admin.execute("DROP DATABASE "+schema);
    }
    @SuppressWarnings("unchecked") List<Map<String,Object>> rows(Map<String,Object> page){return (List<Map<String,Object>>)page.get("records");}
    void usage(long id,long die,String borrower,String status,String returned,String due){
        db.update("INSERT INTO engineering_die_usage(usage_id,die_id,borrower,status,return_time,due_date) VALUES(?,?,?,?,?,?)",id,die,borrower,status,returned,due);
    }
    List<String> exportCodes(String keyword,String status,Boolean onlyBorrowed) throws Exception {
        var response=new MockHttpServletResponse();service.exportDies(keyword,status,onlyBorrowed,response);
        try(var workbook=WorkbookFactory.create(new ByteArrayInputStream(response.getContentAsByteArray()))){
            var sheet=workbook.getSheetAt(0);var codes=new ArrayList<String>();
            for(int i=1;i<=sheet.getLastRowNum();i++)if(sheet.getRow(i)!=null)codes.add(sheet.getRow(i).getCell(0).getStringCellValue());
            return codes;
        }
    }
    @Test void borrowAndReturnImmediatelyChangeOverviewWithoutChangingDieStatus() {
        var before=rows(service.pageDies(null,null,true,1,20));assertTrue(before.isEmpty());
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("登记员");
            long id=tx.execute(s->service.borrowDie(1L,Map.of("borrower","借用甲","dueDate","2026-12-08")));
            var page=service.pageDies(null,null,true,1,20);assertEquals(1,page.get("total"));
            var row=rows(page).getFirst();assertEquals(true,row.get("is_borrowed"));assertEquals("借用甲",row.get("current_borrower"));assertEquals("2026-12-08",row.get("current_due_date").toString());assertEquals(DieStatus.AVAILABLE.name(),row.get("status"));
            tx.executeWithoutResult(s->service.returnDie(id));
        }
        var returned=rows(service.pageDies("D01",null,false,1,20)).getFirst();
        assertEquals(false,returned.get("is_borrowed"));assertNull(returned.get("current_borrower"));assertNull(returned.get("current_due_date"));
        assertEquals(DieStatus.AVAILABLE.name(),returned.get("status"));assertTrue(rows(service.pageDies(null,null,true,1,20)).isEmpty());
    }
    @Test void missingReturnedAndInconsistentHistoryAreNotBorrowed() {
        usage(1,1,"已归还",DieUsageStatus.RETURNED.name(),"2026-12-01 10:00:00","2026-12-01");
        usage(2,2,"状态归还时间空",DieUsageStatus.RETURNED.name(),null,null);
        usage(3,2,"已有归还时间",DieUsageStatus.BORROWED.name(),"2026-12-02 10:00:00",null);
        usage(4,4,"删除刀模",DieUsageStatus.BORROWED.name(),null,null);
        assertEquals(3,service.pageDies(null,null,false,1,20).get("total"));
        assertTrue(rows(service.pageDies(null,null,true,1,20)).isEmpty());
        for(var row:rows(service.pageDies(null,null,false,1,20))) {
            assertEquals(false,row.get("is_borrowed"));assertNull(row.get("current_borrower"));assertNull(row.get("current_due_date"));
        }
    }
    @Test void multipleUsageAndProductRowsDoNotMultiplyDiesAndLatestUsageFieldsStayTogether() {
        usage(1,1,"旧借用",DieUsageStatus.BORROWED.name(),null,"2026-12-04");
        usage(2,1,"新借用",DieUsageStatus.BORROWED.name(),null,null);
        var page=service.pageDies(null,null,true,1,20);assertEquals(1,page.get("total"));assertEquals(1,rows(page).size());
        var row=rows(page).getFirst();assertEquals("新借用",row.get("current_borrower"));assertNull(row.get("current_due_date"));
        assertTrue(row.get("product_refs").toString().contains("P-011"));assertTrue(row.get("product_refs").toString().contains("P-012"));
    }
    @Test void filteredCountPaginationAndExportUseIdenticalBorrowedDefinition() throws Exception {
        usage(1,1,"甲",DieUsageStatus.BORROWED.name(),null,null);usage(2,3,"丙",DieUsageStatus.BORROWED.name(),null,null);
        var page=service.pageDies(null,null,true,2,1);assertEquals(2,page.get("total"));assertEquals("D03",rows(page).getFirst().get("die_no"));
        assertEquals(List.of("D01","D03"),exportCodes(null,null,true));
        assertEquals(List.of("D01"),exportCodes("刀模",DieStatus.AVAILABLE.name(),true));
        assertEquals(1,service.pageDies("刀模",DieStatus.AVAILABLE.name(),true,1,20).get("total"));
        assertEquals(List.of("D01","D02","D03"),exportCodes(null,null,false));
        assertEquals(3,service.pageDies(null,null,null,1,20).get("total"));
    }
    @Test void controllerForwardsListAndExportFilter() {
        var target=mock(EngineeringResourceService.class);var controller=new EngineeringResourceController(target);var response=new MockHttpServletResponse();
        controller.dies("D",DieStatus.AVAILABLE.name(),true,null,null,2,10);controller.exportDies("D",DieStatus.AVAILABLE.name(),true,null,response);
        verify(target).pageDies("D",DieStatus.AVAILABLE.name(),true,null,null,2,10);verify(target).exportDies("D",DieStatus.AVAILABLE.name(),true,null,response);
    }

    @Test void effectiveFlagOnlyForDiesWithBuiltProduct() {
        var byNo=new java.util.HashMap<String,Boolean>();
        for(var row:rows(service.pageDies(null,null,false,1,20)))
            byNo.put(String.valueOf(row.get("die_no")),Boolean.TRUE.equals(row.get("is_effective")));
        assertEquals(Boolean.TRUE,byNo.get("D01"));
        assertEquals(Boolean.FALSE,byNo.get("D02"));
        var effective=rows(service.pageDies(null,null,null,true,1,20));
        assertEquals(List.of("D01"),effective.stream().map(r->String.valueOf(r.get("die_no"))).toList());
        var pending=rows(service.pageDies(null,null,null,false,1,20));
        assertEquals(List.of("D02","D03"),pending.stream().map(r->String.valueOf(r.get("die_no"))).toList());
    }

    @Test void borrowRejectsDieWithoutBuiltProduct() {
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("登记员");
            var error=assertThrows(BusinessException.class,()->tx.execute(s->service.borrowDie(2L,Map.of("borrower","借用乙"))));
            assertTrue(error.getMessage().contains("不是有效刀模"),error.getMessage());
        }
    }

    @Test void createDieRequiresBuiltProduct() {
        var body=new java.util.HashMap<String,Object>();
        body.put("quantity",5);body.put("dieName","新刀模");body.put("machineModels",List.of("P-999"));body.put("locationId",121L);
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("登记员");
            var error=assertThrows(BusinessException.class,()->tx.execute(s->service.saveDie(body)));
            assertTrue(error.getMessage().contains("P-999"),error.getMessage());
            body.put("machineModels",List.of("P-011"));
            Long id=tx.execute(s->service.saveDie(body));
            assertNotNull(id);
            assertEquals(Integer.valueOf(11),db.queryForObject(
                    "SELECT product_id FROM engineering_resource_product_rel WHERE resource_type='DIE' AND resource_id=?",Integer.class,id));
        }
        assertEquals(3,db.queryForObject("SELECT COUNT(*) FROM engineering_resource_product_rel WHERE resource_type='DIE'",Integer.class));
    }

    @Test void operatorCanAssociateAndUnlinkProductWithAudit() {
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("登记员");
            tx.executeWithoutResult(s->service.associateDieProducts(2L,Map.of("productIds",List.of(11))));
            assertEquals(Integer.valueOf(11),db.queryForObject("SELECT product_id FROM engineering_resource_product_rel "
                    + "WHERE resource_type='DIE' AND resource_id=2 AND machine_model='P-011'",Integer.class));
            assertEquals(Integer.valueOf(1),db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance "
                    + "WHERE resource_type='DIE' AND resource_id=2 AND action_type='LINK_PRODUCT'",Integer.class));
            tx.executeWithoutResult(s->service.unlinkDieProduct(2L,11L));
            assertEquals(Integer.valueOf(1),db.queryForObject("SELECT COUNT(*) FROM engineering_resource_product_rel "
                    + "WHERE resource_type='DIE' AND resource_id=2 AND machine_model='P-011' AND product_id IS NULL",Integer.class));
            assertEquals(Integer.valueOf(1),db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance "
                    + "WHERE resource_type='DIE' AND resource_id=2 AND action_type='UNLINK_PRODUCT'",Integer.class));
            assertThrows(BusinessException.class,()->tx.executeWithoutResult(s->service.unlinkDieProduct(2L,11L)));
        }
    }
    @Test void migrationIsIdempotentAndSetConditionFiltersOnlyExplicitMissingOrMaintenance() throws Exception {
        DieSetTestSchema.isolated(db); //同一迁移第二次执行不改旧quantity/借还
        assertEquals(3,db.queryForObject("SELECT quantity FROM engineering_die WHERE die_id=1",Integer.class));
        db.update("UPDATE engineering_die SET management_mode='SET',set_label='A套',members_json=? WHERE die_id=1","[{\"name\":\"外形刀\",\"quantity\":1,\"status\":\"MISSING\"}]");
        assertEquals(List.of("D01"),rows(service.pageDies(null,null,null,null,"MISSING",1,20)).stream().map(r->r.get("die_no")).toList());
        assertTrue(rows(service.pageDies(null,null,null,null,"MAINTENANCE",1,20)).isEmpty());
        var response=new MockHttpServletResponse();service.exportDies(null,null,null,"MISSING",response);
        try(var workbook=WorkbookFactory.create(new ByteArrayInputStream(response.getContentAsByteArray()))){assertEquals(1,workbook.getSheetAt(0).getLastRowNum());}
        assertEquals(3,service.pageDies(null,null,null,1,20).get("total"));
    }
    @Test void mysqlRepeatableReadConcurrentReturnsUseLatestFactsInsteadOfTheirInitialSnapshot() throws Exception {
        db.update("UPDATE engineering_die SET management_mode='SET',quantity=5 WHERE die_id=1");
        var concurrentSource=new org.springframework.jdbc.datasource.DriverManagerDataSource(
                "jdbc:mysql://127.0.0.1:3306/"+schema+"?useSSL=false&allowPublicKeyRetrieval=true","root",System.getenv().getOrDefault("DB_PASS","123456"));
        var concurrentJdbc=new JdbcTemplate(concurrentSource);var actual=new EngineeringResourceService(concurrentJdbc);
        ReflectionTestUtils.setField(actual,"dieUsages",new EngineeringDieUsageRepository(concurrentJdbc));
        var transaction=new TransactionTemplate(new DataSourceTransactionManager(concurrentSource));
        transaction.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        long usage=transaction.execute(s->actual.borrowDie(1L,Map.of("borrower","并发核对","quantity",5)));
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        var snapshots=new java.util.concurrent.CountDownLatch(2);
        try {
            var futures=new ArrayList<java.util.concurrent.Future<Boolean>>();
            for(int i=0;i<2;i++){String key="mysql_concurrent_"+i;
                futures.add(pool.submit(()->{try(var actor=mockStatic(SecurityUtils.class)){actor.when(SecurityUtils::getUsername).thenReturn("并发归还员");try{transaction.executeWithoutResult(s->{
                    concurrentJdbc.queryForObject("SELECT quantity FROM engineering_die_usage WHERE usage_id=?",Integer.class,usage);
                    snapshots.countDown();try{if(!snapshots.await(5,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("snapshot barrier timed out");}catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException(ex);}
                    actual.returnDie(usage,Map.of("quantity",3,"requestId",key));
                });return true;}catch(BusinessException expected){return false;}}}));
            }
            int successes=0;for(var future:futures)if(future.get(10,java.util.concurrent.TimeUnit.SECONDS))successes++;
            assertEquals(1,successes);assertEquals(3,db.queryForObject("SELECT SUM(quantity) FROM engineering_die_return WHERE usage_id=?",Integer.class,usage));
            assertEquals("BORROWED",db.queryForObject("SELECT status FROM engineering_die_usage WHERE usage_id=?",String.class,usage));
        } finally {pool.shutdown();}
    }
}
