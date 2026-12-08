package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.product.service.RoutingFilmFreezeService;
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
 * 路线冻结与选择器（任务码 dev-20261208-151）：隔离 schema + 真实迁移，
 * 覆盖停用/作废拒绝、草稿未定版拦截、选择器只列有效行并带生效版本、定版后受影响路线只读清单。
 */
@Timeout(120)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_GUARD_MYSQL", matches = "1")
class RoutingFilmGuardMysqlTest {
    static final List<String> BASE_TABLES = List.of("product", "film", "style", "film_style_rel", "sys_attachment",
        "engineering_routing", "engineering_routing_item");
    static String schema;
    static JdbcTemplate admin, db;
    static TransactionTemplate tx;
    static FilmVersionService versionService;
    static RoutingFilmFreezeService freezeService;
    static FilmRouteStyleService routeStyleService;
    static FilmAffectedRouteQuery affectedRoutes;
    static final ObjectMapper json = new ObjectMapper();

    @BeforeAll
    static void migrate() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "jjx_film_guard_test_" + suffix;
        admin = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        db = schemaDb(schema);
        run(db, "455_film_version_foundation.sql");
        run(db, "460_film_style_effective_pointer.sql");
        var repository = new FilmVersionRepository(db);
        var query = new FilmVersionQuery(db);
        var snapshot = new FilmVersionSnapshot(json);
        versionService = new FilmVersionService(repository, query, snapshot);
        var chains = new PrintChainQuery(db);
        freezeService = new RoutingFilmFreezeService(versionService, repository, snapshot, chains, json);
        routeStyleService = new FilmRouteStyleService(new FilmRouteStyleQuery(db), chains, json);
        affectedRoutes = new FilmAffectedRouteQuery(db);
        tx = new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
    }

    @BeforeEach
    void seed() {
        db.execute("SET FOREIGN_KEY_CHECKS=0");
        for (String table : List.of("film_style_current", "film_version", "film_master", "film_style_rel",
                "film", "style", "sys_attachment", "product", "engineering_routing", "engineering_routing_item"))
            db.update("DELETE FROM " + table);
        db.execute("SET FOREIGN_KEY_CHECKS=1");
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES(1,'P1','产品一')");
        db.update("INSERT INTO film(film_id,film_no,name,status) VALUES(10,'FL10','菲林A','ACTIVE')");
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,print_side,finish,mesh,status,image_file_id) VALUES"
            + "(1,'ST1','覆黑',1,'9001','丝印','哑光',300,'ACTIVE',9001),"
            + "(2,'ST2','停用行',1,'9002','丝印','哑光',300,'DISABLED',9002),"
            + "(3,'ST3','作废行',1,'9003','丝印','哑光',300,'VOID',9003),"
            + "(4,'ST4','从未发布',1,'9004','丝印','哑光',300,'ACTIVE',9004),"
            + "(5,'ST5','烫金',1,'9005','烫金','亮光',250,'ACTIVE',9005),"
            + "(6,'ST6','草稿行',1,'9006','丝印','哑光',300,'DRAFT',9006)");
        for (long id = 1; id <= 6; id += 1)
            db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,?)", id);
        for (long id = 9001; id <= 9006; id += 1)
            db.update("INSERT INTO sys_attachment(id,biz_type,biz_id,file_name,file_path,file_type,deleted,upload_state)"
                + " VALUES(?,'film-style',?,?,?,'image/png',0,'BOUND')", id, id - 9000, "s" + id + ".png", "/tmp/" + id);
        db.update("INSERT INTO film_master(master_id,product_id,revision) VALUES(1,1,0)");
        db.update("INSERT INTO film_version(version_id,master_id,version_no,status,content_snapshot) VALUES"
                + "(100,1,1,'PUBLISHED',?),(200,1,2,'SUPERSEDED',?),(300,1,3,'DRAFT',?)",
            content("覆黑", "烫金"), content("覆黑", "烫金"), content("覆黑改", "烫金"));
        db.update("INSERT INTO film_style_current(style_id,master_id,version_id) VALUES"
            + "(1,1,100),(2,1,100),(3,1,100),(5,1,200)");
        db.update("INSERT INTO engineering_routing(routing_id,routing_code,routing_name,product_id,routing_version,approve_status) VALUES"
            + "(100,'RT100','待审路线',1,'V1',2),(101,'RT101','已批路线',1,'V1',3),(102,'RT102','草稿路线',1,'V1',1)");
        db.update("INSERT INTO engineering_routing_item(routing_id,process_name,major_category,process_category,film_style_json) VALUES"
            + "(100,'印刷','PRINT','MAIN',?),(101,'印刷','PRINT','MAIN',?),(102,'印刷','PRINT','MAIN',?)",
            styleJson(1), styleJson(1), styleJson(1));
    }

    static String styleJson(long styleId) {
        return "{\"model\":\"STYLE\",\"styles\":[{\"styleId\":" + styleId + "}]}";
    }

    static String content(String firstName, String secondName) {
        return "{\"schemaVersion\":1,\"productId\":1,\"sourceFilm\":{\"filmId\":10,\"filmNo\":\"FL10\",\"filmName\":\"菲林A\"},"
            + "\"styles\":["
            + row(1, "ST1", firstName, "9001") + ","
            + row(2, "ST2", "停用行", "9002") + ","
            + row(3, "ST3", "作废行", "9003") + ","
            + row(5, "ST5", secondName, "9005") + "]}";
    }

    static String row(long styleId, String styleNo, String name, String colorNo) {
        return "{\"styleId\":" + styleId + ",\"styleNo\":\"" + styleNo + "\",\"name\":\"" + name
            + "\",\"productId\":1,\"colorNo\":\"" + colorNo + "\",\"printSide\":\"丝印\",\"finish\":null,"
            + "\"mesh\":300,\"imageFileId\":" + (9000 + styleId) + ",\"revision\":0,\"inkColor\":\"" + colorNo + "\"}";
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

    @AfterAll
    static void dropSchema() {
        if (admin != null && schema != null && schema.matches("jjx_film_guard_test_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    static BusinessException error(Runnable action) {
        return assertThrows(BusinessException.class, action::run);
    }

    @Test
    void disabledOrVoidStyleCannotFreeze() {
        var disabled = error(() -> tx.execute(s -> freezeService.freeze(1, 2, 10L)));
        assertEquals(422, disabled.getCode());
        assertTrue(disabled.getMessage().contains("停用或作废"));

        var voided = error(() -> tx.execute(s -> freezeService.freeze(1, 3, 10L)));
        assertEquals(422, voided.getCode());
        assertTrue(voided.getMessage().contains("停用或作废"));
    }

    @Test
    void draftUnpublishedChangeBlocksFreezeAndApproval() {
        var stored = tx.execute(s -> versionService.freezeVersion(1, 100, List.of(1L)));
        var blocked = error(() -> tx.execute(s -> freezeService.freeze(1, 1, 10L)));
        assertEquals("该色版有未定版修改，请先定版发布再提交路线", blocked.getMessage());
        var preview = error(() -> freezeService.choose(1, 1));
        assertEquals("该色版有未定版修改，请先定版发布再提交路线", preview.getMessage());
        var approval = error(() -> tx.execute(s -> freezeService.verify(1, 100, 1,
            stored.toString(), 10L)));
        assertEquals("该色版有未定版修改，请先定版发布再提交路线", approval.getMessage());
    }

    @Test
    void unchangedDraftRowDoesNotBlockFreeze() {
        var frozen = tx.execute(s -> freezeService.freeze(1, 5, 10L));
        assertEquals(200, frozen.versionId());
        assertEquals("烫金", frozen.version().path("styles").get(0).path("name").asText());
    }

    @Test
    void selectorOnlyListsActivePublishedStylesWithEffectiveVersion() {
        var page = routeStyleService.page(1L, null, 1, 20);
        @SuppressWarnings("unchecked")
        var records = (List<Map<String, Object>>) page.get("records");
        assertEquals(List.of(1L, 5L), records.stream().map(row -> ((Number) row.get("styleId")).longValue()).toList());
        assertEquals(1, ((Number) records.get(0).get("effectiveVersionNo")).intValue());
        assertEquals(2, ((Number) records.get(1).get("effectiveVersionNo")).intValue());
        assertEquals(10L, ((Number) records.get(0).get("filmId")).longValue());
        assertEquals(2, ((Number) page.get("total")).intValue());
        assertEquals(List.of(), ((List<?>) routeStyleService.page(1L, "不存在的关键字", 1, 20).get("records")));
    }

    @Test
    void affectedRoutesOnlyPendingOrApproved() {
        var rows = affectedRoutes.byStyleIds(List.of(1L));
        assertEquals(List.of(100L, 101L), rows.stream().map(row -> ((Number) row.get("routingId")).longValue()).toList());
        assertEquals(2L, ((Number) rows.get(0).get("approveStatus")).longValue());
        assertEquals(3L, ((Number) rows.get(1).get("approveStatus")).longValue());
        assertEquals(List.of(), affectedRoutes.byStyleIds(List.of(5L)));
    }
}
