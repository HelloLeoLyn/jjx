package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.utils.Sha256Utils;
import com.jjx.system.service.LogSaveService;
import com.jjx.system.service.SysConfigService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

import static com.jjx.sales.confirmation.OrderConfirmation.*;
import com.jjx.sales.confirmation.OrderConfirmation.Record;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 真实 MySQL 连接内临时表验证确认书快照写入→读取哈希一致与历史快照可读；不写正式业务表。 */
@EnabledIfEnvironmentVariable(named = "JJX_CONFIRMATION_DOCUMENT_MYSQL", matches = "1")
class OrderConfirmationDocumentMysqlTest {
    private final ObjectMapper json = new ObjectMapper();
    private final OrderConfirmationImageService images = mock(OrderConfirmationImageService.class);
    private final CustomerReceiptQuery receipts = mock(CustomerReceiptQuery.class);
    private final LogSaveService logSave = mock(LogSaveService.class);
    private SingleConnectionDataSource source;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setup() throws Exception {
        source = new SingleConnectionDataSource(DriverManager.getConnection(
                "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456")), true);
        jdbc = new JdbcTemplate(source);
        when(images.resolveLine(any())).thenReturn(new OrderConfirmationImageService.SourceView(
                7L, "V1.0", "PUBLISHED", List.of()));
    }

    @AfterEach
    void close() {
        if (source != null) source.destroy();
    }

    private void baseSchema() {
        jdbc.execute("CREATE TEMPORARY TABLE sales_order(order_id BIGINT PRIMARY KEY,order_no VARCHAR(50),customer_id BIGINT,"
                + "customer_name VARCHAR(100),contact_person VARCHAR(100),contact_phone VARCHAR(50),"
                + "order_date DATE,delivery_date DATE,delivery_address VARCHAR(200),currency VARCHAR(10),exchange_rate DECIMAL(10,4),"
                + "payment_terms VARCHAR(100),sales_manager_name VARCHAR(100),total_quantity INT,"
                + "total_amount DECIMAL(15,2),tax_amount DECIMAL(15,2),shipping_fee DECIMAL(15,2),"
                + "discount_amount DECIMAL(15,2),final_amount DECIMAL(15,2),remark VARCHAR(200),"
                + "order_status INT,deleted INT)");
        jdbc.execute("CREATE TEMPORARY TABLE sales_order_product(id BIGINT PRIMARY KEY,order_id BIGINT,product_id BIGINT,"
                + "product_code VARCHAR(50),product_name VARCHAR(100),specification VARCHAR(200),"
                + "customer_material_no VARCHAR(100),customer_version VARCHAR(100),change_description VARCHAR(1000),"
                + "work_spec_version_id BIGINT,quantity INT,unit VARCHAR(20),unit_price DECIMAL(15,2),"
                + "amount DECIMAL(15,2),line_remark VARCHAR(200))");
        jdbc.execute("CREATE TEMPORARY TABLE product_work_spec_version(id BIGINT PRIMARY KEY,version_no VARCHAR(20))");
        jdbc.update("INSERT INTO sales_order VALUES(1,'SO001',10,'客户A','张三','123',"
                + "'2026-12-12','2026-12-20','上海','CNY',1,'月结','销售A',1,100,0,0,0,100,'',4,0)");
        jdbc.update("INSERT INTO sales_order_product VALUES(11,1,100,'P001','产品A','10×20','C100','V1','',7,1,'PCS',100,100,'')");
        jdbc.update("INSERT INTO product_work_spec_version VALUES(7,'V1.0')");
    }

    private void documentTable(String snapshotType) {
        jdbc.execute("CREATE TEMPORARY TABLE sales_order_confirmation_document(id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                + "order_id BIGINT,version_no INT,snapshot_json " + snapshotType + " NOT NULL,sha256 VARCHAR(64),"
                + "create_by VARCHAR(64),create_time TIMESTAMP,sent_time TIMESTAMP,sent_by VARCHAR(64),"
                + "UNIQUE(order_id,version_no))");
    }

    private Summary ready() {
        var basis = new Basis(1, 11, 10, 100, 7L, "fingerprint", json.createObjectNode(), "V1", "");
        var image = json.createObjectNode().put("kind", "ORDER_CONFIRMATION").put("attachmentId", 50)
                .put("orderItemId", 11).put("sha256", "a".repeat(64)).put("version", "P1");
        var record = new Record(31, basis, Conclusion.NEW_DRAWING, Stage.IMAGE_READY, null, image,
                "", "reviewer", null, null);
        return new Summary(1, Flow.READY, List.of(new Line(11, "P001", "产品A",
                new Assessment(basis, Suggestion.FIRST_CONFIRMATION, List.of(), List.of()),
                record, Flow.READY)));
    }

    private OrderConfirmationDocumentService service(OrderConfirmationService confirmations, SysConfigService config) {
        return new OrderConfirmationDocumentService(new OrderConfirmationDocumentQuery(jdbc),
                new OrderConfirmationDocumentRepository(jdbc), confirmations, images, receipts, logSave, config, json);
    }

    @Test
    void sendStoresRawSnapshotAndReadBackHashMatches() {
        baseSchema();
        documentTable("LONGTEXT");
        var confirmations = mock(OrderConfirmationService.class);
        when(confirmations.requireReady(1)).thenReturn(ready());
        var service = service(confirmations, mock(SysConfigService.class));
        try (var identity = mockStatic(SecurityUtils.class); var permissions = mockStatic(StpUtil.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            Map<String, Object> sent = service.send(1);
            long id = ((Number) sent.get("id")).longValue();
            String raw = jdbc.queryForObject(
                    "SELECT snapshot_json FROM sales_order_confirmation_document WHERE id=?", String.class, id);
            String storedHash = jdbc.queryForObject(
                    "SELECT sha256 FROM sales_order_confirmation_document WHERE id=?", String.class, id);
            // 原样保存：若仍是 JSON 列，MySQL 会重排键/去空白，原文不会再以 schema 开头。
            assertTrue(raw.startsWith("{\"schema\":1,\"order\":"), raw.substring(0, Math.min(raw.length(), 80)));
            assertEquals(Sha256Utils.ofText(raw), storedHash);
            assertEquals(storedHash, sent.get("sha256"));
            assertEquals("tester", sent.get("sentBy"));
            assertNotNull(sent.get("sentTime"));

            // 重复发送：内容未变时幂等返回同一版本，不新增行。
            Map<String, Object> repeated = service.send(1);
            assertEquals(id, ((Number) repeated.get("id")).longValue());
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sales_order_confirmation_document", Integer.class));

            // 内容变化后发送新版本，旧版本仍可按各自哈希读取。
            jdbc.update("UPDATE sales_order SET final_amount=200 WHERE order_id=1");
            Map<String, Object> second = service.send(1);
            assertEquals(2, second.get("versionNo"));
            var old = service.detail(1, id);
            var oldSnapshot = (JsonNode) old.get("snapshot");
            assertEquals(100, oldSnapshot.path("order").path("finalAmount").asInt());
            String oldRaw = jdbc.queryForObject(
                    "SELECT snapshot_json FROM sales_order_confirmation_document WHERE id=?", String.class, id);
            String oldHash = jdbc.queryForObject(
                    "SELECT sha256 FROM sales_order_confirmation_document WHERE id=?", String.class, id);
            assertEquals(Sha256Utils.ofText(oldRaw), oldHash);
        }
    }

    @Test
    void legacyJsonSnapshotIsReadableAfterHashRecalculation() {
        documentTable("JSON");
        String raw = "{\"schema\":1,\"order\":{\"orderNo\":\"SO001\"},\"company\":{},\"items\":[]}";
        jdbc.update("INSERT INTO sales_order_confirmation_document(order_id,version_no,snapshot_json,sha256,create_by)"
                + " VALUES(1,1,?,?,'legacy')", raw, Sha256Utils.ofText(raw));
        long id = jdbc.queryForObject(
                "SELECT id FROM sales_order_confirmation_document WHERE order_id=1 AND version_no=1", Long.class);
        var service = service(mock(OrderConfirmationService.class), mock(SysConfigService.class));
        try (var permissions = mockStatic(StpUtil.class)) {
            // 复现根因：JSON 列规范化后的文本与保存的原始哈希不一致，迁移前不可读。
            assertThrows(BusinessException.class, () -> service.detail(1, id));

            // 与迁移 531 同口径：改 LONGTEXT 后按列中规范化文本重算 sha256。
            jdbc.execute("ALTER TABLE sales_order_confirmation_document MODIFY COLUMN snapshot_json LONGTEXT"
                    + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL");
            jdbc.update("UPDATE sales_order_confirmation_document SET sha256=SHA2(snapshot_json,256) WHERE id=?", id);

            Map<String, Object> detail = service.detail(1, id);
            String stored = jdbc.queryForObject(
                    "SELECT snapshot_json FROM sales_order_confirmation_document WHERE id=?", String.class, id);
            assertEquals(Sha256Utils.ofText(stored), detail.get("sha256"));
            assertEquals("SO001", ((JsonNode) detail.get("snapshot")).path("order").path("orderNo").asText());
        }
    }

    @Test
    void legacyNormalizedSentSnapshotRemainsIdempotentAfterMigration() {
        baseSchema();
        documentTable("LONGTEXT");
        var confirmations = mock(OrderConfirmationService.class);
        when(confirmations.requireReady(1)).thenReturn(ready());
        var service = service(confirmations, mock(SysConfigService.class));
        try (var identity = mockStatic(SecurityUtils.class); var permissions = mockStatic(StpUtil.class)) {
            identity.when(SecurityUtils::getUsername).thenReturn("tester");
            Map<String, Object> first = service.send(1);
            long originalId = ((Number) first.get("id")).longValue();
            String raw = jdbc.queryForObject(
                    "SELECT snapshot_json FROM sales_order_confirmation_document WHERE id=?", String.class, originalId);

            // 模拟迁移前已发送的历史行：JSON 列 + 原始字符串哈希。
            jdbc.execute("DROP TEMPORARY TABLE sales_order_confirmation_document");
            documentTable("JSON");
            jdbc.update("INSERT INTO sales_order_confirmation_document"
                    + "(order_id,version_no,snapshot_json,sha256,create_by,create_time,sent_time,sent_by)"
                    + " VALUES(1,1,?,?,'legacy',CURRENT_TIMESTAMP(3),CURRENT_TIMESTAMP(3),'legacy')",
                    raw, Sha256Utils.ofText(raw));
            long legacyId = jdbc.queryForObject(
                    "SELECT id FROM sales_order_confirmation_document WHERE order_id=1 AND version_no=1", Long.class);
            jdbc.execute("ALTER TABLE sales_order_confirmation_document MODIFY COLUMN snapshot_json LONGTEXT"
                    + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL");
            jdbc.update("UPDATE sales_order_confirmation_document SET sha256=SHA2(snapshot_json,256)");

            // 迁移后文本已规范化，仍应按 JSON 语义识别为同一内容并幂等返回旧版本。
            Map<String, Object> resent = service.send(1);
            assertEquals(legacyId, ((Number) resent.get("id")).longValue());
            assertEquals(1, jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sales_order_confirmation_document", Integer.class));
        }
    }
}
