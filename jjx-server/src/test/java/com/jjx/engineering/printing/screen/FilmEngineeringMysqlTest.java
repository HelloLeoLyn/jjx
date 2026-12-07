package com.jjx.engineering.printing.screen;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.film.*;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 真实表结构+随机隔离schema验证，不写目标库业务数据；测试结束仅销毁自己的schema。 */
@EnabledIfEnvironmentVariable(named="JJX_FILM_ENGINEERING_MYSQL",matches="1")
class FilmEngineeringMysqlTest {
    static String schema;static JdbcTemplate admin;
    static final List<String> TABLES=List.of("product","film","style","film_style_rel","film_master","film_version","film_copy","film_copy_style",
        "engineering_screen_frame","print_frame_stretch","engineering_screen_plate","engineering_resource_maintenance","print_use_segment");
    JdbcTemplate db;DriverManagerDataSource dataSource;TransactionTemplate tx;ObjectMapper json=new ObjectMapper();
    FilmEngineeringService bindings;FilmPlateService plates;ScreenService screens;
    @BeforeAll static void create() throws Exception {
        schema="jjx_print011_test_"+UUID.randomUUID().toString().replace("-","");
        admin=new JdbcTemplate(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true","root",System.getenv().getOrDefault("DB_PASS","123456")));
        admin.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        for(String table:TABLES)admin.execute("CREATE TABLE "+schema+"."+table+" LIKE jjx_erp_db."+table);
        // MySQL LIKE 会重命名 CHECK；归一成目标库真名后再执行原迁移文件。
        var checks=admin.queryForList("SELECT CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA=? AND TABLE_NAME='engineering_screen_plate' AND CONSTRAINT_TYPE='CHECK'",String.class,schema);
        for(String check:checks){if(!check.matches("[A-Za-z0-9_]+"))throw new IllegalStateException("Unexpected check name");admin.execute("ALTER TABLE "+schema+".engineering_screen_plate DROP CHECK "+check);}
        String original=admin.queryForObject("SELECT CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS WHERE CONSTRAINT_SCHEMA='jjx_erp_db' AND CONSTRAINT_NAME='chk_screen_plate_identity'",String.class);
        original=original.replace("\\'", "'");
        admin.execute("ALTER TABLE "+schema+".engineering_screen_plate ADD CONSTRAINT chk_screen_plate_identity CHECK ("+original+")");
        var source=new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?useSSL=false&allowPublicKeyRetrieval=true","root",System.getenv().getOrDefault("DB_PASS","123456"));
        Path migration=List.of(Path.of(System.getProperty("jjx.repo.root","."),"jjx-docs/sql/migrations/applied/427_printing_film_engineering_identity.sql"),Path.of("jjx-docs/sql/migrations/427_printing_film_engineering_identity.sql"),Path.of("../jjx-docs/sql/migrations/427_printing_film_engineering_identity.sql"),Path.of("jjx-docs/sql/migrations/applied/427_printing_film_engineering_identity.sql"),Path.of("../jjx-docs/sql/migrations/applied/427_printing_film_engineering_identity.sql"))
            .stream().filter(Files::isRegularFile).findFirst().orElseThrow();
        try(var connection=source.getConnection()){ScriptUtils.executeSqlScript(connection,new FileSystemResource(migration));}
        // 457 只写不执行；测试隔离 schema 需要显式应用，否则新代码读 film_version_id 会报列不存在。
        Path versionMigration=List.of(Path.of(System.getProperty("jjx.repo.root","."),"jjx-docs/sql/migrations/457_film_copy_version_identity.sql"),Path.of("jjx-docs/sql/migrations/457_film_copy_version_identity.sql"),Path.of("../jjx-docs/sql/migrations/457_film_copy_version_identity.sql"),Path.of("jjx-docs/sql/migrations/applied/457_film_copy_version_identity.sql"),Path.of("../jjx-docs/sql/migrations/applied/457_film_copy_version_identity.sql"))
            .stream().filter(Files::isRegularFile).findFirst().orElseThrow();
        try(var connection=source.getConnection()){ScriptUtils.executeSqlScript(connection,new FileSystemResource(versionMigration));}
    }
    @AfterAll static void cleanupSchema() {if(admin!=null && schema!=null && schema.matches("jjx_print011_test_[0-9a-f]{32}"))admin.execute("DROP DATABASE "+schema);}
    @BeforeEach void setup() {
        dataSource=new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?useSSL=false&allowPublicKeyRetrieval=true","root",System.getenv().getOrDefault("DB_PASS","123456"));
        db=new JdbcTemplate(dataSource);tx=new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        for(String table:TABLES)db.update("DELETE FROM "+table);
        for(String table:List.of("production_order","production_operation_execution","product_work_spec_item","engineering_resource_product_rel","engineering_die","sales_sample_process","print_kit_shortage"))db.execute("DROP TABLE IF EXISTS "+table);
        db.execute("CREATE TABLE production_order(order_id BIGINT PRIMARY KEY,order_no VARCHAR(64),product_id BIGINT,work_spec_version_id BIGINT,order_status INT DEFAULT 6,create_by VARCHAR(64) DEFAULT 'owner')");
        db.execute("CREATE TABLE production_operation_execution(execution_id BIGINT PRIMARY KEY,order_id BIGINT,routing_item_id BIGINT,major_category VARCHAR(24))");
        db.execute("CREATE TABLE product_work_spec_item(spec_version_id BIGINT,resource_type VARCHAR(24),snapshot_json JSON)");
        db.execute("CREATE TABLE engineering_resource_product_rel(resource_id BIGINT,resource_type VARCHAR(24),product_id BIGINT,is_active INT)");
        db.execute("CREATE TABLE engineering_die(die_id BIGINT,die_no VARCHAR(64),status VARCHAR(24),del_flag VARCHAR(1))");
        db.execute("CREATE TABLE sales_sample_process(process_id BIGINT,actual_plate_id BIGINT,status INT)");
        db.execute("CREATE TABLE print_kit_shortage(order_id BIGINT,routing_item_id BIGINT,resource_type VARCHAR(24),status INT,owner VARCHAR(64))");
        var query=new FilmQuery(db);var repository=new FilmEngineeringRepository(db);
        bindings=new FilmEngineeringService(query,repository,json);
        plates=new FilmPlateService(new FilmEngineeringQuery(db),repository,bindings,json);
        screens=new ScreenService(new ScreenRepository(db),json);ReflectionTestUtils.setField(screens,"filmPlates",plates);
        db.update("INSERT INTO film(film_id,film_no,name,status) VALUES(10,'FL10','设计档案','ACTIVE')");
        db.update("INSERT INTO style(style_id,style_no,name,color_no,status) VALUES(20,'ST20','正面','RED','DRAFT'),(21,'ST21','背面','BLUE','DRAFT')");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,20),(10,21)");
        db.update("INSERT INTO film_copy(copy_id,copy_no,film_id,status) VALUES(30,'FC30',10,'AVAILABLE')");
        db.update("INSERT INTO film_copy_style(copy_id,style_id) VALUES(30,20),(30,21)");
        db.update("INSERT INTO engineering_screen_frame(frame_id,frame_no,status,v2_registered) VALUES(40,'FR40','READY',1)");
        db.update("INSERT INTO print_frame_stretch(stretch_id,frame_id,mesh,tension_n_cm,qualified,stretch_time) VALUES(50,40,100,20,1,NOW())");
    }
    String binding() {return tx.execute(s->bindings.capture(10,"[{\"styleId\":20}]").toString());}
    ScreenCommands command(int revision,Map<String,Object> fields) {
        var body=new HashMap<>(fields);body.put("requestId",UUID.randomUUID().toString());body.put("expectedRevision",revision);return json.convertValue(body,ScreenCommands.class);
    }
    Map<String,Object> action(String user,long id,String action,ScreenCommands command) {
        try(var security=mockStatic(SecurityUtils.class)) {security.when(SecurityUtils::getUsername).thenReturn(user);return tx.execute(s->screens.execute(false,id,action,command));}
    }
    long released() {
        var result=action("maker",0,"create",command(0,Map.of("frameId",40,"stretchId",50,"position","面板","plateNo","P40",
            "sourcesJson","[{\"model\":\"FILM\",\"copyId\":30,\"styles\":[{\"styleId\":20}]}]")));
        long id=((Number)result.get("plateId")).longValue();
        assertThrows(BusinessException.class,()->action("maker",id,"release",command(0,Map.of("inspection","自检不可放行"))));
        action("inspector",id,"release",command(0,Map.of("inspection","检验通过")));return id;
    }
    @Test void newCopyCanCreateAndReleaseWithoutLegacyIdentityAndScopeIsEnforced() {
        long id=released();
        var row=db.queryForMap("SELECT version_id,film_copy_id,sources_json FROM engineering_screen_plate WHERE plate_id=?",id);
        assertNull(row.get("version_id"));assertNull(row.get("film_copy_id"));assertTrue(row.get("sources_json").toString().contains("FC30"));
        var selected=bindings.frozen(10,binding());assertEquals(1,plates.candidates(selected,json.createObjectNode()).size());
        var other=tx.execute(s->bindings.capture(10,"[{\"styleId\":21}]"));assertTrue(plates.candidates(other,json.createObjectNode()).isEmpty());
        assertTrue(plates.candidates(selected,json.createObjectNode().put("meshMin",101)).isEmpty());
        db.update("UPDATE style SET status='DISABLED' WHERE style_id=21");
        assertThrows(BusinessException.class,()->tx.execute(s->bindings.capture(10,"[{\"styleId\":21}]")));
    }
    @Test void missingCopyCoverageRejectsPlateCreationAndRollsBackAudit() {
        db.update("DELETE FROM film_copy_style WHERE style_id=20");
        assertThrows(BusinessException.class,()->released());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM engineering_screen_plate",Integer.class));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance",Integer.class));
    }
    @Test void frozenNewPlanCanStartActualUseAndRetirementCannotDestroyAnOpenUse() throws Exception {
        long plateId=released();String frozen=binding();
        var item=json.createObjectNode().put("filmId",10).put("routingItemId",901).put("processName","正面");
        item.set("filmStyleJson",json.readTree(frozen));item.set("requirements",json.createObjectNode().put("meshMin",100));
        var snapshot=json.createObjectNode();snapshot.putArray("printingItems").add(item);
        db.update("INSERT INTO product_work_spec_item VALUES(801,'DOCSET_JSON',?)",snapshot.toString());
        db.update("INSERT INTO production_order(order_id,order_no,product_id,work_spec_version_id) VALUES(601,'WO601',1,801)");
        db.update("INSERT INTO production_operation_execution VALUES(701,601,901,'PRINT')");
        var use=new com.jjx.production.printing.PrintUseService(db,json,screens);
        ReflectionTestUtils.setField(use,"filmBindings",bindings);
        ReflectionTestUtils.setField(use,"filmQuery",new FilmEngineeringQuery(db));
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("operator");
            tx.executeWithoutResult(s->use.start(new com.jjx.production.printing.PrintUseCommands("USE1",701L,plateId,null,801L,901L,null)));
            var history=use.list(701L);
            assertEquals(1,history.size());assertEquals("P40",history.getFirst().get("plateNo"));assertEquals("FR40",history.getFirst().get("frameNo"));
            assertNull(history.getFirst().get("versionId"));
            assertTrue(history.getFirst().get("snapshot").toString().contains("filmId"));
            assertNull(db.queryForObject("SELECT version_id FROM print_use_segment",Long.class));
            assertTrue(db.queryForObject("SELECT snapshot FROM print_use_segment",String.class).contains("FL10"));
            assertThrows(BusinessException.class,()->tx.executeWithoutResult(s->screens.execute(false,plateId,"wash",command(1,Map.of("reason","在用不可洗")))));
            tx.executeWithoutResult(s->use.end(701L,"结束"));
        }
        action("maker",plateId,"wash",command(1,Map.of("reason","已结束")));
        assertTrue(plates.candidates(bindings.frozen(10,frozen),json.createObjectNode()).isEmpty());
        db.update("UPDATE style SET name='后来的名字',color_no='BLACK' WHERE style_id=20");
        assertEquals("正面",use.requirePlan(801L,901L).filmStyleJson().contains("正面")?"正面":"缺失");
        assertFalse(use.requirePlan(801L,901L).filmStyleJson().contains("后来的名字"));
    }
    void demand(long id,String selected,int mesh,int status,boolean open) throws Exception {
        var binding=tx.execute(s->bindings.capture(10,selected));
        var snapshot=json.createObjectNode();var row=snapshot.putArray("printingItems").addObject().put("filmId",10).put("routingItemId",901);
        row.set("filmStyleJson",binding);row.set("requirements",json.createObjectNode().put("meshMin",mesh));
        db.update("INSERT INTO product_work_spec_item VALUES(?,'DOCSET_JSON',?)",id,snapshot.toString());
        db.update("INSERT INTO production_order(order_id,order_no,product_id,work_spec_version_id,order_status) VALUES(?,?,1,?,?)",id,"WO"+id,id,status);
        if(open)db.update("INSERT INTO print_kit_shortage VALUES(?,901,'SCREEN_PLATE',0,'engineer')",id);
    }
    @Test void releaseAndRetirementUseFrozenDemandAndDoNotMistakeAlternativesForShortages() throws Exception {
        long id=released();
        int active=com.jjx.production.enums.ProductionOrderStatusEnum.IN_PROGRESS.getValue();
        demand(601,"[{\"styleId\":20}]",100,active,true);
        demand(602,"[{\"styleId\":21}]",100,active,true);
        demand(603,"[{\"styleId\":20}]",120,active,true);
        demand(604,"[{\"styleId\":20}]",100,com.jjx.production.enums.ProductionOrderStatusEnum.COMPLETED.getValue(),true);
        demand(605,"[{\"styleId\":20}]",100,active,false);
        db.update("UPDATE print_kit_shortage SET owner=NULL WHERE order_id=601");
        var recipients=mock(com.jjx.engineering.printing.artwork.PrintingDemandRecipients.class);
        when(recipients.users(anyCollection())).thenReturn(List.of(47L));
        var delivery=mock(com.jjx.event.PrintingEventDelivery.class);
        var demand=new FilmDemandService(new FilmEngineeringQuery(db),bindings,plates,recipients,delivery,json);
        tx.executeWithoutResult(s->demand.released(id,"release1","P40"));
        verify(delivery).queue(eq("printing.plate.ready"),eq(601L),eq("release1"),argThat(body->body.get("receiverIds").equals(List.of(47L))));
        verify(recipients).users(argThat(rows->rows.size()==1 && rows.iterator().next().get("owner").equals("owner")));
        verifyNoMoreInteractions(delivery);
        var impact=demand.impact(id);
        assertEquals(List.of(601L,605L),impact.get("orderIds"));assertEquals(impact.get("impactToken"),demand.impact(id).get("impactToken"));
        // 同源备用版具备更高目数：放行原版不能借备用版误报参数不符的需求。
        db.update("INSERT INTO engineering_screen_frame(frame_id,frame_no,status,v2_registered) VALUES(41,'FR41','READY',1)");
        db.update("INSERT INTO print_frame_stretch(stretch_id,frame_id,mesh,tension_n_cm,qualified,stretch_time) VALUES(51,41,120,20,1,NOW())");
        db.update("INSERT INTO engineering_screen_plate(plate_no,frame_id,stretch_id,position,status,v2_registered,sources_json,released_by,released_time) SELECT 'P41',41,51,position,status,v2_registered,sources_json,released_by,released_time FROM engineering_screen_plate WHERE plate_id=?",id);
        clearInvocations(delivery);
        tx.executeWithoutResult(s->demand.released(id,"release2","P40"));
        verify(delivery).queue(eq("printing.plate.ready"),eq(601L),eq("release2"),anyMap());verifyNoMoreInteractions(delivery);
        assertEquals(List.of(),demand.impact(id).get("orderIds"));
        db.update("DELETE FROM engineering_screen_plate WHERE plate_no='P41'");
        action("maker",id,"wash",command(1,Map.of("reason","正常洗版")));
        clearInvocations(delivery);tx.executeWithoutResult(s->demand.after(impact,"wash1","P40"));
        verify(delivery).queue(eq("printing.resource.unavailable"),eq(601L),eq("wash1:P40"),anyMap());
        verify(delivery).queue(eq("printing.resource.unavailable"),eq(605L),eq("wash1:P40"),anyMap());verifyNoMoreInteractions(delivery);
    }
    @Test void concurrentExecutionsCannotOccupyTheSameNewPlate() throws Exception {
        long id=released();demand(601,"[{\"styleId\":20}]",100,com.jjx.production.enums.ProductionOrderStatusEnum.IN_PROGRESS.getValue(),false);
        db.update("INSERT INTO production_operation_execution VALUES(701,601,901,'PRINT'),(702,601,901,'PRINT')");
        var use=new com.jjx.production.printing.PrintUseService(db,json,screens);
        ReflectionTestUtils.setField(use,"filmBindings",bindings);
        ReflectionTestUtils.setField(use,"filmQuery",new FilmEngineeringQuery(db));
        var barrier=new java.util.concurrent.CountDownLatch(1);
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            List<java.util.concurrent.Future<Boolean>> tasks=new ArrayList<>();
            for(long execution:List.of(701L,702L))tasks.add(executor.submit(()->{
                assertTrue(barrier.await(5,java.util.concurrent.TimeUnit.SECONDS));
                try(var security=mockStatic(SecurityUtils.class)) {
                    security.when(SecurityUtils::getUsername).thenReturn("operator");
                    try {tx.executeWithoutResult(s->use.start(new com.jjx.production.printing.PrintUseCommands("RACE"+execution,execution,id,null,601L,901L,null)));return true;}
                    catch(BusinessException conflict){assertTrue(conflict.getMessage().contains("使用") || conflict.getMessage().contains("进行中"));return false;}
                }
            }));
            barrier.countDown();int success=0;for(var task:tasks)if(task.get(15,java.util.concurrent.TimeUnit.SECONDS))success++;
            assertEquals(1,success);assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM print_use_segment WHERE end_time IS NULL",Integer.class));
        }
    }
}
