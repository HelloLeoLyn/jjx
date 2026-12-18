package com.jjx.engineering.printing.screen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.film.FilmCommands;
import com.jjx.engineering.query.EngineeringStorageLocationQuery;
import com.jjx.engineering.printing.film.FilmCopyLifecycleQuery;
import com.jjx.engineering.printing.film.FilmCopyLifecycleRepository;
import com.jjx.engineering.printing.film.FilmCopyLifecycleService;
import com.jjx.engineering.printing.film.FilmEngineeringQuery;
import com.jjx.engineering.printing.film.FilmEngineeringRepository;
import com.jjx.engineering.printing.film.FilmEngineeringService;
import com.jjx.engineering.printing.film.FilmPlateService;
import com.jjx.engineering.printing.film.FilmQuery;
import com.jjx.engineering.printing.film.FilmRequestRepository;
import com.jjx.engineering.printing.film.FilmStyleImpactRepository;
import com.jjx.engineering.printing.film.FilmVersionQuery;
import com.jjx.engineering.printing.film.FilmVersionRepository;
import com.jjx.engineering.printing.film.FilmVersionModels;
import com.jjx.engineering.printing.film.FilmVersionService;
import com.jjx.engineering.printing.film.FilmVersionSnapshot;
import com.jjx.engineering.printing.film.MaintenanceAuditRepository;
import com.jjx.engineering.printing.film.PrintChainQuery;
import com.jjx.engineering.printing.film.StyleDeletionRepository;
import com.jjx.engineering.printing.screen.ScreenCommands;
import com.jjx.engineering.printing.screen.ScreenRepository;
import com.jjx.engineering.printing.screen.ScreenService;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.product.service.RoutingFilmFreezeService;
import com.jjx.product.service.WorkSpecDocsetSnapshotService;
import com.jjx.production.printing.kit.PrintKitGuard;
import com.jjx.production.printing.kit.PrintKitService;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.production.printing.kit.PrintPlateMatchService;
import com.jjx.production.printing.kit.StyleGateService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 印刷整链验收（任务码 dev-20261207-006）：随机隔离 schema 上跑真实服务，证明
 * 路线冻结（004）→ 按样式出片（005）→ 按实体片晒版（005）→ 齐套/开工自动匹配（本卡）全链通过，
 * 并覆盖多候选固定规则、不静默采用其他版本、历史路线/历史网版仍可解释。
 *
 * <p>隔离 schema 只销毁自己；不启停服务、不写正式业务库。默认跳过，设置
 * {@code JJX_PRINT_CHAIN_MYSQL=1} 且本机 MySQL 可连时执行。</p>
 */
@Timeout(120)
@EnabledIfEnvironmentVariable(named = "JJX_PRINT_CHAIN_MYSQL", matches = "1")
class PrintChainAutoMatchMysqlTest {
    static final List<String> TABLES = List.of(
            "film_style_current", "engineering_resource_maintenance", "print_use_segment", "sales_sample_process",
            "engineering_screen_plate", "engineering_screen_frame", "print_frame_stretch",
            "film_copy_style", "film_copy", "biz_request", "film_version", "film_master",
            "film_style_rel", "style", "film", "product", "sys_attachment",
            "engineering_routing_item", "engineering_routing",
            "product_work_spec_item", "production_order");
    static String schema;
    static JdbcTemplate admin;
    static DriverManagerDataSource dataSource;
    static org.mockito.MockedStatic<SecurityUtils> security;

    JdbcTemplate db;
    TransactionTemplate tx;
    ObjectMapper json = new ObjectMapper();
    AtomicInteger serial = new AtomicInteger();
    FilmVersionService versions;
    FilmCopyLifecycleService copies;
    FilmPlateService plates;
    ScreenService screens;
    FilmEngineeringService bindings;
    RoutingFilmFreezeService freeze;
    WorkSpecDocsetSnapshotService snapshots;
    PrintKitService kit;
    StyleGateService styleGate;
    long masterId, v1, v2;
    long specSerial;

    @BeforeAll
    static void createSchema() throws Exception {
        schema = "jjx_print_chain_" + UUID.randomUUID().toString().replace("-", "");
        admin = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        for (String table : TABLES)
            if (!"film_style_current".equals(table)) // 新表由迁移 460 建，正式库尚未执行时测试也能独立搭库
                admin.execute("CREATE TABLE " + schema + "." + table + " LIKE jjx_erp_db." + table);
        dataSource = new DriverManagerDataSource(
                "jdbc:mysql://127.0.0.1:3306/" + schema + "?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456"));
        // 行级生效指针表：连跑两次迁移，确保建表与回填幂等。
        var migrationSource = new JdbcTemplate(dataSource);
        for (int run = 0; run < 2; run++)
            try (var connection = migrationSource.getDataSource().getConnection()) {
                ScriptUtils.executeSqlScript(connection, new FileSystemResource(migrationFile()));
            }
        security = mockStatic(SecurityUtils.class);
    }

    static Path migrationFile() {
        for (Path base : List.of(Path.of(System.getProperty("jjx.repo.root", "..")), Path.of(".."), Path.of(".")))
            for (String file : List.of("jjx-docs/sql/migrations/460_film_style_effective_pointer.sql",
                    "jjx-docs/sql/migrations/applied/460_film_style_effective_pointer.sql")) {
                Path path = base.resolve(file).normalize();
                if (Files.isRegularFile(path)) return path;
            }
        throw new IllegalStateException("找不到迁移文件 460_film_style_effective_pointer.sql");
    }

    @AfterAll
    static void dropSchema() {
        if (security != null) security.close();
        if (admin != null && schema != null && schema.matches("jjx_print_chain_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    @BeforeEach
    void reset() {
        db = new JdbcTemplate(dataSource);
        tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        for (String table : TABLES) db.update("DELETE FROM " + table);
        specSerial = 0;
        db.update("INSERT INTO product(product_id,product_code,product_name,product_status) VALUES(1,'P1','产品一',6)");
        db.update("INSERT INTO film(film_id,film_no,name,design_file_id,status) VALUES(10,'PF10','设计档案',9010,'ACTIVE')");
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,image_file_id,status) VALUES"
                + "(1,'ST1','正面',1,'RED',9001,'ACTIVE'),(2,'ST2','背面',1,'BLUE',9002,'ACTIVE')");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,1),(10,2)");
        db.update("INSERT INTO sys_attachment(id,biz_type,biz_id,file_name,file_path,file_type,upload_state,deleted) VALUES"
                + "(9001,'film-style',1,'a.png','/tmp/a.png','image/png','BOUND',0),"
                + "(9002,'film-style',2,'b.png','/tmp/b.png','image/png','BOUND',0),"
                + "(9010,'print_film',10,'f.pdf','/tmp/f.pdf','application/pdf','BOUND',0)");
        security.when(SecurityUtils::getUsername).thenReturn("chain-tester");

        var versionRepository = new FilmVersionRepository(db);
        versions = new FilmVersionService(versionRepository, new FilmVersionQuery(db), new FilmVersionSnapshot(json));
        var sequence = mock(RedisSequenceService.class);
        when(sequence.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenAnswer(call -> call.getArgument(1) + String.valueOf(serial.incrementAndGet()));
        var filmQuery = new FilmQuery(db);
        var engineeringRepository = new FilmEngineeringRepository(db);
        copies = new FilmCopyLifecycleService(filmQuery, new FilmStyleImpactRepository(db),
                new StyleDeletionRepository(db), new FilmCopyLifecycleRepository(db),
                new FilmCopyLifecycleQuery(db), new FilmRequestRepository(db),
                new MaintenanceAuditRepository(db), sequence, versions, mock(ISysAttachmentService.class),
                new EngineeringStorageLocationQuery(db));
        bindings = new FilmEngineeringService(filmQuery, engineeringRepository, json);
        plates = new FilmPlateService(new FilmEngineeringQuery(db), engineeringRepository, bindings, json);
        screens = new ScreenService(new ScreenRepository(db), json);
        ReflectionTestUtils.setField(screens, "filmPlates", plates);
        freeze = new RoutingFilmFreezeService(versions, versionRepository, new FilmVersionSnapshot(json),
                new PrintChainQuery(db), json);
        snapshots = new WorkSpecDocsetSnapshotService(null, null, null, null, null, db, json, null);
        ReflectionTestUtils.setField(snapshots, "filmBindings", bindings);
        ReflectionTestUtils.setField(snapshots, "screenService", screens);

        styleGate = new StyleGateService(db, json);
        var dieWarnings = mock(com.jjx.production.printing.kit.DieUsageWarningQuery.class);
        when(dieWarnings.byProduct(anyLong())).thenReturn(List.of());
        var materials = mock(com.jjx.inventory.service.InventoryAlertService.class);
        when(materials.previewOrderShortage(anyLong())).thenReturn(Map.of());
        kit = new PrintKitService(db, json, screens, materials, mock(com.jjx.event.EventPublisher.class));
        ReflectionTestUtils.setField(kit, "dieUsageWarnings", dieWarnings);
        ReflectionTestUtils.setField(kit, "filmBindings", bindings);
        ReflectionTestUtils.setField(kit, "filmPlates", plates);
        ReflectionTestUtils.setField(kit, "filmQuery", new FilmEngineeringQuery(db));
        ReflectionTestUtils.setField(kit, "styleGate", styleGate);
        ReflectionTestUtils.setField(kit, "plateMatch", new PrintPlateMatchService(json));

        // V1（样式1/2）发布；V2 由具体用例按需创建，避免隐式追新。
        masterId = tx.execute(s -> versions.createMaster(1)).masterId();
        var draft1 = tx.execute(s -> versions.create(1, new FilmVersionModels.Draft(10L, List.of(1L, 2L), 0)));
        v1 = draft1.versionId();
        tx.execute(s -> versions.publish(1, v1, new FilmVersionModels.Revision(draft1.revision())));
    }

    // ==================== 整链 ====================

    @Test
    void routeFreezeToStyleCopyPlateKitAndStartPassesAsOneChain() {
        long routingId = insertRouting("RT-CHAIN", true);
        long itemId = insertFrozenRoutingItem(routingId, 1L, "{\"position\":\"面板\"}");
        long specVersionId = publishWorkSpec(routingId, itemId);
        long orderId = insertOrder("MO-CHAIN", specVersionId);

        // 按冻结版本出片：实体片记录版本身份与所选样式。
        long copyId = issueCopy(v1, List.of(1L));
        assertEquals(v1, db.queryForObject("SELECT film_version_id FROM film_copy WHERE copy_id=?", Long.class, copyId));
        // 按实体片晒版：网版来源保存版本身份。
        long plateId = createAndReleasePlate(40L, 50L, copyId, 1, "PL-CHAIN");
        assertEquals(v1, db.queryForObject(
                "SELECT JSON_EXTRACT(sources_json,'$[0].filmVersionId') FROM engineering_screen_plate WHERE plate_id=?",
                Long.class, plateId));

        var result = kit.orderKit(orderId);
        assertEquals(true, result.get("verified"), String.valueOf(result.get("verificationMessage")));
        assertEquals(true, result.get("ok"), String.valueOf(result.get("gaps")));
        Map<?, ?> screen = checkOf(result, "SCREEN_PLATE");
        assertEquals(1, screen.get("available"));
        assertEquals(plateId, ((Number) screen.get("plateId")).longValue());
        assertEquals("PL-CHAIN", screen.get("plateNo"));
        assertEquals("UNIQUE", screen.get("selection"));
        assertEquals("FILM_VERSION", screen.get("versionSource"));
        assertEquals(v1, ((Number) screen.get("filmVersionId")).longValue());
        assertEquals(1, ((Number) screen.get("filmVersionNo")).intValue());

        // 开工闸沿用同一匹配结果：唯一同版本已放行版，允许开工。
        var guard = new PrintKitGuard(kit);
        ReflectionTestUtils.setField(guard, "inks", null);
        ReflectionTestUtils.setField(guard, "styleGate", styleGate);
        assertDoesNotThrow(() -> guard.requireReadyForStart(orderId));
        // 只读预检不得改动网版/实体片/路线历史。
        assertEquals("RELEASED", db.queryForObject("SELECT status FROM engineering_screen_plate WHERE plate_id=?", String.class, plateId));
        assertEquals(v1, db.queryForObject("SELECT film_version_id FROM film_copy WHERE copy_id=?", Long.class, copyId));
        assertEquals(v1, db.queryForObject("SELECT film_version_id FROM engineering_routing_item WHERE detail_id=?", Long.class, itemId));
    }

    @Test
    void multipleReleasedPlatesOfSameVersionUseDeterministicRule() {
        long routingId = insertRouting("RT-MULTI", true);
        long itemId = insertFrozenRoutingItem(routingId, 1L, "{\"position\":\"面板\"}");
        long specVersionId = publishWorkSpec(routingId, itemId);
        long orderId = insertOrder("MO-MULTI", specVersionId);

        long first = createAndReleasePlate(40L, 50L, issueCopy(v1, List.of(1L)), 1, "PL-MULTI-1");
        long second = createAndReleasePlate(41L, 51L, issueCopy(v1, List.of(1L)), 1, "PL-MULTI-2");
        assertTrue(first < second);
        var result = kit.orderKit(orderId);
        Map<?, ?> screen = checkOf(result, "SCREEN_PLATE");
        assertEquals(2, screen.get("candidateCount"));
        assertEquals("RULE", screen.get("selection"));
        // 同覆盖样式时按登记最早，确定且可复现，不取最新放行版。
        assertEquals(first, ((Number) screen.get("plateId")).longValue());
        assertEquals(second, db.queryForObject("SELECT MAX(plate_id) FROM engineering_screen_plate", Long.class));
    }

    @Test
    void frozenVersionIsNotSilentlyReplacedByNewerPublishedVersion() {
        long routingId = insertRouting("RT-V1", true);
        long itemId = insertFrozenRoutingItem(routingId, 1L, "{\"position\":\"面板\"}");
        long specVersionId = publishWorkSpec(routingId, itemId);
        long orderId = insertOrder("MO-V1", specVersionId);
        long v1Plate = createAndReleasePlate(40L, 50L, issueCopy(v1, List.of(1L)), 1, "PL-V1");

        // 发布 V2 并把它冻结到另一条路线；V1 路线不得因此改判，也不得静默采用 V2 网版。
        // 行级生效下只有样式内容真变了，指针才会换到 V2；这里先改样式 1 的色号。
        db.update("UPDATE style SET color_no='NAVY' WHERE style_id=1");
        var draft2 = tx.execute(s -> versions.create(1, new FilmVersionModels.Draft(10L, List.of(1L), 2)));
        v2 = draft2.versionId();
        tx.execute(s -> versions.publish(1, v2, new FilmVersionModels.Revision(draft2.revision())));
        var stillV1 = kit.orderKit(orderId);
        assertEquals(true, stillV1.get("ok"));
        assertEquals(v1Plate, ((Number) checkOf(stillV1, "SCREEN_PLATE").get("plateId")).longValue());

        long v2Routing = insertRouting("RT-V2", false);
        long v2Item = insertFrozenRoutingItemAt(v2Routing, 1L, "{\"position\":\"面板\"}", v2);
        long v2Spec = publishWorkSpec(v2Routing, v2Item);
        long v2Order = insertOrder("MO-V2", v2Spec);
        var mismatch = kit.orderKit(v2Order);
        assertEquals(false, mismatch.get("ok"));
        Map<?, ?> gap = gapOf(mismatch, "SCREEN_PLATE");
        assertEquals("VERSION_MISMATCH", gap.get("state"));
        assertTrue(String.valueOf(gap.get("reason")).contains("未自动采用"));
        var guard = new PrintKitGuard(kit);
        ReflectionTestUtils.setField(guard, "inks", null);
        ReflectionTestUtils.setField(guard, "styleGate", styleGate);
        assertDoesNotThrow(() -> guard.requireReadyForStart(v2Order));
        assertTrue(guard.warningsForStart(v2Order).stream().anyMatch(message -> message.contains("其他版本")));
        // 历史 V1 网版保持原样，不因新版本发布被改写。
        assertEquals("RELEASED", db.queryForObject("SELECT status FROM engineering_screen_plate WHERE plate_id=?", String.class, v1Plate));
    }

    @Test
    void legacyRouteAndLegacyPlateStillExplainWithoutFabricatingVersion() {
        // 历史路线：film_version_id 为空，快照为旧 FILM 形状；历史实体片/网版没有版本身份。
        long routingId = insertRouting("RT-HISTORY", true);
        long itemId = insertHistoricalRoutingItem(routingId);
        String legacyBinding = "{\"model\":\"FILM\",\"filmId\":10,\"filmNo\":\"PF10\",\"filmName\":\"设计档案\","
                + "\"styles\":[{\"styleId\":1,\"styleNo\":\"ST1\",\"name\":\"正面\",\"colorNo\":\"RED\",\"inkColor\":\"RED\"}]}";
        db.update("INSERT INTO film_copy(copy_id,copy_no,film_id,status,content_snapshot) VALUES(100,'FC-HISTORY',10,'AVAILABLE',?)", legacyBinding);
        db.update("INSERT INTO film_copy_style(copy_id,style_id) VALUES(100,1)");
        long plateId = createAndReleasePlate(40L, 50L, 100L, 1, "PL-HISTORY");
        long specVersionId = insertSnapshot(1L, itemId, legacyBinding, "{\"position\":\"面板\"}");
        long orderId = insertOrder("MO-HISTORY", specVersionId);

        var result = kit.orderKit(orderId);
        assertEquals(true, result.get("verified"));
        assertEquals(true, result.get("ok"), String.valueOf(result.get("gaps")));
        Map<?, ?> screen = checkOf(result, "SCREEN_PLATE");
        assertEquals(1, screen.get("available"));
        assertEquals(plateId, ((Number) screen.get("plateId")).longValue());
        assertEquals("LEGACY_BINDING", screen.get("versionSource"));
        assertFalse(screen.containsKey("filmVersionId"));
        assertNull(screen.get("plateVersionId"));
        // 历史行不被补写版本身份。
        assertNull(db.queryForObject("SELECT film_version_id FROM engineering_routing_item WHERE detail_id=?", Long.class, itemId));
        assertNull(db.queryForObject("SELECT film_version_id FROM film_copy WHERE copy_id=?", Long.class, 100L));
    }

    // ==================== 夹具 ====================

    long insertRouting(String code, boolean current) {
        db.update("INSERT INTO engineering_routing(routing_id,routing_code,routing_name,product_id,product_code,"
                        + "product_name,routing_version,is_current,approve_status,create_by,update_by) "
                        + "VALUES(?,?,?,1,'P1','产品一','V1.0',?,3,'fixture','fixture')",
                nextId("engineering_routing", "routing_id"), code, code, current ? 1 : 0);
        return db.queryForObject("SELECT routing_id FROM engineering_routing WHERE routing_code=? ORDER BY routing_id DESC LIMIT 1", Long.class, code);
    }

    long insertFrozenRoutingItem(long routingId, long styleId, String requirements) {
        return insertFrozenRoutingItemAt(routingId, styleId, requirements, v1);
    }

    /** 真实走 004 的冻结服务，再把冻结结果落到路线行，模拟提交/审批后的印刷行。 */
    long insertFrozenRoutingItemAt(long routingId, long styleId, String requirements, long versionId) {
        var frozen = tx.execute(s -> freeze.freeze(1L, styleId, 10L));
        assertEquals(versionId, frozen.versionId());
        db.update("INSERT INTO engineering_routing_item(routing_id,process_name,major_category,process_category,"
                        + "workflow_seq,process_order,film_id,film_style_json,film_version_id,film_version_no,"
                        + "film_version_json,print_requirements) VALUES(?,?, 'PRINT','PANEL',1,1,10,?,?,?,?,?)",
                routingId, "面板印刷", frozen.styles().toString(), frozen.versionId(), frozen.versionNo(),
                frozen.version().toString(), requirements);
        return db.queryForObject("SELECT detail_id FROM engineering_routing_item WHERE routing_id=? ORDER BY detail_id DESC LIMIT 1",
                Long.class, routingId);
    }

    /** 历史行：没有版本身份，只有旧 FILM 样式快照。 */
    long insertHistoricalRoutingItem(long routingId) {
        db.update("INSERT INTO engineering_routing_item(routing_id,process_name,major_category,process_category,"
                        + "workflow_seq,process_order,film_id,film_style_json,print_requirements) "
                        + "VALUES(?,?, 'PRINT','PANEL',1,1,10,?,?)",
                routingId, "面板印刷",
                "{\"model\":\"FILM\",\"filmId\":10,\"filmNo\":\"PF10\",\"styles\":[{\"styleId\":1,\"styleNo\":\"ST1\",\"name\":\"正面\",\"colorNo\":\"RED\",\"inkColor\":\"RED\"}]}",
                "{\"position\":\"面板\"}");
        return db.queryForObject("SELECT detail_id FROM engineering_routing_item WHERE routing_id=? ORDER BY detail_id DESC LIMIT 1",
                Long.class, routingId);
    }

    /** 用真实快照构建器冻结 printingItems（004 输出的 FILM 形状 + 版本身份），再落 product_work_spec_item。 */
    long publishWorkSpec(long routingId, long itemId) {
        var row = db.queryForMap("SELECT film_id,film_style_json,print_requirements FROM engineering_routing_item WHERE detail_id=?", itemId);
        ObjectNode routing = json.createObjectNode();
        routing.put("routingId", routingId).put("routingVersion", "V1.0");
        routing.put("approveStatus", 3);
        ArrayNode items = routing.putArray("items");
        ObjectNode item = items.addObject();
        item.put("itemId", itemId).put("majorCategory", "PRINT").put("processCategory", "PANEL").put("processName", "面板印刷");
        item.put("filmId", ((Number) row.get("film_id")).longValue());
        item.set("filmStyleJson", read(row.get("film_style_json")));
        item.set("printRequirements", read(row.get("print_requirements")));
        // 快照构建方法是包内可见；用例只借用 004 的冻结输出，不复制其实现。
        ArrayNode frozen = ReflectionTestUtils.invokeMethod(snapshots, "freezePrinting", routing);
        assertEquals(1, frozen.size());
        long specVersionId = ++specSerial;
        insertSnapshot(specVersionId, itemId, frozen.get(0).path("filmStyleJson").toString(),
                frozen.get(0).path("requirements").toString());
        return specVersionId;
    }

    long insertSnapshot(long specVersionId, long itemId, String filmStyleJson, String requirements) {
        ObjectNode snapshot = json.createObjectNode();
        snapshot.put("schemaVersion", 2).put("productId", 1L).put("productCode", "P1").put("productName", "产品一");
        ArrayNode printing = snapshot.putArray("printingItems");
        ObjectNode item = printing.addObject();
        item.put("routingId", 1L).put("routingVersion", "V1.0").put("routingItemId", itemId)
                .put("memberOrder", 1).put("processName", "面板印刷").put("majorCategory", "PRINT");
        item.put("filmId", 10L).put("filmNo", "PF10").put("filmName", "设计档案");
        item.set("filmStyleJson", read(filmStyleJson));
        item.set("requirements", read(requirements));
        item.put("controlledContent", read(filmStyleJson).toString());
        db.update("INSERT INTO product_work_spec_item(spec_version_id,resource_type,snapshot_json) VALUES(?,'DOCSET_JSON',?)",
                specVersionId, snapshot.toString());
        return specVersionId;
    }

    long insertOrder(String orderNo, long specVersionId) {
        long orderId = nextId("production_order", "order_id");
        db.update("INSERT INTO production_order(order_id,order_no,order_type,product_id,output_type,output_id,"
                        + "product_code,product_name,planned_quantity,plan_start_date,plan_end_date,priority,"
                        + "order_status,work_spec_version_id,create_by) VALUES(?,?,'WORK_ORDER',1,'PRODUCT',1,'P1','产品一',"
                        + "100,CURDATE(),CURDATE(),'MEDIUM',4,?,'fixture')",
                orderId, orderNo, specVersionId);
        return orderId;
    }

    long issueCopy(long versionId, List<Long> styles) {
        var issued = tx.execute(s -> copies.issueVersion(10, versionId,
                new FilmCommands.IssueVersion(BigDecimal.ONE, "张", null, null, styles, "issue-" + serial.incrementAndGet())));
        long copyId = ((Number) ((List<?>) ((Map<?, ?>) issued).get("copyIds")).getFirst()).longValue();
        long requestId = ((Number) ((Map<?, ?>) issued).get("requestId")).longValue();
        tx.execute(s -> copies.receive(10, requestId, new FilmCommands.Receive(null, List.of(
                new FilmCommands.CopyInput(null, "柜A", null, null, null, copyId, 0)), "receive-" + serial.incrementAndGet())));
        assertEquals("AVAILABLE", db.queryForObject("SELECT status FROM film_copy WHERE copy_id=?", String.class, copyId));
        return copyId;
    }

    /** 真实走 005 的制版/放行：来源从实体片冻结快照生成，保留版本身份。 */
    long createAndReleasePlate(long frameId, long stretchId, long copyId, int styleId, String plateNo) {
        db.update("INSERT INTO engineering_screen_frame(frame_id,frame_no,status,v2_registered,del_flag) VALUES(?,?,'READY',1,'0')",
                frameId, "FR" + frameId);
        db.update("INSERT INTO print_frame_stretch(stretch_id,frame_id,mesh,tension_n_cm,qualified,stretch_time) "
                + "VALUES(?,?,200,20,1,NOW(3))", stretchId, frameId);
        var created = plateAction("maker", 0, "create", command(0, Map.of(
                "frameId", frameId, "stretchId", stretchId, "position", "面板", "plateNo", plateNo,
                "sourcesJson", "[{\"model\":\"FILM\",\"copyId\":" + copyId + ",\"styles\":[{\"styleId\":" + styleId + "}]}]")));
        long plateId = ((Number) created.get("plateId")).longValue();
        plateAction("inspector", plateId, "release", command(0, Map.of("inspection", "检验通过")));
        assertEquals("RELEASED", db.queryForObject("SELECT status FROM engineering_screen_plate WHERE plate_id=?", String.class, plateId));
        return plateId;
    }

    ScreenCommands command(int revision, Map<String, Object> fields) {
        var body = new HashMap<>(fields);
        body.put("requestId", UUID.randomUUID().toString());
        body.put("expectedRevision", revision);
        return json.convertValue(body, ScreenCommands.class);
    }

    Map<String, Object> plateAction(String user, long plateId, String action, ScreenCommands cmd) {
        security.when(SecurityUtils::getUsername).thenReturn(user);
        return tx.execute(s -> screens.execute(false, plateId, action, cmd));
    }

    Map<?, ?> checkOf(Map<String, Object> result, String type) {
        return ((List<?>) result.get("checks")).stream().map(item -> (Map<?, ?>) item)
                .filter(item -> type.equals(item.get("resourceType"))).findFirst().orElseThrow();
    }

    Map<?, ?> gapOf(Map<String, Object> result, String type) {
        return ((List<?>) result.get("gaps")).stream().map(item -> (Map<?, ?>) item)
                .filter(item -> type.equals(item.get("resourceType"))).findFirst().orElseThrow();
    }

    long nextId(String table, String column) {
        Long value = db.queryForObject("SELECT COALESCE(MAX(" + column + "),0)+1 FROM " + table, Long.class);
        return value == null ? 1 : value;
    }

    JsonNode read(Object raw) {
        try {
            return json.readTree(Objects.toString(raw, "{}"));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
