package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

/**
 * dev-20261216-018：油墨标准配方真实 MySQL 连接内临时表验证。
 * 只在当前连接建临时表，不修改正式业务表、库存、账本或调配数据；连接关闭自动销毁。
 */
@EnabledIfEnvironmentVariable(named = "JJX_INK_MYSQL_TEST", matches = "1")
class InkFormulaMysqlTest {
    SingleConnectionDataSource source;
    JdbcTemplate jdbc;
    InkFormulaService service;
    InkFormulaQuery query;
    InkBatchQuery batchQuery;
    org.mockito.MockedStatic<SecurityUtils> security;

    @BeforeEach
    void setup() throws Exception {
        source = new SingleConnectionDataSource(DriverManager.getConnection(
                "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456")), true);
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TEMPORARY TABLE inventory_material(material_id BIGINT PRIMARY KEY,material_code VARCHAR(64),"
                + "material_name VARCHAR(200),unit VARCHAR(16),material_meta VARCHAR(16),status INT) COLLATE utf8mb4_unicode_ci");
        jdbc.update("INSERT INTO inventory_material VALUES"
                + "(1,'INK-YELLOW','黄基墨','G','INK',1),"
                + "(2,'INK-WHITE','白基墨','G','INK',1),"
                + "(3,'RAW-OTHER','非油墨原料','G','RAW',1),"
                + "(4,'INK-DISABLED','停用油墨','G','INK',0)");
        jdbc.execute("CREATE TEMPORARY TABLE ink_formula(formula_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                + "color_no VARCHAR(100),name VARCHAR(200),status TINYINT,remark VARCHAR(500),"
                + "create_by VARCHAR(64),update_by VARCHAR(64),create_time DATETIME(3),update_time DATETIME(3),"
                + "KEY idx_ink_formula_color_status(color_no,status,update_time)) COLLATE utf8mb4_unicode_ci");
        jdbc.execute("CREATE TEMPORARY TABLE ink_formula_line(line_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                + "formula_id BIGINT,material_id BIGINT,material_name VARCHAR(200),grams DECIMAL(15,3),sort_order INT,"
                + "UNIQUE KEY uk_ink_formula_line_material(formula_id,material_id)) COLLATE utf8mb4_unicode_ci");
        jdbc.execute("CREATE TEMPORARY TABLE ink_batch(batch_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                + "batch_no VARCHAR(32),color_no VARCHAR(100),tank_no VARCHAR(64),slot_no INT,status VARCHAR(24)) "
                + "COLLATE utf8mb4_unicode_ci");
        jdbc.execute("CREATE TEMPORARY TABLE ink_batch_material(id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                + "batch_id BIGINT,line_no INT,material_id BIGINT,material_name VARCHAR(200),weight_grams DECIMAL(15,3)) "
                + "COLLATE utf8mb4_unicode_ci");
        query = new InkFormulaQuery(jdbc);
        batchQuery = new InkBatchQuery(jdbc, new ObjectMapper());
        service = new InkFormulaService(new InkFormulaRepository(jdbc), query, batchQuery);
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("formula-test");
    }

    @AfterEach
    void close() {
        if (security != null) security.close();
        if (source != null) source.destroy();
    }

    private static InkFormulaCommands.Line line(long materialId, String grams) {
        return new InkFormulaCommands.Line(materialId, new BigDecimal(grams));
    }

    private static InkFormulaCommands.Save save(String colorNo, String name, List<InkFormulaCommands.Line> lines) {
        return new InkFormulaCommands.Save(colorNo, name, null, "试调备注", lines);
    }

    private static long id(Map<String, Object> value) {
        return ((Number) value.get("formulaId")).longValue();
    }

    private static int intValue(Object value) {
        return ((Number) value).intValue();
    }

    private static BigDecimal decimal(Object value) {
        return (BigDecimal) value;
    }

    @Test
    void createUpdateDisableEnableAndDeleteDoNotTouchInventoryOrBatches() {
        var created = service.create(save("ral 2005", "标准配方", List.of(line(1, "60"), line(2, "40"))));
        long formulaId = id(created);
        assertEquals("RAL 2005", created.get("colorNo"));
        assertEquals("标准配方", created.get("name"));
        assertEquals(1, intValue(created.get("status")));
        assertEquals(2, intValue(created.get("lineCount")));
        assertEquals(0, decimal(created.get("totalGrams")).compareTo(new BigDecimal("100")));
        @SuppressWarnings("unchecked")
        var createdLines = (List<Map<String, Object>>) created.get("lines");
        assertEquals("黄基墨", createdLines.get(0).get("materialName"));
        assertEquals("白基墨", createdLines.get(1).get("materialName"));
        assertEquals(1, intValue(createdLines.get(0).get("sortOrder")));

        var listed = query.list("标准", null, null, 1, 20);
        assertEquals(1L, ((Number) listed.get("total")).longValue());
        @SuppressWarnings("unchecked")
        var records = (List<Map<String, Object>>) listed.get("records");
        assertEquals(2L, ((Number) records.get(0).get("lineCount")).longValue());

        var updated = service.update(formulaId, save("ral 2005", "标准配方V2", List.of(line(2, "50"))));
        assertEquals("标准配方V2", updated.get("name"));
        assertEquals(1, intValue(updated.get("lineCount")));
        assertEquals(0, decimal(updated.get("totalGrams")).compareTo(new BigDecimal("50")));

        var disabled = service.status(formulaId, new InkFormulaCommands.Status(false));
        assertEquals(0, intValue(disabled.get("status")));
        var noEnabled = query.enabled("ral 2005");
        assertNull(noEnabled.get("formula"));
        assertEquals(0, intValue(noEnabled.get("enabledCount")));
        assertEquals(1, intValue(noEnabled.get("disabledCount")));
        assertTrue(String.valueOf(noEnabled.get("message")).contains("停用"));

        service.status(formulaId, new InkFormulaCommands.Status(true));
        var enabled = query.enabled("RAL 2005");
        assertEquals(1, intValue(enabled.get("enabledCount")));
        assertNotNull(enabled.get("formula"));

        service.delete(formulaId);
        assertThrows(BusinessException.class, () -> query.detail(formulaId));
        // 配方保存/更新/启停/删除全程不写库存与调配表。
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch_material", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ink_formula_line", Integer.class));
    }

    @Test
    void multipleEnabledVersionsChooseLatestAndExplain() {
        service.create(save("RAL 2005", "旧版", List.of(line(1, "60"))));
        service.create(save("RAL 2005", "新版", List.of(line(2, "40"))));
        var result = query.enabled("ral 2005");
        assertEquals(2, intValue(result.get("enabledCount")));
        assertEquals(0, intValue(result.get("disabledCount")));
        assertEquals("LATEST", result.get("selection"));
        assertTrue(String.valueOf(result.get("message")).contains("2 条启用配方"));
        @SuppressWarnings("unchecked")
        var formula = (Map<String, Object>) result.get("formula");
        assertEquals("新版", formula.get("name"));
    }

    @Test
    void nonInkDisabledDuplicateAndInvalidGramsAreRejected() {
        assertThrows(BusinessException.class, () -> service.create(save("RAL 2005", "x", List.of(line(3, "1")))));
        var disabled = assertThrows(BusinessException.class,
                () -> service.create(save("RAL 2005", "x", List.of(line(4, "1")))));
        assertTrue(disabled.getMessage().contains("已停用"));
        assertThrows(BusinessException.class, () -> service.create(save("RAL 2005", "x", List.of(line(1, "0")))));
        assertThrows(BusinessException.class, () -> service.create(save("RAL 2005", "x", List.of(line(1, "1.2345")))));
        assertThrows(BusinessException.class,
                () -> service.create(save("RAL 2005", "x", List.of(line(1, "1"), line(1, "2")))));
        assertThrows(BusinessException.class, () -> service.create(save("   ", "x", List.of(line(1, "1")))));
        assertThrows(BusinessException.class, () -> service.create(save("RAL 2005", "x", List.of())));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ink_formula", Integer.class));

        var valid = service.create(save("RAL 2005", "有效配方", List.of(line(1, "60"))));
        long formulaId = id(valid);
        assertThrows(BusinessException.class,
                () -> service.update(formulaId, new InkFormulaCommands.Save("RAL 2005", "改成非油墨", null, "",
                        List.of(line(3, "1")))));
        var unchanged = query.detail(formulaId);
        assertEquals("有效配方", unchanged.get("name"));
        assertEquals(1, intValue(unchanged.get("lineCount")));
        assertEquals("黄基墨", jdbc.queryForObject(
                "SELECT material_name FROM ink_formula_line WHERE formula_id=?", String.class, formulaId));
    }

    @Test
    void previousFormulaReturnsLatestNonCancelledBatchWithMaterials() {
        jdbc.update("INSERT INTO ink_batch(batch_id,batch_no,color_no,tank_no,slot_no,status) VALUES"
                + "(1,'INK-1','RAL 2005','T1',NULL,'AVAILABLE'),"
                + "(2,'INK-2','RAL 2005','T2',2,'VOID'),"
                + "(3,'INK-3','RAL 2005','T3',NULL,'CANCELLED'),"
                + "(4,'INK-4','RAL 2005','T4',NULL,'AVAILABLE'),"
                + "(5,'INK-5','OTHER','T5',NULL,'AVAILABLE')");
        jdbc.update("INSERT INTO ink_batch_material(batch_id,line_no,material_id,material_name,weight_grams) VALUES"
                + "(1,1,1,'黄基墨',10),(1,2,2,'白基墨',20),"
                + "(2,1,1,'黄基墨',5),"
                + "(3,1,1,'黄基墨',7),"
                + "(5,1,1,'黄基墨',9)");
        // 4 号最新但无原料明细被跳过；3 号已撤销被跳过，取 2 号。
        var previous = batchQuery.previousFormula("ral 2005");
        assertEquals(2L, ((Number) previous.get("batchId")).longValue());
        assertEquals("INK-2", previous.get("batchNo"));
        assertEquals("VOID", previous.get("status"));
        assertEquals(0, decimal(previous.get("totalGrams")).compareTo(new BigDecimal("5")));

        jdbc.update("INSERT INTO ink_batch(batch_id,batch_no,color_no,tank_no,slot_no,status) VALUES"
                + "(6,'INK-6','RAL 2005','T6',NULL,'CANCELLED')");
        jdbc.update("INSERT INTO ink_batch_material(batch_id,line_no,material_id,material_name,weight_grams) VALUES"
                + "(6,1,1,'黄基墨',99)");
        assertEquals(2L, ((Number) batchQuery.previousFormula("RAL 2005").get("batchId")).longValue());

        jdbc.update("INSERT INTO ink_batch(batch_id,batch_no,color_no,tank_no,slot_no,status) VALUES"
                + "(7,'INK-7','RAL 2005','T7',NULL,'AVAILABLE')");
        jdbc.update("INSERT INTO ink_batch_material(batch_id,line_no,material_id,material_name,weight_grams) VALUES"
                + "(7,1,1,'黄基墨',8),(7,2,2,'白基墨',4)");
        var latest = batchQuery.previousFormula("RAL 2005");
        assertEquals(7L, ((Number) latest.get("batchId")).longValue());
        assertEquals(0, decimal(latest.get("totalGrams")).compareTo(new BigDecimal("12")));
        @SuppressWarnings("unchecked")
        var materials = (List<Map<String, Object>>) latest.get("materials");
        assertEquals(2, materials.size());
        assertEquals("黄基墨", materials.get(0).get("name"));
        assertEquals(1L, ((Number) materials.get(0).get("materialId")).longValue());

        assertNull(batchQuery.previousFormula("NO-SUCH-COLOR"));
        assertThrows(BusinessException.class, () -> batchQuery.previousFormula(" "));
    }
}
