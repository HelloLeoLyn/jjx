package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 出片申请产品菲林规范分页读模型（任务码 dev-20261222-013）：随机隔离 schema，
 * 验证产品编码/机种号搜索、ALL/MISSING及旧UNISSUED筛选、分页与当前有效色版覆盖，
 * 以及共版组共享底片只影响可用数量、不改变原始覆盖关系。
 */
@Timeout(120)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_ISSUE_SPEC_MYSQL", matches = "1")
class FilmIssueSpecMysqlTest {
    static final List<String> TABLES = List.of("product", "film_master", "film_version", "film_style_current",
            "style", "film_copy", "film_copy_style", "engineering_screen_plate");
    static String schema;
    static JdbcTemplate admin, db;
    static FilmLedgerService service;

    @BeforeAll
    static void setUp() {
        schema = "jjx_film_issue_spec_test_" + UUID.randomUUID().toString().replace("-", "");
        admin = jdbc("jjx_erp_db");
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        db = jdbc(schema);
        for (String table : TABLES) db.execute("CREATE TABLE " + table + " LIKE jjx_erp_db." + table);
        seed();
        FilmLedgerQuery query = new FilmLedgerQuery(db);
        ReflectionTestUtils.setField(query, "coPlateQuery", new FilmStyleCoPlateQuery(db));
        service = new FilmLedgerService(query);
    }

    static JdbcTemplate jdbc(String name) {
        return new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:mysql://127.0.0.1:3306/" + name + "?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456")));
    }

    @AfterAll
    static void dropSchema() {
        if (admin != null && schema != null && schema.matches("jjx_film_issue_spec_test_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    static void seed() {
        db.update("INSERT INTO product(product_id,product_code,product_name,machine_model) VALUES"
                + "(1,'P-100-ALPHA','产品一','M-100'),(2,'P-200-BETA','产品二','M-200'),"
                + "(3,'P-300-GAMMA','产品三','M-300'),(4,'P-400-DELTA','产品四','M-400'),"
                + "(5,'P-500-EPSILON','产品五','M-500'),(6,'P-600-ZETA','产品六','M-600'),"
                + "(7,'P-700-ETA','产品七','M-700'),(8,'P-800-THETA','产品八','M-800')");
        db.update("INSERT INTO film_master(master_id,product_id,revision) VALUES"
                + "(1,1,0),(2,2,0),(3,3,0),(4,4,0),(5,5,0),(6,6,0),(8,8,0)");
        db.update("INSERT INTO film_version(version_id,master_id,version_no,status,content_snapshot) VALUES"
                + "(11,1,2,'PUBLISHED','{}'),(12,1,1,'SUPERSEDED','{}'),(21,2,1,'PUBLISHED','{}'),"
                + "(31,3,1,'DRAFT','{}'),(41,4,1,'PUBLISHED','{}'),(51,5,1,'PUBLISHED','{}'),"
                + "(61,6,1,'PUBLISHED','{}'),(81,8,1,'PUBLISHED','{}')");
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,print_side,finish,mesh,status,"
                + "image_file_id,co_plate_group_id) VALUES"
                + "(101,'ST-101','色版一',1,'9001','丝印','哑光',300,'ACTIVE',NULL,NULL),"
                + "(102,'ST-102','色版二',1,'9002','丝印','哑光',300,'ACTIVE',NULL,NULL),"
                + "(103,'ST-103','停用色版',1,'9003','丝印','哑光',300,'DISABLED',NULL,NULL),"
                + "(201,'ST-201','色版三',2,'9004','丝印','哑光',300,'ACTIVE',NULL,NULL),"
                + "(202,'ST-202','色版四',2,'9005','丝印','哑光',300,'ACTIVE',NULL,NULL),"
                + "(301,'ST-301','草稿版',3,'9006','丝印','哑光',300,'ACTIVE',NULL,NULL),"
                + "(401,'ST-401','色版五',4,'9007','丝印','哑光',300,'ACTIVE',NULL,NULL),"
                + "(501,'ST-501','共版一',5,'9008','丝印','哑光',300,'ACTIVE',NULL,900),"
                + "(601,'ST-601','共版二',6,'9009','丝印','哑光',300,'ACTIVE',NULL,900),"
                + "(602,'ST-602','未覆盖色版',6,'9009','丝印','哑光',300,'ACTIVE',NULL,NULL),"
                + "(801,'ST-801','色版八',8,'9010','丝印','哑光',300,'ACTIVE',NULL,NULL),"
                + "(802,'ST-802','同片色版',8,'9011','丝印','哑光',300,'ACTIVE',NULL,NULL)");
        db.update("INSERT INTO film_style_current(style_id,master_id,version_id) VALUES"
                + "(101,1,11),(102,1,11),(103,1,11),(201,2,21),(202,2,21),(301,3,31),"
                + "(401,4,41),(501,5,51),(601,6,61),(602,6,61),(801,8,81),(802,8,81)");
        // 可用底片 501/505/508/510 才计数；REQUESTED/ARCHIVED 不计。505 覆盖 601，供 5 通过共版组共享。
        db.update("INSERT INTO film_copy(copy_id,copy_no,film_id,status) VALUES"
                + "(501,'FC501',NULL,'AVAILABLE'),(502,'FC502',NULL,'REQUESTED'),"
                + "(505,'FC505',NULL,'AVAILABLE'),(508,'FC508',NULL,'AVAILABLE'),"
                + "(509,'FC509',NULL,'ARCHIVED'),(510,'FC510',NULL,'AVAILABLE')");
        db.update("INSERT INTO film_copy_style(copy_id,style_id) VALUES"
                + "(501,101),(502,201),(505,601),(508,801),(508,802),(509,401),(510,101)");
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> rows(Map<String, Object> page) {
        return (List<Map<String, Object>>) page.get("records");
    }

    static List<Long> productIds(Map<String, Object> page) {
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> row : rows(page)) ids.add(((Number) row.get("productId")).longValue());
        return ids;
    }

    static Map<String, Object> row(Map<String, Object> page, long productId) {
        return rows(page).stream()
                .filter(item -> ((Number) item.get("productId")).longValue() == productId)
                .findFirst().orElseThrow();
    }

    @Test
    void pagesAllProductsAndKeepsTotalWhenOutOfRange() {
        Map<String, Object> first = service.issueSpecs(null, "ALL", 1, 5);
        assertEquals(8, ((Number) first.get("total")).intValue());
        assertEquals(5, rows(first).size());
        assertEquals(1, ((Number) first.get("pageNum")).intValue());
        assertEquals(5, ((Number) first.get("pageSize")).intValue());
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), productIds(first));

        Map<String, Object> second = service.issueSpecs(null, "ALL", 2, 5);
        assertEquals(8, ((Number) second.get("total")).intValue());
        assertEquals(List.of(6L, 7L, 8L), productIds(second));

        Map<String, Object> empty = service.issueSpecs(null, "ALL", 9, 5);
        assertEquals(8, ((Number) empty.get("total")).intValue());
        assertTrue(rows(empty).isEmpty());

        Map<String, Object> defaults = service.issueSpecs(null, null, null, null);
        assertEquals(5, rows(defaults).size());
        assertEquals(5, ((Number) defaults.get("pageSize")).intValue());
        assertEquals(1, ((Number) defaults.get("pageNum")).intValue());
    }

    @Test
    void searchesByProductCodeOrMachineModel() {
        Map<String, Object> byCode = service.issueSpecs("P-500", "ALL", 1, 5);
        assertEquals(1, ((Number) byCode.get("total")).intValue());
        assertEquals(5L, ((Number) row(byCode, 5).get("productId")).longValue());

        Map<String, Object> byMachine = service.issueSpecs("M-600", "ALL", 1, 5);
        assertEquals(1, ((Number) byMachine.get("total")).intValue());
        assertEquals(6L, ((Number) row(byMachine, 6).get("productId")).longValue());
        assertEquals("M-600", row(byMachine, 6).get("machineModel"));

        // 机种号模糊搜索也覆盖未建档产品；无命中时 total=0 且不返回记录。
        Map<String, Object> byMachinePrefix = service.issueSpecs("M-70", "ALL", 1, 5);
        assertEquals(List.of(7L), productIds(byMachinePrefix));
        Map<String, Object> none = service.issueSpecs("NO-SUCH", "ALL", 1, 5);
        assertEquals(0, ((Number) none.get("total")).intValue());
        assertTrue(rows(none).isEmpty());
    }

    @Test
    void filtersUnissuedByNoAvailableCopyInCurrentEffectiveSpec() {
        Map<String, Object> unissued = service.issueSpecs(null, "UNISSUED", 1, 5);
        assertEquals(4, ((Number) unissued.get("total")).intValue());
        assertEquals(List.of(2L, 3L, 4L, 7L), productIds(unissued));
        for (Map<String, Object> item : rows(unissued)) {
            assertTrue(List.of("NONE", "NO_STYLES").contains(item.get("issueState")));
            assertEquals(false, item.get("hasAvailableCopy"));
            assertEquals(0, ((Number) item.get("availableCopyCount")).intValue());
        }

        Map<String, Object> page = service.issueSpecs(null, "UNISSUED", 2, 2);
        assertEquals(4, ((Number) page.get("total")).intValue());
        assertEquals(List.of(4L, 7L), productIds(page));
    }

    @Test
    void statisticsUseCurrentPublishedVersionActiveStylesAndAvailableCopies() {
        Map<String, Object> all = service.issueSpecs(null, "ALL", 1, 10);
        Map<String, Object> first = row(all, 1);
        assertEquals("P-100-ALPHA", first.get("productCode"));
        assertEquals("产品一", first.get("productName"));
        assertEquals("M-100", first.get("machineModel"));
        assertEquals(true, first.get("hasArchive"));
        assertEquals(11L, ((Number) first.get("currentVersionId")).longValue());
        assertEquals(2, ((Number) first.get("currentVersionNo")).intValue());
        assertEquals(2, ((Number) first.get("styleCount")).intValue());
        assertEquals(2, ((Number) first.get("availableCopyCount")).intValue());
        assertEquals(1, ((Number) first.get("coveredStyleCount")).intValue());
        assertEquals(true, first.get("hasAvailableCopy"));
        assertEquals("PARTIAL", first.get("issueState"));

        Map<String, Object> second = row(all, 2);
        assertEquals(2, ((Number) second.get("styleCount")).intValue());
        assertEquals(0, ((Number) second.get("availableCopyCount")).intValue());
        assertEquals(false, second.get("hasAvailableCopy"));
        assertEquals("NONE", second.get("issueState"));

        Map<String, Object> draftOnly = row(all, 3);
        assertEquals(true, draftOnly.get("hasArchive"));
        assertNull(draftOnly.get("currentVersionId"));
        assertNull(draftOnly.get("currentVersionNo"));
        assertEquals(0, ((Number) draftOnly.get("styleCount")).intValue());
        assertEquals(0, ((Number) draftOnly.get("availableCopyCount")).intValue());
        assertEquals("NO_STYLES", draftOnly.get("issueState"));

        Map<String, Object> noArchive = row(all, 7);
        assertEquals(false, noArchive.get("hasArchive"));
        assertNull(noArchive.get("currentVersionId"));
        assertEquals(0, ((Number) noArchive.get("styleCount")).intValue());
        assertEquals(0, ((Number) noArchive.get("availableCopyCount")).intValue());

        // 共版组：5 的 ST-501 与 6 的 ST-601 同组；505 只覆盖 601，但两者的可用底片数都为 1。
        Map<String, Object> shared5 = row(all, 5);
        assertEquals(1, ((Number) shared5.get("styleCount")).intValue());
        assertEquals(1, ((Number) shared5.get("availableCopyCount")).intValue());
        assertEquals("READY", shared5.get("issueState"));
        assertEquals(1, ((Number) shared5.get("coveredStyleCount")).intValue());
        Map<String, Object> shared6 = row(all, 6);
        assertEquals(1, ((Number) shared6.get("availableCopyCount")).intValue());
        assertEquals("PARTIAL", shared6.get("issueState"));
        assertEquals(1, ((Number) shared6.get("coveredStyleCount")).intValue());
        assertEquals(2, ((Number) shared6.get("styleCount")).intValue());

        // 原始覆盖关系未被读写模型改变。
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM film_copy_style WHERE style_id=601", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM film_copy_style WHERE style_id=501", Integer.class));
    }

    @Test
    void missingFilterIncludesPartialAndNoneBeforePagingAndDoesNotTreatZeroStylesAsReady() {
        var first = service.issueSpecs(null, "MISSING", 1, 2);
        assertEquals(4, ((Number) first.get("total")).intValue());
        assertEquals(List.of(1L, 2L), productIds(first));
        var second = service.issueSpecs(null, "MISSING", 2, 2);
        assertEquals(List.of(4L, 6L), productIds(second));
        assertEquals(4, ((Number) second.get("total")).intValue());
        assertTrue(rows(service.issueSpecs(null,"MISSING",9,2)).isEmpty());
        assertEquals(List.of(6L),productIds(service.issueSpecs("M-600","MISSING",1,5)));
        var all=service.issueSpecs(null,"ALL",1,10);
        var complete=row(all,8);
        assertEquals(1,((Number)complete.get("availableCopyCount")).intValue());
        assertEquals(2,((Number)complete.get("coveredStyleCount")).intValue());
        assertEquals(2,((Number)complete.get("styleCount")).intValue());
        assertEquals("READY",complete.get("issueState"));
        assertEquals("NO_STYLES",row(all,7).get("issueState"));
        assertEquals(0,((Number)row(all,7).get("coveredStyleCount")).intValue());
    }

    @Test
    @SuppressWarnings("unchecked")
    void ledgerIncludesDirectSharedAndPendingSummariesForIssueRows() {
        var directRows=(List<Map<String,Object>>)service.ledger(1).get("styles");
        var direct=(FilmLedgerQuery.StyleCopySummary)directRows.getFirst().get("copySummary");
        assertEquals(2,direct.directCopyCount());
        assertEquals(FilmLedgerQuery.CopyAvailability.DIRECT,direct.availability());
        var sharedRows=(List<Map<String,Object>>)service.ledger(5).get("styles");
        var shared=(FilmLedgerQuery.StyleCopySummary)sharedRows.getFirst().get("copySummary");
        assertEquals(1,shared.sharedCopyCount());
        assertEquals(FilmLedgerQuery.CopyAvailability.SHARED,shared.availability());
        var requestedRows=(List<Map<String,Object>>)service.ledger(2).get("styles");
        var requested=(FilmLedgerQuery.StyleCopySummary)requestedRows.getFirst().get("copySummary");
        assertEquals(0,requested.availableCopyCount());assertEquals(1,requested.pendingIssueCount());
    }

    @Test
    void rejectsUnknownIssueState() {
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.issueSpecs(null, "ISSUED", 1, 5));
        assertEquals(422, error.getCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void ledgerExposesCoPlateGroupDisplayOnly() {
        Map<String, Object> ledger = service.ledger(5);
        List<Map<String, Object>> styles = (List<Map<String, Object>>) ledger.get("styles");
        assertEquals(1, styles.size());
        Map<String, Object> style = styles.getFirst();
        assertEquals(501L, ((Number) style.get("styleId")).longValue());
        assertEquals(900L, ((Number) style.get("coPlateGroupId")).longValue());
        assertEquals("ST-501、ST-601", style.get("coPlateLabel"));
        assertEquals(1, ((Number) style.get("availableCopyCount")).intValue());
        Map<String, Object> summary = (Map<String, Object>) ledger.get("summary");
        assertEquals(1, ((Number) summary.get("availableCopyCount")).intValue());

        // 未共版的行不产生共版字段，避免前端把空组当可展示关系。
        Map<String, Object> normal = service.ledger(1);
        List<Map<String, Object>> normalStyles = (List<Map<String, Object>>) normal.get("styles");
        for (Map<String, Object> item : normalStyles) {
            assertFalse(item.containsKey("coPlateGroupId"));
            assertFalse(item.containsKey("coPlateLabel"));
        }
    }
}
