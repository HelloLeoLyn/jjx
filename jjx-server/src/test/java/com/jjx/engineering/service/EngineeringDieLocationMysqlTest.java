package com.jjx.engineering.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.dto.DieImportDTO;
import com.jjx.engineering.query.EngineeringStorageLocationQuery;
import com.jjx.product.service.ProductWorkSpecService;
import com.jjx.engineering.repository.EngineeringDieUsageRepository;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.apache.poi.ss.usermodel.WorkbookFactory;

import java.io.ByteArrayInputStream;
import java.sql.DriverManager;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 刀模位置改造（dev-20261215-022）：随机隔离 schema 复制真实结构，验证位置必填/停用/末级/他仓/
 * 序号范围、同格同序号多条、标准名/编码导入和列表/导出展示；不写正式业务表、不启停服务。
 */
@EnabledIfEnvironmentVariable(named = "JJX_DIE_MYSQL_TEST", matches = "1")
class EngineeringDieLocationMysqlTest {
    static final long DIE_WAREHOUSE = 5L;
    static final long AREA = 118L;
    static final long NON_LEAF_LEVEL = 120L;
    static final long LEAF = 121L;
    static final long LEAF_2 = 122L;
    static final long DISABLED_LEAF = 123L;
    static final long OTHER_WAREHOUSE_LEAF = 201L;

    SingleConnectionDataSource source;
    JdbcTemplate db, admin;
    String schema;
    EngineeringResourceService service;
    TransactionTemplate tx;

    @BeforeEach
    void setup() throws Exception {
        String password = System.getenv().getOrDefault("DB_PASS", "123456");
        admin = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true", "root", password));
        schema = "jjx_die022_test_" + UUID.randomUUID().toString().replace("-", "");
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        source = new SingleConnectionDataSource(DriverManager.getConnection(
                "jdbc:mysql://127.0.0.1:3306/" + schema + "?useSSL=false&allowPublicKeyRetrieval=true", "root", password), true);
        db = new JdbcTemplate(source);
        for (String table : List.of("engineering_die", "engineering_die_usage", "engineering_resource_maintenance",
                "engineering_resource_product_rel", "inventory_warehouse", "inventory_storage_location"))
            db.execute("CREATE TABLE " + table + " LIKE jjx_erp_db." + table);
        DieSetTestSchema.isolated(db);
        db.execute("CREATE TABLE product(product_id BIGINT PRIMARY KEY,product_code VARCHAR(64),product_name VARCHAR(100),machine_model VARCHAR(50))");
        db.update("INSERT INTO product VALUES(11,'P11','产品甲','P-011')");
        db.update("INSERT INTO inventory_warehouse(warehouse_id,warehouse_code,warehouse_name,code_prefix,status) VALUES"
                + "(5,'WH-DIE','刀模仓','D','0'),(6,'WH-OTHER','其他仓','R','0')");
        db.update("INSERT INTO inventory_storage_location(location_id,warehouse_id,parent_id,location_code,location_name,status) VALUES"
                + "(118,5,NULL,'DA','A区','0'),"
                + "(119,5,118,'DA-R01','A区-01架','0'),"
                + "(120,5,119,'DA-R01L01','A区-01架-01层','0'),"
                + "(121,5,120,'DA-R01L01B01','A区-01架-01层-01格','0'),"
                + "(122,5,120,'DA-R01L01B02','A区-01架-01层-02格','0'),"
                + "(123,5,120,'DA-R01L01B03','A区-01架-01层-03格','1'),"
                + "(201,6,NULL,'RA-R01L01B01','A区-01架-01层-01格','0')");
        service = new EngineeringResourceService(db);
        ReflectionTestUtils.setField(service, "dieUsages", new EngineeringDieUsageRepository(db));
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
    }

    @AfterEach
    void close() {
        if (source != null) source.destroy();
        if (admin != null && schema != null && schema.matches("jjx_die022_test_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    private Map<String, Object> dieBody(String name, Long locationId, Integer slotNo) {
        Map<String, Object> body = new HashMap<>();
        body.put("quantity",5);
        body.put("dieName", name);
        body.put("machineModels", List.of("P-011"));
        if (locationId != null) body.put("locationId", locationId);
        if (slotNo != null) body.put("slotNo", slotNo);
        return body;
    }

    private DieImportDTO importDto(String no, String status, String location, Integer slotNo) {
        DieImportDTO dto = new DieImportDTO();
        dto.setDieNo(no);
        dto.setDieName(no);
        dto.setStatus(status);
        dto.setLocation(location);
        dto.setSlotNo(slotNo);
        return dto;
    }

    private void assertRejected(Map<String, Object> body, String fragment) {
        var error = assertThrows(BusinessException.class, () -> tx.execute(s -> service.saveDie(body)));
        assertTrue(error.getMessage().contains(fragment), error.getMessage());
    }

    @Test
    void createAndEditRequireLocationExceptRetired() {
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester");
            assertRejected(dieBody("缺位置", null, null), "存放库位");
            assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM engineering_die", Integer.class));

            Long id = tx.execute(s -> service.saveDie(dieBody("有位置", LEAF, 2)));
            var row = db.queryForMap("SELECT location_id,slot_no,location FROM engineering_die WHERE die_id=?", id);
            assertEquals(LEAF, ((Number) row.get("location_id")).longValue());
            assertEquals(2, ((Number) row.get("slot_no")).intValue());
            assertNull(row.get("location"), "新流程不应再写旧 location 文本");

            var edit = dieBody("有位置", null, null);
            edit.put("dieId", id);
            assertRejected(edit, "已报废或已重做");
            for (String status : List.of("SCRAPPED", "REPLACED")) {
                db.update("UPDATE engineering_die SET status=? WHERE die_id=?", status, id);
                assertEquals(id, tx.execute(s -> service.saveDie(edit)));
            }
            row = db.queryForMap("SELECT location_id,slot_no FROM engineering_die WHERE die_id=?", id);
            assertNull(row.get("location_id"));
            assertNull(row.get("slot_no"));
        }
    }

    @Test
    void rejectOtherWarehouseDisabledNonLeafNonexistentAndInvalidSlot() {
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester");
            assertRejected(dieBody("他仓", OTHER_WAREHOUSE_LEAF, null), "刀模仓");
            assertRejected(dieBody("停用", DISABLED_LEAF, null), "已停用");
            assertRejected(dieBody("非末级", NON_LEAF_LEVEL, null), "末级");
            assertRejected(dieBody("区非末级", AREA, null), "末级");
            assertRejected(dieBody("不存在", 999999L, null), "库位不存在");
            assertRejected(dieBody("序号0", LEAF, 0), "小格号");
            assertRejected(dieBody("序号100", LEAF, 100), "小格号");
            assertRejected(dieBody("无库位序号", null, 2), "请选择库位后再填写小格号");
        }
    }

    @Test
    void sameLocationAndSlotAllowsMultipleDies() {
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester");
            Long first = tx.execute(s -> service.saveDie(dieBody("同格刀模甲", LEAF, 2)));
            Long second = tx.execute(s -> service.saveDie(dieBody("同格刀模乙", LEAF, 2)));
            assertNotEquals(first, second);
            assertEquals(2, db.queryForObject(
                    "SELECT COUNT(*) FROM engineering_die WHERE location_id=? AND slot_no=2", Integer.class, LEAF));
        }
    }

    @Test
    void importAcceptsStandardNameAndCodeAndRejectsIllegalRows() {
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester");
            var result = service.importDies(List.of(
                    importDto("IMP-NAME", "可用", "A区-01架-01层-01格", 5),
                    importDto("IMP-CODE", "可用", "DA-R01L01B02", null),
                    importDto("IMP-SCRAP", "报废", null, null)));
            assertEquals(3, result.get("inserted"), String.valueOf(result));
            assertEquals(0, result.get("failed"), String.valueOf(result));
            var byName = db.queryForMap("SELECT location_id,slot_no,location FROM engineering_die WHERE die_no='IMP-NAME'");
            assertEquals(LEAF, ((Number) byName.get("location_id")).longValue());
            assertEquals(5, ((Number) byName.get("slot_no")).intValue());
            assertNull(byName.get("location"));
            var byCode = db.queryForMap("SELECT location_id,slot_no FROM engineering_die WHERE die_no='IMP-CODE'");
            assertEquals(LEAF_2, ((Number) byCode.get("location_id")).longValue());
            assertNull(byCode.get("slot_no"));
            assertNull(db.queryForObject("SELECT location_id FROM engineering_die WHERE die_no='IMP-SCRAP'", Long.class));

            var failed = service.importDies(List.of(
                    importDto("IMP-BAD-LEAF", "可用", "DA-R01L01", null),
                    importDto("IMP-BAD-WH", "可用", "RA-R01L01B01", null),
                    importDto("IMP-BAD-DIS", "可用", "DA-R01L01B03", null),
                    importDto("IMP-BAD-NOLOC", "可用", null, null)));
            assertEquals(4, failed.get("failed"), String.valueOf(failed));
            assertEquals(0, failed.get("inserted"));
            String errors = String.valueOf(failed.get("errors"));
            assertTrue(errors.contains("末级"), errors);
            assertTrue(errors.contains("匹配不到"), errors);
            assertTrue(errors.contains("已停用"), errors);
            assertTrue(errors.contains("存放库位"), errors);
        }
    }

    @Test
    void dieLeafSearchReturnsOnlyEnabledLeavesInDieWarehouse() {
        var query = new EngineeringStorageLocationQuery(db);
        var all = query.dieLeaves("", 50);
        assertTrue(all.stream().anyMatch(l -> l.locationId() == LEAF));
        assertTrue(all.stream().anyMatch(l -> l.locationId() == LEAF_2));
        assertTrue(all.stream().noneMatch(l -> l.locationId() == NON_LEAF_LEVEL
                || l.locationId() == DISABLED_LEAF || l.locationId() == OTHER_WAREHOUSE_LEAF));
        assertEquals(LEAF, query.dieLeaves("DA-R01L01B01", 50).get(0).locationId());
        assertEquals(LEAF, query.dieLeaves("01格", 50).get(0).locationId());
        assertEquals(LEAF, query.dieLocation(LEAF).locationId());
        assertNull(query.dieLocation(OTHER_WAREHOUSE_LEAF));
    }

    @Test
    void printDraftEnrichmentUsesStandardNameAndSlot() throws Exception {
        Long dieId;
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester");
            dieId = tx.execute(s -> service.saveDie(dieBody("打印刀模", LEAF, 2)));
        }
        var json = new ObjectMapper();
        var spec = json.createObjectNode();
        var ref = spec.putObject("dieRowRefs").putObject("row-1");
        ref.put("dieId", dieId);
        var workSpec = new ProductWorkSpecService(null, null, null, null, json, null, null);
        ReflectionTestUtils.setField(workSpec, "jdbc", db);
        ReflectionTestUtils.invokeMethod(workSpec, "enrichDieLocations", spec);
        assertEquals("A区-01架-01层-01格-2", spec.path("dieLocation").path("row-1").asText());
        assertEquals("A区-01架-01层-01格-2", ref.path("location").asText());
    }

    @Test
    @SuppressWarnings("unchecked")
    void listReturnsCodeNameSlotAndExportShowsNameWithSlot() throws Exception {
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester");
            tx.execute(s -> service.saveDie(dieBody("位置展示", LEAF, 2)));
        }
        var page = service.pageDies(null, null, null, null, 1, 20);
        var rows = (List<Map<String, Object>>) page.get("records");
        var row = rows.stream().filter(r -> "位置展示".equals(r.get("die_name"))).findFirst().orElseThrow();
        assertEquals("DA-R01L01B01", row.get("location_code"));
        assertEquals("A区-01架-01层-01格", row.get("location_name"));
        assertEquals(2, ((Number) row.get("slot_no")).intValue());
        assertEquals("A区-01架-01层-01格-2", row.get("location"));
        assertTrue(((Number) service.pageDies("01架-01层-01格", null, null, null, 1, 20).get("total")).intValue() >= 1);
        assertTrue(((Number) service.pageDies("DA-R01L01B01", null, null, null, 1, 20).get("total")).intValue() >= 1);

        var response = new MockHttpServletResponse();
        service.exportDies(null, null, null, response);
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            var sheet = workbook.getSheetAt(0);
            var exportRow = sheet.getRow(1);
            assertEquals("位置展示", exportRow.getCell(1).getStringCellValue());
            assertEquals("A区-01架-01层-01格-2", exportRow.getCell(6).getStringCellValue());
            assertEquals("DA-R01L01B01", exportRow.getCell(11).getStringCellValue());
            assertEquals("A区-01架-01层-01格", exportRow.getCell(12).getStringCellValue());
            assertEquals(2, (int) exportRow.getCell(13).getNumericCellValue());
        }
    }
    @Test
    void remadeEntityKeepsSetDefinitionAndItsOwnNewNumber() {
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("工程员");
            var body=dieBody("A套",LEAF,2);body.put("setLabel","A套");
            body.put("members",List.of(Map.of("name","外形刀","quantity",1,"status","AVAILABLE")));
            long original=tx.execute(s->service.saveDie(body));
            long successor=tx.execute(s->service.actOnDie(original,Map.of("actionType","REMAKE","description","重做")));
            assertNotEquals(original,successor);
            var row=db.queryForMap("SELECT management_mode,set_label,quantity,members_json FROM engineering_die WHERE die_id=?",successor);
            assertEquals("SET",row.get("management_mode"));assertEquals("A套",row.get("set_label"));assertEquals(5,((Number)row.get("quantity")).intValue());
            assertTrue(row.get("members_json").toString().contains("外形刀"));
            assertEquals("REPLACED",db.queryForObject("SELECT status FROM engineering_die WHERE die_id=?",String.class,original));
        }
    }
}
