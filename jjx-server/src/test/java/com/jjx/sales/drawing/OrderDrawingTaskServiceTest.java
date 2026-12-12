package com.jjx.sales.drawing;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.notification.domain.dto.NotifyTaskDTO;
import com.jjx.notification.service.NotifyTaskService;
import com.jjx.sales.confirmation.*;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static com.jjx.sales.confirmation.OrderConfirmation.*;
import com.jjx.sales.confirmation.OrderConfirmation.Record;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 工程出图任务真实事务验证（H2）；不启动服务、不写正式业务库。
 * 覆盖：审核通过派发、幂等、完成回写齐套、错单错产品/模板图防护、催办、撤回、失效重开与权限。
 */
class OrderDrawingTaskServiceTest {
    boolean mysql = "1".equals(System.getenv("JJX_ORDER_DRAWING_MYSQL"));
    SingleConnectionDataSource mysqlSource;
    JdbcTemplate db;
    TransactionTemplate tx;
    ObjectMapper json = new ObjectMapper();
    OrderConfirmationService confirmations;
    OrderDrawingTaskService service;
    NotifyTaskService notifier;
    org.mockito.MockedStatic<SecurityUtils> security;
    org.mockito.MockedStatic<StpUtil> permissions;

    @BeforeEach
    void setup() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:drawing_" + UUID.randomUUID()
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
        create("CREATE TABLE sales_order_product(id BIGINT PRIMARY KEY,order_id BIGINT,product_id BIGINT,product_code VARCHAR(50),product_name VARCHAR(50),work_spec_version_id BIGINT,specification VARCHAR(200),customer_material_no VARCHAR(200),customer_version VARCHAR(100),change_description VARCHAR(1000),estimated_delivery_date DATE)");
        create("CREATE TABLE product_work_spec_version(id BIGINT PRIMARY KEY,product_id BIGINT,version_no VARCHAR(20),status VARCHAR(30),deleted INT DEFAULT 0)");
        create("CREATE TABLE product_work_spec_item(id BIGINT PRIMARY KEY,spec_version_id BIGINT,resource_type VARCHAR(30),source_id BIGINT,snapshot_json LONGTEXT,content_hash VARCHAR(64),sort_order INT DEFAULT 0)");
        create("CREATE TABLE sys_attachment(id BIGINT PRIMARY KEY,sha256 VARCHAR(64),biz_type VARCHAR(50),biz_id BIGINT,upload_state VARCHAR(20),file_type VARCHAR(50),deleted INT DEFAULT 0,version VARCHAR(50))");
        create("CREATE TABLE sales_order_confirmation(id BIGINT AUTO_INCREMENT PRIMARY KEY,order_id BIGINT,order_item_id BIGINT,customer_id BIGINT,product_id BIGINT,stage VARCHAR(32),record_json LONGTEXT,create_by VARCHAR(64),create_time TIMESTAMP,update_by VARCHAR(64),update_time TIMESTAMP)");
        create("CREATE TABLE sales_order_drawing_task(task_id BIGINT AUTO_INCREMENT PRIMARY KEY,order_id BIGINT,order_item_id BIGINT,customer_id BIGINT,product_id BIGINT,spec_version_id BIGINT,confirmation_record_id BIGINT,basis_hash VARCHAR(64),customer_version VARCHAR(100),change_description VARCHAR(1000),history_record_id BIGINT,expect_date DATE,status VARCHAR(16),attachment_id BIGINT,urge_count INT DEFAULT 0,last_urge_time TIMESTAMP NULL,close_reason VARCHAR(500),reopen_from_task_id BIGINT,complete_by VARCHAR(64),complete_time TIMESTAMP NULL,create_by VARCHAR(64),create_time TIMESTAMP,update_by VARCHAR(64),update_time TIMESTAMP)");

        db.update("INSERT INTO sales_order(order_id,order_no,customer_id,order_status,delivery_date) VALUES(1,'SO-1',10,3,'2026-12-30'),(2,'SO-2',10,3,'2026-12-30')");
        db.update("INSERT INTO sales_order_product(id,order_id,product_id,product_code,product_name,work_spec_version_id,specification,customer_material_no,customer_version,estimated_delivery_date) "
                + "VALUES(11,1,100,'P100','产品100',7,'10*20','C100','A','2026-12-20'),(12,1,101,'P101','产品101',8,'10*20','C101','A',NULL),(21,2,100,'P100','产品100',7,'10*20','C100','A',NULL)");
        db.update("INSERT INTO product_work_spec_version(id,product_id,version_no,status) VALUES(7,100,'V1.0','PUBLISHED'),(8,101,'V1.0','PUBLISHED'),(9,100,'V1.1','PUBLISHED')");
        db.update("INSERT INTO product_work_spec_item(id,spec_version_id,resource_type,snapshot_json) VALUES(1,7,'DOCSET_JSON',?), (2,8,'DOCSET_JSON',?), (3,9,'DOCSET_JSON',?)",
                "{\"product\":{\"specJson\":\"{\\\"width\\\":10}\"},\"spec\":{\"engineeringRequirements\":\"red\"},\"routing\":{\"rows\":[1,2]}}",
                "{\"product\":{\"specJson\":\"{\\\"width\\\":10}\"},\"spec\":{\"engineeringRequirements\":\"blue\"},\"routing\":{\"rows\":[1,2]}}",
                "{\"product\":{\"specJson\":\"{\\\"width\\\":11}\"},\"spec\":{\"engineeringRequirements\":\"red\"},\"routing\":{\"rows\":[2,1]}}");
        db.update("INSERT INTO sys_attachment(id,sha256,biz_type,biz_id,upload_state,file_type,version) VALUES"
                + "(50,?,'order_confirmation_item',11,'BOUND','image/png','V1'),"
                + "(51,?,'order_confirmation_item',12,'BOUND','image/png','V1'),"
                + "(52,?,'work_spec',100,'BOUND','image/png','V1'),"
                + "(53,?,'order_confirmation_item',11,'BOUND','application/pdf','V1')",
                "a".repeat(64), "b".repeat(64), "c".repeat(64), "d".repeat(64));

        var confirmationQuery = new OrderConfirmationQuery(db);
        var drawingRepo = new OrderDrawingTaskRepository(db);
        var drawingQuery = new OrderDrawingTaskQuery(db, json);
        var generator = new OrderDrawingTaskGenerator(drawingRepo, drawingQuery);
        confirmations = new OrderConfirmationService(confirmationQuery, new OrderConfirmationRepository(db),
                new ConfirmationFingerprint(json), json, generator);
        notifier = mock(NotifyTaskService.class);
        service = new OrderDrawingTaskService(drawingRepo, drawingQuery, generator, confirmations,
                confirmationQuery, notifier);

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

    Record decide(long order, long item, Conclusion conclusion, Long history, long expected, String reason) {
        return tx.execute(s -> confirmations.decide(order, item, new Decision(conclusion, "A", "", history, reason, expected)));
    }

    Record decideDrawing(long order, long item) {
        return decide(order, item, Conclusion.NEW_DRAWING, null, 0, "");
    }

    Record decideDrawing(long order, long item, long expected) {
        return decide(order, item, Conclusion.NEW_DRAWING, null, expected, "");
    }

    Record approveWaiver(long order, long item, long expected) {
        return tx.execute(s -> confirmations.approveWaiver(order, item, expected, "客户书面免确认"));
    }

    void approved(long orderId) {
        db.update("UPDATE sales_order SET order_status=4 WHERE order_id=?", orderId);
    }

    void dispatch(long orderId) {
        tx.execute(s -> { service.dispatchForApprovedOrder(orderId); return null; });
    }

    OrderDrawingTask.View complete(long taskId, long attachmentId) {
        return tx.execute(s -> service.complete(taskId, attachmentId));
    }

    Long openTaskId(long itemId) {
        var rows = db.queryForList("SELECT task_id FROM sales_order_drawing_task WHERE order_item_id=? AND status='PENDING'", Long.class, itemId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    OrderDrawingTask.View viewOf(long itemId) {
        var id = db.queryForObject("SELECT MAX(task_id) FROM sales_order_drawing_task WHERE order_item_id=?", Long.class, itemId);
        return tx.execute(s -> service.detail(id));
    }

    @Test
    void approvalDispatchesOnlyNewDrawingItemsWithTaskFacts() {
        decideDrawing(1, 11);
        Record waived = decide(1, 12, Conclusion.NO_CONFIRMATION, null, 0, "客户书面免确认");
        approveWaiver(1, 12, waived.id());
        approved(1);
        dispatch(1);

        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM sales_order_drawing_task", Integer.class));
        var task = viewOf(11);
        assertEquals(OrderDrawingTask.Status.PENDING, task.status());
        assertEquals("SO-1", task.orderNo());
        assertEquals("P100", task.productCode());
        assertEquals("V1.0", task.specVersionNo());
        assertEquals(7L, task.specVersionId());
        assertEquals(java.time.LocalDate.of(2026, 12, 20), task.expectDate());
        assertEquals(1L, task.confirmationRecordId());

        dispatch(1); // 幂等：重复派发不再新增
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM sales_order_drawing_task", Integer.class));
    }

    @Test
    void pageFiltersByStatusAndKeyword() {
        decideDrawing(1, 11);
        approved(1);
        dispatch(1);
        var page = tx.execute(s -> service.page("PENDING", "SO-1", null, 1, 20));
        assertEquals(1, page.getRecords().size());
        assertEquals("P100", page.getRecords().getFirst().productCode());
        assertTrue(tx.execute(s -> service.page("DONE", "SO-1", null, 1, 20)).getRecords().isEmpty());
    }

    @Test
    void completionWritesReadyConfirmationAndClosesTask() {
        decideDrawing(1, 11);
        approved(1);
        dispatch(1);
        long taskId = openTaskId(11);
        var done = complete(taskId, 50);
        assertEquals(OrderDrawingTask.Status.DONE, done.status());
        assertEquals(50L, done.attachmentId());
        assertEquals("tester", done.completeBy());
        assertEquals("IMAGE_READY", db.queryForObject(
                "SELECT stage FROM sales_order_confirmation WHERE order_id=1 AND order_item_id=11 ORDER BY id DESC LIMIT 1", String.class));
        assertEquals(Flow.READY, confirmations.summary(1).lines().stream()
                .filter(l -> l.itemId() == 11).findFirst().orElseThrow().flow());
    }

    @Test
    void attachmentOfAnotherItemIsRejectedAndTaskStaysPending() {
        decideDrawing(1, 11);
        approved(1);
        dispatch(1);
        long taskId = openTaskId(11);
        assertThrows(BusinessException.class, () -> complete(taskId, 51));
        assertEquals(OrderDrawingTask.Status.PENDING, viewOf(11).status());
        assertEquals("DECIDED", db.queryForObject(
                "SELECT stage FROM sales_order_confirmation WHERE order_id=1 AND order_item_id=11 ORDER BY id DESC LIMIT 1", String.class));
    }

    @Test
    void standardWorkSpecImageCannotImpersonateOrderConfirmationDrawing() {
        decideDrawing(1, 11);
        approved(1);
        dispatch(1);
        assertThrows(BusinessException.class, () -> complete(openTaskId(11), 52));
        assertEquals(OrderDrawingTask.Status.PENDING, viewOf(11).status());
    }

    @Test
    void nonImageAttachmentIsRejected() {
        decideDrawing(1, 11);
        approved(1);
        dispatch(1);
        assertThrows(BusinessException.class, () -> complete(openTaskId(11), 53));
        assertEquals(OrderDrawingTask.Status.PENDING, viewOf(11).status());
    }

    @Test
    void withdrawKeepsReasonAndAllowsReinitiateButNotComplete() {
        decideDrawing(1, 11);
        approved(1);
        dispatch(1);
        long taskId = openTaskId(11);
        var withdrawn = tx.execute(s -> service.withdraw(taskId, "客户改版，暂停出图"));
        assertEquals(OrderDrawingTask.Status.WITHDRAWN, withdrawn.status());
        assertEquals("客户改版，暂停出图", withdrawn.closeReason());
        assertThrows(BusinessException.class, () -> complete(taskId, 50));

        var reopened = tx.execute(s -> service.initiate(1, 11));
        assertEquals(OrderDrawingTask.Status.PENDING, reopened.status());
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM sales_order_drawing_task", Integer.class));
    }

    @Test
    void engineeringBasisChangeInvalidatesTaskAndReopenCreatesNewPending() {
        decideDrawing(1, 11);
        approved(1);
        dispatch(1);
        long taskId = openTaskId(11);
        db.update("UPDATE sales_order_product SET work_spec_version_id=9 WHERE id=11");

        var invalid = complete(taskId, 50);
        assertEquals(OrderDrawingTask.Status.INVALID, invalid.status());
        assertTrue(invalid.closeReason().contains("工程基准"));

        // 基准变化后确认结论失效，须由销售按新规范版本重新定结论，再据此重开任务。
        decideDrawing(1, 11, invalid.confirmationRecordId());
        var reopened = viewOf(11);
        assertEquals(OrderDrawingTask.Status.PENDING, reopened.status());
        assertEquals(9L, reopened.specVersionId());
        assertNotEquals(taskId, reopened.id());
        assertEquals("INVALID", db.queryForObject(
                "SELECT status FROM sales_order_drawing_task WHERE task_id=?", String.class, taskId));
    }

    @Test
    void reopenAfterWithdrawKeepsOriginalTaskAndLinksNewOne() {
        decideDrawing(1, 11);
        approved(1);
        dispatch(1);
        long taskId = openTaskId(11);
        tx.execute(s -> service.withdraw(taskId, "等待客户确认后再出图"));
        var reopened = tx.execute(s -> service.reopen(taskId));
        assertEquals(OrderDrawingTask.Status.PENDING, reopened.status());
        assertEquals(taskId, reopened.reopenFromTaskId());
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM sales_order_drawing_task", Integer.class));
        assertEquals("WITHDRAWN", db.queryForObject(
                "SELECT status FROM sales_order_drawing_task WHERE task_id=?", String.class, taskId));
    }

    @Test
    void redecisionInvalidatesPendingTask() {
        approved(1);
        Record first = decideDrawing(1, 11);
        long taskId = openTaskId(11);
        assertNotNull(taskId);
        decide(1, 11, Conclusion.NO_CONFIRMATION, null, first.id(), "客户书面免确认");
        assertEquals(OrderDrawingTask.Status.INVALID, viewOf(11).status());
    }

    @Test
    void urgeNotifiesEngineeringAndCountsOnlyPending() {
        decideDrawing(1, 11);
        approved(1);
        dispatch(1);
        long taskId = openTaskId(11);
        var urged = tx.execute(s -> service.urge(taskId));
        assertEquals(1, urged.urgeCount());
        assertNotNull(urged.lastUrgeTime());
        verify(notifier, times(1)).notifyAndCreateTask(any(NotifyTaskDTO.class));

        tx.execute(s -> service.withdraw(taskId, "不再需要"));
        assertThrows(BusinessException.class, () -> tx.execute(s -> service.urge(taskId)));
    }

    @Test
    void completionRequiresDrawingPermission() {
        decideDrawing(1, 11);
        approved(1);
        dispatch(1);
        long taskId = openTaskId(11);
        permissions.when(() -> StpUtil.checkPermission(OrderDrawingTaskService.PERM_EDIT))
                .thenThrow(new BusinessException("无工程出图完成权限"));
        assertThrows(BusinessException.class, () -> complete(taskId, 50));
        assertEquals(OrderDrawingTask.Status.PENDING, viewOf(11).status());
    }

    @Test
    void redecisionToNewDrawingOnApprovedOrderRedispatchesTask() {
        approved(1);
        Record first = decideDrawing(1, 11);
        long firstTask = openTaskId(11);
        assertNotNull(firstTask);
        Record waiver = decide(1, 11, Conclusion.NO_CONFIRMATION, null, first.id(), "客户书面免确认");
        assertEquals(OrderDrawingTask.Status.INVALID, viewOf(11).status());
        Record approved = approveWaiver(1, 11, waiver.id());
        decideDrawing(1, 11, approved.id());
        assertNotNull(openTaskId(11));
        assertNotEquals(firstTask, openTaskId(11));
    }
}
