package com.jjx.engineering.workitem;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.notification.service.NotifyTaskService;
import com.jjx.sales.confirmation.*;
import com.jjx.sales.confirmation.OrderConfirmation.Record;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static com.jjx.sales.confirmation.OrderConfirmation.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 工程工作项真实事务验证（H2）：一单同产品两明细只建一条 SPEC_PREP、无规范不派 DRAWING、
 * 发布绑定后自动关闭并复评、出图完成、取消失效、改派/催办/逾期与重复派发。
 */
class EngineeringWorkItemServiceTest {
    boolean mysql = "1".equals(System.getenv("JJX_ENGINEERING_WORK_ITEM_MYSQL"));
    SingleConnectionDataSource mysqlSource;
    JdbcTemplate db;
    TransactionTemplate tx;
    ObjectMapper json = new ObjectMapper();
    OrderConfirmationService confirmations;
    OrderConfirmationQuery confirmationQuery;
    EngineeringWorkItemService service;
    EngineeringWorkItemDispatcher dispatcher;
    EngineeringWorkItemReconciler reconciler;
    NotifyTaskService notifier;
    org.mockito.MockedStatic<SecurityUtils> security;
    org.mockito.MockedStatic<StpUtil> permissions;

    @BeforeEach
    void setup() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:workitem_" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_UPPER=FALSE;DB_CLOSE_DELAY=-1", "sa", "");
        javax.sql.DataSource source = ds;
        if (mysql) {
            mysqlSource = new SingleConnectionDataSource("jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                    System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456"), true);
            source = mysqlSource;
        }
        db = new JdbcTemplate(source);
        tx = new TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
        create("CREATE TABLE sales_order(order_id BIGINT PRIMARY KEY,order_no VARCHAR(50),customer_id BIGINT,deleted INT DEFAULT 0,order_status INT,delivery_date DATE)");
        create("CREATE TABLE sales_order_product(id BIGINT PRIMARY KEY,order_id BIGINT,product_id BIGINT,product_code VARCHAR(50),product_name VARCHAR(50),work_spec_version_id BIGINT,specification VARCHAR(200),customer_material_no VARCHAR(200),customer_version VARCHAR(100),change_description VARCHAR(1000),estimated_delivery_date DATE,engineer_id BIGINT,engineer_name VARCHAR(64))");
        create("CREATE TABLE product_work_spec_version(id BIGINT PRIMARY KEY,product_id BIGINT,version_no VARCHAR(20),status VARCHAR(30),deleted INT DEFAULT 0,published_at TIMESTAMP NULL)");
        create("CREATE TABLE product_work_spec_item(id BIGINT PRIMARY KEY,spec_version_id BIGINT,resource_type VARCHAR(30),source_id BIGINT,snapshot_json LONGTEXT,content_hash VARCHAR(64),sort_order INT DEFAULT 0)");
        create("CREATE TABLE sys_attachment(id BIGINT PRIMARY KEY,sha256 VARCHAR(64),biz_type VARCHAR(50),biz_id BIGINT,upload_state VARCHAR(20),file_type VARCHAR(50),deleted INT DEFAULT 0,version VARCHAR(50))");
        create("CREATE TABLE sales_order_confirmation(id BIGINT AUTO_INCREMENT PRIMARY KEY,order_id BIGINT,order_item_id BIGINT,customer_id BIGINT,product_id BIGINT,stage VARCHAR(32),record_json LONGTEXT,create_by VARCHAR(64),create_time TIMESTAMP,update_by VARCHAR(64),update_time TIMESTAMP)");
        create("CREATE TABLE product(product_id BIGINT PRIMARY KEY,category_id BIGINT,product_code VARCHAR(50),product_name VARCHAR(100),current_route_id BIGINT)");
        create("CREATE TABLE product_category(category_id BIGINT PRIMARY KEY,category_name VARCHAR(100))");
        create("CREATE TABLE sys_config(config_key VARCHAR(100) PRIMARY KEY,config_value VARCHAR(500))");
        create("CREATE TABLE engineering_routing_item(detail_id BIGINT PRIMARY KEY,routing_id BIGINT,process_id BIGINT,process_order INT)");
        create("CREATE TABLE engineering_standard_process(process_id BIGINT PRIMARY KEY,process_code VARCHAR(50))");
        create("CREATE TABLE sys_user(user_id BIGINT PRIMARY KEY,user_name VARCHAR(64),nick_name VARCHAR(64),status VARCHAR(2),del_flag VARCHAR(2))");
        create("CREATE TABLE engineering_work_item(id BIGINT AUTO_INCREMENT PRIMARY KEY,item_type VARCHAR(16),status VARCHAR(16),product_id BIGINT,order_id BIGINT,order_item_id BIGINT,group_key VARCHAR(64),assignee_id BIGINT,assignee_name VARCHAR(64),assigned_by VARCHAR(64),assigned_time TIMESTAMP NULL,priority VARCHAR(16),expect_date DATE,spec_version_id BIGINT,confirmation_record_id BIGINT,basis_hash VARCHAR(64),customer_version VARCHAR(100),change_description VARCHAR(1000),history_record_id BIGINT,attachment_id BIGINT,urge_count INT DEFAULT 0,last_urge_time TIMESTAMP NULL,retry_count INT DEFAULT 0,last_error VARCHAR(500),last_retry_time TIMESTAMP NULL,close_reason VARCHAR(500),reopen_from_id BIGINT,complete_by VARCHAR(64),complete_time TIMESTAMP NULL,create_by VARCHAR(64),create_time TIMESTAMP,update_by VARCHAR(64),update_time TIMESTAMP,legacy_task_id BIGINT)");
        create("CREATE TABLE engineering_work_item_demand(id BIGINT AUTO_INCREMENT PRIMARY KEY,work_item_id BIGINT,order_id BIGINT,order_item_id BIGINT,confirmation_record_id BIGINT,spec_version_id BIGINT,basis_hash VARCHAR(64),customer_version VARCHAR(100),change_description VARCHAR(1000),expect_date DATE,status VARCHAR(16),reassess_result VARCHAR(32),close_reason VARCHAR(500),create_by VARCHAR(64),create_time TIMESTAMP,update_by VARCHAR(64),update_time TIMESTAMP,UNIQUE(work_item_id,order_item_id))");

        db.update("INSERT INTO sales_order(order_id,order_no,customer_id,order_status,delivery_date) VALUES(1,'SO-1',10,4,'2026-12-30')");
        db.update("INSERT INTO sales_order_product(id,order_id,product_id,product_code,product_name,work_spec_version_id,specification,customer_material_no,customer_version,estimated_delivery_date) "
                + "VALUES(11,1,100,'P100','产品100',NULL,'10*20','C100','A','2026-12-01'),"
                + "(12,1,100,'P100','产品100',NULL,'10*20','C100','A',NULL)");
        db.update("INSERT INTO product(product_id,category_id,product_code,product_name) VALUES(100,5,'P100','产品100')");
        db.update("INSERT INTO sys_user(user_id,user_name,nick_name,status,del_flag) VALUES(7,'owner','责任人',0,0)");
        db.update("INSERT INTO sys_attachment(id,sha256,biz_type,biz_id,upload_state,file_type,version) VALUES"
                        + "(50,?,'order_confirmation_item',11,'BOUND','image/png','V1'),"
                        + "(51,?,'order_confirmation_item',12,'BOUND','image/png','V1')",
                "a".repeat(64), "b".repeat(64));

        confirmationQuery = new OrderConfirmationQuery(db);
        var repository = new EngineeringWorkItemRepository(db);
        var query = new EngineeringWorkItemQuery(db);
        var resolver = mock(EngineeringWorkItemAssignmentResolver.class);
        when(resolver.resolve(anyLong()))
                .thenReturn(new EngineeringWorkItemAssignmentResolver.Assignment("ENGINEERING", null, null));
        dispatcher = new EngineeringWorkItemDispatcher(repository, query, resolver);
        confirmations = new OrderConfirmationService(confirmationQuery, new OrderConfirmationRepository(db),
                new OrderConfirmationImageService(confirmationQuery, json),
                new ConfirmationFingerprint(json), json, dispatcher);
        reconciler = new EngineeringWorkItemReconciler(repository, query, dispatcher, confirmations);
        notifier = mock(NotifyTaskService.class);
        service = new EngineeringWorkItemService(repository, query, dispatcher, confirmations, confirmationQuery,
                notifier, db);

        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("tester");
        permissions = mockStatic(StpUtil.class);
        permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
    }

    void create(String sql) { db.execute(mysql ? sql.replace("CREATE TABLE ", "CREATE TEMPORARY TABLE ") : sql); }

    @AfterEach
    void close() {
        if (security != null) security.close();
        if (permissions != null) permissions.close();
        if (mysqlSource != null) mysqlSource.destroy();
        else { db.execute("DROP ALL OBJECTS"); db.execute("SHUTDOWN"); }
    }

    void dispatch() {
        var summary = confirmations.summary(1);
        tx.execute(s -> { dispatcher.dispatchForApprovedOrder(1, summary, "tester"); return null; });
    }

    Record decide(long item, Conclusion conclusion, String reason) {
        return tx.execute(s -> confirmations.decide(1, item, new Decision(conclusion, "A", "", null, reason, 0L)));
    }

    void publishAndBind() {
        db.update("INSERT INTO product_work_spec_version(id,product_id,version_no,status) VALUES(9,100,'V1.0','PUBLISHED')");
        db.update("INSERT INTO product_work_spec_item(id,spec_version_id,resource_type,snapshot_json) VALUES(1,9,'DOCSET_JSON',?)",
                "{\"product\":{\"specJson\":\"{\\\"width\\\":10}\"},\"spec\":{\"engineeringRequirements\":\"red\"},\"routing\":{\"rows\":[1,2]}}");
        db.update("UPDATE sales_order_product SET work_spec_version_id=9 WHERE id IN (11,12)");
    }

    long specPrepId() {
        return db.queryForObject("SELECT id FROM engineering_work_item WHERE item_type='SPEC_PREP' AND status='PENDING'", Long.class);
    }

    @Test
    void sameProductTwoItemsCreateOneSpecPrepWithTwoDemandsAndNoDrawing() {
        dispatch();
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM engineering_work_item WHERE item_type='SPEC_PREP'", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM engineering_work_item WHERE item_type='DRAWING'", Integer.class));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM engineering_work_item_demand WHERE work_item_id=?",
                Integer.class, specPrepId()));
        assertEquals("SPEC_PREP", db.queryForObject("SELECT item_type FROM engineering_work_item WHERE id=?", String.class, specPrepId()));
    }

    @Test
    void publishBindClosesSpecPrepAndReassessesBothItems() {
        dispatch();
        long taskId = specPrepId();
        publishAndBind();
        Record first = decide(11, Conclusion.NO_CONFIRMATION, "客户书面免确认");
        tx.execute(s -> confirmations.approveWaiver(1, 11, first.id(), "客户邮件批准"));
        Record second = decide(12, Conclusion.NO_CONFIRMATION, "客户书面免确认");
        tx.execute(s -> confirmations.approveWaiver(1, 12, second.id(), "客户邮件批准"));

        int closed = tx.execute(s -> reconciler.reconcileProduct(100, 9L));
        assertTrue(closed >= 2);
        assertEquals("DONE", db.queryForObject("SELECT status FROM engineering_work_item WHERE id=?", String.class, taskId));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM engineering_work_item_demand WHERE status='CLOSED'", Integer.class));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM engineering_work_item_demand WHERE reassess_result='READY'", Integer.class));
    }

    @Test
    void newDrawingCreatesDrawingAndImageCompletionClosesTask() {
        publishAndBind();
        decide(11, Conclusion.NEW_DRAWING, "");
        dispatch();
        long taskId = db.queryForObject("SELECT id FROM engineering_work_item WHERE item_type='DRAWING' AND status='PENDING'", Long.class);
        var done = tx.execute(s -> service.complete(taskId, 50L));
        assertEquals(EngineeringWorkItem.Status.DONE, done.status());
        assertEquals(50L, done.attachmentId());
        assertEquals("IMAGE_READY", db.queryForObject(
                "SELECT stage FROM sales_order_confirmation WHERE order_id=1 AND order_item_id=11 ORDER BY id DESC LIMIT 1", String.class));
    }

    @Test
    void newDrawingCompletesWithoutOrderConfirmationImage() {
        publishAndBind();
        decide(11, Conclusion.NEW_DRAWING, "");
        dispatch();
        long taskId = db.queryForObject("SELECT id FROM engineering_work_item WHERE item_type='DRAWING' AND status='PENDING'", Long.class);
        var done = tx.execute(s -> service.complete(taskId, null));
        assertEquals(EngineeringWorkItem.Status.DONE, done.status());
        assertNull(done.attachmentId());
    }

    @Test
    void drawingWithoutPublishedSpecIsRejected() {
        var basis = new Basis(1, 11, 10, 100, 9L, "hash", json.createObjectNode(), "A", "");
        var record = new Record(99, basis, Conclusion.NEW_DRAWING, Stage.DECIDED, null, null, "", "tester", null, null);
        assertThrows(BusinessException.class, () -> tx.execute(s -> dispatcher.ensureDrawing(record, null, "tester")));
    }

    @Test
    void cancelledOrderInvalidatesOpenTask() {
        publishAndBind();
        decide(11, Conclusion.NEW_DRAWING, "");
        dispatch();
        int closed = tx.execute(s -> dispatcher.invalidateForOrder(1, "订单已取消", "tester"));
        assertTrue(closed >= 1);
        assertEquals("INVALID", db.queryForObject("SELECT status FROM engineering_work_item WHERE item_type='DRAWING'", String.class));
    }

    @Test
    void reassignUrgeAndOverdueAreQueryable() {
        publishAndBind();
        decide(11, Conclusion.NEW_DRAWING, "");
        dispatch();
        long taskId = db.queryForObject("SELECT id FROM engineering_work_item WHERE item_type='DRAWING'", Long.class);
        db.update("UPDATE engineering_work_item SET expect_date='2026-01-01' WHERE id=?", taskId);
        var page = tx.execute(s -> service.page("PENDING", "DRAWING", null, null, true, 1, 20));
        assertEquals(1, page.getRecords().size());
        var reassigned = tx.execute(s -> service.reassign(taskId, 7L, "责任人"));
        assertEquals(7L, reassigned.assigneeId());
        var urged = tx.execute(s -> service.urge(taskId));
        assertEquals(1, urged.urgeCount());
        verify(notifier).notifyAndCreateTask(any());
    }
}
