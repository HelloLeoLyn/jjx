package com.jjx.engineering.printing.film;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.query.EngineeringStorageLocationQuery;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

/**
 * 菲林回片位置改造（dev-20261216-031）：临时表遮蔽正式表，验证回片登记校验 WH-FLM 启用末级位、
 * 小格号 1-99 可空、location_id/slot_no 落库、旧 location 文本保留不再写、查询回显编码/名称+小格号、
 * 同格同小格号允许多条；只操作本连接临时表，不改正式业务数据。
 */
@Timeout(60)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_LOCATION_MYSQL", matches = "1")
class FilmCopyLocationReceiptMysqlTest {
    static final long FLM_WAREHOUSE = 6L;
    static final long AREA = 118L;
    static final long SHELF = 119L;
    static final long LEVEL = 120L;
    static final long LEAF = 121L;
    static final long LEAF_2 = 122L;
    static final long DISABLED_LEAF = 123L;
    static final long DISABLED_PARENT = 124L;
    static final long LEAF_WITH_DISABLED_PARENT = 125L;
    static final long OTHER_WAREHOUSE_LEAF = 201L;

    SingleConnectionDataSource ds;
    JdbcTemplate db;
    TransactionTemplate tx;
    FilmCopyLifecycleService service;
    org.mockito.MockedStatic<SecurityUtils> security;

    @BeforeEach
    void setup() throws Exception {
        ds = new SingleConnectionDataSource(
                DriverManager.getConnection(
                        "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                        System.getenv().getOrDefault("DB_USER", "root"),
                        System.getenv().getOrDefault("DB_PASS", "123456")),
                true);
        db = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        for (String table : List.of("film_copy", "film_copy_style"))
            db.execute("CREATE TEMPORARY TABLE " + table + " AS SELECT * FROM jjx_erp_db." + table + " WHERE 1=0");
        db.execute("CREATE TEMPORARY TABLE engineering_resource_maintenance(maintenance_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                + " resource_type VARCHAR(20),resource_id BIGINT,action_type VARCHAR(20),before_status VARCHAR(24),"
                + " after_status VARCHAR(24),description VARCHAR(500),operator VARCHAR(64),"
                + " operate_time DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),request_id VARCHAR(64) UNIQUE,"
                + " request_hash CHAR(64),batch_request_id VARCHAR(64),result_snapshot JSON) ENGINE=InnoDB");
        db.execute("CREATE TEMPORARY TABLE film(film_id BIGINT, film_no VARCHAR(64), name VARCHAR(100))");
        db.execute("CREATE TEMPORARY TABLE film_imposition(imposition_id BIGINT, imposition_no VARCHAR(64), name VARCHAR(100))");
        db.execute("CREATE TEMPORARY TABLE inventory_warehouse(warehouse_id BIGINT PRIMARY KEY,"
                + " warehouse_code VARCHAR(32), warehouse_name VARCHAR(64), status VARCHAR(8))");
        db.execute("CREATE TEMPORARY TABLE inventory_storage_location(location_id BIGINT PRIMARY KEY,"
                + " warehouse_id BIGINT, parent_id BIGINT, location_code VARCHAR(64), location_name VARCHAR(128),"
                + " status VARCHAR(8), sort_order INT DEFAULT 0)");
        db.update("INSERT INTO inventory_warehouse(warehouse_id,warehouse_code,warehouse_name,status)"
                + " VALUES(6,'WH-FLM','菲林仓','0'),(5,'WH-DIE','刀模仓','0')");
        db.update("INSERT INTO inventory_storage_location(location_id,warehouse_id,parent_id,location_code,location_name,status,sort_order)"
                + " VALUES(118,6,NULL,'FA','A区','0',1),"
                + "(119,6,118,'FA-R01','A区-01架','0',2),"
                + "(120,6,119,'FA-R01L01','A区-01架-01层','0',3),"
                + "(121,6,120,'FA-R01L01B01','A区-01架-01层-01格','0',4),"
                + "(122,6,120,'FA-R01L01B02','A区-01架-01层-02格','0',5),"
                + "(123,6,120,'FA-R01L01B03','A区-01架-01层-03格','1',6),"
                + "(124,6,119,'FA-R01L02','A区-01架-02层','1',7),"
                + "(125,6,124,'FA-R01L02B01','A区-01架-02层-01格','0',8),"
                + "(201,5,NULL,'DA-R01L01B01','A区-01架-01层-01格','0',9)");
        service = new FilmCopyLifecycleService(
                mock(FilmQuery.class),
                mock(FilmStyleImpactRepository.class),
                mock(StyleDeletionRepository.class),
                new FilmCopyLifecycleRepository(db),
                new FilmCopyLifecycleQuery(db),
                new FilmRequestRepository(db),
                new MaintenanceAuditRepository(db),
                mock(RedisSequenceService.class),
                mock(FilmVersionService.class),
                mock(ISysAttachmentService.class),
                new EngineeringStorageLocationQuery(db));
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("film-loc-test");
    }

    @AfterEach
    void cleanup() {
        if (security != null) security.close();
        if (ds != null) ds.destroy();
    }

    private void issued(long id, String copyNo, String location) {
        db.update("INSERT INTO film_copy(copy_id,copy_no,film_id,request_id,status,location,lock_version,"
                        + "content_snapshot,create_time) VALUES(?,?,NULL,NULL,'ISSUED',?,0,?,NOW(3))",
                id, copyNo, location, "{\"origin\":\"REQUEST\",\"styles\":[]}");
    }

    @Test
    void receiptPersistsLocationIdSlotNoKeepsLegacyTextAndReturnsCodeNameSlot() {
        issued(1L, "FC-1", "历史柜");
        var result = tx.execute(s -> service.receiveCopy(1L, new FilmCommands.CopyReceipt(
                "FC-1", LEAF, 2, "300x200", "PET", new BigDecimal("0.125"), 0, "op-receipt-1")));

        assertEquals("AVAILABLE", result.get("status"));
        assertEquals(LEAF, ((Number) result.get("locationId")).longValue());
        assertEquals(2, ((Number) result.get("slotNo")).intValue());
        assertEquals("FA-R01L01B01", result.get("locationCode"));
        assertEquals("A区-01架-01层-01格", result.get("locationName"));
        assertEquals("历史柜", result.get("location"), "旧 location 文本保留为历史");

        Map<String, Object> row = db.queryForMap(
                "SELECT status,location,location_id,slot_no FROM film_copy WHERE copy_id=1");
        assertEquals("AVAILABLE", row.get("status"));
        assertEquals("历史柜", row.get("location"));
        assertEquals(LEAF, ((Number) row.get("location_id")).longValue());
        assertEquals(2, ((Number) row.get("slot_no")).intValue());

        var copy = new FilmCopyLifecycleQuery(db).copy(1L);
        assertEquals("FA-R01L01B01", copy.get("locationCode"));
        assertEquals("A区-01架-01层-01格", copy.get("locationName"));
        assertEquals(2, ((Number) copy.get("slotNo")).intValue());

        var list = new FilmQuery(db).copies(null, null, null, null, 10, 0);
        assertEquals(1, list.size());
        assertEquals("FA-R01L01B01", list.getFirst().get("locationCode"));
        assertEquals("A区-01架-01层-01格", list.getFirst().get("locationName"));
        assertEquals(2, ((Number) list.getFirst().get("slotNo")).intValue());
        assertEquals("历史柜", list.getFirst().get("location"));
    }

    @Test
    void sameLocationAndSlotAllowsMultipleFilms() {
        issued(1L, "FC-1", null);
        issued(2L, "FC-2", null);
        issued(3L, "FC-3", null);
        for (long copyId = 1; copyId <= 3; copyId++) {
            final long id = copyId;
            tx.execute(s -> service.receiveCopy(id, new FilmCommands.CopyReceipt(
                    "FC-" + id, LEAF_2, 7, null, null, null, 0, "op-multi-" + id)));
        }

        assertEquals(3, db.queryForObject(
                "SELECT COUNT(*) FROM film_copy WHERE location_id=? AND slot_no=7", Integer.class, LEAF_2));
    }

    @Test
    void rejectsOtherWarehouseDisabledNonLeafDisabledParentMissingAndInvalidSlot() {
        issued(1L, "FC-1", null);
        assertMessage("请选择菲林仓", () -> tx.execute(s -> service.receiveCopy(1L,
                new FilmCommands.CopyReceipt("FC-1", null, null, null, null, null, 0, "bad-1"))));
        assertMessage("小格号", () -> tx.execute(s -> service.receiveCopy(1L,
                new FilmCommands.CopyReceipt("FC-1", LEAF, 0, null, null, null, 0, "bad-2"))));
        assertMessage("小格号", () -> tx.execute(s -> service.receiveCopy(1L,
                new FilmCommands.CopyReceipt("FC-1", LEAF, 100, null, null, null, 0, "bad-3"))));
        assertMessage("菲林仓（WH-FLM）", () -> tx.execute(s -> service.receiveCopy(1L,
                new FilmCommands.CopyReceipt("FC-1", OTHER_WAREHOUSE_LEAF, null, null, null, null, 0, "bad-4"))));
        assertMessage("已停用", () -> tx.execute(s -> service.receiveCopy(1L,
                new FilmCommands.CopyReceipt("FC-1", DISABLED_LEAF, null, null, null, null, 0, "bad-5"))));
        assertMessage("末级", () -> tx.execute(s -> service.receiveCopy(1L,
                new FilmCommands.CopyReceipt("FC-1", LEVEL, null, null, null, null, 0, "bad-6"))));
        assertMessage("库位上级已停用", () -> tx.execute(s -> service.receiveCopy(1L,
                new FilmCommands.CopyReceipt("FC-1", LEAF_WITH_DISABLED_PARENT, null, null, null, null, 0, "bad-7"))));
        assertMessage("库位不存在", () -> tx.execute(s -> service.receiveCopy(1L,
                new FilmCommands.CopyReceipt("FC-1", 999999L, null, null, null, null, 0, "bad-8"))));

        Map<String, Object> row = db.queryForMap(
                "SELECT status,location_id,slot_no FROM film_copy WHERE copy_id=1");
        assertEquals("ISSUED", row.get("status"));
        assertNull(row.get("location_id"));
        assertNull(row.get("slot_no"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance", Integer.class));
    }

    private static void assertMessage(String fragment, org.junit.jupiter.api.function.Executable action) {
        var error = assertThrows(BusinessException.class, action);
        assertTrue(error.getMessage().contains(fragment), error.getMessage());
    }
}
