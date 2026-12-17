package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 产品菲林台账只读查询（任务码 dev-20261208-130）：随机隔离 schema + 真实迁移 455/460，
 * 验证主档/当前版本/色版行生效版本、可用底片与网版统计、按产品切换不串、无规范空态；只读不写业务表。
 */
@Timeout(120)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_LEDGER_MYSQL", matches = "1")
class FilmLedgerMysqlTest {
    static final List<String> BASE_TABLES = List.of("product", "film", "style", "film_style_rel", "sys_attachment",
        "film_copy", "film_copy_style", "engineering_screen_plate");
    static String schema;
    static JdbcTemplate admin, db;
    static TransactionTemplate tx;
    static FilmLedgerService service;

    @BeforeAll
    static void migrate() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "jjx_film_ledger_test_" + suffix;
        admin = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        db = schemaDb(schema);
        run(db, "455_film_version_foundation.sql");
        run(db, "460_film_style_effective_pointer.sql");
        seed();
        service = new FilmLedgerService(new FilmLedgerQuery(db));
        tx = new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
    }

    static JdbcTemplate schemaDb(String name) {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/" + name + "?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        for (String table : BASE_TABLES) jdbc.execute("CREATE TABLE " + table + " LIKE jjx_erp_db." + table);
        return jdbc;
    }

    static void run(JdbcTemplate jdbc, String name) throws Exception {
        try (var connection = jdbc.getDataSource().getConnection()) {
            ScriptUtils.executeSqlScript(connection, new FileSystemResource(migrationFile(name)));
        }
    }

    static Path migrationFile(String name) {
        for (Path base : List.of(Path.of(System.getProperty("jjx.repo.root", "..")), Path.of(".."), Path.of(".")))
            for (String file : List.of("jjx-docs/sql/migrations/" + name,
                    "jjx-docs/sql/migrations/applied/" + name)) {
                Path path = base.resolve(file).normalize();
                if (Files.isRegularFile(path)) return path;
            }
        throw new IllegalStateException("找不到迁移文件 " + name);
    }

    static void seed() {
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES"
            + "(1,'P1','产品一'),(2,'P2','产品二'),(3,'P3','无菲林产品')");
        db.update("INSERT INTO film(film_id,film_no,name,status) VALUES"
            + "(10,'FL10','产品一菲林','ACTIVE'),(20,'FL20','产品二菲林','ACTIVE')");
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,print_side,finish,mesh,status,image_file_id) VALUES"
            + "(1,'ST1','覆黑',1,'9001','丝印','哑光',300,'ACTIVE',9001),"
            + "(2,'ST2','烫金',1,'9002','烫金','亮光',200,'ACTIVE',9002),"
            + "(3,'ST3','覆红',2,'9003','丝印',NULL,300,'ACTIVE',9003)");
        db.update("INSERT INTO film_master(master_id,product_id,revision) VALUES(1,1,2),(2,2,1)");
        db.update("INSERT INTO film_version(version_id,master_id,version_no,status,content_snapshot) VALUES"
            + "(101,1,1,'SUPERSEDED',?),(102,1,2,'PUBLISHED',?),"
            + "(201,2,1,'PUBLISHED',?)",
            content(1, 1, 2), content(1, 1, 2), content(2, 3));
        db.update("INSERT INTO film_style_current(style_id,master_id,version_id) VALUES"
            + "(1,1,101),(2,1,102),(3,2,201)");

        // 可用底片：status=AVAILABLE 才计数，ARCHIVED 不计；产品一合计 2 张。
        db.update("INSERT INTO film_copy(copy_id,copy_no,film_id,status) VALUES"
            + "(100,'FC100',10,'AVAILABLE'),(101,'FC101',10,'ARCHIVED'),"
            + "(102,'FC102',10,'AVAILABLE'),(200,'FC200',20,'AVAILABLE')");
        db.update("INSERT INTO film_copy_style(copy_id,style_id) VALUES"
            + "(100,1),(101,1),(102,2),(200,3)");

        // 可用网版：status=RELEASED 才计数，WASHED 不计；产品一合计 2 张。
        db.update("INSERT INTO engineering_screen_plate(plate_id,frame_id,plate_no,status,sources_json,v2_registered) VALUES"
            + "(300,1,'PL300','RELEASED',?,0),(301,1,'PL301','WASHED',?,0),"
            + "(302,1,'PL302','RELEASED',?,0),(303,1,'PL303','RELEASED',?,0)",
            source(10, 1), source(10, 1), source(10, 2), source(20, 3));
    }

    static String content(long productId, long... styleIds) {
        StringBuilder styles = new StringBuilder();
        for (long styleId : styleIds) {
            if (styles.length() > 0) styles.append(',');
            styles.append("{\"styleId\":").append(styleId).append(",\"styleNo\":\"ST").append(styleId)
                .append("\",\"productId\":").append(productId).append(",\"inkColor\":\"C").append(styleId).append("\"}");
        }
        String sourceFilm = productId == 1 ? "{\"filmId\":10,\"filmNo\":\"FL10\"}" : "{\"filmId\":20,\"filmNo\":\"FL20\"}";
        return "{\"schemaVersion\":1,\"productId\":" + productId + ",\"sourceFilm\":" + sourceFilm
            + ",\"styles\":[" + styles + "]}";
    }

    static String source(long filmId, long styleId) {
        return "[{\"model\":\"FILM\",\"filmId\":" + filmId + ",\"styles\":[{\"styleId\":" + styleId + "}]}]";
    }

    @AfterAll
    static void dropSchema() {
        if (admin != null && schema != null && schema.matches("jjx_film_ledger_test_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    Map<String, Object> ledger(long productId) {
        return tx.execute(status -> service.ledger(productId));
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> styles(Map<String, Object> ledger) {
        return (List<Map<String, Object>>) ledger.get("styles");
    }

    @Test
    void returnsMasterCurrentVersionStylesAndAvailableCounts() {
        var ledger = ledger(1);
        assertEquals(true, ledger.get("hasArchive"));
        assertEquals(1L, ((Number) ((Map<String, Object>) ledger.get("master")).get("masterId")).longValue());
        var version = (Map<String, Object>) ledger.get("currentVersion");
        assertEquals(2, ((Number) version.get("versionNo")).intValue());
        assertEquals("PUBLISHED", version.get("status"));
        assertEquals("FL10", ledger.get("filmNo"));

        var rows = styles(ledger);
        assertEquals(2, rows.size());
        assertEquals(1L, ((Number) rows.get(0).get("styleId")).longValue());
        assertEquals(1, ((Number) rows.get(0).get("effectiveVersionNo")).intValue());
        assertEquals(101L, ((Number) rows.get(0).get("effectiveVersionId")).longValue());
        assertEquals(1, ((Number) rows.get(0).get("availableCopyCount")).intValue());
        assertEquals(1, ((Number) rows.get(0).get("availablePlateCount")).intValue());
        assertEquals(2L, ((Number) rows.get(1).get("styleId")).longValue());
        assertEquals(2, ((Number) rows.get(1).get("effectiveVersionNo")).intValue());
        assertEquals(1, ((Number) rows.get(1).get("availableCopyCount")).intValue());
        assertEquals(1, ((Number) rows.get(1).get("availablePlateCount")).intValue());

        var summary = (Map<String, Object>) ledger.get("summary");
        assertEquals(2, ((Number) summary.get("styleCount")).intValue());
        assertEquals(2, ((Number) summary.get("availableCopyCount")).intValue());
        assertEquals(2, ((Number) summary.get("availablePlateCount")).intValue());
    }

    @Test
    void switchingProductDoesNotLeakRowsOrCounts() {
        var second = ledger(2);
        assertEquals(true, second.get("hasArchive"));
        var rows = styles(second);
        assertEquals(1, rows.size());
        assertEquals(3L, ((Number) rows.get(0).get("styleId")).longValue());
        assertEquals(1, ((Number) rows.get(0).get("effectiveVersionNo")).intValue());
        assertEquals(1, ((Number) rows.get(0).get("availableCopyCount")).intValue());
        assertEquals(1, ((Number) rows.get(0).get("availablePlateCount")).intValue());
        var summary = (Map<String, Object>) second.get("summary");
        assertEquals(1, ((Number) summary.get("styleCount")).intValue());
        assertEquals(1, ((Number) summary.get("availableCopyCount")).intValue());
        assertEquals(1, ((Number) summary.get("availablePlateCount")).intValue());

        assertEquals(2, styles(ledger(1)).size());
    }

    @Test
    void productWithoutMasterReturnsEmptyState() {
        var ledger = ledger(3);
        assertEquals(false, ledger.get("hasArchive"));
        assertNull(ledger.get("master"));
        assertNull(ledger.get("currentVersion"));
        assertEquals(List.of(), styles(ledger));
        var summary = (Map<String, Object>) ledger.get("summary");
        assertEquals(0, ((Number) summary.get("styleCount")).intValue());
        assertEquals(0, ((Number) summary.get("availableCopyCount")).intValue());
        assertEquals(0, ((Number) summary.get("availablePlateCount")).intValue());
    }

    @Test
    @SuppressWarnings("unchecked")
    void orphanDraftStylesAreListedEvenWithoutMaster() {
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,print_side,finish,mesh,status) VALUES"
                + "(4,'ST4','路线草稿',1,'9004','丝印','哑光',250,'DRAFT'),"
                + "(5,'ST5','无档草稿',3,'9005','柯印','亮光',200,'DRAFT')");
        try {
            var ledger = ledger(1);
            var rows = styles(ledger);
            assertEquals(3, rows.size());
            var orphan = rows.stream().filter(row -> ((Number) row.get("styleId")).longValue() == 4L)
                    .findFirst().orElseThrow();
            assertNull(orphan.get("effectiveVersionId"));
            assertNull(orphan.get("effectiveVersionNo"));
            assertEquals("DRAFT", orphan.get("status"));
            assertEquals("丝印", orphan.get("printSide"));
            assertEquals("哑光", orphan.get("finish"));
            assertEquals(250, ((Number) orphan.get("mesh")).intValue());
            assertEquals(0, ((Number) orphan.get("availableCopyCount")).intValue());
            var published = rows.stream().filter(row -> ((Number) row.get("styleId")).longValue() == 1L)
                    .findFirst().orElseThrow();
            assertEquals(1, ((Number) published.get("effectiveVersionNo")).intValue());
            assertEquals(101L, ((Number) published.get("effectiveVersionId")).longValue());
            var summary = (Map<String, Object>) ledger.get("summary");
            assertEquals(3, ((Number) summary.get("styleCount")).intValue());

            var withoutMaster = ledger(3);
            assertEquals(false, withoutMaster.get("hasArchive"));
            assertEquals(1, styles(withoutMaster).size());
            var draftOnly = styles(withoutMaster).getFirst();
            assertEquals(5L, ((Number) draftOnly.get("styleId")).longValue());
            assertEquals("DRAFT", draftOnly.get("status"));
            assertNull(draftOnly.get("effectiveVersionNo"));
            assertEquals("无档草稿", draftOnly.get("name"));
        } finally {
            db.update("DELETE FROM style WHERE style_id IN (4,5)");
        }
    }

    @Test
    void unknownProductIsRejected() {
        BusinessException error = assertThrows(BusinessException.class, () -> ledger(999));
        assertEquals(404, error.getCode());
    }
}
