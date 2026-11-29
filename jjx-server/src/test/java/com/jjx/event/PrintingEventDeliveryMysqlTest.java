package com.jjx.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.notification.domain.dto.NotificationCreateDTO;
import com.jjx.notification.service.NotificationService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="JJX_PRINT_STYLE_MYSQL",matches="1")
class PrintingEventDeliveryMysqlTest {
    static JdbcTemplate admin;static String schema;
    static final List<String> TABLES=List.of("engineering_resource_maintenance","sys_event_config","sys_notification","sys_task","sys_user","sys_user_role","print_kit_shortage");
    JdbcTemplate db;PrintingEventDelivery service;TransactionTemplate tx;AtomicBoolean rejectTwo,rejectAll;
    @BeforeAll static void database(){
        admin=new JdbcTemplate(new DriverManagerDataSource("jdbc:mysql://127.0.0.1/?useSSL=false&allowPublicKeyRetrieval=true","root",System.getenv("DB_PASS")));
        schema="jjx_notice012_test_"+UUID.randomUUID().toString().replace("-","");admin.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        for(String table:TABLES) admin.execute("CREATE TABLE "+schema+"."+table+" LIKE jjx_erp_db."+table);
    }
    @AfterAll static void cleanup(){if(admin!=null && schema!=null && schema.matches("jjx_notice012_test_[0-9a-f]{32}")) admin.execute("DROP DATABASE "+schema);}
    @BeforeEach void setup(){
        var source=new DriverManagerDataSource("jdbc:mysql://127.0.0.1/"+schema+"?useSSL=false&allowPublicKeyRetrieval=true","root",System.getenv("DB_PASS"));
        db=new JdbcTemplate(source);for(String table:TABLES) db.update("DELETE FROM "+table);
        var manager=new DataSourceTransactionManager(source);tx=new TransactionTemplate(manager);rejectTwo=new AtomicBoolean();rejectAll=new AtomicBoolean();
        var notifications=mock(NotificationService.class);
        when(notifications.createNotification(any())).thenAnswer(call->{
            NotificationCreateDTO dto=call.getArgument(0);
            db.update("INSERT INTO sys_notification(title,content,event_code,biz_type,biz_id,receiver_id,status,notification_type) VALUES(?,?,?,?,?,?,1,'system')",dto.getTitle(),dto.getContent(),dto.getEventCode(),dto.getBizType(),dto.getBizId(),dto.getReceiverId());
            if(rejectAll.get() || dto.getReceiverId()==2 && rejectTwo.get()) throw new IllegalStateException("fixture投递失败");
            return db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        });
        service=new PrintingEventDelivery(db,new ObjectMapper(),notifications,manager);
        db.update("INSERT INTO sys_user(user_id,user_name,nick_name,password,status,del_flag) VALUES(1,'fixture1','甲','isolated-fixture','0','0'),(2,'fixture2','乙','isolated-fixture','0','0')");
        db.update("INSERT INTO sys_user_role(user_id,role_id) VALUES(1,16),(1,18),(2,18)");
        db.update("INSERT INTO sys_event_config(event_code,event_name,event_type,target_role,title,content,kanban_module,jump_path) VALUES('printing.kit.shortage','fixture','both','[16,18]','工单{bizNo}缺版','待处理{gapCount}项','biz','/production/printing-kit?orderId={bizId}')");
        db.update("INSERT INTO print_kit_shortage(id,scope,order_id,product_id,routing_item_id,resource_type,resource_key,status) VALUES(5,'ORDER',40,10,1,'SCREEN_PLATE','11',0)");
    }
    Map<String,Object> body(){return Map.of("bizNo","MO40","gapCount",1,"shortageIds",List.of(5L));}
    long enqueue(String cycle){return tx.execute(status->service.queue("printing.kit.shortage",40,cycle,body()));}
    int count(String table){return db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class);}
    @Test void sendsAfterCommitDeduplicatesRolesAndConfirmsOnlyAfterAllRecipients(){
        final long[] id={0};tx.executeWithoutResult(status->{id[0]=service.queue("printing.kit.shortage",40,"gap5",body());assertEquals(0,count("sys_notification"));});
        assertEquals(2,count("sys_notification"));assertEquals(2,count("sys_task"));assertEquals(true,service.state(id[0]).get("done"));
        assertEquals("40",db.queryForObject("SELECT DISTINCT biz_id FROM sys_notification",String.class));
        assertNotNull(db.queryForObject("SELECT last_notified_at FROM print_kit_shortage WHERE id=5",java.sql.Timestamp.class));
        assertEquals(id[0],enqueue("gap5"));assertEquals(2,count("sys_notification"));
    }
    @Test void partialFailureRollsBackFailedRecipientAndRetrySkipsSuccessfulRecipient(){
        rejectTwo.set(true);long id=enqueue("gap5");
        assertEquals(1,count("sys_notification"));assertEquals(1,count("sys_task"));assertEquals(false,service.state(id).get("done"));
        assertNotNull(service.state(id).get("error"));assertNull(db.queryForObject("SELECT last_notified_at FROM print_kit_shortage WHERE id=5",java.sql.Timestamp.class));
        rejectTwo.set(false);service.deliver(id);assertEquals(2,count("sys_notification"));assertEquals(2,count("sys_task"));assertEquals(true,service.state(id).get("done"));
    }
    @Test void disabledNoRecipientsAndWholeBusinessRollbackDoNotProduceFalseSuccess(){
        db.update("UPDATE sys_event_config SET is_enabled=0");long id=enqueue("disabled");assertEquals(false,service.state(id).get("done"));assertEquals(0,count("sys_notification"));
        db.update("UPDATE sys_event_config SET is_enabled=1,target_role='[999]'");service.deliver(id);assertEquals(false,service.state(id).get("done"));assertEquals(0,count("sys_task"));
        db.update("UPDATE sys_event_config SET target_role='[18]'");service.deliver(id);assertEquals(true,service.state(id).get("done"));
        int before=count("engineering_resource_maintenance");tx.executeWithoutResult(status->{service.queue("printing.kit.shortage",40,"rollback",body());status.setRollbackOnly();});
        assertEquals(before,count("engineering_resource_maintenance"));assertEquals(2,count("sys_notification"));
    }
    @Test void businessCompletionCancelsFailedOldCycleAndReopeningHasNewCycle(){
        rejectTwo.set(true);long old=enqueue("first");tx.executeWithoutResult(status->service.complete(List.of("printing.kit.shortage"),40,"operator"));
        assertEquals(true,service.state(old).get("cancelled"));rejectTwo.set(false);service.deliver(old);assertEquals(1,count("sys_notification"));
        assertEquals(10,db.queryForObject("SELECT status FROM sys_task",Integer.class));
        long next=enqueue("reopened");assertNotEquals(old,next);assertEquals(3,count("sys_notification"));assertEquals(true,service.state(next).get("done"));
    }
    @Test void concurrentRetryCannotDuplicateNotificationOrTask() throws Exception {
        db.update("UPDATE sys_event_config SET is_enabled=0");long id=enqueue("concurrent");db.update("UPDATE sys_event_config SET is_enabled=1");
        var pool=Executors.newFixedThreadPool(2);try{var a=pool.submit(()->service.deliver(id));var b=pool.submit(()->service.deliver(id));a.get(15,TimeUnit.SECONDS);b.get(15,TimeUnit.SECONDS);assertEquals(2,count("sys_notification"));assertEquals(2,count("sys_task"));}
        finally{pool.shutdown();assertTrue(pool.awaitTermination(20,TimeUnit.SECONDS));}
    }
    @Test void allRecipientsFailThenRetryWithoutFalseAcknowledgementAndReadingDoesNotFinishTask(){
        rejectAll.set(true);long id=enqueue("all-failed");assertEquals(0,count("sys_notification"));assertEquals(0,count("sys_task"));assertEquals(false,service.state(id).get("done"));
        rejectAll.set(false);service.deliver(id);assertEquals(2,count("sys_notification"));assertEquals(true,service.state(id).get("done"));
        assertNotNull(service.state(id).get("failures"));db.update("UPDATE sys_notification SET is_read=1");
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM sys_task WHERE status=0",Integer.class));
    }
    @Test void explicitRecipientAndSelfExclusionDoNotBroadcastToRoles(){
        db.update("UPDATE sys_event_config SET exclude_trigger=1");
        var direct=new HashMap<String,Object>(body());direct.put("receiverId",2);direct.put("triggerUserId",1);
        tx.executeWithoutResult(status->service.queue("printing.kit.shortage",40,"direct",direct));assertEquals(1,count("sys_notification"));
        direct.put("receiverId",1);long id=tx.execute(status->service.queue("printing.kit.shortage",40,"self",direct));
        assertEquals(1,count("sys_notification"));assertEquals(true,service.state(id).get("skippedSelf"));
    }
    @Test void realNotificationServiceStoresCanonicalBusinessJumpAndDeliveryReceipt() throws Exception {
        var configuration=new com.baomidou.mybatisplus.core.MybatisConfiguration();configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(com.jjx.notification.mapper.NotificationMapper.class);configuration.addMapper(com.jjx.system.mapper.SysEventConfigMapper.class);
        var factory=new com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean();factory.setDataSource(db.getDataSource());factory.setConfiguration(configuration);
        factory.setGlobalConfig(new com.baomidou.mybatisplus.core.config.GlobalConfig().setBanner(false));
        var session=new org.mybatis.spring.SqlSessionTemplate(factory.getObject());
        var mapper=session.getMapper(com.jjx.notification.mapper.NotificationMapper.class);
        var notices=new com.jjx.notification.service.impl.NotificationServiceImpl(mapper,new com.jjx.system.service.EventJumpPathService(session.getMapper(com.jjx.system.mapper.SysEventConfigMapper.class)));
        org.springframework.test.util.ReflectionTestUtils.setField(notices,"baseMapper",mapper);
        service=new PrintingEventDelivery(db,new ObjectMapper(),notices,new DataSourceTransactionManager(db.getDataSource()));
        long id=enqueue("real-service");assertEquals(true,service.state(id).get("done"));assertEquals(2,count("sys_notification"));
        assertEquals("/production/printing-kit?orderId=40",db.queryForObject("SELECT DISTINCT jump_path FROM sys_notification",String.class));
        assertEquals("40",db.queryForObject("SELECT DISTINCT biz_id FROM sys_notification",String.class));
    }
}
