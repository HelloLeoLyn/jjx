package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.product.service.RoutingFilmFreezeService;
import com.jjx.system.utils.SecurityUtils;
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
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.jjx.engineering.printing.film.FilmVersionModels.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 色版行级生效指针（任务码 dev-20261208-016）：三个随机隔离 schema 上跑真实迁移 455/460 与服务，
 * 验证首次发布全指 V1、只改一个样式时仅该行换版、快照不变、路线按行取版本、迁移幂等与 PUBLISHED 回填。
 * 只销毁自己的 schema；不启停服务、不写正式业务库。
 */
@Timeout(120)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_POINTER_MYSQL", matches = "1")
class FilmStyleEffectivePointerMysqlTest {
    static final List<String> BASE_TABLES = List.of("product", "film", "style", "film_style_rel", "sys_attachment");
    static String mainSchema, backfillSchema, fallbackSchema;
    static JdbcTemplate admin, db, backfillDb, fallbackDb;
    static TransactionTemplate tx;
    static FilmVersionService service;
    static RoutingFilmFreezeService routing;
    static org.mockito.MockedStatic<SecurityUtils> security;
    static long v1, v2;
    static Map<Long, Long> pointersV1, pointersV2;
    static LocalDateTime style1ChangedAtV1;
    static String v1Snapshot, v2Snapshot;

    @BeforeAll static void migrate() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        mainSchema = "jjx_film_pointer_test_" + suffix;
        backfillSchema = "jjx_film_pointer_backfill_" + suffix;
        fallbackSchema = "jjx_film_pointer_fallback_" + suffix;
        admin = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        for (String schema : List.of(mainSchema, backfillSchema, fallbackSchema))
            admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");

        db = schemaDb(mainSchema);
        run(db, "455_film_version_foundation.sql");
        run(db, "460_film_style_effective_pointer.sql");
        seedMain(db);
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("pointer-test");
        var json = new ObjectMapper();
        service = new FilmVersionService(new FilmVersionRepository(db), new FilmVersionQuery(db),
            new FilmVersionSnapshot(json));
        routing = new RoutingFilmFreezeService(service, new FilmVersionRepository(db),
            new FilmVersionSnapshot(json), new PrintChainQuery(db), json);
        tx = new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));

        // 首次发布：V1 含样式 1/2/3，指针应全部指向 V1。
        tx.execute(s -> service.createMaster(1));
        var draft1 = tx.execute(s -> service.create(1, new Draft(10L, List.of(1L, 2L, 3L), 0)));
        v1 = draft1.versionId();
        tx.execute(s -> service.publish(1, v1, new Revision(draft1.revision())));
        pointersV1 = pointers(db);
        style1ChangedAtV1 = db.queryForObject(
            "SELECT changed_at FROM film_style_current WHERE style_id=1", LocalDateTime.class);
        v1Snapshot = snapshotOf(db, v1);

        // 只改样式 3 再发布 V2：1/2 应继续指 V1，只有 3 指 V2。
        db.update("UPDATE style SET color_no='YELLOW' WHERE style_id=3");
        int revision = db.queryForObject("SELECT revision FROM film_master WHERE product_id=1", Integer.class);
        var draft2 = tx.execute(s -> service.create(1, new Draft(10L, List.of(1L, 2L, 3L), revision)));
        v2 = draft2.versionId();
        tx.execute(s -> service.publish(1, v2, new Revision(draft2.revision())));
        pointersV2 = pointers(db);
        v2Snapshot = snapshotOf(db, v2);

        // 回填 schema：先有 PUBLISHED + DRAFT 版本，再跑迁移 460（两遍），只回填 PUBLISHED 样式。
        backfillDb = schemaDb(backfillSchema);
        run(backfillDb, "455_film_version_foundation.sql");
        seedVersions(backfillDb);
        run(backfillDb, "460_film_style_effective_pointer.sql");
        run(backfillDb, "460_film_style_effective_pointer.sql");

        // 回退 schema：指针存在后删除，验证读接口回退 PUBLISHED 而不是抛 500。
        fallbackDb = schemaDb(fallbackSchema);
        run(fallbackDb, "455_film_version_foundation.sql");
        seedVersions(fallbackDb);
        run(fallbackDb, "460_film_style_effective_pointer.sql");
        fallbackDb.update("DELETE FROM film_style_current");
    }

    static JdbcTemplate schemaDb(String schema) {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/" + schema + "?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        for (String table : BASE_TABLES)
            jdbc.execute("CREATE TABLE " + table + " LIKE jjx_erp_db." + table);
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

    static void seedMain(JdbcTemplate jdbc) {
        jdbc.update("INSERT INTO product(product_id,product_code,product_name) VALUES(1,'P1','产品一')");
        jdbc.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,print_side,finish,mesh,"
            + "image_file_id,status) VALUES"
            + "(1,'ST1','正面',1,'RED','SINGLE','GLOSS',200,9001,'ACTIVE'),"
            + "(2,'ST2','背面',1,'BLUE','DOUBLE','MATTE',300,9002,'ACTIVE'),"
            + "(3,'ST3','侧面',1,'GREEN','SINGLE','GLOSS',250,9003,'ACTIVE')");
        jdbc.update("INSERT INTO film(film_id,film_no,name,status) VALUES(10,'FL10','设计档案','ACTIVE')");
        jdbc.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,1),(10,2),(10,3)");
        jdbc.update("INSERT INTO sys_attachment(id,biz_type,biz_id,file_name,file_path,file_type,upload_state,deleted) VALUES"
            + "(9001,'film-style',1,'a.png','/tmp/a.png','image/png','BOUND',0),"
            + "(9002,'film-style',2,'b.png','/tmp/b.png','image/png','BOUND',0),"
            + "(9003,'film-style',3,'c.png','/tmp/c.png','image/png','BOUND',0)");
    }

    static void seedVersions(JdbcTemplate jdbc) {
        jdbc.update("INSERT INTO product(product_id,product_code,product_name) VALUES(1,'P1','产品一')");
        jdbc.update("INSERT INTO film_master(master_id,product_id) VALUES(1,1)");
        jdbc.update("INSERT INTO film_version(master_id,version_no,status,content_snapshot) VALUES(1,1,'PUBLISHED',?)",
            content(1, 1, 2, 3));
        jdbc.update("INSERT INTO film_version(master_id,version_no,status,content_snapshot) VALUES(1,2,'DRAFT',?)",
            content(1, 9));
    }

    static String content(long productId, long... styleIds) {
        var styles = new StringBuilder();
        for (long styleId : styleIds) {
            if (styles.length() > 0) styles.append(',');
            styles.append("{\"styleId\":").append(styleId).append(",\"styleNo\":\"ST").append(styleId)
                .append("\",\"name\":\"样式").append(styleId).append("\",\"productId\":").append(productId)
                .append(",\"colorNo\":\"C").append(styleId).append("\",\"inkColor\":\"C").append(styleId).append("\"}");
        }
        return "{\"schemaVersion\":1,\"productId\":" + productId + ",\"styles\":[" + styles + "]}";
    }

    static Map<Long, Long> pointers(JdbcTemplate jdbc) {
        Map<Long, Long> result = new LinkedHashMap<>();
        for (var row : jdbc.queryForList("SELECT style_id,version_id FROM film_style_current ORDER BY style_id"))
            result.put(((Number) row.get("style_id")).longValue(), ((Number) row.get("version_id")).longValue());
        return result;
    }

    static String snapshotOf(JdbcTemplate jdbc, long versionId) {
        return jdbc.queryForObject("SELECT content_snapshot FROM film_version WHERE version_id=?", String.class, versionId);
    }

    @AfterAll static void dropSchemas() {
        if (security != null) security.close();
        if (admin != null)
            for (String schema : List.of(mainSchema, backfillSchema, fallbackSchema)) {
                if (schema != null && schema.matches("jjx_film_pointer_(test|backfill|fallback)_[0-9a-f]{32}"))
                    admin.execute("DROP DATABASE " + schema);
            }
    }

    @Test void firstPublishPointsEveryStyleToTheFirstVersion() {
        assertEquals(Map.of(1L, v1, 2L, v1, 3L, v1), pointersV1);
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM film_style_current", Integer.class));
    }

    @Test void secondPublishMovesOnlyTheChangedStyleRow() {
        assertEquals(Map.of(1L, v1, 2L, v1, 3L, v2), pointersV2);
        assertEquals(v2, db.queryForObject(
            "SELECT version_id FROM film_style_current WHERE style_id=3", Long.class));
        assertEquals("pointer-test", db.queryForObject(
            "SELECT changed_by FROM film_style_current WHERE style_id=3", String.class));
        assertNotNull(db.queryForObject("SELECT changed_at FROM film_style_current WHERE style_id=3", LocalDateTime.class));
        // 未换版的行不刷新换版时间。
        assertEquals(style1ChangedAtV1, db.queryForObject(
            "SELECT changed_at FROM film_style_current WHERE style_id=1", LocalDateTime.class));
        assertEquals(1, db.queryForObject(
            "SELECT master_id FROM film_style_current WHERE style_id=1", Integer.class));
    }

    @Test void publishedSnapshotsRemainImmutable() {
        assertEquals(v1Snapshot, snapshotOf(db, v1));
        assertEquals(v2Snapshot, snapshotOf(db, v2));
        assertEquals("SUPERSEDED", db.queryForObject(
            "SELECT status FROM film_version WHERE version_id=?", String.class, v1));
        assertEquals("PUBLISHED", db.queryForObject(
            "SELECT status FROM film_version WHERE version_id=?", String.class, v2));
        assertEquals(3, db.queryForObject(
            "SELECT JSON_LENGTH(content_snapshot,'$.styles') FROM film_version WHERE version_id=?", Integer.class, v1));
    }

    @Test void routeChoosesAndFreezesByRowPointer() {
        assertEquals(v1, routing.choose(1, 1).versionId());
        assertEquals(v1, routing.choose(1, 2).versionId());
        assertEquals(v2, routing.choose(1, 3).versionId());
        var frozen = tx.execute(s -> routing.freeze(1, 3, null));
        assertNotNull(frozen);
        assertEquals(v2, frozen.versionId());
        assertEquals(2, frozen.versionNo());
        assertEquals(1, frozen.version().path("styles").size());
        assertEquals("YELLOW", frozen.version().path("styles").get(0).path("inkColor").asText());
        // 未变的样式冻结时仍取 V1，不追最新版本。
        var frozenV1 = tx.execute(s -> routing.freeze(1, 1, null));
        assertEquals(v1, frozenV1.versionId());
        assertEquals("RED", frozenV1.version().path("styles").get(0).path("inkColor").asText());
    }

    @Test void effectiveReadInterfaceReturnsPointerVersion() {
        var effective = service.effectiveVersion(1, 3);
        assertEquals(v2, effective.versionId());
        assertEquals(2, effective.versionNo());
        assertEquals(EffectiveSource.POINTER, effective.source());
        assertEquals(EffectiveSource.POINTER, service.effectiveVersion(1, 1).source());
    }

    @Test void migrationRerunKeepsEffectivePointers() throws Exception {
        run(db, "460_film_style_effective_pointer.sql");
        assertEquals(pointersV2, pointers(db));
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM film_style_current", Integer.class));
    }

    @Test void pointerTableHasIndexAndVersionForeignKey() {
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM information_schema.STATISTICS WHERE"
            + " TABLE_SCHEMA=DATABASE() AND TABLE_NAME='film_style_current'"
            + " AND INDEX_NAME='idx_film_style_current_version'", Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS WHERE"
            + " CONSTRAINT_SCHEMA=DATABASE() AND TABLE_NAME='film_style_current'"
            + " AND CONSTRAINT_NAME='fk_film_style_current_version' AND CONSTRAINT_TYPE='FOREIGN KEY'", Integer.class));
    }

    @Test void backfillOnlyUsesCurrentPublishedVersion() {
        // 两遍迁移后仍是 3 行，PUBLISHED 的样式 1/2/3 回填到 V1；草稿里的样式 9 不回填。
        assertEquals(3, backfillDb.queryForObject("SELECT COUNT(*) FROM film_style_current", Integer.class));
        assertEquals(0, backfillDb.queryForObject(
            "SELECT COUNT(*) FROM film_style_current WHERE style_id=9", Integer.class));
        assertEquals(List.of(1L, 2L, 3L), backfillDb.queryForList(
            "SELECT style_id FROM film_style_current ORDER BY style_id", Long.class));
        assertEquals(0, backfillDb.queryForObject(
            "SELECT COUNT(*) FROM film_style_current WHERE version_id<>"
                + "(SELECT version_id FROM film_version WHERE status='PUBLISHED')", Integer.class));
        assertEquals("migration460", backfillDb.queryForObject(
            "SELECT changed_by FROM film_style_current WHERE style_id=1", String.class));
    }

    @Test void missingPointerFallsBackToPublishedVersionWithoutError() {
        var fallbackService = new FilmVersionService(new FilmVersionRepository(fallbackDb),
            new FilmVersionQuery(fallbackDb), new FilmVersionSnapshot(new ObjectMapper()));
        var effective = fallbackService.effectiveVersion(1, 1);
        assertEquals(1L, effective.versionId());
        assertEquals(1, effective.versionNo());
        assertEquals(EffectiveSource.PUBLISHED_FALLBACK, effective.source());
        // 回退不写指针。
        assertEquals(0, fallbackDb.queryForObject("SELECT COUNT(*) FROM film_style_current", Integer.class));
    }
}
