package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.domain.entity.SysOperLog;
import com.jjx.system.service.LogSaveService;
import com.jjx.system.service.SysConfigService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;

import static com.jjx.sales.confirmation.OrderConfirmation.*;
import com.jjx.sales.confirmation.OrderConfirmation.Record;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderConfirmationDocumentServiceTest {
    private final ObjectMapper json = new ObjectMapper();
    private final OrderConfirmationImageService images = mock(OrderConfirmationImageService.class);
    private final CustomerReceiptQuery receipts = mock(CustomerReceiptQuery.class);
    private final LogSaveService logSave = mock(LogSaveService.class);
    private final JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:h2:mem:document_" + java.util.UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=FALSE;DB_CLOSE_DELAY=-1", "sa", ""));

    private void schema() {
        jdbc.execute("CREATE TABLE sales_order(order_id BIGINT PRIMARY KEY,order_no VARCHAR(50),customer_id BIGINT,"
                + "customer_name VARCHAR(100),contact_person VARCHAR(100),contact_phone VARCHAR(50),"
                + "order_date DATE,delivery_date DATE,delivery_address VARCHAR(200),currency VARCHAR(10),exchange_rate DECIMAL(10,4),"
                + "payment_terms VARCHAR(100),sales_manager_name VARCHAR(100),total_quantity INT,"
                + "total_amount DECIMAL(15,2),tax_amount DECIMAL(15,2),shipping_fee DECIMAL(15,2),"
                + "discount_amount DECIMAL(15,2),final_amount DECIMAL(15,2),remark VARCHAR(200),"
                + "order_status INT,deleted INT)");
        jdbc.execute("CREATE TABLE sales_order_product(id BIGINT PRIMARY KEY,order_id BIGINT,product_id BIGINT,"
                + "product_code VARCHAR(50),product_name VARCHAR(100),specification VARCHAR(200),"
                + "customer_material_no VARCHAR(100),customer_version VARCHAR(100),change_description VARCHAR(1000),"
                + "work_spec_version_id BIGINT,quantity INT,unit VARCHAR(20),unit_price DECIMAL(15,2),"
                + "amount DECIMAL(15,2),line_remark VARCHAR(200))");
        jdbc.execute("CREATE TABLE product_work_spec_version(id BIGINT PRIMARY KEY,version_no VARCHAR(20))");
        jdbc.execute("CREATE TABLE sales_order_confirmation_document(id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                + "order_id BIGINT,version_no INT,snapshot_json LONGTEXT,sha256 VARCHAR(64),"
                + "create_by VARCHAR(64),create_time TIMESTAMP,sent_time TIMESTAMP,sent_by VARCHAR(64),"
                + "UNIQUE(order_id,version_no))");
        jdbc.execute("CREATE TABLE sys_oper_log(id BIGINT AUTO_INCREMENT PRIMARY KEY,module VARCHAR(50),"
                + "biz_type VARCHAR(20),biz_id VARCHAR(64),action VARCHAR(100),username VARCHAR(50),"
                + "real_name VARCHAR(50),create_time TIMESTAMP,detail LONGTEXT)");
        jdbc.update("INSERT INTO sales_order VALUES(1,'SO001',10,'客户A','张三','123',"
                + "DATE '2026-12-12',DATE '2026-12-20','上海','CNY',1,'月结','销售A',1,100,0,0,0,100,'',4,0)");
        jdbc.update("INSERT INTO sales_order_product VALUES(11,1,100,'P001','产品A','10×20','C100','V1','',7,1,'PCS',100,100,'')");
        jdbc.update("INSERT INTO product_work_spec_version VALUES(7,'V1.0')");
        when(images.resolveLine(any())).thenReturn(new OrderConfirmationImageService.SourceView(
                7L, "V1.0", "PUBLISHED", java.util.List.of()));
    }

    private Summary ready() {
        var basis = new Basis(1, 11, 10, 100, 7L, "fingerprint", json.createObjectNode(), "V1", "");
        var image = json.createObjectNode().put("kind", "ORDER_CONFIRMATION").put("attachmentId", 50)
                .put("orderItemId", 11).put("sha256", "a".repeat(64)).put("version", "P1");
        var record = new Record(31, basis, Conclusion.NEW_DRAWING, Stage.IMAGE_READY, null, image,
                "", "reviewer", null, null);
        return new Summary(1, Flow.READY, java.util.List.of(new Line(11, "P001", "产品A",
                new Assessment(basis, Suggestion.FIRST_CONFIRMATION, java.util.List.of(), java.util.List.of()),
                record, Flow.READY)));
    }

    private OrderConfirmationDocumentService service(OrderConfirmationService confirmations, SysConfigService config) {
        return new OrderConfirmationDocumentService(new OrderConfirmationDocumentQuery(jdbc),
                new OrderConfirmationDocumentRepository(jdbc), confirmations, images, receipts, logSave, config, json);
    }

    @SuppressWarnings("unchecked")
    private java.util.List<SysOperLog> auditLogs(int times) {
        ArgumentCaptor<java.util.List<SysOperLog>> captor = ArgumentCaptor.forClass(java.util.List.class);
        verify(logSave, times(times)).saveOperLogsInOrder(captor.capture());
        return captor.getAllValues().stream().flatMap(java.util.List::stream).toList();
    }

    @Test void freezesVersionAndKeepsOldSnapshotAfterSourceChanges() {
        schema();
        var confirmations = mock(OrderConfirmationService.class);
        when(confirmations.requireReady(1)).thenReturn(ready());
        var config = mock(SysConfigService.class);
        when(config.getValue("company_name")).thenReturn("公司甲", "公司乙");
        var service = service(confirmations, config);
        try (var identity = mockStatic(SecurityUtils.class); var permissions = mockStatic(StpUtil.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            Map<String, Object> first = service.generate(1);
            long firstId = ((Number) first.get("id")).longValue();
            jdbc.update("UPDATE sales_order SET final_amount=200 WHERE order_id=1");
            Map<String, Object> second = service.generate(1);
            assertEquals(1, first.get("versionNo"));
            assertEquals(2, second.get("versionNo"));
            var frozen = (com.fasterxml.jackson.databind.JsonNode) service.detail(1, firstId).get("snapshot");
            assertEquals("公司甲", frozen.path("company").path("name").asText());
            assertEquals(100, frozen.path("order").path("finalAmount").asInt());
            assertEquals(50, frozen.path("items").get(0).path("image").path("attachmentId").asInt());
            assertEquals("V1.0", frozen.path("items").get(0).path("specVersionNo").asText());
            assertEquals(2, service.versions(1).size());
            assertNotEquals(first.get("sha256"), second.get("sha256"));
            jdbc.update("UPDATE sales_order_confirmation_document SET snapshot_json='{}' WHERE id=?", firstId);
            assertThrows(BusinessException.class, () -> service.detail(1, firstId));
        }
    }

    @Test void sendFreezesDraftConfirmationImageSnapshot() {
        schema();
        var confirmations = mock(OrderConfirmationService.class);
        when(confirmations.requireReady(1)).thenReturn(ready());
        when(images.resolveLine(any())).thenReturn(new OrderConfirmationImageService.SourceView(
                20L, "V2.0", "DRAFT", java.util.List.of(new OrderConfirmationImageService.FileView(
                501L, "confirm.png", "ENG_CFM", "d".repeat(64), "V2"))));
        var service = service(confirmations, mock(SysConfigService.class));
        try (var identity = mockStatic(SecurityUtils.class); var permissions = mockStatic(StpUtil.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            Map<String, Object> sent = service.send(1);
            long id = ((Number) sent.get("id")).longValue();
            var frozen = (com.fasterxml.jackson.databind.JsonNode) service.detail(1, id).get("snapshot");
            var item = frozen.path("items").get(0);
            assertEquals(20L, item.path("confirmationSourceVersionId").asLong());
            assertEquals("V2.0", item.path("confirmationSourceVersionNo").asText());
            assertEquals("DRAFT", item.path("confirmationSourceStatus").asText());
            assertEquals(1, item.path("confirmationImages").size());
            assertEquals(501L, item.path("confirmationImages").get(0).path("attachmentId").asLong());
            assertEquals("d".repeat(64), item.path("confirmationImages").get(0).path("sha256").asText());
            assertEquals("V2", item.path("confirmationImages").get(0).path("version").asText());
        }
    }

    @Test void readinessFailureCannotCreateVersion() {
        schema();
        var confirmations = mock(OrderConfirmationService.class);
        when(confirmations.requireReady(1)).thenThrow(new BusinessException("尚未齐套"));
        var service = service(confirmations, mock(SysConfigService.class));
        try (var permissions = mockStatic(StpUtil.class)) {
            assertThrows(BusinessException.class, () -> service.generate(1));
            assertThrows(BusinessException.class, () -> service.send(1));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sales_order_confirmation_document", Integer.class));
        }
        verify(logSave, never()).saveOperLogsInOrder(anyList());
    }

    @Test void sendGeneratesVersionAndPersistsSenderAndTime() {
        schema();
        var confirmations = mock(OrderConfirmationService.class);
        when(confirmations.requireReady(1)).thenReturn(ready());
        var service = service(confirmations, mock(SysConfigService.class));
        try (var identity = mockStatic(SecurityUtils.class); var permissions = mockStatic(StpUtil.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            Map<String, Object> sent = service.send(1);
            assertEquals(1, sent.get("versionNo"));
            assertEquals("tester", sent.get("sentBy"));
            assertNotNull(sent.get("sentTime"));
            assertEquals(OrderConfirmationDocumentService.AUDIT_ACTION_SEND, sent.get("sendAction"));
            assertEquals(false, sent.get("resend"));
            assertEquals(true, sent.get("versionCreated"));
            assertEquals("tester", jdbc.queryForObject(
                    "SELECT sent_by FROM sales_order_confirmation_document WHERE id=?",
                    String.class, ((Number) sent.get("id")).longValue()));
            assertNotNull(jdbc.queryForObject(
                    "SELECT sent_time FROM sales_order_confirmation_document WHERE id=?",
                    java.sql.Timestamp.class, ((Number) sent.get("id")).longValue()));
            assertEquals("tester", service.versions(1).getFirst().get("sentBy"));
            permissions.verify(() -> StpUtil.checkPermission("sales:order:edit"));
            var logs = auditLogs(1);
            assertEquals(1, logs.size());
            assertEquals(OrderConfirmationDocumentService.AUDIT_ACTION_SEND, logs.getFirst().getAction());
            assertEquals("tester", logs.getFirst().getUsername());
            assertNotNull(logs.getFirst().getCreateTime());
            assertTrue(logs.getFirst().getDetail().contains("\"versionNo\":1"));
        }
    }

    @Test void repeatedSendWithUnchangedContentIsIdempotentButAuditsEveryResend() {
        schema();
        var confirmations = mock(OrderConfirmationService.class);
        when(confirmations.requireReady(1)).thenReturn(ready());
        var service = service(confirmations, mock(SysConfigService.class));
        try (var identity = mockStatic(SecurityUtils.class); var permissions = mockStatic(StpUtil.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester", "tester", "reviewer", "reviewer");
            Map<String, Object> first = service.send(1);
            long documentId = ((Number) first.get("id")).longValue();
            Timestamp originalSentTime = jdbc.queryForObject(
                    "SELECT sent_time FROM sales_order_confirmation_document WHERE id=?", Timestamp.class, documentId);
            Map<String, Object> second = service.send(1);
            assertEquals(first.get("id"), second.get("id"));
            assertEquals(1, second.get("versionNo"));
            assertEquals(OrderConfirmationDocumentService.AUDIT_ACTION_RESEND, second.get("sendAction"));
            assertEquals(true, second.get("resend"));
            assertEquals(false, second.get("versionCreated"));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sales_order_confirmation_document", Integer.class));
            assertEquals(originalSentTime, jdbc.queryForObject(
                    "SELECT sent_time FROM sales_order_confirmation_document WHERE id=?", Timestamp.class, documentId));
            assertEquals("tester", jdbc.queryForObject(
                    "SELECT sent_by FROM sales_order_confirmation_document WHERE id=?", String.class, documentId));
            var logs = auditLogs(2);
            assertEquals(2, logs.size());
            assertEquals(OrderConfirmationDocumentService.AUDIT_ACTION_SEND, logs.get(0).getAction());
            assertEquals(OrderConfirmationDocumentService.AUDIT_ACTION_RESEND, logs.get(1).getAction());
            assertEquals("tester", logs.get(0).getUsername());
            assertEquals("reviewer", logs.get(1).getUsername());
            assertNotNull(logs.get(1).getCreateTime());
            assertTrue(logs.get(1).getDetail().contains("\"versionNo\":1"));
            assertTrue(logs.get(1).getDetail().contains("\"resend\":true"));
        }
    }

    @Test void resendAfterChangeCreatesNewLatestSentVersion() {
        schema();
        var confirmations = mock(OrderConfirmationService.class);
        when(confirmations.requireReady(1)).thenReturn(ready());
        var service = service(confirmations, mock(SysConfigService.class));
        try (var identity = mockStatic(SecurityUtils.class); var permissions = mockStatic(StpUtil.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            Map<String, Object> first = service.send(1);
            jdbc.update("UPDATE sales_order SET final_amount=200 WHERE order_id=1");
            Map<String, Object> second = service.send(1);
            assertEquals(2, second.get("versionNo"));
            assertEquals(OrderConfirmationDocumentService.AUDIT_ACTION_SEND_NEW_VERSION, second.get("sendAction"));
            assertEquals(true, second.get("resend"));
            assertEquals(true, second.get("versionCreated"));
            assertNotEquals(first.get("id"), second.get("id"));
            // 旧版本仍保留发送记录（历史可读），但最新已发送版本是 V2。
            assertNotNull(first.get("sentTime"));
            var query = new OrderConfirmationDocumentQuery(jdbc);
            Map<String, Object> latest = query.latestSent(1);
            assertEquals(second.get("id"), ((Number) latest.get("id")).longValue());
            assertEquals(2, latest.get("versionNo"));
            assertEquals(2, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sales_order_confirmation_document WHERE sent_time IS NOT NULL", Integer.class));
            var logs = auditLogs(2);
            assertEquals(OrderConfirmationDocumentService.AUDIT_ACTION_SEND_NEW_VERSION, logs.get(1).getAction());
            assertTrue(logs.get(1).getDetail().contains("\"versionNo\":2"));
            assertTrue(logs.get(1).getDetail().contains("\"versionCreated\":true"));
        }
    }

    @Test void sendRejectsConfirmedProductionShippedCompletedAndSignedOrders() {
        schema();
        var confirmations = mock(OrderConfirmationService.class);
        var service = service(confirmations, mock(SysConfigService.class));
        try (var permissions = mockStatic(StpUtil.class)) {
            for (int status : new int[]{6, 7, 8, 9}) {
                jdbc.update("UPDATE sales_order SET order_status=? WHERE order_id=1", status);
                BusinessException error = assertThrows(BusinessException.class, () -> service.send(1));
                assertTrue(error.getMessage().contains("禁止重新发送确认书"), status + ":" + error.getMessage());
            }
            jdbc.update("UPDATE sales_order SET order_status=4 WHERE order_id=1");
            when(receipts.existsForOrder(1)).thenReturn(true);
            BusinessException signed = assertThrows(BusinessException.class, () -> service.send(1));
            assertTrue(signed.getMessage().contains("回签记录"));
            verify(confirmations, never()).requireReady(anyLong());
        }
        verify(logSave, never()).saveOperLogsInOrder(anyList());
    }

    @Test void sendStatusDistinguishesUnsentSentChangedSignedConfirmedAndLocked() {
        schema();
        var confirmations = mock(OrderConfirmationService.class);
        when(confirmations.requireReady(1)).thenReturn(ready());
        when(confirmations.summary(1)).thenReturn(ready());
        var service = service(confirmations, mock(SysConfigService.class));
        try (var identity = mockStatic(SecurityUtils.class); var permissions = mockStatic(StpUtil.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");

            Map<String, Object> unsent = service.sendStatus(1);
            assertEquals(OrderConfirmationDocumentService.DocumentState.UNSENT.name(), unsent.get("state"));
            assertEquals(true, unsent.get("sendable"));
            assertEquals(false, unsent.get("signed"));
            assertEquals(false, unsent.get("contentChanged"));
            assertNull(unsent.get("latestSent"));
            assertEquals(0, ((List<?>) unsent.get("sendRecords")).size());

            service.send(1);
            jdbc.update("INSERT INTO sys_oper_log(module,biz_type,biz_id,action,username,real_name,create_time,detail)"
                            + " VALUES(?,?,?,?,?,?,CURRENT_TIMESTAMP,?)",
                    OrderConfirmationDocumentService.AUDIT_MODULE, OrderConfirmationDocumentService.AUDIT_BIZ_TYPE, "1",
                    OrderConfirmationDocumentService.AUDIT_ACTION_SEND, "tester", "测试员",
                    "{\"changes\":[\"发送确认书 V1\"],\"versionNo\":1,\"documentId\":1,\"resend\":false,\"versionCreated\":true}");
            Map<String, Object> sent = service.sendStatus(1);
            assertEquals(OrderConfirmationDocumentService.DocumentState.SENT.name(), sent.get("state"));
            assertEquals(true, sent.get("sendable"));
            assertEquals(false, sent.get("contentChanged"));
            Map<String, Object> latest = (Map<String, Object>) sent.get("latestSent");
            assertEquals(1, latest.get("versionNo"));
            List<Map<String, Object>> records = (List<Map<String, Object>>) sent.get("sendRecords");
            assertEquals(1, records.size());
            assertEquals(1, records.getFirst().get("versionNo"));
            assertEquals("测试员", records.getFirst().get("operatorName"));
            assertNotNull(records.getFirst().get("sentTime"));

            jdbc.update("UPDATE sales_order SET final_amount=200 WHERE order_id=1");
            Map<String, Object> changed = service.sendStatus(1);
            assertEquals(OrderConfirmationDocumentService.DocumentState.CHANGED.name(), changed.get("state"));
            assertEquals(true, changed.get("contentChanged"));
            assertEquals(true, changed.get("sendable"));

            when(receipts.existsForOrder(1)).thenReturn(true);
            Map<String, Object> signed = service.sendStatus(1);
            assertEquals(OrderConfirmationDocumentService.DocumentState.SIGNED.name(), signed.get("state"));
            assertEquals(false, signed.get("sendable"));
            assertEquals(true, signed.get("signed"));

            when(receipts.existsForOrder(1)).thenReturn(false);
            jdbc.update("UPDATE sales_order SET order_status=7 WHERE order_id=1");
            Map<String, Object> locked = service.sendStatus(1);
            assertEquals(OrderConfirmationDocumentService.DocumentState.LOCKED.name(), locked.get("state"));
            assertEquals(false, locked.get("sendable"));

            jdbc.update("UPDATE sales_order SET order_status=6 WHERE order_id=1");
            Map<String, Object> confirmed = service.sendStatus(1);
            assertEquals(OrderConfirmationDocumentService.DocumentState.CONFIRMED.name(), confirmed.get("state"));
            assertEquals(false, confirmed.get("sendable"));
            permissions.verify(() -> StpUtil.checkPermission("sales:order:view"), atLeastOnce());
        }
    }

    @Test void sendRequiresApprovedOrderAndPermission() {
        schema();
        var confirmations = mock(OrderConfirmationService.class);
        var service = service(confirmations, mock(SysConfigService.class));
        jdbc.update("UPDATE sales_order SET order_status=1 WHERE order_id=1");
        try (var permissions = mockStatic(StpUtil.class)) {
            BusinessException error = assertThrows(BusinessException.class, () -> service.send(1));
            assertTrue(error.getMessage().contains("审核通过"));
            verify(confirmations, never()).requireReady(anyLong());
        }
        jdbc.update("UPDATE sales_order SET order_status=4 WHERE order_id=1");
        when(confirmations.requireReady(1)).thenReturn(ready());
        try (var identity = mockStatic(SecurityUtils.class); var permissions = mockStatic(StpUtil.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            service.send(1);
            permissions.verify(() -> StpUtil.checkPermission("sales:order:edit"));
        }
    }
}