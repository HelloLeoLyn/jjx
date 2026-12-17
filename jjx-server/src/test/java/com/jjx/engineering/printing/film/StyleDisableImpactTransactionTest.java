package com.jjx.engineering.printing.film;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.DriverManager;
import java.util.*;

/** MySQL真实SQL与事务；全部同名临时表遮蔽正式表，不改业务数据。 */
@EnabledIfEnvironmentVariable(named = "JJX_DISABLE_IMPACT_MYSQL_TEST", matches = "1")
class StyleDisableImpactTransactionTest {
    SingleConnectionDataSource ds;
    JdbcTemplate db;
    TransactionTemplate tx;
    FilmQuery query;
    StyleDisableImpactService service;
    StyleDeletionRepository root;
    FilmService films;
    org.mockito.MockedStatic<SecurityUtils> security;

    @BeforeEach
    void setup() throws Exception {
        ds =
                new SingleConnectionDataSource(
                        DriverManager.getConnection(
                                "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                                System.getenv().getOrDefault("DB_USER", "root"),
                                System.getenv().getOrDefault("DB_PASS", "123456")),
                        true);
        db = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        query = new FilmQuery(db);
        root = new StyleDeletionRepository(db);
        db.execute(
                "CREATE TEMPORARY TABLE style(style_id BIGINT AUTO_INCREMENT PRIMARY KEY,style_no VARCHAR(64),name"
                    + " VARCHAR(100),status VARCHAR(24),lock_version INT DEFAULT 0,product_id"
                    + " BIGINT,image_file_id BIGINT,color_no VARCHAR(100),ink_no"
                    + " VARCHAR(100),ink_material_id BIGINT,print_side VARCHAR(20), print_options JSON NULL,finish"
                    + " VARCHAR(100),mesh INT,create_by VARCHAR(64),create_time"
                    + " DATETIME(3),update_by VARCHAR(64),update_time DATETIME(3)) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE film(film_id BIGINT PRIMARY KEY,film_no VARCHAR(64),name"
                    + " VARCHAR(100),status VARCHAR(24),lock_version INT DEFAULT 0,update_by"
                    + " VARCHAR(64),update_time DATETIME(3)) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE film_style_rel(film_id BIGINT,style_id BIGINT,create_by"
                    + " VARCHAR(64),create_time DATETIME(3),PRIMARY KEY(film_id,style_id))"
                    + " ENGINE=InnoDB");
        db.execute("CREATE TEMPORARY TABLE product(product_id BIGINT PRIMARY KEY,machine_model VARCHAR(64),product_status INT) ENGINE=InnoDB");
        db.execute("CREATE TEMPORARY TABLE sys_attachment(id BIGINT PRIMARY KEY,biz_type VARCHAR(50),biz_id BIGINT,file_type VARCHAR(100),deleted INT,upload_state VARCHAR(24)) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE film_copy(copy_id BIGINT PRIMARY KEY,copy_no"
                    + " VARCHAR(64),film_id BIGINT,status VARCHAR(24),location VARCHAR(100))"
                    + " ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE film_copy_style(copy_id BIGINT,style_id BIGINT)"
                    + " ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE engineering_screen_plate(plate_id BIGINT PRIMARY"
                    + " KEY,plate_no VARCHAR(64),film_id BIGINT,status VARCHAR(24),sources_json"
                    + " JSON) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE product_work_spec_version(id BIGINT PRIMARY KEY,version_no"
                    + " VARCHAR(64),status VARCHAR(24),product_id BIGINT) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE product_work_spec_item(spec_version_id BIGINT,resource_type"
                    + " VARCHAR(24),snapshot_json JSON) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE engineering_routing(routing_id BIGINT PRIMARY"
                    + " KEY,routing_code VARCHAR(64),routing_version VARCHAR(24),is_current"
                    + " INT,approve_status INT) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE engineering_routing_item(detail_id BIGINT PRIMARY"
                    + " KEY,routing_id BIGINT,process_name VARCHAR(100),film_id"
                    + " BIGINT,film_style_json JSON,print_requirements JSON,update_time"
                    + " DATETIME(3)) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE engineering_resource_maintenance(id BIGINT AUTO_INCREMENT"
                    + " PRIMARY KEY,resource_type VARCHAR(32),resource_id BIGINT,action_type"
                    + " VARCHAR(32),before_status VARCHAR(24),after_status VARCHAR(24),description"
                    + " VARCHAR(500),operator VARCHAR(64),operate_time DATETIME(3) DEFAULT"
                    + " CURRENT_TIMESTAMP(3),request_id VARCHAR(64) UNIQUE,request_hash"
                    + " CHAR(64),batch_request_id VARCHAR(64),result_snapshot"
                    + " JSON,INDEX(batch_request_id)) ENGINE=InnoDB");
        db.update(
                "INSERT INTO style(style_id,style_no,name,status,product_id,color_no,mesh)"
                    + " VALUES(1,'ST1','旧样式','ACTIVE',7,'RED',100),(2,'ST2','同档案','ACTIVE',7,'BLUE',200),(3,'ST3','替代','ACTIVE',7,'GREEN',300),(4,'ST4','停用','DISABLED',7,'BLACK',100),(5,'ST5','无产品','ACTIVE',NULL,'WHITE',100),(6,'ST6','异产品','ACTIVE',8,'YELLOW',100)");
        db.update(
                "INSERT INTO film(film_id,film_no,name,status)"
                    + " VALUES(10,'F10','多样式','ACTIVE'),(11,'F11','单样式','ACTIVE')");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,1),(10,2),(11,1)");
        db.update("INSERT INTO product VALUES(7,'MODEL-7',1),(8,'MODEL-8',1)");
        db.update("INSERT INTO sys_attachment VALUES(70,'film-style',7,'image/png',0,'BOUND'),(80,'film-style',8,'image/png',0,'BOUND')");
        db.update("INSERT INTO engineering_routing VALUES(20,'R20','V1',0,1),(21,'R21','V1',1,3)");
        String snapshot =
                "{\"model\":\"FILM\",\"filmId\":10,\"styles\":[{\"styleId\":1,\"styleNo\":\"ST1\",\"name\":\"旧样式\",\"mesh\":100}]}";
        String requirements =
                "{\"meshMin\":88,\"meshMax\":99,\"tensionMin\":22,\"styles\":[{\"styleId\":1,\"styleNo\":\"ST1\",\"inkColor\":\"RED\"}]}";
        db.update(
                "INSERT INTO engineering_routing_item"
                    + " VALUES(30,20,'印刷',10,?,?,NOW(3)),(31,21,'印刷',10,?,?,NOW(3))",
                snapshot,
                requirements,
                snapshot,
                requirements);
        service =
                new StyleDisableImpactService(
                        query,
                        root,
                        new DisableImpactCoordinator(new MaintenanceAuditRepository(db)),
                        List.of(
                                new FilmStyleDisableImpactProvider(
                                        query, new FilmStyleImpactRepository(db)),
                                new ReadonlyStyleDisableImpactProvider("FILM_COPY", "实体片", query),
                                new ReadonlyStyleDisableImpactProvider("SCREEN_PLATE", "网版", query),
                                new ReadonlyStyleDisableImpactProvider("SPEC_VERSION", "规范", query),
                                new RoutingStyleDisableImpactProvider(
                                        query, new RoutingStyleImpactRepository(db))));
        var numbers = mock(RedisSequenceService.class);
        when(numbers.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenReturn("ST-ROUTE-TEST");
        films = new FilmService(db, numbers, query, root);
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("disable-test");
    }

    @AfterEach
    void cleanup() {
        if (security != null) security.close();
        if (ds != null) ds.destroy();
    }

    StyleDisableImpactService.Item item(String type, long id, String action, Long target) {
        return new StyleDisableImpactService.Item(type, id, action, target);
    }

    StyleDisableImpactService.Apply input(
            String request, List<StyleDisableImpactService.Item> extra) {
        var rows = new ArrayList<StyleDisableImpactService.Item>();
        rows.add(item("FILM", 11, "REBIND", 3L));
        rows.addAll(extra);
        return new StyleDisableImpactService.Apply(request, 0, "换用正确样式", rows);
    }

    Map<String, Object> apply(StyleDisableImpactService.Apply input) {
        return tx.execute(s -> service.apply(1, input));
    }

    @Test
    void approvedRouteKeepAndFilmRebindCommitAndAllAuditsShareBatch() {
        String original =
                db.queryForObject(
                        "SELECT film_style_json FROM engineering_routing_item WHERE detail_id=31",
                        String.class);
        apply(input("keep-approved", List.of(item("ROUTING_ITEM", 31, "KEEP", null))));
        assertEquals(
                "DISABLED",
                db.queryForObject("SELECT status FROM style WHERE style_id=1", String.class));
        assertEquals(List.of(3L), query.styleIdsOfFilms(List.of(11L)));
        assertEquals(
                original,
                db.queryForObject(
                        "SELECT film_style_json FROM engineering_routing_item WHERE detail_id=31",
                        String.class));
        assertEquals(
                5,
                db.queryForObject(
                        "SELECT COUNT(*) FROM engineering_resource_maintenance WHERE"
                            + " batch_request_id='keep-approved'",
                        Integer.class));
        assertEquals(
                1,
                db.queryForObject(
                        "SELECT COUNT(*) FROM engineering_resource_maintenance WHERE"
                            + " request_id='keep-approved'",
                        Integer.class));
    }

    @Test
    void duplicateAfterSuccessReturnsReceiptAndDifferentBodyConflicts() {
        var input = input("retry", List.of());
        var first = apply(input);
        var second = apply(input);
        var audit = DisableImpactSupport.parse(db.queryForObject(
                "SELECT result_snapshot FROM engineering_resource_maintenance WHERE resource_type='FILM' AND resource_id=11", String.class));
        assertEquals(1, audit.path("before").path("styleId").asInt());
        assertEquals(3, audit.path("after").path("styleId").asInt());
        assertEquals(
                DisableImpactSupport.parse(MaintenanceAuditRepository.json(first)),
                DisableImpactSupport.parse(MaintenanceAuditRepository.json(second)));
        assertEquals(
                5,
                db.queryForObject(
                        "SELECT COUNT(*) FROM engineering_resource_maintenance", Integer.class));
        var altered = new StyleDisableImpactService.Apply("retry", 0, "其它原因", input.items());
        assertEquals(409, assertThrows(BusinessException.class, () -> apply(altered)).getCode());
    }

    @Test
    void readonlyRouteRebindAndUnselectedMandatoryFilmAreRejected() {
        assertThrows(
                BusinessException.class,
                () -> apply(input("bad-route", List.of(item("ROUTING_ITEM", 31, "REBIND", 2L)))));
        assertThrows(
                BusinessException.class,
                () -> apply(new StyleDisableImpactService.Apply("missing", 0, "原因", List.of())));
        assertEquals("ACTIVE", query.style(1).get("status"));
    }

    @Test
    void productlessDisabledForeignAndAlreadyLinkedTargetsAreRejected() {
        for (long id : List.of(1L, 4L, 5L, 6L))
            assertThrows(
                    BusinessException.class,
                    () ->
                            apply(
                                    new StyleDisableImpactService.Apply(
                                            "invalid-" + id,
                                            0,
                                            "原因",
                                            List.of(item("FILM", 11, "REBIND", id)))));
        assertThrows(
                BusinessException.class,
                () -> apply(input("linked", List.of(item("FILM", 10, "REBIND", 2L)))));
    }

    @Test
    void auditFailureRollsBackStatusFilmAndRouteChanges() {
        db.execute("ALTER TABLE engineering_resource_maintenance MODIFY resource_type VARCHAR(4)");
        assertThrows(
                org.springframework.dao.DataAccessException.class,
                () ->
                        apply(
                                input(
                                        "audit-failure",
                                        List.of(item("ROUTING_ITEM", 30, "REBIND", 2L)))));
        assertEquals("ACTIVE", query.style(1).get("status"));
        assertEquals(List.of(1L), query.styleIdsOfFilms(List.of(11L)));
        assertEquals(
                1,
                StyleDisableImpactService.parse(query.routingItem(30).get("filmStyleJson"))
                        .path("styles")
                        .get(0)
                        .path("styleId")
                        .asInt());
        assertEquals(
                0,
                db.queryForObject(
                        "SELECT COUNT(*) FROM engineering_resource_maintenance", Integer.class));
    }

    @Test
    void draftRouteRebindPreservesIndependentMeshAndTension() {
        apply(input("route", List.of(item("ROUTING_ITEM", 30, "REBIND", 2L))));
        var row = query.routingItem(30);
        var requirements = StyleDisableImpactService.parse(row.get("printRequirements"));
        assertEquals(
                2,
                StyleDisableImpactService.parse(row.get("filmStyleJson"))
                        .path("styles")
                        .get(0)
                        .path("styleId")
                        .asInt());
        assertEquals(88, requirements.path("meshMin").asInt());
        assertEquals(99, requirements.path("meshMax").asInt());
        assertEquals(22, requirements.path("tensionMin").asInt());
    }

    @Test
    void filmAndItsDraftRouteCanRebindTogetherToNewAssociation() {
        db.update("UPDATE engineering_routing_item SET film_id=11 WHERE detail_id=30");
        var candidates = service.candidates(1, "ROUTING_ITEM", 30, "", 1, 20, 3L);
        assertEquals(1L, candidates.get("total"));
        apply(input("film-and-route", List.of(item("ROUTING_ITEM", 30, "REBIND", 3L))));
        assertEquals(List.of(3L), query.styleIdsOfFilms(List.of(11L)));
        assertEquals(
                3,
                StyleDisableImpactService.parse(query.routingItem(30).get("filmStyleJson"))
                        .path("styles")
                        .get(0)
                        .path("styleId")
                        .asInt());
    }

    @Test
    void specDedupRunsAfterReferenceMatching() {
        db.update("INSERT INTO product_work_spec_version VALUES(40,'V40','RELEASED',7)");
        db.update(
                "INSERT INTO product_work_spec_item"
                    + " VALUES(40,'DOCSET_JSON','{\"styles\":[{\"styleId\":11}]}'),(40,'SPEC_JSON','{\"styles\":[{\"styleId\":1}]}')");
        var preview = service.preview(1);
        assertEquals(1, ((Map<?, ?>) preview.get("summary")).get("SPEC_VERSION"));
    }

    @Test
    void candidatesAreFilteredBeforePagingAndRespectEachObject() {
        for (long id = 100; id < 230; id++)
            db.update(
                    "INSERT INTO style(style_id,style_no,name,status,product_id)"
                        + " VALUES(?,?,'候选','ACTIVE',7)",
                    id,
                    "ST" + id);
        var page = service.candidates(1, "FILM", 11, "", 2, 100);
        assertEquals(132L, page.get("total"));
        assertEquals(32, ((List<?>) page.get("records")).size());
        var route = service.candidates(1, "ROUTING_ITEM", 30, "", 1, 20);
        assertEquals(1L, route.get("total"));
        assertEquals(2L, ((Map<?, ?>) ((List<?>) route.get("records")).getFirst()).get("styleId"));
        assertEquals(1L, service.candidates(1, "FILM", 11, "ST3", 1, 20).get("total"));
    }

    @Test
    void oldDisableAndEditStateBypassAreRejected() {
        assertThrows(
                BusinessException.class,
                () -> tx.execute(s -> films.changeStyleStatus(1, "DISABLED")));
        var edit =
                new FilmCommands.StyleInput(
                        null,
                        "旧样式",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        "DISABLED",
                        0,
                        null,
                        null);
        assertThrows(BusinessException.class, () -> tx.execute(s -> films.updateStyle(1, edit)));
        assertEquals("ACTIVE", query.style(1).get("status"));
    }

    @Test
    void draftCanBeDisabledAndReenabledWithAuditedReason() {
        db.update(
                "INSERT INTO style(style_id,style_no,name,status,product_id,color_no,mesh,image_file_id)"
                    + " VALUES(7,'ST7','草稿','DRAFT',7,'RED',200,70)");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,7)");
        tx.execute(
                s ->
                        service.apply(
                                7,
                                new StyleDisableImpactService.Apply(
                                        "draft", 0, "不再使用", List.of())));
        assertEquals("DISABLED", query.style(7).get("status"));
        tx.execute(s -> films.activateStyle(7, new FilmCommands.Activate(1, "恢复使用")));
        assertEquals("ACTIVE", query.style(7).get("status"));
        assertEquals(
                1,
                db.queryForObject(
                        "SELECT COUNT(*) FROM engineering_resource_maintenance WHERE resource_id=7"
                            + " AND action_type='ACTIVATE' AND operator='disable-test' AND"
                            + " description='恢复使用'",
                        Integer.class));
    }

    @Test
    void staleVersionDuplicateObjectAndUnknownObjectAreRejectedWithoutWrites() {
        assertThrows(
                BusinessException.class,
                () -> apply(new StyleDisableImpactService.Apply("stale", 99, "原因", List.of())));
        assertThrows(
                BusinessException.class,
                () -> apply(input("duplicate", List.of(item("FILM", 11, "REBIND", 3L)))));
        assertThrows(
                BusinessException.class,
                () -> apply(input("unknown", List.of(item("FILM", 999, "KEEP", null)))));
        assertEquals("ACTIVE", query.style(1).get("status"));
    }

    @Test
    void activateWithoutReasonIsAllowedAndAuditedAsPlainActivate() {
        db.update(
                "INSERT INTO style(style_id,style_no,name,status,product_id,color_no,mesh,image_file_id)"
                    + " VALUES(8,'ST8','无原因启用','DRAFT',8,'BLUE',200,80)");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,8)");
        tx.execute(s -> films.activateStyle(8, new FilmCommands.Activate(0, null)));
        assertEquals("ACTIVE", query.style(8).get("status"));
        assertEquals(
                1,
                db.queryForObject(
                        "SELECT COUNT(*) FROM engineering_resource_maintenance WHERE resource_id=8"
                            + " AND action_type='ACTIVATE' AND operator='disable-test'"
                            + " AND description='启用'",
                        Integer.class));
    }

    @Test
    void incompleteStyleCannotActivateOrWriteAudit() {
        db.update("INSERT INTO style(style_id,style_no,name,status,product_id) VALUES(9,'ST9','未补齐','DRAFT',7)");
        var error = assertThrows(BusinessException.class,
                () -> tx.execute(s -> films.activateStyle(9, new FilmCommands.Activate(0, null))));
        assertTrue(error.getMessage().contains("色号未填写"));
        assertTrue(error.getMessage().contains("样式图片未上传"));
        assertFalse(error.getMessage().contains("目数未填写"));
        assertFalse(error.getMessage().contains("未关联菲林档案"));
        assertEquals("DRAFT", query.style(9).get("status"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance WHERE resource_id=9", Integer.class));
    }

    @Test
    void activeStyleImageCannotBeReplacedThroughUpdate() {
        var edit = new FilmCommands.StyleInput(null, "旧样式", "RED", null, null, null,
                100, 70L, 7L, List.of(10L, 11L), "ACTIVE", 0, false, null);
        var error = assertThrows(BusinessException.class,
                () -> tx.execute(s -> films.updateStyle(1, edit)));
        assertTrue(error.getMessage().contains("图片不可更换"));
        assertNull(query.style(1).get("imageFileId"));
    }

    @Test
    void anotherStylesImageCannotActivateDraft() {
        db.update("INSERT INTO style(style_id,style_no,name,status,product_id,color_no,mesh,image_file_id)"
                + " VALUES(10,'ST10','借图草稿','DRAFT',7,'RED',200,70)");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,10)");
        var error = assertThrows(BusinessException.class,
                () -> tx.execute(s -> films.activateStyle(10, new FilmCommands.Activate(0, null))));
        assertTrue(error.getMessage().contains("样式图片无效"));
        assertEquals("DRAFT", query.style(10).get("status"));
    }

    @Test
    void manualRouteStyleIsCreatedOnceAndDraftUpdateKeepsItsId() {
        var created = tx.execute(s -> films.ensureRouteDraftStyle(null, 7L, "面板印刷", "RED",
                "丝印", "{\"direction\":\"反印\",\"tags\":[\"遮光\"]}", "草稿备注", 300, null));
        long id = ((Number) created.get("styleId")).longValue();
        assertEquals("DRAFT", created.get("status"));
        assertEquals("ST-ROUTE-TEST", created.get("styleNo"));
        assertEquals("丝印", created.get("printSide"));
        assertEquals("草稿备注", created.get("finish"));
        assertEquals(300, ((Number) created.get("mesh")).intValue());
        assertTrue(String.valueOf(created.get("printOptions")).contains("反印"));
        var updated = tx.execute(s -> films.ensureRouteDraftStyle(id, 7L, "面板丝印", "BLUE",
                "柯印", "{\"direction\":\"正印\",\"tags\":[\"打底\"]}", "更新备注", 250, 0));
        assertEquals(id, ((Number) updated.get("styleId")).longValue());
        assertEquals(1, ((Number) updated.get("revision")).intValue());
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM style WHERE style_id=?", Integer.class, id));
        assertEquals("BLUE", query.style(id).get("colorNo"));
        assertEquals("柯印", query.style(id).get("printSide"));
        assertEquals("更新备注", query.style(id).get("finish"));
        assertEquals(250, ((Number) query.style(id).get("mesh")).intValue());
        var repeated = tx.execute(s -> films.ensureRouteDraftStyle(id, 7L, "面板丝印", "BLUE",
                "柯印", "{\"direction\":\"正印\",\"tags\":[\"打底\"]}", "更新备注", 250, 0));
        assertEquals(1, ((Number) repeated.get("revision")).intValue());
    }

}
