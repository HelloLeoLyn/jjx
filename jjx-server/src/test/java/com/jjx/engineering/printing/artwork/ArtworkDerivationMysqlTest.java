package com.jjx.engineering.printing.artwork;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.domain.dto.AttachmentRefDTO;
import com.jjx.system.service.AttachmentRefService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 真MySQL随机隔离库、Spring事务和领域SQL；附件外部边界用可拒绝的JDBC适配替身。 */
@EnabledIfEnvironmentVariable(named="JJX_PRINT_STYLE_MYSQL",matches="1")
class ArtworkDerivationMysqlTest {
    static final List<String> TABLES=List.of("print_artwork","print_artwork_version","print_film_copy","print_film_request",
        "engineering_resource_maintenance","engineering_resource_product_rel","product","sys_attachment","sys_attachment_ref",
        "sys_number_sequence","inventory_material","inventory_material_category","engineering_screen_plate","sys_event_config","sys_notification","sys_task","sys_user","sys_user_role",
        "production_order","product_work_spec_item","print_kit_shortage");
    static JdbcTemplate admin;static String schema;
    JdbcTemplate db;ArtworkService service;AttachmentRefService attachments;final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    com.jjx.event.PrintingEventDelivery testDelivery;
    @BeforeAll static void database() {
        admin=new JdbcTemplate(new DriverManagerDataSource("jdbc:mysql://127.0.0.1/?useSSL=false&allowPublicKeyRetrieval=true","root",System.getenv("DB_PASS")));
        schema="jjx_derive009_test_"+UUID.randomUUID().toString().replace("-","");
        admin.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        for(String table:TABLES) admin.execute("CREATE TABLE "+schema+"."+table+" LIKE jjx_erp_db."+table);
    }
    @AfterAll static void cleanup() {
        if(admin!=null && schema!=null && schema.matches("jjx_derive009_test_[0-9a-f]{32}")) admin.execute("DROP DATABASE "+schema);
    }
    @BeforeEach void setup() {
        var source=new DriverManagerDataSource("jdbc:mysql://127.0.0.1/"+schema+"?useSSL=false&allowPublicKeyRetrieval=true","root",System.getenv("DB_PASS"));
        db=new JdbcTemplate(source);for(String table:TABLES) db.update("DELETE FROM "+table);
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES(10,'YL1026MEOO','产品'),(20,'ZZ200','新产品')");
        db.update("INSERT INTO print_artwork(artwork_id,artwork_no,name,family,default_version_id,lock_version,number_series) VALUES(1,'SOURCE','源菲林','面板',12,3,'YL1026')");
        db.update("INSERT INTO engineering_resource_product_rel(resource_type,resource_id,product_id) VALUES('ARTWORK',1,10)");
        db.update("INSERT INTO inventory_material_category(category_id,category_code,category_name,status) VALUES(31,'RAW_INK','油墨',1)");
        db.update("INSERT INTO inventory_material(material_id,material_code,material_name,category_id,unit,status) VALUES(501,'INK-501','黑墨',31,'KG',1)");
        db.update("INSERT INTO sys_attachment(id,file_name,file_path) VALUES(91,'old.pdf','/fixture/old.pdf'),(92,'current.pdf','/fixture/current.pdf'),(93,'replacement.pdf','/fixture/replacement.pdf')");
        db.update("INSERT INTO print_artwork_version(version_id,artwork_id,version_no,status,drawing_file_id,technical_spec,styles_json,lock_version) VALUES(11,1,'V1','RELEASED',91,'历史版要求',?,4),(12,1,'V2','RELEASED',92,'当前版要求','[]',5)",
            "[{\"styleNo\":\"OLD-A\",\"name\":\"历史版正面\",\"inkColor\":\"C001\",\"inkNo\":\"黑墨\",\"inkMaterialId\":501}]");
        db.update("INSERT INTO sys_attachment_ref(attachment_id,source_type,source_id,document_type) VALUES(91,'print_artwork_version',11,'FILM'),(92,'print_artwork_version',12,'FILM')");
        db.update("INSERT INTO print_film_copy(film_id,version_id,film_no,status,thickness_mm) VALUES(21,11,'ORIGINAL-FILM','AVAILABLE',0.1)");
        attachments=mock(AttachmentRefService.class);
        when(attachments.create(any())).thenAnswer(call->{
            AttachmentRefDTO ref=call.getArgument(0);
            db.update("INSERT INTO sys_attachment_ref(attachment_id,source_type,source_id,document_type) VALUES(?,?,?,?)",ref.getAttachmentId(),ref.getSourceType(),ref.getSourceId(),ref.getDocumentType());
            return db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        });
        var styles=new PrintStyleService(db,json);ReflectionTestUtils.setField(styles,"inks",new PrintInkService(db,json));
        var target=new ArtworkService(db,json,attachments);ReflectionTestUtils.setField(target,"styles",styles);
        var factory=new ProxyFactory(target);factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(source),new AnnotationTransactionAttributeSource()));
        service=(ArtworkService)factory.getProxy();
    }
    ArtworkDerivationCommand command(String request,int revision,Map<String,Object> fields,String mode) {
        var body=new HashMap<String,Object>(fields);body.put("requestId",request);body.put("expectedRevision",revision);body.putIfAbsent("reason","修改定位要求");
        return new ArtworkDerivationCommand(json.convertValue(body,ArtworkCommands.class),4,mode);
    }
    Map<String,Object> revise(ArtworkDerivationCommand command) {
        try(var user=mockStatic(SecurityUtils.class)) {user.when(SecurityUtils::getUsername).thenReturn("designer");return service.derive(11,command);}
    }
    Map<String,Object> copy(ArtworkDerivationCommand command) {
        try(var user=mockStatic(SecurityUtils.class)) {user.when(SecurityUtils::getUsername).thenReturn("designer");return service.copy(11,command);}
    }
    ArtworkDerivationCommand copyCommand(String request,Map<String,Object> overrides) {
        var fields=new HashMap<String,Object>(Map.of("artworkNo","NEW-FILM","name","新产品菲林","family","上线","productIds",List.of(20)));
        fields.putAll(overrides);return command(request,0,fields,"REUSE");
    }
    int count(String table) {return db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class);}

    private void enableWorkflow() {
        db.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag) VALUES(1,'designer','制单','fixture','0','0'),(2,'reviewer','审核','fixture','0','0'),(3,'publisher','发布','fixture','0','0')");
        db.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(2,18),(3,18)");
        for(String event:List.of("review","publish","rejected","released")) db.update("INSERT INTO sys_event_config(event_code,event_name,event_type,target_role,title,content,exclude_trigger,jump_path) VALUES(?,? ,?,'[18]','菲林{bizNo}','版本{versionNo} {reason}',1,'/engineering/resource/film?versionId={bizId}')","printing.film."+event,event,event.equals("released")?"notification":"both");
        var notices=mock(com.jjx.notification.service.NotificationService.class);
        when(notices.createNotification(any())).thenAnswer(call->{
            com.jjx.notification.domain.dto.NotificationCreateDTO dto=call.getArgument(0);
            db.update("INSERT INTO sys_notification(title,notification_type,event_code,biz_id,receiver_id,status) VALUES(?,'system',?,?,?,1)",dto.getTitle(),dto.getEventCode(),dto.getBizId(),dto.getReceiverId());return db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        });
        var delivery=new com.jjx.event.PrintingEventDelivery(db,json,notices,new DataSourceTransactionManager(db.getDataSource()));testDelivery=delivery;
        ReflectionTestUtils.setField(delivery,"guards",List.of(new FilmRequestReminderGuard(db)));
        var target=((org.springframework.aop.framework.Advised)service);
        try{ReflectionTestUtils.setField(target.getTargetSource().getTarget(),"workflowNotifications",new ArtworkWorkflowNotifications(db,delivery));}
        catch(Exception error){throw new IllegalStateException(error);}
    }
    private Map<String,Object> act(String user,long userId,String action,long id,int revision,String request,Map<String,Object> additions) {
        var fields=new HashMap<String,Object>(additions);fields.put("requestId",request);fields.put("expectedRevision",revision);
        try(var login=mockStatic(SecurityUtils.class)) {
            login.when(SecurityUtils::getUsername).thenReturn(user);login.when(SecurityUtils::getUserId).thenReturn(userId);login.when(SecurityUtils::getDisplayName).thenReturn(user);
            return service.execute(action,id,json.convertValue(fields,ArtworkCommands.class));
        }
    }

    @Test void selectedHistoricalVersionCopiesContentAndIndependentReferenceAndKeepsAuditOnReopen() throws Exception {
        var command=command(UUID.randomUUID().toString(),3,Map.of(),"REUSE");
        var result=revise(command);long id=((Number)result.get("versionId")).longValue();
        var version=db.queryForMap("SELECT * FROM print_artwork_version WHERE version_id=?",id);
        assertEquals("V3",version.get("version_no"));assertEquals("DRAFT",version.get("status"));
        assertEquals("历史版要求",version.get("technical_spec"));assertEquals(91L,version.get("drawing_file_id"));
        var style=json.readTree(version.get("styles_json").toString()).get(0);
        assertNotEquals("OLD-A",style.path("styleNo").asText());assertEquals("历史版正面",style.path("name").asText());
        assertEquals(501,style.path("inkMaterialId").asLong());assertEquals("黑墨",style.path("inkNo").asText());
        assertNull(version.get("approved_by"));assertNull(version.get("released_by"));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM sys_attachment_ref WHERE attachment_id=91",Integer.class));
        var reopened=new ArtworkRepository(db,new ObjectMapper()).detail(1).versions().stream().filter(v->v.versionId()==id).findFirst().orElseThrow();
        assertEquals(11L,reopened.sourceVersionId());assertEquals("SOURCE",reopened.sourceArtworkNo());assertEquals("V1",reopened.sourceVersionNo());
        assertEquals("修改定位要求",reopened.derivationReason());
        assertEquals(12L,db.queryForObject("SELECT default_version_id FROM print_artwork WHERE artwork_id=1",Long.class));
        assertEquals("RELEASED",db.queryForObject("SELECT status FROM print_artwork_version WHERE version_id=11",String.class));
        assertEquals(1,count("print_film_copy"));assertEquals(0,count("engineering_screen_plate"));
        assertEquals(json.readTree(json.writeValueAsString(result)),json.readTree(json.writeValueAsString(revise(command))));assertEquals(3,count("print_artwork_version"));
        assertThrows(BusinessException.class,()->revise(command(command.draft().requestId(),3,Map.of("reason","另一原因"),"REUSE")));
    }
    @Test void replacementAndExplicitBlankTechnicalSpecDoNotReuseSourceDrawing() {
        var result=revise(command(UUID.randomUUID().toString(),3,Map.of("technicalSpec","","drawingFileId",93,"drawingDocumentType","FILM","versionNo","CUSTOM"),"REPLACE"));
        long id=((Number)result.get("versionId")).longValue();
        assertEquals(93L,db.queryForObject("SELECT drawing_file_id FROM print_artwork_version WHERE version_id=?",Long.class,id));
        assertEquals("",db.queryForObject("SELECT technical_spec FROM print_artwork_version WHERE version_id=?",String.class,id));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_attachment_ref WHERE attachment_id=91",Integer.class));
    }
    @Test void staleSourceDuplicateNumberAndDeniedAttachmentRollBackAllNewRowsAndSequence() {
        var valid=command(UUID.randomUUID().toString(),3,Map.of(),"REUSE");
        assertThrows(BusinessException.class,()->revise(new ArtworkDerivationCommand(valid.draft(),3,"REUSE")));
        assertThrows(BusinessException.class,()->revise(command(UUID.randomUUID().toString(),3,Map.of("versionNo","V1"),"REUSE")));
        assertThrows(BusinessException.class,()->revise(command(UUID.randomUUID().toString(),3,Map.of("drawingFileId",92),"REUSE")));
        doThrow(new BusinessException("原图纸无读取权限")).when(attachments).create(any());
        assertThrows(BusinessException.class,()->revise(valid));
        assertEquals(2,count("print_artwork_version"));assertEquals(2,count("sys_attachment_ref"));
        assertEquals(0,count("engineering_resource_maintenance"));assertEquals(0,count("sys_number_sequence"));
        assertEquals(3,db.queryForObject("SELECT lock_version FROM print_artwork WHERE artwork_id=1",Integer.class));
    }
    @Test void concurrentRetryCreatesOnlyOneVersionAndTwoIndependentRequestsCannotTakeSameRevision() throws Exception {
        var request=command(UUID.randomUUID().toString(),3,Map.of(),"REUSE");
        var pool=Executors.newFixedThreadPool(2);
        try {
            var first=pool.submit(()->revise(request));var second=pool.submit(()->revise(request));
            assertEquals(json.readTree(json.writeValueAsString(first.get(15,TimeUnit.SECONDS))),json.readTree(json.writeValueAsString(second.get(15,TimeUnit.SECONDS))));
            assertEquals(3,count("print_artwork_version"));
            var gate=new CountDownLatch(1);
            Callable<Boolean> attempt=()->{gate.await();try{revise(command(UUID.randomUUID().toString(),4,Map.of(),"REUSE"));return true;}catch(ArtworkService.RevisionConflict conflict){return false;}};
            var a=pool.submit(attempt);var b=pool.submit(attempt);gate.countDown();
            assertNotEquals(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));
            assertEquals(4,count("print_artwork_version"));
        } finally {pool.shutdown();assertTrue(pool.awaitTermination(20,TimeUnit.SECONDS));}
    }

    @Test void independentCopyUsesConfirmedIdentityProductsAndRemainsEditableWithoutChangingSource() throws Exception {
        var result=copy(copyCommand(UUID.randomUUID().toString(),Map.of()));
        long art=((Number)result.get("artworkId")).longValue(),version=((Number)result.get("versionId")).longValue();
        assertNotEquals(1,art);assertNotEquals(11,version);
        var detail=new ArtworkRepository(db,new ObjectMapper()).detail(art);var initial=detail.versions().getFirst();
        assertEquals("NEW-FILM",detail.artworkNo());assertEquals("新产品菲林",detail.name());assertEquals("上线",detail.family());
        assertEquals(List.of(20L),detail.productIds());assertNull(detail.defaultVersionId());assertNull(detail.sampleOrderId());assertNull(detail.setCode());
        assertEquals("V1",initial.versionNo());assertEquals("DRAFT",initial.status());assertEquals(11L,initial.sourceVersionId());
        assertEquals("历史版要求",initial.technicalSpec());assertTrue(initial.stylesJson().contains("ZZ200-YS-"));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM sys_attachment_ref WHERE attachment_id=91",Integer.class));
        assertEquals(3,db.queryForObject("SELECT lock_version FROM print_artwork WHERE artwork_id=1",Integer.class));
        try(var user=mockStatic(SecurityUtils.class)) {
            user.when(SecurityUtils::getUsername).thenReturn("designer");
            var edit=json.convertValue(Map.of("requestId",UUID.randomUUID().toString(),"expectedRevision",0,"versionNo","V1","technicalSpec","新档案修改","drawingFileId",91,"stylesJson",initial.stylesJson()),ArtworkCommands.class);
            service.execute("editVersion",version,edit);
        }
        assertEquals("历史版要求",db.queryForObject("SELECT technical_spec FROM print_artwork_version WHERE version_id=11",String.class));
        assertEquals("新档案修改",new ArtworkRepository(db,new ObjectMapper()).detail(art).versions().getFirst().technicalSpec());
        assertEquals(2,new ArtworkRepository(db,new ObjectMapper()).detail(1).versions().size());
        assertEquals(12L,db.queryForObject("SELECT default_version_id FROM print_artwork WHERE artwork_id=1",Long.class));
        assertEquals(1,count("print_film_copy"));assertEquals(0,count("engineering_screen_plate"));
    }

    @Test void copyValidatesIdentityAndProductsAndAttachmentFailureRollsBackEntireNewArchive() {
        assertThrows(BusinessException.class,()->copy(copyCommand(UUID.randomUUID().toString(),Map.of("productIds",List.of()))));
        assertThrows(BusinessException.class,()->copy(copyCommand(UUID.randomUUID().toString(),Map.of("productIds",List.of(999)))));
        assertThrows(BusinessException.class,()->copy(copyCommand(UUID.randomUUID().toString(),Map.of("artworkNo","SOURCE"))));
        doThrow(new BusinessException("附件不允许复用")).when(attachments).create(any());
        assertThrows(BusinessException.class,()->copy(copyCommand(UUID.randomUUID().toString(),Map.of())));
        assertEquals(1,count("print_artwork"));assertEquals(2,count("print_artwork_version"));
        assertEquals(1,count("engineering_resource_product_rel"));assertEquals(2,count("sys_attachment_ref"));
        assertEquals(0,count("engineering_resource_maintenance"));assertEquals(0,count("sys_number_sequence"));
    }

    @Test void concurrentCopyRetryCreatesOneArchiveAndReplaysAfterSourceChanges() throws Exception {
        var request=copyCommand(UUID.randomUUID().toString(),Map.of());var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->copy(request));var b=pool.submit(()->copy(request));
            var first=a.get(15,TimeUnit.SECONDS);var second=b.get(15,TimeUnit.SECONDS);
            assertEquals(json.readTree(json.writeValueAsString(first)),json.readTree(json.writeValueAsString(second)));
            assertEquals(2,count("print_artwork"));assertEquals(3,count("print_artwork_version"));
            db.update("UPDATE print_artwork_version SET lock_version=lock_version+1 WHERE version_id=11");
            assertEquals(((Number)first.get("versionId")).longValue(),((Number)copy(request).get("versionId")).longValue());
        } finally {pool.shutdown();assertTrue(pool.awaitTermination(20,TimeUnit.SECONDS));}
    }

    @Test void workflowRejectResubmitApproveAndReleaseCloseOnlyTheirOwnBusinessTasks() {
        enableWorkflow();db.update("UPDATE sys_attachment SET sha256=? WHERE id=91","a".repeat(64));
        long version=((Number)revise(command(UUID.randomUUID().toString(),3,Map.of(),"REUSE")).get("versionId")).longValue();
        String submit=UUID.randomUUID().toString();act("designer",1,"submit",version,0,submit,Map.of());
        assertEquals(2,count("sys_notification"));act("designer",1,"submit",version,0,submit,Map.of());assertEquals(2,count("sys_notification"));
        db.update("UPDATE sys_task SET status=2 WHERE source_event='printing.film.review'");
        assertThrows(BusinessException.class,()->act("designer",1,"approve",version,1,UUID.randomUUID().toString(),Map.of()));
        act("reviewer",2,"reject",version,1,UUID.randomUUID().toString(),Map.of("reason","补充尺寸"));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE source_event='printing.film.rejected' AND assignee_id=1 AND status=0",Integer.class));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE source_event='printing.film.review' AND status<>10",Integer.class));
        act("designer",1,"submit",version,2,UUID.randomUUID().toString(),Map.of());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE source_event='printing.film.rejected' AND status=0",Integer.class));
        act("reviewer",2,"approve",version,3,UUID.randomUUID().toString(),Map.of());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE source_event='printing.film.publish' AND assignee_id=3 AND status=0",Integer.class));
        assertEquals("APPROVED",db.queryForObject("SELECT status FROM print_artwork_version WHERE version_id=?",String.class,version));
        act("publisher",3,"release",version,4,UUID.randomUUID().toString(),Map.of());
        assertEquals("RELEASED",db.queryForObject("SELECT status FROM print_artwork_version WHERE version_id=?",String.class,version));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE source_event='printing.film.publish' AND status=0",Integer.class));
        assertEquals(12L,db.queryForObject("SELECT default_version_id FROM print_artwork WHERE artwork_id=1",Long.class));
    }
    @Test void rolledBackWorkflowActionCreatesNoNotificationOrPendingDelivery() {
        enableWorkflow();long version=((Number)revise(command(UUID.randomUUID().toString(),3,Map.of(),"REUSE")).get("versionId")).longValue();
        var outer=new org.springframework.transaction.support.TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
        outer.executeWithoutResult(status->{act("designer",1,"submit",version,0,UUID.randomUUID().toString(),Map.of());assertEquals(0,count("sys_notification"));status.setRollbackOnly();});
        assertEquals(0,count("sys_notification"));assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance WHERE resource_type='PRINT_NOTICE'",Integer.class));
        assertEquals("DRAFT",db.queryForObject("SELECT status FROM print_artwork_version WHERE version_id=?",String.class,version));
    }

    @Test void partialReceiptsKeepRequestTaskAndDailySummaryDeduplicatesUntilFullyReceived() {
        enableWorkflow();db.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(3,17)");
        for(String event:List.of("requested","received","arrived","overdue")) db.update("INSERT INTO sys_event_config(event_code,event_name,event_type,target_role,title,content,exclude_trigger,jump_path) VALUES(?,?,?,'[17]','出片{bizNo}','出片通知',1,'/engineering/resource/film')","printing.film."+event,event,event.equals("requested")?"both":"notification");
        db.update("INSERT INTO production_order(order_id,order_no,order_type,plan_end_date,plan_start_date,planned_quantity,priority,product_code,product_id,product_name,order_status,work_spec_version_id,create_by) VALUES(40,'MO40','NORMAL',CURRENT_DATE,CURRENT_DATE,1,'normal','P10',10,'产品',5,100,'reviewer')");
        db.update("INSERT INTO product_work_spec_item(spec_version_id,resource_type,snapshot_json) VALUES(100,'DOCSET_JSON','{\"printingItems\":[{\"routingItemId\":50,\"artworkVersionId\":11,\"requirements\":{}}]}')");
        db.update("INSERT INTO print_kit_shortage(scope,order_id,product_id,routing_item_id,resource_type,resource_key,status) VALUES('ORDER',40,10,50,'SCREEN_PLATE','11',0)");
        var numbers=mock(com.jjx.framework.common.RedisSequenceService.class);when(numbers.generateBusinessNumberByType("PRINT_FILM_REQUEST","CP-","yyMM'-'",3)).thenReturn("CP-FIXTURE");
        var requests=new FilmRequestService(db,json,numbers,service);var styles=new PrintStyleService(db,json);
        ReflectionTestUtils.setField(requests,"styles",styles);ReflectionTestUtils.setField(requests,"workflowNotifications",new FilmRequestWorkflowNotifications(db,testDelivery,new PrintingDemandRecipients(db)));
        var tx=new org.springframework.transaction.support.TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
        var day=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
        long id;
        try(var login=mockStatic(SecurityUtils.class)) {
            login.when(SecurityUtils::getUsername).thenReturn("designer");login.when(SecurityUtils::getUserId).thenReturn(1L);
            var apply=json.convertValue(Map.of("requestId","request-fixture","expectedRevision",4,"quantity",2,"material","PET","thicknessMm",0.1,"size","A4","dueDate",day.minusDays(1).toString()),FilmRequestCommands.class);
            id=((Number)tx.execute(status->requests.execute(false,11,apply)).get("requestId")).longValue();
        }
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE source_event='printing.film.requested' AND status=0",Integer.class));
        try(var login=mockStatic(SecurityUtils.class)) {
            login.when(SecurityUtils::getUsername).thenReturn("publisher");login.when(SecurityUtils::getUserId).thenReturn(3L);
            var first=json.convertValue(Map.of("requestId","receipt-one","expectedRevision",0,"copies",List.of(Map.of("filmNo","RC-1","location","架1"))),FilmRequestCommands.class);
            tx.execute(status->requests.execute(true,id,first));tx.execute(status->requests.execute(true,id,first));
        }
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE source_event='printing.film.requested' AND status=0",Integer.class));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_notification WHERE event_code='printing.film.received' AND receiver_id=1",Integer.class));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sys_notification WHERE event_code='printing.film.arrived' AND receiver_id=2 AND biz_id='40'",Integer.class));
        var reminder=new FilmRequestReminderService(db,testDelivery);tx.execute(status->reminder.summarize(day));tx.execute(status->reminder.summarize(day));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM sys_notification WHERE event_code='printing.film.overdue'",Integer.class));
        tx.execute(status->reminder.summarize(day.plusDays(1)));assertEquals(4,db.queryForObject("SELECT COUNT(*) FROM sys_notification WHERE event_code='printing.film.overdue'",Integer.class));
        try(var login=mockStatic(SecurityUtils.class)) {
            login.when(SecurityUtils::getUsername).thenReturn("publisher");login.when(SecurityUtils::getUserId).thenReturn(3L);
            var last=json.convertValue(Map.of("requestId","receipt-two","expectedRevision",1,"copies",List.of(Map.of("filmNo","RC-2","location","架2"))),FilmRequestCommands.class);
            tx.execute(status->requests.execute(true,id,last));
        }
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE source_event='printing.film.requested' AND status=0",Integer.class));
        assertEquals(2,db.queryForObject("SELECT requested_quantity FROM print_film_request WHERE request_id=?",Integer.class,id));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM print_film_copy WHERE film_request_id=?",Integer.class,id));
        tx.execute(status->reminder.summarize(day.plusDays(2)));assertEquals(4,db.queryForObject("SELECT COUNT(*) FROM sys_notification WHERE event_code='printing.film.overdue'",Integer.class));
        assertEquals(1L,((Number)requests.context(id).get("artworkId")).longValue());
    }
    @Test void delayedOverdueSummaryRechecksBusinessAndDoesNotSendAfterFullReceipt() {
        enableWorkflow();db.update("INSERT INTO sys_event_config(event_code,event_name,event_type,target_role,title,content,is_enabled) VALUES('printing.film.overdue','逾期','notification','[]','逾期{bizNo}','待回片',0)");
        var day=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
        db.update("INSERT INTO print_film_request(request_id,request_no,version_id,requested_quantity,material,thickness_mm,size,due_date,create_by) VALUES(1,'CP-LATE',11,2,'PET',0.1,'A4',?,'designer')",day.minusDays(1));
        var tx=new org.springframework.transaction.support.TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
        long id=tx.execute(status->testDelivery.queue("printing.film.overdue",1,"daily",Map.of("bizNo",day.toString(),"date",day.toString(),"requestIds",List.of(1L),"receiverIds",List.of(1L),"directOnly",true)));
        assertEquals(false,testDelivery.state(id).get("done"));assertEquals(0,count("sys_notification"));
        db.update("INSERT INTO print_film_copy(film_no,version_id,status,film_request_id,thickness_mm) VALUES('GUARD-1',11,'AVAILABLE',1,0.1),('GUARD-2',11,'AVAILABLE',1,0.1)");
        db.update("UPDATE sys_event_config SET is_enabled=1 WHERE event_code='printing.film.overdue'");
        testDelivery.deliver(id);assertEquals(true,testDelivery.state(id).get("cancelled"));assertEquals(0,count("sys_notification"));
        long expired=tx.execute(status->testDelivery.queue("printing.film.review",11,"expired",Map.of("bizNo","old","versionNo","V1","reason","","validUntil",java.time.Instant.now().minusSeconds(1).toString())));
        assertEquals(true,testDelivery.state(expired).get("cancelled"));assertEquals(0,count("sys_notification"));
    }
}
