package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

import static com.jjx.engineering.printing.film.FilmVersionModels.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 连接内临时表遮蔽同名正式表，验证主档唯一、版本序号、发布不覆盖与冻结身份；不读写正式业务行。 */
@EnabledIfEnvironmentVariable(named = "JJX_FILM_VERSION_MYSQL", matches = "1")
class FilmVersionServiceTest {
    SingleConnectionDataSource source;
    JdbcTemplate db;
    TransactionTemplate tx;
    FilmVersionService service;
    FilmVersionQuery query;
    org.mockito.MockedStatic<SecurityUtils> security;

    @BeforeEach void setup() throws Exception {
        source = new SingleConnectionDataSource(DriverManager.getConnection(
            "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")), true);
        db = new JdbcTemplate(source);
        for (String table : List.of("product", "film_master", "film_version", "film_style_current", "style",
                "film", "film_style_rel", "sys_attachment"))
            db.execute("DROP TEMPORARY TABLE IF EXISTS " + table);
        db.execute("""
            CREATE TEMPORARY TABLE product(product_id BIGINT NOT NULL PRIMARY KEY)
            """);
        db.execute("""
            CREATE TEMPORARY TABLE film_master(
                master_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, product_id BIGINT NOT NULL,
                revision INT NOT NULL DEFAULT 0, create_by VARCHAR(64) NULL, create_time DATETIME(3) NULL,
                update_by VARCHAR(64) NULL, update_time DATETIME(3) NULL,
                UNIQUE KEY uk_film_master_product(product_id))
            """);
        db.execute("""
            CREATE TEMPORARY TABLE film_version(
                version_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, master_id BIGINT NOT NULL,
                version_no INT NOT NULL, status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
                content_snapshot JSON NOT NULL, revision INT NOT NULL DEFAULT 0, legacy_film_id BIGINT NULL,
                active_master_id BIGINT GENERATED ALWAYS AS (CASE WHEN status='PUBLISHED' THEN master_id ELSE NULL END) STORED,
                create_by VARCHAR(64) NULL, create_time DATETIME(3) NULL, update_by VARCHAR(64) NULL,
                update_time DATETIME(3) NULL, published_by VARCHAR(64) NULL, published_time DATETIME(3) NULL,
                UNIQUE KEY uk_film_version_number(master_id,version_no),
                UNIQUE KEY uk_film_version_active(active_master_id),
                UNIQUE KEY uk_film_version_legacy(legacy_film_id))
            """);
        db.execute("""
            CREATE TEMPORARY TABLE film_style_current(
                style_id BIGINT NOT NULL PRIMARY KEY, master_id BIGINT NOT NULL, version_id BIGINT NOT NULL,
                changed_at DATETIME(3) NULL, changed_by VARCHAR(64) NULL)
            """);
        db.execute("""
            CREATE TEMPORARY TABLE style(
                style_id BIGINT NOT NULL PRIMARY KEY, style_no VARCHAR(64) NULL, name VARCHAR(200) NULL,
                product_id BIGINT NULL, color_no VARCHAR(64) NULL, print_side VARCHAR(32) NULL, print_options JSON NULL,
                finish VARCHAR(64) NULL, mesh INT NULL, image_file_id BIGINT NULL, status VARCHAR(24) NULL,
                lock_version INT NOT NULL DEFAULT 0)
            """);
        db.execute("""
            CREATE TEMPORARY TABLE film(
                film_id BIGINT NOT NULL PRIMARY KEY, film_no VARCHAR(64) NULL, name VARCHAR(200) NULL,
                design_file_id BIGINT NULL, design_source_json JSON NULL, status VARCHAR(24) NULL,
                lock_version INT NOT NULL DEFAULT 0)
            """);
        db.execute("CREATE TEMPORARY TABLE film_style_rel(film_id BIGINT NOT NULL, style_id BIGINT NOT NULL,"
            + " PRIMARY KEY(film_id,style_id))");
        db.execute("""
            CREATE TEMPORARY TABLE sys_attachment(
                id BIGINT NOT NULL PRIMARY KEY, biz_type VARCHAR(32) NULL, biz_id BIGINT NULL,
                file_type VARCHAR(64) NULL, deleted TINYINT(1) NOT NULL DEFAULT 0, upload_state VARCHAR(24) NULL)
            """);
        db.update("INSERT INTO product VALUES(100),(200)");
        db.update("""
            INSERT INTO style(style_id,style_no,name,product_id,color_no,print_side,finish,mesh,image_file_id,status)
            VALUES(1,'ST1','正面',100,'RED','SINGLE',NULL,NULL,9001,'ACTIVE'),
                  (2,'ST2','背面',100,'BLUE','SINGLE',NULL,NULL,9002,'ACTIVE'),
                  (3,'ST3','他产品',200,'GREEN','SINGLE',NULL,NULL,9003,'ACTIVE')
            """);
        db.update("""
            INSERT INTO film(film_id,film_no,name,design_file_id,status) VALUES
                (10,'FL10','设计档案',9010,'ACTIVE'),(11,'FL11','停用档案',NULL,'DISABLED')
            """);
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,1),(10,2),(11,3)");
        db.update("""
            INSERT INTO sys_attachment(id,biz_type,biz_id,file_type,deleted,upload_state) VALUES
                (9001,'film-style',1,'image/png',0,'BOUND'),(9002,'film-style',2,'image/png',0,'BOUND'),
                (9003,'film-style',3,'image/png',0,'BOUND'),(9010,'print_film',10,'application/pdf',0,'BOUND')
            """);
        query = new FilmVersionQuery(db);
        service = new FilmVersionService(new FilmVersionRepository(db), query, new FilmVersionSnapshot(new ObjectMapper()));
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("version-test");
    }

    @AfterEach void cleanup() {
        if (security != null) security.close();
        if (source != null) source.destroy();
    }

    Master master(long productId) { return tx.execute(s -> service.createMaster(productId)); }

    Master masterRow(long productId) {
        return tx.execute(s -> new FilmVersionRepository(db).master(productId, false));
    }

    Version create(long productId, Long filmId, List<Long> styleIds, int expectedMasterRevision) {
        return tx.execute(s -> service.create(productId,
            new Draft(filmId, styleIds, expectedMasterRevision)));
    }

    @Test void masterIsUniquePerProductAndRejectsUnknownProduct() {
        Master first = master(100);
        Master again = master(100);
        assertEquals(first.masterId(), again.masterId());
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM film_master WHERE product_id=100", Integer.class));
        assertThrows(BusinessException.class, () -> master(999));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM film_master WHERE product_id=999", Integer.class));
    }

    @Test void createStoresExplicitSnapshotForSelectedStyles() {
        Master master = master(100);
        Version version = create(100, 10L, List.of(2L, 1L), master.revision());
        assertEquals(1, version.versionNo());
        assertEquals(Status.DRAFT, version.status());
        var content = new FilmVersionSnapshot(new ObjectMapper()).parse(version.contentSnapshot());
        assertEquals(100, content.path("productId").asLong());
        assertEquals(10, content.path("sourceFilm").path("filmId").asLong());
        assertEquals(2, content.path("styles").size());
        assertEquals(1, content.path("styles").get(0).path("styleId").asLong());
        assertEquals("RED", content.path("styles").get(0).path("inkColor").asText());
        assertEquals(1, masterRow(100).revision());
    }

    @Test void createRejectsForeignDuplicateAndInactiveStyles() {
        Master master = master(100);
        assertThrows(BusinessException.class, () -> create(100, null, List.of(3L), master.revision()));
        assertThrows(BusinessException.class, () -> create(100, null, List.of(1L, 1L), masterRow(100).revision()));
        assertThrows(BusinessException.class, () -> create(100, null, List.of(), masterRow(100).revision()));
        db.update("UPDATE style SET status='DRAFT' WHERE style_id=2");
        assertThrows(BusinessException.class, () -> create(100, null, List.of(1L, 2L), masterRow(100).revision()));
        db.update("UPDATE style SET status='ACTIVE', image_file_id=NULL WHERE style_id=2");
        assertThrows(BusinessException.class, () -> create(100, null, List.of(1L, 2L), masterRow(100).revision()));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM film_version", Integer.class));
    }

    @Test void createRejectsStaleMasterRevision() {
        Master master = master(100);
        create(100, null, List.of(1L), master.revision());
        assertThrows(BusinessException.class, () -> create(100, null, List.of(2L), master.revision()));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM film_version", Integer.class));
    }

    @Test void draftUpdateUsesVersionRevisionAndPublishedContentIsImmutable() {
        Master master = master(100);
        Version first = create(100, 10L, List.of(1L), master.revision());
        Version updated = tx.execute(s -> service.update(100, first.versionId(),
            new Draft(10L, List.of(1L, 2L), first.revision())));
        assertEquals(first.revision() + 1, updated.revision());
        var content = new FilmVersionSnapshot(new ObjectMapper()).parse(updated.contentSnapshot());
        assertEquals(2, content.path("styles").size());
        Version published = tx.execute(s -> service.publish(100, first.versionId(), new Revision(updated.revision())));
        assertEquals(Status.PUBLISHED, published.status());
        assertThrows(BusinessException.class, () -> tx.execute(s -> service.update(100, first.versionId(),
            new Draft(10L, List.of(1L), published.revision()))));
        assertEquals(2, db.queryForObject("SELECT JSON_LENGTH(content_snapshot,'$.styles')"
            + " FROM film_version WHERE version_id=?", Integer.class, first.versionId()));
    }

    @Test void publishKeepsOnePublishedVersionPerMaster() {
        Master master = master(100);
        Version first = create(100, 10L, List.of(1L), master.revision());
        tx.execute(s -> service.publish(100, first.versionId(), new Revision(first.revision())));
        Version second = create(100, 10L, List.of(2L), masterRow(100).revision());
        tx.execute(s -> service.publish(100, second.versionId(), new Revision(second.revision())));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM film_version WHERE status='PUBLISHED'", Integer.class));
        assertEquals("SUPERSEDED", db.queryForObject(
            "SELECT status FROM film_version WHERE version_id=?", String.class, first.versionId()));
        assertEquals(second.versionId(), db.queryForObject(
            "SELECT version_id FROM film_version WHERE status='PUBLISHED'", Long.class));
    }

    @Test void publishRejectsDraftWhoseStylesChangedAfterSave() {
        Master master = master(100);
        Version first = create(100, 10L, List.of(1L), master.revision());
        db.update("UPDATE style SET name='改过的正面' WHERE style_id=1");
        assertThrows(BusinessException.class,
            () -> tx.execute(s -> service.publish(100, first.versionId(), new Revision(first.revision()))));
        assertEquals("DRAFT", db.queryForObject(
            "SELECT status FROM film_version WHERE version_id=?", String.class, first.versionId()));
    }

    @Test void freezeSelectsOnlyRequestedStylesFromCurrentPublishedVersion() {
        Master master = master(100);
        Version first = create(100, 10L, List.of(1L, 2L), master.revision());
        tx.execute(s -> service.publish(100, first.versionId(), new Revision(first.revision())));
        var frozen = tx.execute(s -> service.freezeCurrent(100, List.of(2L)));
        assertEquals(FilmVersionSnapshot.MODEL, frozen.path("model").asText());
        assertEquals(first.versionId(), frozen.path("versionId").asLong());
        assertEquals(1, frozen.path("styles").size());
        assertEquals(2, frozen.path("styles").get(0).path("styleId").asLong());
        assertEquals("BLUE", frozen.path("styles").get(0).path("inkColor").asText());
        assertThrows(BusinessException.class, () -> tx.execute(s -> service.freezeCurrent(100, List.of(3L))));
    }

    @Test void freezeHistoricalVersionNeverFollowsLatest() {
        Master master = master(100);
        Version first = create(100, 10L, List.of(1L), master.revision());
        tx.execute(s -> service.publish(100, first.versionId(), new Revision(first.revision())));
        Version second = create(100, 10L, List.of(2L), masterRow(100).revision());
        tx.execute(s -> service.publish(100, second.versionId(), new Revision(second.revision())));
        var frozen = tx.execute(s -> service.freezeVersion(100, first.versionId(), List.of(1L)));
        assertEquals(first.versionId(), frozen.path("versionId").asLong());
        assertEquals("RED", frozen.path("styles").get(0).path("inkColor").asText());
        assertThrows(BusinessException.class, () -> tx.execute(s -> service.freezeVersion(100, first.versionId(), List.of(2L))));
    }

    @Test void freezeRequiresPublishedVersionAndRejectsDrafts() {
        master(100);
        assertThrows(BusinessException.class, () -> tx.execute(s -> service.freezeCurrent(100, List.of(1L))));
        Master master = masterRow(100);
        Version draft = create(100, 10L, List.of(1L), master.revision());
        assertThrows(BusinessException.class, () -> tx.execute(s -> service.freezeVersion(100, draft.versionId(), List.of(1L))));
    }

    @Test void listDetailAndAttachmentReferencesUseVersionHistory() {
        Master master = master(100);
        Version first = create(100, 10L, List.of(1L), master.revision());
        Version second = create(100, 10L, List.of(2L), masterRow(100).revision());
        Map<String, Object> page = service.list(100, 1, 20);
        assertEquals(2L, page.get("total"));
        assertEquals(2, ((List<?>) page.get("records")).size());
        var detail = service.detail(100, second.versionId());
        assertTrue(detail.containsKey("content"));
        assertThrows(BusinessException.class, () -> service.detail(200, second.versionId()));
        assertEquals(0L, service.list(999, 1, 20).get("total"));
        assertEquals(List.of(), service.list(999, 1, 20).get("records"));
        assertFalse(query.referencesAttachment(9003L));
        assertTrue(query.referencesAttachment(9001L));
        assertTrue(query.referencesAttachment(9010L));
        assertFalse(query.referencesAttachment(null));
        db.update("DELETE FROM film_style_rel WHERE style_id=1");
        assertTrue(query.referencesAttachment(9001L));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM film_version", Integer.class));
        assertNotEquals(first.versionId(), second.versionId());
    }
}
