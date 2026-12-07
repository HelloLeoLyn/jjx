package com.jjx.engineering.printing.film;

import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 随机隔离 schema 上执行真实迁移 455，验证旧档案回填、发布唯一与冻结身份；结束仅销毁自己的 schema。 */
@EnabledIfEnvironmentVariable(named = "JJX_FILM_VERSION_SCHEMA_MYSQL", matches = "1")
class FilmVersionMysqlTest {
    static String schema;
    static JdbcTemplate admin;
    static JdbcTemplate db;
    static TransactionTemplate tx;
    static FilmVersionService service;
    static org.mockito.MockedStatic<SecurityUtils> security;

    @BeforeAll static void migrate() throws Exception {
        schema = "jjx_film_version_test_" + UUID.randomUUID().toString().replace("-", "");
        admin = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        for (String table : List.of("product", "film", "style", "film_style_rel", "sys_attachment"))
            admin.execute("CREATE TABLE " + schema + "." + table + " LIKE jjx_erp_db." + table);
        db = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/" + schema + "?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        // 旧档案基线：product1 两档案（同产品），product2 单档案，product3 单档案但样式无图，film12 跨产品，film13 无样式。
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES"
            + "(1,'P1','产品一'),(2,'P2','产品二'),(3,'P3','产品三')");
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,status) VALUES"
            + "(1,'ST1','正面',1,'RED','ACTIVE'),(2,'ST2','背面',1,'BLUE','ACTIVE'),"
            + "(3,'ST3','另一产品',2,'GREEN','ACTIVE'),(4,'ST4','缺图样式',3,'BLACK','ACTIVE')");
        db.update("INSERT INTO film(film_id,film_no,name,status) VALUES"
            + "(10,'FL10','档案十','ACTIVE'),(11,'FL11','档案十一','ACTIVE'),(12,'FL12','跨产品档案','ACTIVE'),"
            + "(13,'FL13','空档案','ACTIVE'),(14,'FL14','档案十四','ACTIVE'),(15,'FL15','档案十五','ACTIVE')");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,1),(10,2),(14,1),(14,2),(11,3),(12,1),(12,3),(15,4)");
        db.update("INSERT INTO sys_attachment(id,biz_type,biz_id,file_name,file_path,file_type,upload_state,deleted) VALUES"
            + "(9001,'film-style',1,'a.png','/tmp/a.png','image/png','BOUND',0),"
            + "(9002,'film-style',2,'b.png','/tmp/b.png','image/png','BOUND',0),"
            + "(9003,'film-style',3,'c.png','/tmp/c.png','image/png','BOUND',0)");
        db.update("UPDATE style SET image_file_id=9001 WHERE style_id=1");
        db.update("UPDATE style SET image_file_id=9002 WHERE style_id=2");
        db.update("UPDATE style SET image_file_id=9003 WHERE style_id=3");
        Path migration = migrationFile();
        for (int run = 0; run < 2; run++)
            try (var connection = db.getDataSource().getConnection()) {
                ScriptUtils.executeSqlScript(connection, new FileSystemResource(migration));
            }
        tx = new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("migration-test");
        service = new FilmVersionService(new FilmVersionRepository(db), new FilmVersionQuery(db),
            new FilmVersionSnapshot(new com.fasterxml.jackson.databind.ObjectMapper()));
    }

    static Path migrationFile() {
        List<String> files = List.of("jjx-docs/sql/migrations/455_film_version_foundation.sql",
            "jjx-docs/sql/migrations/applied/455_film_version_foundation.sql");
        for (Path base : List.of(Path.of(System.getProperty("jjx.repo.root", ".")), Path.of(".."), Path.of(".")))
            for (String file : files) {
                Path path = base.resolve(file).normalize();
                if (Files.isRegularFile(path)) return path;
            }
        throw new IllegalStateException("找不到迁移文件 455_film_version_foundation.sql");
    }

    @AfterAll static void dropSchema() {
        if (security != null) security.close();
        if (admin != null && schema != null && schema.matches("jjx_film_version_test_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    long master(long productId) {
        return db.queryForObject("SELECT master_id FROM film_master WHERE product_id=?", Long.class, productId);
    }

    long version(long legacyFilmId) {
        return db.queryForObject("SELECT version_id FROM film_version WHERE legacy_film_id=?", Long.class, legacyFilmId);
    }

    @Test void backfillCreatesOneMasterPerSingleProductOnly() {
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM film_master", Integer.class));
        assertEquals(List.of(1L, 2L, 3L), db.queryForList("SELECT product_id FROM film_master ORDER BY product_id", Long.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM film_master WHERE product_id NOT IN (SELECT product_id FROM product)", Integer.class));
    }

    @Test void backfillImportsEveryFilmOnceWithoutGuessingStatus() {
        assertEquals(4, db.queryForObject("SELECT COUNT(*) FROM film_version", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM film_version WHERE legacy_film_id IN (12,13)", Integer.class));
        assertEquals("PUBLISHED", db.queryForObject("SELECT status FROM film_version WHERE legacy_film_id=11", String.class));
        assertEquals(List.of("DRAFT", "DRAFT"), db.queryForList(
            "SELECT status FROM film_version WHERE master_id=? ORDER BY version_no", String.class, master(1)));
        assertEquals(List.of(1, 2), db.queryForList(
            "SELECT version_no FROM film_version WHERE master_id=? ORDER BY version_no", Integer.class, master(1)));
        assertEquals("DRAFT", db.queryForObject("SELECT status FROM film_version WHERE legacy_film_id=15", String.class));
    }

    @Test void snapshotKeepsFrozenStyleContentFromLegacyRows() throws Exception {
        var content = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
            db.queryForObject("SELECT content_snapshot FROM film_version WHERE legacy_film_id=11", String.class));
        assertEquals(2, content.path("productId").asLong());
        assertEquals(11, content.path("sourceFilm").path("filmId").asLong());
        assertEquals(1, content.path("styles").size());
        assertEquals(3, content.path("styles").get(0).path("styleId").asLong());
        assertEquals("GREEN", content.path("styles").get(0).path("inkColor").asText());
        assertEquals("ST3", content.path("styles").get(0).path("styleNo").asText());
    }

    @Test void rerunKeepsLegacyTablesAndVersionIdentityStable() {
        assertEquals(6, db.queryForObject("SELECT COUNT(*) FROM film", Integer.class));
        assertEquals(4, db.queryForObject("SELECT COUNT(*) FROM style", Integer.class));
        assertEquals(8, db.queryForObject("SELECT COUNT(*) FROM film_style_rel", Integer.class));
        assertEquals("ACTIVE", db.queryForObject("SELECT status FROM film WHERE film_id=10", String.class));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM style WHERE status='ACTIVE' AND product_id=1", Integer.class));
    }

    @Test void onlyOnePublishedVersionPerMasterAndStatusIsChecked() {
        long masterId = master(2);
        assertThrows(DataIntegrityViolationException.class, () -> db.update(
            "INSERT INTO film_version(master_id,version_no,status,content_snapshot,create_by) VALUES(?,?,?,?,?)",
            masterId, 99, "PUBLISHED", "{}", "test"));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> db.update(
            "INSERT INTO film_version(master_id,version_no,status,content_snapshot,create_by) VALUES(?,?,?,?,?)",
            masterId, 100, "UNKNOWN", "{}", "test"));
        assertThrows(DataIntegrityViolationException.class, () -> db.update(
            "INSERT INTO film_master(product_id) VALUES(2)"));
    }

    @Test void serviceFreezesMigratedPublishedVersionByExplicitIdentity() {
        long published = version(11);
        var frozen = tx.execute(s -> service.freezeVersion(2, published, List.of(3L)));
        assertEquals(FilmVersionSnapshot.MODEL, frozen.path("model").asText());
        assertEquals(published, frozen.path("versionId").asLong());
        assertEquals(2, frozen.path("productId").asLong());
        assertEquals(1, frozen.path("versionNo").asInt());
        assertEquals("ST3", frozen.path("styles").get(0).path("styleNo").asText());
        assertThrows(com.jjx.common.exception.BusinessException.class,
            () -> tx.execute(s -> service.freezeVersion(2, published, List.of(1L))));
    }

    @Test void migratedDraftCannotBeFrozenAndStaysUnpublishedPerMaster() {
        long draft = version(10);
        assertThrows(com.jjx.common.exception.BusinessException.class,
            () -> tx.execute(s -> service.freezeVersion(1, draft, List.of(1L))));
        assertEquals(0, db.queryForObject(
            "SELECT COUNT(*) FROM film_version WHERE master_id=? AND status='PUBLISHED'", Integer.class, master(1)));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM film_version WHERE master_id=?", Integer.class, master(1)));
    }

    @Test void migratedSnapshotProtectsItsAttachmentReferences() {
        assertTrue(new FilmVersionQuery(db).referencesAttachment(9003L));
        assertTrue(new FilmVersionQuery(db).referencesAttachment(9001L));
        assertFalse(new FilmVersionQuery(db).referencesAttachment(9999L));
        assertEquals(2L, service.list(1, 1, 20).get("total"));
    }
}
