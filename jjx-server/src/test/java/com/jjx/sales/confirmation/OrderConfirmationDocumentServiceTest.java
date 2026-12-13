package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.service.SysConfigService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.Map;

import static com.jjx.sales.confirmation.OrderConfirmation.*;
import com.jjx.sales.confirmation.OrderConfirmation.Record;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderConfirmationDocumentServiceTest {
    private final ObjectMapper json = new ObjectMapper();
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
                + "create_by VARCHAR(64),create_time TIMESTAMP,UNIQUE(order_id,version_no))");
        jdbc.update("INSERT INTO sales_order VALUES(1,'SO001',10,'客户A','张三','123',"
                + "DATE '2026-12-12',DATE '2026-12-20','上海','CNY',1,'月结','销售A',1,100,0,0,0,100,'',4,0)");
        jdbc.update("INSERT INTO sales_order_product VALUES(11,1,100,'P001','产品A','10×20','C100','V1','',7,1,'PCS',100,100,'')");
        jdbc.update("INSERT INTO product_work_spec_version VALUES(7,'V1.0')");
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

    @Test void freezesVersionAndKeepsOldSnapshotAfterSourceChanges() {
        schema();
        var confirmations = mock(OrderConfirmationService.class);
        when(confirmations.requireReady(1)).thenReturn(ready());
        var config = mock(SysConfigService.class);
        when(config.getValue("company_name")).thenReturn("公司甲", "公司乙");
        var service = new OrderConfirmationDocumentService(new OrderConfirmationDocumentQuery(jdbc),
                new OrderConfirmationDocumentRepository(jdbc), confirmations, config, json);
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

    @Test void readinessFailureCannotCreateVersion() {
        schema();
        var confirmations = mock(OrderConfirmationService.class);
        when(confirmations.requireReady(1)).thenThrow(new BusinessException("尚未齐套"));
        var service = new OrderConfirmationDocumentService(new OrderConfirmationDocumentQuery(jdbc),
                new OrderConfirmationDocumentRepository(jdbc), confirmations, mock(SysConfigService.class), json);
        try (var permissions = mockStatic(StpUtil.class)) {
            assertThrows(BusinessException.class, () -> service.generate(1));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sales_order_confirmation_document", Integer.class));
        }
    }
}
