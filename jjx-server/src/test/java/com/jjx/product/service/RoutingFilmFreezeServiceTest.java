package com.jjx.product.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.film.PrintChainQuery;
import com.jjx.engineering.printing.film.FilmVersionQuery;
import com.jjx.engineering.printing.film.FilmVersionRepository;
import com.jjx.engineering.printing.film.FilmVersionService;
import com.jjx.engineering.printing.film.FilmVersionSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.DriverManager;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 路线印刷行按唯一样式推导并冻结菲林版本（任务码 dev-20261207-004）。
 * 连接内临时表遮蔽正式表，不读写正式业务行；多候选/无有效版本必须阻断。
 */
@EnabledIfEnvironmentVariable(named = "JJX_ROUTING_FILM_FREEZE_MYSQL", matches = "1")
class RoutingFilmFreezeServiceTest {
    SingleConnectionDataSource source;
    JdbcTemplate db;
    TransactionTemplate tx;
    RoutingFilmFreezeService service;

    @BeforeEach
    void setup() throws Exception {
        source = new SingleConnectionDataSource(DriverManager.getConnection(
            "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")), true);
        db = new JdbcTemplate(source);
        for (String table : List.of("product", "film_master", "film_version", "film_style_current", "style",
                "film", "film_style_rel"))
            db.execute("DROP TEMPORARY TABLE IF EXISTS " + table);
        db.execute("CREATE TEMPORARY TABLE product(product_id BIGINT NOT NULL PRIMARY KEY)");
        db.execute("""
            CREATE TEMPORARY TABLE film_master(
                master_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, product_id BIGINT NOT NULL,
                revision INT NOT NULL DEFAULT 0, create_by VARCHAR(64) NULL, create_time DATETIME(3) NULL,
                update_by VARCHAR(64) NULL, update_time DATETIME(3) NULL,
                UNIQUE KEY uk_film_master_product(product_id))
            """);
        // 故意不加 uk_film_version_active：测试多候选时允许同主档两条 PUBLISHED。
        db.execute("""
            CREATE TEMPORARY TABLE film_version(
                version_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, master_id BIGINT NOT NULL,
                version_no INT NOT NULL, status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
                content_snapshot JSON NOT NULL, revision INT NOT NULL DEFAULT 0, legacy_film_id BIGINT NULL,
                create_by VARCHAR(64) NULL, create_time DATETIME(3) NULL, update_by VARCHAR(64) NULL,
                update_time DATETIME(3) NULL, published_by VARCHAR(64) NULL, published_time DATETIME(3) NULL,
                UNIQUE KEY uk_film_version_number(master_id,version_no))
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
        db.update("INSERT INTO product VALUES(100)");
        db.update("""
            INSERT INTO style(style_id,style_no,name,product_id,color_no,print_side,finish,mesh,image_file_id,status)
            VALUES(1,'ST1','正面',100,'RED','SINGLE',NULL,200,9001,'ACTIVE'),
                  (2,'ST2','背面',100,'BLUE','SINGLE',NULL,200,9002,'ACTIVE')
            """);
        db.update("INSERT INTO film(film_id,film_no,name,design_file_id,status) VALUES(10,'FL10','设计档案',9010,'ACTIVE')");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,1),(10,2)");
        db.update("INSERT INTO film_master(product_id) VALUES(100)");
        var mapper = new ObjectMapper();
        var versions = new FilmVersionService(new FilmVersionRepository(db), new FilmVersionQuery(db),
            new FilmVersionSnapshot(mapper));
        service = new RoutingFilmFreezeService(versions, new FilmVersionRepository(db),
            new FilmVersionSnapshot(mapper), new PrintChainQuery(db), mapper);
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
    }

    @AfterEach
    void cleanup() {
        if (source != null) source.destroy();
    }

    private long masterId() {
        return db.queryForObject("SELECT master_id FROM film_master WHERE product_id=100", Long.class);
    }

    private String content(long productId, long styleId) {
        return "{\"schemaVersion\":1,\"productId\":" + productId
            + ",\"sourceFilm\":{\"filmId\":10,\"filmNo\":\"FL10\",\"filmName\":\"设计档案\",\"designFileId\":9010}"
            + ",\"styles\":[{\"styleId\":" + styleId + ",\"styleNo\":\"ST" + styleId + "\",\"name\":\"样式" + styleId
            + "\",\"productId\":" + productId + ",\"colorNo\":\"RED\",\"printSide\":\"SINGLE\",\"finish\":null,"
            + "\"mesh\":200,\"imageFileId\":900" + styleId + ",\"revision\":1,\"inkColor\":\"RED\"}]}";
    }

    private long version(long no, String status, long styleId) {
        db.update("INSERT INTO film_version(master_id,version_no,status,content_snapshot) VALUES(?,?,?,?)",
            masterId(), no, status, content(100, styleId));
        return db.queryForObject("SELECT version_id FROM film_version WHERE master_id=? AND version_no=?",
            Long.class, masterId(), no);
    }

    @Test
    void uniquePublishedVersionIsDerivedAndFrozenWithVersionIdentity() {
        long versionId = version(1, "PUBLISHED", 1);
        var choice = service.choose(100, 1);
        assertEquals(versionId, choice.versionId());
        assertEquals(1, choice.versionNo());
        var frozen = tx.execute(status -> service.freeze(100, 1, null));
        assertNotNull(frozen);
        assertEquals(versionId, frozen.versionId());
        assertEquals(1, frozen.versionNo());
        assertEquals("FILM_VERSION", frozen.version().path("model").asText());
        assertEquals(versionId, frozen.version().path("versionId").asLong());
        assertEquals(1, frozen.version().path("styles").size());
        assertEquals(1, frozen.version().path("styles").get(0).path("styleId").asLong());
        // 兼容旧消费方的 FILM 形状仍带档案身份与冻结样式，并携带版本身份。
        assertEquals("FILM", frozen.styles().path("model").asText());
        assertEquals(10, frozen.styles().path("filmId").asLong());
        assertEquals("FL10", frozen.styles().path("filmNo").asText());
        assertEquals(versionId, frozen.styles().path("versionId").asLong());
        assertEquals(1, frozen.styles().path("versionNo").asInt());
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM film_version WHERE status<>'PUBLISHED'", Integer.class));
    }

    @Test
    void versionNoIsNotWrittenToDatabaseByPreview() {
        version(1, "PUBLISHED", 1);
        service.choose(100, 1);
        service.choose(100, 1);
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM film_version", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM film_version WHERE status<>'PUBLISHED'", Integer.class));
    }

    @Test
    void missingPublishedVersionBlocksWithClearMessage() {
        version(1, "DRAFT", 1);
        var error = assertThrows(BusinessException.class, () -> service.choose(100, 1));
        assertTrue(error.getMessage().contains("没有已发布菲林版本"), error.getMessage());
        assertThrows(BusinessException.class, () -> tx.execute(status -> service.freeze(100, 1, null)));
    }

    @Test
    void missingMasterBlocks() {
        db.update("DELETE FROM film_master WHERE product_id=100");
        var error = assertThrows(BusinessException.class, () -> service.choose(100, 1));
        assertTrue(error.getMessage().contains("尚未建立菲林主档"), error.getMessage());
    }

    @Test
    void styleOutsidePublishedVersionBlocks() {
        version(1, "PUBLISHED", 1);
        var error = assertThrows(BusinessException.class, () -> service.choose(100, 2));
        assertTrue(error.getMessage().contains("没有已发布菲林版本"), error.getMessage());
    }

    @Test
    void multiplePublishedCandidatesBlockInsteadOfGuessing() {
        version(1, "PUBLISHED", 1);
        version(2, "PUBLISHED", 1);
        var error = assertThrows(BusinessException.class, () -> service.choose(100, 1));
        assertTrue(error.getMessage().contains("命中 2 个已发布菲林版本"), error.getMessage());
        assertThrows(BusinessException.class, () -> tx.execute(status -> service.freeze(100, 1, null)));
    }

    @Test
    void verifyUsesTheStoredVersionAndNeverFollowsANewerOne() {
        long first = version(1, "PUBLISHED", 1);
        var frozen = tx.execute(status -> service.freeze(100, 1, null));
        assertEquals(first, frozen.versionId());
        // 冻结后主档发布新版本：审批复核仍按行上旧版本，不被追新。
        version(2, "PUBLISHED", 1);
        db.update("UPDATE film_version SET status='SUPERSEDED' WHERE status='PUBLISHED' AND version_id<>?", first);
        var verified = tx.execute(status -> service.verify(100, first, 1, frozen.version().toString(), null));
        assertEquals(first, verified.versionId());
        assertEquals(1, verified.versionNo());
    }

    @Test
    void verifyRejectsTamperedStoredSnapshot() {
        version(1, "PUBLISHED", 1);
        var frozen = tx.execute(status -> service.freeze(100, 1, null));
        ObjectNode tampered = frozen.version().deepCopy();
        tampered.put("versionNo", 99);
        var error = assertThrows(BusinessException.class,
            () -> tx.execute(status -> service.verify(100, frozen.versionId(), 1, tampered.toString(), null)));
        assertTrue(error.getMessage().contains("内容已变化"), error.getMessage());
        assertThrows(BusinessException.class,
            () -> tx.execute(status -> service.verify(100, frozen.versionId(), 1, null, null)));
    }

    @Test
    void materialOutputWithoutProductCannotFreeze() {
        var error = assertThrows(BusinessException.class, () -> service.choose(0, 1));
        assertTrue(error.getMessage().contains("物料产出路线"), error.getMessage());
    }
}
