package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.artwork.ResourceHistoryController;
import com.jjx.engineering.printing.artwork.ResourceHistoryQuery;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

import static com.jjx.engineering.printing.film.FilmVersionModels.EffectiveSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 色版行状态与生命周期（任务码 dev-20261208-122）：随机隔离 schema 上跑真实 SQL 与服务。
 * 覆盖：停用不动 film_style_current 指针与已发布快照、停用后新建路线不可选但历史仍可读、
 * 已出片/已晒版进入停用影响提示、作废不可逆且留痕、作废/停用后选择器与列表不再露出。
 * 只销毁自己的 schema；不启停服务、不写正式业务库。
 */
@Timeout(120)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_STYLE_LIFECYCLE_MYSQL", matches = "1")
class FilmStyleLifecycleMysqlTest {
    static final List<String> TABLES = List.of(
            "product", "style", "film", "film_style_rel", "film_master", "film_version", "film_style_current",
            "film_copy", "film_copy_style", "engineering_screen_plate", "engineering_routing",
            "engineering_routing_item", "engineering_resource_maintenance", "product_work_spec_version",
            "product_work_spec_item", "sys_attachment");

    static String schema;
    static JdbcTemplate admin, db;
    static TransactionTemplate tx;
    static FilmQuery query;
    static StyleDeletionRepository root;
    static StyleDisableImpactService impact;
    static FilmService films;
    static FilmEngineeringService engineering;
    static FilmVersionService versions;
    static org.mockito.MockedStatic<SecurityUtils> security;

    @BeforeAll static void migrate() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "jjx_film_style_lifecycle_test_" + suffix;
        admin = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        db = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:mysql://127.0.0.1:3306/" + schema + "?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        for (String table : TABLES) db.execute("CREATE TABLE " + table + " LIKE jjx_erp_db." + table);
        seed();

        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("lifecycle-test");
        query = new FilmQuery(db);
        root = new StyleDeletionRepository(db);
        var audit = new MaintenanceAuditRepository(db);
        impact = new StyleDisableImpactService(query, root, new DisableImpactCoordinator(audit), List.of(
                new FilmStyleDisableImpactProvider(query, new FilmStyleImpactRepository(db)),
                new ReadonlyStyleDisableImpactProvider("FILM_COPY", "实体片", query),
                new ReadonlyStyleDisableImpactProvider("SCREEN_PLATE", "网版", query),
                new ReadonlyStyleDisableImpactProvider("SPEC_VERSION", "规范", query),
                new RoutingStyleDisableImpactProvider(query, new RoutingStyleImpactRepository(db))));
        var numbers = mock(RedisSequenceService.class);
        when(numbers.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenReturn("ST-LIFECYCLE-TEST");
        films = new FilmService(db, numbers, query, root);
        engineering = new FilmEngineeringService(query, new FilmEngineeringRepository(db), new ObjectMapper());
        versions = new FilmVersionService(new FilmVersionRepository(db), new FilmVersionQuery(db),
                new FilmVersionSnapshot(new ObjectMapper()));
        tx = new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
    }

    static void seed() {
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES(1,'P1','产品一')");
        db.update("""
                INSERT INTO sys_attachment(id,biz_type,biz_id,file_name,file_path,file_type,upload_state,deleted) VALUES
                (9001,'film-style',1,'a.png','/tmp/a.png','image/png','BOUND',0),
                (9002,'film-style',2,'b.png','/tmp/b.png','image/png','BOUND',0),
                (9003,'film-style',3,'c.png','/tmp/c.png','image/png','BOUND',0),
                (9004,'film-style',4,'d.png','/tmp/d.png','image/png','BOUND',0),
                (9005,'film-style',5,'e.png','/tmp/e.png','image/png','BOUND',0),
                (9006,'film-style',6,'f.png','/tmp/f.png','image/png','BOUND',0),
                (9007,'film-style',7,'g.png','/tmp/g.png','image/png','BOUND',0)
                """);
        db.update("""
                INSERT INTO style(style_id,style_no,name,product_id,color_no,print_side,finish,mesh,image_file_id,status) VALUES
                (1,'ST-1','停用指针',1,'C1','SINGLE','GLOSS',200,9001,'ACTIVE'),
                (2,'ST-2','历史',1,'C2','SINGLE','GLOSS',200,9002,'ACTIVE'),
                (3,'ST-3','新路线',1,'C3','SINGLE','GLOSS',200,9003,'ACTIVE'),
                (4,'ST-4','已停用',1,'C4','SINGLE','GLOSS',200,9004,'DISABLED'),
                (5,'ST-5','已作废',1,'C5','SINGLE','GLOSS',200,9005,'VOID'),
                (6,'ST-6','影响提示',1,'C6','SINGLE','GLOSS',200,9006,'ACTIVE'),
                (7,'ST-7','作废留痕',1,'C7','SINGLE','GLOSS',200,9007,'ACTIVE')
                """);
        db.update("INSERT INTO film(film_id,film_no,name,status) VALUES"
                + "(10,'FL-10','产品一档案','ACTIVE'),(11,'FL-11','历史档案','ACTIVE')");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES"
                + "(10,1),(10,2),(10,3),(10,6),(10,7),(11,4),(11,5)");
        db.update("INSERT INTO film_master(master_id,product_id) VALUES(1,1)");
        String snapshot = """
                {"schemaVersion":1,"productId":1,"styles":[
                  {"styleId":1,"styleNo":"ST-1","name":"停用指针","productId":1,"colorNo":"C1","inkColor":"C1"},
                  {"styleId":2,"styleNo":"ST-2","name":"历史","productId":1,"colorNo":"C2","inkColor":"C2"},
                  {"styleId":3,"styleNo":"ST-3","name":"新路线","productId":1,"colorNo":"C3","inkColor":"C3"},
                  {"styleId":6,"styleNo":"ST-6","name":"影响提示","productId":1,"colorNo":"C6","inkColor":"C6"},
                  {"styleId":7,"styleNo":"ST-7","name":"作废留痕","productId":1,"colorNo":"C7","inkColor":"C7"}]}
                """;
        db.update("INSERT INTO film_version(version_id,master_id,version_no,status,content_snapshot) "
                + "VALUES(1,1,1,'PUBLISHED',?)", snapshot);
        db.update("""
                INSERT INTO film_style_current(style_id,master_id,version_id,changed_at,changed_by) VALUES
                (1,1,1,'2026-12-01 10:00:00.000','seed'),
                (2,1,1,'2026-12-01 10:00:00.000','seed'),
                (3,1,1,'2026-12-01 10:00:00.000','seed'),
                (6,1,1,'2026-12-01 10:00:00.000','seed'),
                (7,1,1,'2026-12-01 10:00:00.000','seed')
                """);
        db.update("INSERT INTO film_copy(copy_id,copy_no,film_id,status) VALUES"
                + "(30,'FC-30',10,'AVAILABLE'),(31,'FC-31',10,'AVAILABLE')");
        db.update("INSERT INTO film_copy_style(copy_id,style_id) VALUES(30,1),(30,2),(31,6)");
        db.update("""
                INSERT INTO engineering_screen_plate(plate_id,frame_id,plate_no,film_id,status,sources_json)
                VALUES(40,900,'PL-40',10,'RELEASED',
                  '[{"filmId":10,"styles":[{"styleId":1,"styleNo":"ST-1"},{"styleId":6,"styleNo":"ST-6"}]}]')
                """);
        db.update("INSERT INTO engineering_routing(routing_id,routing_code,routing_name,routing_version,"
                + "is_current,approve_status,product_id) VALUES(20,'RT-20','路线','V1',1,3,1)");
        db.update("INSERT INTO engineering_routing_item(detail_id,routing_id,process_name,major_category,"
                + "film_id,film_style_json) VALUES(30,20,'印刷','PRINT',10,"
                + "'{\"model\":\"FILM\",\"filmId\":10,\"styles\":[{\"styleId\":3,\"styleNo\":\"ST-3\"},"
                + "{\"styleId\":1,\"styleNo\":\"ST-1\"},{\"styleId\":6,\"styleNo\":\"ST-6\"}]}')");
    }

    @AfterAll static void dropSchema() {
        if (security != null) security.close();
        if (admin != null && schema != null && schema.matches("jjx_film_style_lifecycle_test_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    static String styleStatus(long styleId) {
        return db.queryForObject("SELECT status FROM style WHERE style_id=?", String.class, styleId);
    }

    static Map<String, Object> pointer(long styleId) {
        return db.queryForMap(
                "SELECT version_id,changed_at,changed_by FROM film_style_current WHERE style_id=?", styleId);
    }

    static String snapshot(long versionId) {
        return db.queryForObject("SELECT content_snapshot FROM film_version WHERE version_id=?", String.class, versionId);
    }

    @SuppressWarnings("unchecked")
    static Map<String, List<Map<String, Object>>> groups(Map<String, Object> preview) {
        Map<String, List<Map<String, Object>>> result = new LinkedHashMap<>();
        for (var group : (List<Map<String, Object>>) preview.get("groups"))
            result.put(Objects.toString(group.get("type")), (List<Map<String, Object>>) group.get("items"));
        return result;
    }

    @Test void disableKeepsEffectivePointerAndPublishedSnapshot() {
        Map<String, Object> pointerBefore = pointer(1);
        String snapshotBefore = snapshot(1);
        var revision = db.queryForObject("SELECT lock_version FROM style WHERE style_id=1", Integer.class);

        tx.execute(s -> impact.apply(1, new StyleDisableImpactService.Apply(
                "disable-style-1", revision, "订单结束停用", List.of())));

        assertEquals("DISABLED", styleStatus(1));
        assertEquals(pointerBefore, pointer(1));
        assertEquals(snapshotBefore, snapshot(1));
        assertEquals(1, db.queryForObject("SELECT lock_version FROM style WHERE style_id=1", Integer.class));
        var effective = versions.effectiveVersion(1, 1);
        assertEquals(1L, effective.versionId());
        assertEquals(EffectiveSource.POINTER, effective.source());
    }

    @Test void disabledStyleCannotEnterNewRouteBindingButHistoryStaysReadable() {
        var revision = db.queryForObject("SELECT lock_version FROM style WHERE style_id=3", Integer.class);
        tx.execute(s -> impact.apply(3, new StyleDisableImpactService.Apply(
                "disable-style-3", revision, "改版停用", List.of())));
        assertEquals("DISABLED", styleStatus(3));

        var error = assertThrows(BusinessException.class,
                () -> tx.execute(s -> engineering.capture(10, "[{\"styleId\":3}]")));
        assertTrue(error.getMessage().contains("停用或作废"));

        // 历史路线、历史档案关联与已发布版本快照都还能解释这一行。
        assertEquals(List.of(10L), query.filmIdsOfStyle(3));
        JsonNode content = (JsonNode) versions.detail(1, 1).get("content");
        assertEquals(5, content.path("styles").size());
        assertTrue(content.path("styles").toString().contains("\"styleId\":3"));
        assertTrue(String.valueOf(query.routingItem(30).get("filmStyleJson")).contains("\"styleId\": 3"));
    }

    @Test void impactPreviewListsIssuedCopiesAndPlatesAsReadonlyHints() {
        Map<String, List<Map<String, Object>>> groups = groups(impact.preview(6));
        assertEquals(1, groups.get("FILM_COPY").size());
        assertEquals(1, groups.get("SCREEN_PLATE").size());
        assertEquals(1, groups.get("ROUTING_ITEM").size());
        assertFalse(Boolean.TRUE.equals(groups.get("FILM_COPY").get(0).get("editable")));
        assertEquals(List.of("KEEP"), groups.get("SCREEN_PLATE").get(0).get("allowedActions"));
        // 档案组给出可 KEEP 的引用，停用不自动换绑。
        assertEquals(List.of("KEEP", "REBIND"), groups.get("FILM").get(0).get("allowedActions"));
    }

    @Test void voidIsTerminalWithAuditTrailAndKeepsPointer() {
        Map<String, Object> pointerBefore = pointer(7);
        String snapshotBefore = snapshot(1);

        var result = tx.execute(s -> films.voidStyle(7, new FilmCommands.VoidStyle(0, "客户取消该色")));
        assertEquals(FilmEngineeringQuery.STYLE_VOID, result.get("status"));
        assertEquals("VOID", styleStatus(7));
        assertEquals(pointerBefore, pointer(7));
        assertEquals(snapshotBefore, snapshot(1));
        assertEquals(1L, versions.effectiveVersion(1, 7).versionId());

        // 作废后不可再启用、不可重复作废、不可编辑。
        assertThrows(BusinessException.class,
                () -> tx.execute(s -> films.activateStyle(7, new FilmCommands.Activate(1, null))));
        assertThrows(BusinessException.class,
                () -> tx.execute(s -> films.voidStyle(7, new FilmCommands.VoidStyle(1, "再次作废"))));

        // 记录可查：资源履历白名单接受 STYLE，记录谁、何时、原因。
        var controller = new ResourceHistoryController(new ResourceHistoryQuery(db));
        var data = controller.history("STYLE", 7, 1, 20).getData();
        @SuppressWarnings("unchecked")
        var records = (List<Map<String, Object>>) data.get("records");
        assertEquals(1, records.size());
        assertEquals("VOID", records.get(0).get("actionType"));
        assertEquals("lifecycle-test", records.get(0).get("operator"));
        assertEquals("客户取消该色", records.get(0).get("description"));
        assertEquals("ACTIVE", records.get(0).get("beforeStatus"));
        assertEquals("VOID", records.get(0).get("afterStatus"));
        assertNotNull(records.get(0).get("operateTime"));
    }

    @Test void voidedStyleIsHiddenFromBindingsAndStylePage() {
        assertThrows(BusinessException.class,
                () -> tx.execute(s -> engineering.capture(11, "[{\"styleId\":5}]")));
        assertThrows(BusinessException.class, () -> tx.execute(s -> films.create(new FilmCommands.Create(
                "TEST-FILM", "测试档案", null,
                List.of(new FilmCommands.StyleInput(5L, null, null, null, null, null, null, null, null, null,
                        null, null, null, null)), null))));

        var page = new PrintChainQuery(db).stylePage(1L, null, null, 50, 0);
        assertTrue(page.stream().noneMatch(row -> ((Number) row.get("styleId")).longValue() == 5L));
        assertTrue(page.stream().noneMatch(row -> ((Number) row.get("styleId")).longValue() == 4L));
        // 历史关联仍可读，不因作废删除记录。
        assertEquals(List.of(11L), query.filmIdsOfStyle(5));
        assertEquals(List.of(11L), query.filmIdsOfStyle(4));
    }

    @Test void disableImpactRejectsVoidedAndRepeatedDisable() {
        assertThrows(BusinessException.class, () -> impact.preview(5));
        assertThrows(BusinessException.class, () -> impact.apply(5,
                new StyleDisableImpactService.Apply("disable-void-5", 0, "作废后停用", List.of())));
        assertThrows(BusinessException.class, () -> impact.apply(4,
                new StyleDisableImpactService.Apply("disable-disabled-4", 0, "重复停用", List.of())));
    }
}
