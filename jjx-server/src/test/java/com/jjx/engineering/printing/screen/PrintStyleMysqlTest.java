package com.jjx.engineering.printing.screen;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.artwork.PrintStyleService;
import com.jjx.engineering.printing.artwork.PrintInkService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 每轮生成全新隔离schema；仅从本机开发库复制表结构，绝不写开发库业务行。 */
@EnabledIfEnvironmentVariable(named="JJX_PRINT_STYLE_MYSQL",matches="1")
class PrintStyleMysqlTest {
    static String schema;
    static JdbcTemplate admin;
    JdbcTemplate db;
    ScreenService screens;
    PrintStyleService styles;
    TransactionTemplate tx;
    ObjectMapper json=new ObjectMapper();
    static final List<String> TABLES=List.of("print_artwork","print_artwork_version","print_film_copy",
        "engineering_screen_frame","print_frame_stretch","engineering_screen_plate","engineering_resource_maintenance",
        "sys_number_sequence","engineering_resource_product_rel","product","print_use_segment","sales_sample_process",
        "inventory_material_category","inventory_material","sys_event_config","sys_notification","sys_task","sys_user","sys_user_role","production_order","product_work_spec_item","print_kit_shortage","engineering_routing_item");
    @BeforeAll static void database() {
        schema="jjx_print008_test_"+UUID.randomUUID().toString().replace("-","");
        admin=new JdbcTemplate(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true", "root", System.getenv("DB_PASS")));
        admin.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        for(String table:TABLES) admin.execute("CREATE TABLE "+schema+"."+table+" LIKE jjx_erp_db."+table);
    }
    @AfterAll static void cleanup() {
        if(admin!=null && schema!=null && schema.matches("jjx_print008_test_[0-9a-f]{32}")) admin.execute("DROP DATABASE "+schema);
    }
    @BeforeEach void setup() {
        var source=new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?useSSL=false&allowPublicKeyRetrieval=true","root",System.getenv("DB_PASS"));
        db=new JdbcTemplate(source);tx=new TransactionTemplate(new DataSourceTransactionManager(source));
        for(String table:TABLES) db.update("DELETE FROM "+table);
        styles=new PrintStyleService(db,json);screens=new ScreenService(new ScreenRepository(db),json);
        ReflectionTestUtils.setField(styles,"inks",new PrintInkService(db,json));
        ReflectionTestUtils.setField(screens,"styles",styles);
        db.update("INSERT INTO print_artwork(artwork_id,artwork_no,name,family,number_series) VALUES(1,'YL1025','测试','面板','YL1025'),(2,'OTHER','测试二','面板','GY')");
        db.update("INSERT INTO print_artwork_version(version_id,artwork_id,version_no,status,styles_json) VALUES(11,1,'V1','RELEASED',?),(12,2,'V2','RELEASED',?)",
            "[{\"styleNo\":\"A\",\"name\":\"样式A\",\"inkColor\":\"RED\"},{\"styleNo\":\"B\",\"name\":\"样式B\",\"inkColor\":\"BLUE\"}]",
            "[{\"styleNo\":\"C\",\"name\":\"样式C\",\"inkColor\":\"BLACK\"}]");
        db.update("INSERT INTO print_film_copy(film_id,film_no,version_id,status,thickness_mm) VALUES(21,'FL-A',11,'AVAILABLE',0.1),(22,'FL-B',12,'AVAILABLE',0.1)");
        db.update("INSERT INTO engineering_screen_frame(frame_id,frame_no,status,v2_registered) VALUES(1,'FRAME-1','READY',1)");
        db.update("INSERT INTO print_frame_stretch(stretch_id,frame_id,mesh,tension_n_cm,qualified,stretch_time) VALUES(1,1,200,20,1,NOW())");
    }
    ScreenCommands command(int revision,Map<String,Object> fields) {
        var body=new HashMap<>(fields);body.put("requestId",UUID.randomUUID().toString());body.put("expectedRevision",revision);
        return json.convertValue(body,ScreenCommands.class);
    }
    Map<String,Object> execute(String user,long id,String action,ScreenCommands command) {
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn(user);
            return tx.execute(status->screens.execute(false,id,action,command));
        }
    }
    ScreenCommands creation(String raw) {return command(0,Map.of("frameId",1,"stretchId",1,"plateNo","PLATE-1","position","面板","sourcesJson",raw,"layout","A左C右"));}
    static final String SOURCES="[{\"filmId\":21,\"versionId\":11,\"styleNos\":[\"A\"]},{\"filmId\":22,\"versionId\":12,\"styleNos\":[\"C\"]}]";
    long released() {
        var cmd=creation(SOURCES);var result=execute("maker",0,"create",cmd);execute("maker",0,"create",cmd);
        long id=((Number)result.get("plateId")).longValue();
        execute("inspector",id,"release",command(0,Map.of("inspection","检验合格")));return id;
    }
    @Test void multiFilmPartialStylesReplayAndIndependentInk() throws Exception {
        long id=released();
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM engineering_screen_plate",Integer.class));
        var source=json.readTree(db.queryForObject("SELECT sources_json FROM engineering_screen_plate",String.class));
        assertEquals(2,source.size());assertEquals(1,source.get(0).path("styles").size());
        assertEquals("A左C右",db.queryForObject("SELECT layout FROM engineering_screen_plate",String.class));
        String raw="{\"styles\":[{\"versionId\":11,\"styleNo\":\"A\",\"inkColor\":\"OVERRIDE\"},{\"versionId\":12,\"styleNo\":\"C\"}]}";
        String normalized=tx.execute(status->screens.normalizeStyleRequirements(id,raw));
        assertEquals("OVERRIDE",json.readTree(normalized).path("styles").get(0).path("inkColor").asText());
        assertEquals("BLACK",json.readTree(normalized).path("styles").get(1).path("inkColor").asText());
        tx.executeWithoutResult(status->screens.requireUsablePlate(12,id,normalized));
        assertEquals(1,screens.countUsablePlate(12,normalized));
    }
    @Test void mismatchedVersionAndMissingStylesRollbackBeforeOccupation() {
        assertThrows(BusinessException.class,()->execute("maker",0,"create",creation(SOURCES.replace("\"filmId\":22","\"filmId\":21"))));
        assertThrows(BusinessException.class,()->execute("maker",0,"create",creation(SOURCES.replace("\"A\"","\"C\""))));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM engineering_screen_plate",Integer.class));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance",Integer.class));
        assertEquals(0,db.queryForObject("SELECT revision FROM engineering_screen_frame",Integer.class));
        long id=released();
        assertThrows(BusinessException.class,()->tx.executeWithoutResult(status->screens.requireUsablePlate(11,id,"{}")));
        assertThrows(BusinessException.class,()->tx.executeWithoutResult(status->screens.requireUsablePlate(11,id,"{\"styles\":[{\"versionId\":11,\"styleNo\":\"B\"}]}")));
        db.update("UPDATE print_artwork_version SET status='DISABLED' WHERE version_id=12");
        assertEquals(0,screens.countUsablePlate(11,"{\"styles\":[{\"versionId\":11,\"styleNo\":\"A\"}]}"));
    }
    @Test void persistentSequenceSerializesConcurrentBatchesAndRollsBack() throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(4);
        try {
            List<Callable<String>> jobs=new ArrayList<>();
            for(int i=0;i<16;i++) jobs.add(()->tx.execute(status->styles.next("FL","YL1025")));
            Set<String> values=new HashSet<>();for(var future:pool.invokeAll(jobs)) values.add(future.get(10,TimeUnit.SECONDS));
            assertEquals(16,values.size());assertTrue(values.contains("YL1025-FL-001"));assertTrue(values.contains("YL1025-FL-016"));
            tx.executeWithoutResult(status->{styles.next("FL","YL1025");status.setRollbackOnly();});
            assertEquals("YL1025-FL-017",tx.execute(status->styles.next("FL","YL1025")));
        } finally {pool.shutdown();}
    }
    @Test void styleCodesStayStableWhenArtworkBecomesShared() {
        assertEquals("YL1025",PrintStyleService.series(List.of("YL1025PWOO","YL1025SX")));
        assertEquals("GY",PrintStyleService.series(List.of("YL1025PWOO","YL1080PWOO")));
        assertEquals("旧框1-BW-001",tx.execute(status->styles.next("BW","旧框1")));
        var first=tx.execute(status->styles.saveStyles(1,"[{\"name\":\"正面\",\"inkColor\":\"RED\"}]",null));
        assertEquals("YL1025-YS-001",first.get(0).path("styleNo").asText());
        var saved=tx.execute(status->styles.saveStyles(1,first.toString(),first.toString()));
        assertEquals(first,saved);
        assertThrows(BusinessException.class,()->tx.execute(status->styles.saveStyles(2,first.toString(),null)));
    }

    @Test void defaultInkRoundTripValidationAndPlateSourceSnapshot() throws Exception {
        db.update("INSERT INTO inventory_material_category(category_id,category_code,category_name,status) VALUES(31,'RAW_INK','油墨',1),(32,'OTHER','其它',1)");
        db.update("INSERT INTO inventory_material(material_id,material_code,material_name,category_id,unit,status) VALUES(501,'INK-501','测试黑墨',31,'KG',1),(502,'OTHER-502','非油墨',32,'PCS',1),(503,'INK-503','停用油墨',31,'KG',0)");
        String raw="[{\"name\":\"正面\",\"inkColor\":\"C001\",\"inkNo\":\"测试黑墨（INK-501）\",\"inkMaterialId\":501}]";
        var saved=tx.execute(status->styles.saveStyles(1,raw,null));
        assertEquals(501,saved.get(0).path("inkMaterialId").asLong());
        assertEquals(saved,tx.execute(status->styles.saveStyles(1,saved.toString(),saved.toString())));
        for(String invalid:List.of(raw.replace(":501",":999"),raw.replace(":501",":502"),raw.replace(":501",":503"),raw.replace(":501",":1.5")))
            assertThrows(BusinessException.class,()->tx.execute(status->styles.saveStyles(1,invalid,null)));
        var manual=tx.execute(status->styles.saveStyles(1,"[{\"name\":\"手输\",\"inkColor\":\"C001\",\"inkNo\":\"临时调配墨\",\"inkMaterialId\":null}]",null));
        assertEquals("临时调配墨",manual.get(0).path("inkNo").asText());
        assertThrows(BusinessException.class,()->tx.execute(status->styles.saveStyles(1,raw.replace("测试黑墨（INK-501）",""),null)));
        db.update("UPDATE print_artwork_version SET styles_json=? WHERE version_id=11",saved.toString());
        String source="[{\"filmId\":21,\"versionId\":11,\"styleNos\":[\""+saved.get(0).path("styleNo").asText()+"\"]}]";
        var captured=tx.execute(status->styles.captureSources(source));
        assertEquals("测试黑墨（INK-501）",captured.get(0).path("styles").get(0).path("inkNo").asText());
        db.update("UPDATE print_artwork_version SET styles_json=? WHERE version_id=11",manual.toString());
        assertEquals(501,captured.get(0).path("styles").get(0).path("inkMaterialId").asLong());
    }

    @Test void usableCountExcludesWrongParametersMaintenanceAndDisabledVersion() {
        long id=released();
        String required="{\"styles\":[{\"versionId\":11,\"styleNo\":\"A\"}],\"meshMin\":100,\"position\":\"面板\"}";
        assertEquals(1,screens.countUsablePlate(11,required));
        assertEquals(0,screens.countUsablePlate(11,required.replace("100","201")));
        assertEquals(0,screens.countUsablePlate(11,required.replace("面板","下线")));
        db.update("UPDATE engineering_screen_frame SET status='MAINTENANCE'");
        assertEquals(0,screens.countUsablePlate(11,required));
        db.update("UPDATE engineering_screen_frame SET status='READY'");
        db.update("UPDATE print_artwork_version SET status='DISABLED' WHERE version_id=12");
        assertEquals(0,screens.countUsablePlate(11,required));
    }

    @Test void physicalOccupationIsSharedAcrossSampleAndProduction() {
        long id=released();
        db.update("INSERT INTO sales_sample_process(process_id,order_id,process_name,actual_plate_id,status) VALUES(91,1,'印刷',?,?)",
            id,com.jjx.sales.enums.SampleProcessStatusEnum.IN_PROGRESS.getValue());
        assertThrows(BusinessException.class,()->tx.executeWithoutResult(status->screens.requireAvailableForUse(id,1L,null)));
        assertThrows(BusinessException.class,()->tx.executeWithoutResult(status->screens.requireAvailableForUse(id,null,92L)));
        assertDoesNotThrow(()->tx.executeWithoutResult(status->screens.requireAvailableForUse(id,null,91L)));
    }

    @Test void inspectionFailureReleaseAndReadyNoticesRespectFrozenRequirementsAndLeaveGapsOpen() {
        db.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag) VALUES(1,'maker','制版','fixture','0','0'),(2,'inspector','检验','fixture','0','0'),(3,'planner','计划','fixture','0','0')");
        db.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(2,18)");
        for(String event:List.of("inspect","failed","released","ready")) db.update("INSERT INTO sys_event_config(event_code,event_name,event_type,target_role,title,content,jump_path) VALUES(?,?,?,'[18]','网版{bizNo}','处理通知','/engineering/resource/print-resources?plateId={bizId}')","printing.plate."+event,event,Set.of("inspect","failed").contains(event)?"both":"notification");
        for(int index=0;index<3;index++) {
            long order=40+index,spec=100+index;int status=index==2?8:5,mesh=index==1?201:100;
            db.update("INSERT INTO production_order(order_id,order_no,order_type,plan_end_date,plan_start_date,planned_quantity,priority,product_code,product_id,product_name,order_status,work_spec_version_id,create_by) VALUES(?,?,'NORMAL',CURRENT_DATE,CURRENT_DATE,1,'normal','P10',10,'产品',?,?,'planner')",order,"MO"+order,status,spec);
            db.update("INSERT INTO product_work_spec_item(spec_version_id,resource_type,snapshot_json) VALUES(?,'DOCSET_JSON',?)",spec,"{\"printingItems\":[{\"routingItemId\":50,\"artworkVersionId\":11,\"requirements\":{\"meshMin\":"+mesh+",\"styles\":[{\"versionId\":11,\"styleNo\":\"A\"}]}}]}");
            db.update("INSERT INTO print_kit_shortage(scope,order_id,product_id,routing_item_id,resource_type,resource_key,status) VALUES('ORDER',?,10,50,'SCREEN_PLATE','11',0)",order);
        }
        var notices=mock(com.jjx.notification.service.NotificationService.class);
        when(notices.createNotification(any())).thenAnswer(call->{
            com.jjx.notification.domain.dto.NotificationCreateDTO dto=call.getArgument(0);
            db.update("INSERT INTO sys_notification(title,notification_type,event_code,biz_id,receiver_id,status) VALUES(?,'system',?,?,?,1)",dto.getTitle(),dto.getEventCode(),dto.getBizId(),dto.getReceiverId());return db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        });
        var delivery=new com.jjx.event.PrintingEventDelivery(db,json,notices,new DataSourceTransactionManager(db.getDataSource()));
        ReflectionTestUtils.setField(screens,"workflowNotifications",new ScreenWorkflowNotifications(db,delivery,new com.jjx.engineering.printing.artwork.PrintingDemandRecipients(db),json,screens));
        var creation=creation(SOURCES);var created=execute("maker",0,"create",creation);long plate=((Number)created.get("plateId")).longValue();
        execute("maker",0,"create",creation);
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE source_event='printing.plate.inspect' AND status=0",Integer.class));
        assertThrows(BusinessException.class,()->execute("maker",plate,"release",command(0,Map.of("inspection","本人放行"))));
        execute("inspector",plate,"fail",command(0,Map.of("inspection","张力复测不合格")));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE source_event='printing.plate.failed' AND assignee_id=1 AND status=0",Integer.class));
        execute("inspector",plate,"release",command(1,Map.of("inspection","复检合格")));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE source_event IN ('printing.plate.inspect','printing.plate.failed') AND status<>10",Integer.class));
        assertEquals(List.of("40"),db.queryForList("SELECT biz_id FROM sys_notification WHERE event_code='printing.plate.ready'",String.class));
        assertEquals(3,db.queryForObject("SELECT COUNT(*) FROM print_kit_shortage WHERE status=0",Integer.class));
    }

    private com.jjx.engineering.printing.artwork.PrintingResourceImpact resourceFixture() {
        db.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag) VALUES(3,'planner','计划','fixture','0','0')");
        db.update("INSERT INTO sys_event_config(event_code,event_name,event_type,target_role,title,content,jump_path) VALUES('printing.resource.unavailable','处置影响','notification','[]','工单{bizNo}缺版','资源{resourceNo}影响{processCount}道工序','/production/printing-kit?orderId={bizId}')");
        var notices=mock(com.jjx.notification.service.NotificationService.class);
        when(notices.createNotification(any())).thenAnswer(call->{
            com.jjx.notification.domain.dto.NotificationCreateDTO dto=call.getArgument(0);
            db.update("INSERT INTO sys_notification(title,notification_type,event_code,biz_id,receiver_id,status) VALUES(?,'system',?,?,?,1)",dto.getTitle(),dto.getEventCode(),dto.getBizId(),dto.getReceiverId());return db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        });
        var delivery=new com.jjx.event.PrintingEventDelivery(db,json,notices,new DataSourceTransactionManager(db.getDataSource()));
        var impact=new com.jjx.engineering.printing.artwork.PrintingResourceImpact(db,json,screens,new com.jjx.engineering.printing.artwork.PrintingDemandRecipients(db),delivery);
        ReflectionTestUtils.setField(screens,"resourceImpact",impact);return impact;
    }
    private void frozenOrder(long order,long plate,int sourceVersion,int mesh,int status) {
        long spec=order+100;
        db.update("INSERT INTO production_order(order_id,order_no,order_type,plan_end_date,plan_start_date,planned_quantity,priority,product_code,product_id,product_name,order_status,work_spec_version_id,create_by) VALUES(?,?,'NORMAL',CURRENT_DATE,CURRENT_DATE,1,'normal','P10',10,'产品',?,?,'planner')",order,"MO"+order,status,spec);
        String raw="{\"printingItems\":[{\"routingItemId\":50,\"artworkVersionId\":11,\"defaultPlateId\":"+plate+",\"plateSources\":[{\"versionId\":11},{\"versionId\":12}],\"requirements\":{\"meshMin\":"+mesh+",\"styles\":[{\"versionId\":"+sourceVersion+",\"styleNo\":\""+(sourceVersion==12?"C":"A")+"\"}]}}]}";
        db.update("INSERT INTO product_work_spec_item(spec_version_id,resource_type,snapshot_json) VALUES(?,'DOCSET_JSON',?)",spec,raw);
    }
    private long matchingSpare() {
        db.update("INSERT INTO engineering_screen_frame(frame_id,frame_no,status,v2_registered) VALUES(2,'SPARE-FRAME','READY',1)");
        db.update("INSERT INTO print_frame_stretch(stretch_id,frame_id,mesh,tension_n_cm,qualified,stretch_time) VALUES(2,2,220,20,1,NOW())");
        var cmd=command(0,Map.of("frameId",2,"stretchId",2,"plateNo","SPARE","position","面板","sourcesJson","[{\"filmId\":21,\"versionId\":11,\"styleNos\":[\"A\"]}]"));
        long id=((Number)execute("spare-maker",0,"create",cmd).get("plateId")).longValue();
        execute("inspector",id,"release",command(0,Map.of("inspection","合格")));return id;
    }
    @Test void spareStylesAndChangedImpactTokenPreventBlindDisposalAndNotifyOnlyNewGaps() {
        long plate=released(),spare=matchingSpare();var impact=resourceFixture();
        frozenOrder(40,plate,11,180,5);frozenOrder(41,plate,12,180,5);frozenOrder(42,plate,11,300,5);frozenOrder(43,plate,12,180,8);
        var before=impact.plate(plate);assertEquals(List.of(41L),before.get("orderIds")); // A备用版满足40，不满足C工序41；42本来已缺，43已完成。
        String frozen=db.queryForObject("SELECT snapshot_json FROM product_work_spec_item WHERE spec_version_id=140",String.class);
        execute("washer",spare,"wash",command(1,Map.of("reason","处置备用版")));
        assertThrows(BusinessException.class,()->execute("washer",plate,"wash",command(1,Map.of("reason","旧预览","impactToken",before.get("impactToken")))));
        assertEquals("RELEASED",db.queryForObject("SELECT status FROM engineering_screen_plate WHERE plate_id=?",String.class,plate));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM sys_notification",Integer.class));
        var current=impact.plate(plate);assertEquals(List.of(40L,41L),current.get("orderIds"));
        var command=command(1,Map.of("reason","洗版","impactToken",current.get("impactToken")));execute("washer",plate,"wash",command);execute("washer",plate,"wash",command);
        assertEquals(List.of("40","41"),db.queryForList("SELECT biz_id FROM sys_notification ORDER BY biz_id",String.class));
        assertEquals(frozen,db.queryForObject("SELECT snapshot_json FROM product_work_spec_item WHERE spec_version_id=140",String.class));
        assertEquals(5,db.queryForObject("SELECT order_status FROM production_order WHERE order_id=40",Integer.class));
    }
    @Test void secondaryVersionDisableUsesFrozenPlateSourcesAndDoesNotRewriteOrders() {
        long plate=released();var impact=resourceFixture();frozenOrder(40,plate,11,100,5);
        assertEquals(List.of(40L),impact.version(12).get("orderIds")); // 要求只选A，但默认版来源还含版本12。
        var artifacts=new com.jjx.engineering.printing.artwork.ArtworkService(db,json,mock(com.jjx.system.service.AttachmentRefService.class));
        ReflectionTestUtils.setField(artifacts,"styles",styles);ReflectionTestUtils.setField(artifacts,"resourceImpact",impact);
        ReflectionTestUtils.setField(artifacts,"specBindings",Optional.of((com.jjx.engineering.printing.artwork.ArtworkService.SpecBindings)id->List.of()));
        var preview=tx.execute(status->artifacts.impact(12));String frozen=db.queryForObject("SELECT snapshot_json FROM product_work_spec_item WHERE spec_version_id=140",String.class);
        var command=json.convertValue(Map.of("requestId",UUID.randomUUID().toString(),"expectedRevision",0,"reason","停用来源","impactToken",preview.get("impactToken")),com.jjx.engineering.printing.artwork.ArtworkCommands.class);
        try(var user=mockStatic(SecurityUtils.class)) {user.when(SecurityUtils::getUsername).thenReturn("engineer");tx.execute(status->artifacts.execute("disable",12,command));}
        assertEquals("DISABLED",db.queryForObject("SELECT status FROM print_artwork_version WHERE version_id=12",String.class));
        assertEquals(List.of("40"),db.queryForList("SELECT biz_id FROM sys_notification",String.class));
        assertEquals(frozen,db.queryForObject("SELECT snapshot_json FROM product_work_spec_item WHERE spec_version_id=140",String.class));
    }
    @Test void concurrentDisposalCommandsHaveOneWinnerAndOneDirectedNotice() throws Exception {
        long plate=released();resourceFixture();frozenOrder(40,plate,11,100,5);
        var first=command(1,Map.of("reason","洗版一"));var second=command(1,Map.of("reason","洗版二"));
        var start=new java.util.concurrent.CountDownLatch(1);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.function.Function<ScreenCommands,java.util.concurrent.Future<Boolean>> submit=cmd->pool.submit(()->{
                start.await();try{execute("washer",plate,"wash",cmd);return true;}catch(BusinessException conflict){return false;}
            });
            var a=submit.apply(first);var b=submit.apply(second);start.countDown();
            assertNotEquals(a.get(15,java.util.concurrent.TimeUnit.SECONDS),b.get(15,java.util.concurrent.TimeUnit.SECONDS));
        }
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_notification WHERE event_code='printing.resource.unavailable' AND biz_id='40' AND receiver_id=3",Integer.class));
        assertEquals("WASHED",db.queryForObject("SELECT status FROM engineering_screen_plate WHERE plate_id=?",String.class,plate));
    }
    @Test void inUsePlateStillCannotBeScrappedAndNoImpactMessageIsSent() {
        long plate=released();resourceFixture();frozenOrder(40,plate,11,100,5);
        db.update("INSERT INTO print_use_segment(execution_id,plate_id,request_id,routing_item_id,spec_version_id,start_time,version_id) VALUES(40,?,'fixture-use',50,140,NOW(),11)",plate);
        assertThrows(BusinessException.class,()->execute("washer",plate,"scrap",command(1,Map.of("reason","报废"))));
        assertEquals("RELEASED",db.queryForObject("SELECT status FROM engineering_screen_plate WHERE plate_id=?",String.class,plate));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM sys_notification",Integer.class));
    }
}
