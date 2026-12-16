package com.jjx.engineering.printing.screen;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.film.*;
import com.jjx.engineering.query.EngineeringStorageLocationQuery;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 随机隔离 schema 上的真实表结构（含迁移 457）验证：
 * 按版本+样式出片冻结版本身份、幂等/并发、实体片来源、网版制版放行与洗版历史保护。
 * 只销毁自己的 schema；不启停服务、不写正式业务库。
 */
@Timeout(90)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_COPY_VERSION_MYSQL", matches = "1")
class FilmCopyVersionPlateMysqlTest {
    static final List<String> TABLES = List.of(
            "film_style_current", "engineering_resource_maintenance", "engineering_screen_plate", "engineering_screen_frame",
            "print_frame_stretch", "print_use_segment", "sales_sample_process",
            "film_copy_style", "film_copy", "biz_request", "film_version", "film_master",
            "film_style_rel", "style", "film", "product", "sys_attachment");
    static String schema;
    static JdbcTemplate admin;
    static DriverManagerDataSource dataSource;
    static org.mockito.MockedStatic<SecurityUtils> security;

    JdbcTemplate db;
    TransactionTemplate tx;
    ObjectMapper json = new ObjectMapper();
    FilmVersionService versions;
    FilmCopyLifecycleService copies;
    FilmPlateService plates;
    ScreenService screens;
    long masterId, v1, v2;

    @BeforeAll
    static void createSchema() throws Exception {
        schema = "jjx_film_copy_version_" + UUID.randomUUID().toString().replace("-", "");
        admin = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        for (String table : TABLES)
            if (!"film_style_current".equals(table)) // 由迁移 460 建表，不依赖正式库已执行
                admin.execute("CREATE TABLE " + schema + "." + table + " LIKE jjx_erp_db." + table);
        dataSource = new DriverManagerDataSource(
                "jdbc:mysql://127.0.0.1:3306/" + schema + "?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456"));
        // 迁移 457/460 只写不执行，这里在隔离 schema 上各连跑两次，顺带验证幂等。
        var source = new JdbcTemplate(dataSource);
        for (String name : List.of("457_film_copy_version_identity.sql", "460_film_style_effective_pointer.sql"))
            for (int run = 0; run < 2; run++)
                try (var connection = source.getDataSource().getConnection()) {
                    ScriptUtils.executeSqlScript(connection, new FileSystemResource(migrationFile(name)));
                }
        security = mockStatic(SecurityUtils.class);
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
        if (security != null) security.close();
        if (admin != null && schema != null && schema.matches("jjx_film_copy_version_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    @BeforeEach
    void reset() {
        db = new JdbcTemplate(dataSource);
        tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        for (String table : TABLES) db.update("DELETE FROM " + table);
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES(1,'P1','产品一')");
        db.update("INSERT INTO film(film_id,film_no,name,design_file_id,status) VALUES"
                + "(10,'PF10','设计档案',9010,'ACTIVE'),(11,'PF11','另一档案',9011,'ACTIVE')");
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,image_file_id,status) VALUES"
                + "(1,'ST1','正面',1,'RED',9001,'ACTIVE'),(2,'ST2','背面',1,'BLUE',9002,'ACTIVE'),"
                + "(3,'ST3','专用',1,'GREEN',9003,'ACTIVE'),(4,'ST4','新样式',1,'BLACK',9004,'ACTIVE')");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(10,1),(10,2),(10,3),(10,4)");
        db.update("INSERT INTO sys_attachment(id,biz_type,biz_id,file_name,file_path,file_type,upload_state,deleted) VALUES"
                + "(9001,'film-style',1,'a.png','/tmp/a.png','image/png','BOUND',0),"
                + "(9002,'film-style',2,'b.png','/tmp/b.png','image/png','BOUND',0),"
                + "(9003,'film-style',3,'c.png','/tmp/c.png','image/png','BOUND',0),"
                + "(9004,'film-style',4,'d.png','/tmp/d.png','image/png','BOUND',0),"
                + "(9010,'print_film',10,'f.pdf','/tmp/f.pdf','application/pdf','BOUND',0),"
                + "(9011,'print_film',11,'g.pdf','/tmp/g.pdf','application/pdf','BOUND',0)");
        security.when(SecurityUtils::getUsername).thenReturn("film-tester");
        var versionRepository = new FilmVersionRepository(db);
        var versionQuery = new FilmVersionQuery(db);
        versions = new FilmVersionService(versionRepository, versionQuery, new FilmVersionSnapshot(json));
        var sequence = mock(RedisSequenceService.class);
        var serial = new AtomicInteger();
        when(sequence.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenAnswer(call -> call.getArgument(1) + String.valueOf(serial.incrementAndGet()));
        var filmQuery = new FilmQuery(db);
        var engineeringRepository = new FilmEngineeringRepository(db);
        copies = new FilmCopyLifecycleService(filmQuery, new FilmStyleImpactRepository(db),
                new StyleDeletionRepository(db), new FilmCopyLifecycleRepository(db),
                new FilmCopyLifecycleQuery(db), new FilmRequestRepository(db),
                new MaintenanceAuditRepository(db), sequence, versions, mock(ISysAttachmentService.class),
                new EngineeringStorageLocationQuery(db));
        plates = new FilmPlateService(new FilmEngineeringQuery(db), engineeringRepository,
                new FilmEngineeringService(filmQuery, engineeringRepository, json), json);
        screens = new ScreenService(new ScreenRepository(db), json);
        ReflectionTestUtils.setField(screens, "filmPlates", plates);
        // 主档 + V1（样式1/2/3 发布）+ V2 草稿（样式1/2），测试自己决定何时发布 V2。
        masterId = tx.execute(s -> versions.createMaster(1)).masterId();
        var draft1 = tx.execute(s -> versions.create(1, new FilmVersionModels.Draft(10L, List.of(1L, 2L, 3L), 0)));
        v1 = draft1.versionId();
        tx.execute(s -> versions.publish(1, v1, new FilmVersionModels.Revision(draft1.revision())));
        v2 = tx.execute(s -> versions.create(1, new FilmVersionModels.Draft(10L, List.of(1L, 2L), 2))).versionId();
    }

    Map<String, Object> issue(long versionId, List<Long> styles, String operation) {
        return tx.execute(s -> copies.issueVersion(10, versionId,
                new FilmCommands.IssueVersion(BigDecimal.ONE, "张", null, null, styles, operation)));
    }

    Map<String, Object> issueFor(String operation) {
        return issue(v1, List.of(1L, 2L), operation);
    }

    long copyId(Object result) {
        return ((Number) ((List<?>) ((Map<?, ?>) result).get("copyIds")).getFirst()).longValue();
    }

    ScreenCommands command(int revision, Map<String, Object> fields) {
        var body = new HashMap<>(fields);
        body.put("requestId", UUID.randomUUID().toString());
        body.put("expectedRevision", revision);
        return json.convertValue(body, ScreenCommands.class);
    }

    Map<String, Object> plateAction(String user, long plateId, String action, ScreenCommands command) {
        security.when(SecurityUtils::getUsername).thenReturn(user);
        return tx.execute(s -> screens.execute(false, plateId, action, command));
    }

    @Test
    void migration457IsIdempotentAndIndexed() {
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE"
                + " TABLE_SCHEMA=DATABASE() AND TABLE_NAME='film_copy' AND COLUMN_NAME='film_version_id'", Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM information_schema.STATISTICS WHERE"
                + " TABLE_SCHEMA=DATABASE() AND TABLE_NAME='film_copy' AND INDEX_NAME='idx_film_copy_version'", Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS WHERE"
                + " CONSTRAINT_SCHEMA=DATABASE() AND TABLE_NAME='film_copy' AND CONSTRAINT_NAME='fk_film_copy_version'", Integer.class));
    }

    @Test
    void issueByVersionFreezesVersionIdentityAndSelectedStyles() {
        var result = issueFor("op-version-1");
        long copyId = copyId(result);
        var row = db.queryForMap("SELECT film_version_id,content_snapshot,status FROM film_copy WHERE copy_id=?", copyId);
        assertEquals(v1, ((Number) row.get("film_version_id")).longValue());
        JsonNode snapshot = read(row.get("content_snapshot"));
        assertEquals("FILM_VERSION", snapshot.path("model").asText());
        assertEquals(v1, snapshot.path("versionId").asLong());
        assertEquals(1, snapshot.path("versionNo").asInt());
        assertEquals(2, snapshot.path("styles").size());
        assertEquals(List.of(1L, 2L), db.queryForList("SELECT style_id FROM film_copy_style WHERE copy_id=? ORDER BY style_id", Long.class, copyId));
        assertEquals("REQUESTED", row.get("status"));
        // 同请求重放不新增申请/实体片；样式顺序不同也归一为同一摘要。
        var replay = issue(v1, List.of(2L, 1L), "op-version-1");
        assertEquals(((Number) result.get("requestId")).longValue(), ((Number) replay.get("requestId")).longValue());
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM biz_request", Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM film_copy", Integer.class));
        assertThrows(BusinessException.class, () -> issue(v1, List.of(1L), "op-version-1"));
        // 版本快照只接受本版本内样式；样式4不在V1里。
        assertThrows(BusinessException.class, () -> issue(v1, List.of(4L), "op-version-2"));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM biz_request", Integer.class));
    }

    @Test
    void draftVersionOrForeignFilmCannotBeIssued() {
        assertThrows(BusinessException.class, () -> issue(v2, List.of(1L), "op-draft"));
        assertThrows(BusinessException.class, () -> tx.execute(s -> copies.issueVersion(11, v1,
                new FilmCommands.IssueVersion(BigDecimal.ONE, "张", null, null, List.of(1L), "op-foreign"))));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM biz_request", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM film_copy", Integer.class));
    }

    @Test
    void newPublishedVersionDoesNotRewriteExistingCopyOrCoverage() {
        Object result = issueFor("op-history");
        long copyId = copyId(result);
        String before = db.queryForObject("SELECT content_snapshot FROM film_copy WHERE copy_id=?", String.class, copyId);
        long versionBefore = db.queryForObject("SELECT film_version_id FROM film_copy WHERE copy_id=?", Long.class, copyId);
        tx.execute(s -> versions.publish(1, v2, new FilmVersionModels.Revision(0)));
        assertEquals("PUBLISHED", db.queryForObject("SELECT status FROM film_version WHERE version_id=?", String.class, v2));
        assertEquals("SUPERSEDED", db.queryForObject("SELECT status FROM film_version WHERE version_id=?", String.class, v1));
        assertEquals(before, db.queryForObject("SELECT content_snapshot FROM film_copy WHERE copy_id=?", String.class, copyId));
        assertEquals(versionBefore, db.queryForObject("SELECT film_version_id FROM film_copy WHERE copy_id=?", Long.class, copyId));
        var detail = plates.copyDetail(copyId);
        assertEquals(v1, ((Number) detail.get("filmVersionId")).longValue());
        assertEquals(1, detail.get("filmVersionNo"));
        assertEquals(2, ((List<?>) detail.get("styles")).size());
    }

    @Test
    void plateSourceCapturesVersionAndWashKeepsHistory() {
        Object issued = issueFor("op-plate");
        long copyId = copyId(issued);
        long requestId = ((Number) ((Map<?, ?>) issued).get("requestId")).longValue();
        tx.execute(s -> copies.receive(10, requestId, new FilmCommands.Receive(null, List.of(
                new FilmCommands.CopyInput(null, "柜A", null, null, null, copyId, 0)), "op-receive")));
        db.update("INSERT INTO engineering_screen_frame(frame_id,frame_no,status,v2_registered,del_flag) VALUES(40,'FR40','READY',1,'0')");
        db.update("INSERT INTO print_frame_stretch(stretch_id,frame_id,mesh,tension_n_cm,qualified,stretch_time) VALUES(50,40,200,20,1,NOW(3))");
        String sources = "[{\"model\":\"FILM\",\"copyId\":" + copyId + ",\"styles\":[{\"styleId\":1}]}]";
        var created = plateAction("maker", 0, "create", command(0, Map.of(
                "frameId", 40, "stretchId", 50, "position", "面板", "plateNo", "P-V1",
                "sourcesJson", sources)));
        long plateId = ((Number) created.get("plateId")).longValue();
        String stored = db.queryForObject("SELECT sources_json FROM engineering_screen_plate WHERE plate_id=?", String.class, plateId);
        JsonNode source = read(stored).get(0);
        assertEquals("FILM", source.path("model").asText());
        assertEquals("FILM_VERSION", source.path("sourceModel").asText());
        assertEquals(copyId, source.path("copyId").asLong());
        assertEquals(v1, source.path("filmVersionId").asLong());
        assertEquals(1, source.path("filmVersionNo").asInt());
        assertEquals(1, source.path("styles").size());
        assertEquals(1, source.path("styles").get(0).path("styleId").asLong());
        // 放行与洗版只改状态/结束信息，不得重写来源身份。
        assertThrows(BusinessException.class,
                () -> plateAction("maker", plateId, "release", command(0, Map.of("inspection", "本人不可放行"))));
        plateAction("inspector", plateId, "release", command(0, Map.of("inspection", "检验通过")));
        var released = db.queryForMap("SELECT status,released_by,released_time FROM engineering_screen_plate WHERE plate_id=?", plateId);
        assertEquals("RELEASED", released.get("status"));
        assertEquals("inspector", released.get("released_by"));
        assertNotNull(released.get("released_time"));
        String beforeWash = db.queryForObject("SELECT sources_json FROM engineering_screen_plate WHERE plate_id=?", String.class, plateId);
        plateAction("washer", plateId, "wash", command(1, Map.of("reason", "换版洗版")));
        var washed = db.queryForMap("SELECT status,sources_json,released_by,released_time,version_id,film_copy_id FROM engineering_screen_plate WHERE plate_id=?", plateId);
        assertEquals("WASHED", washed.get("status"));
        assertEquals(beforeWash, washed.get("sources_json"));
        assertEquals("inspector", washed.get("released_by"));
        assertNotNull(washed.get("released_time"));
        assertNull(washed.get("version_id"));
        assertNull(washed.get("film_copy_id"));
        // 实体片与版本来源不被洗版改写。
        assertEquals(v1, db.queryForObject("SELECT film_version_id FROM film_copy WHERE copy_id=?", Long.class, copyId));
        assertEquals("AVAILABLE", db.queryForObject("SELECT status FROM film_copy WHERE copy_id=?", String.class, copyId));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM film_copy_style WHERE copy_id=?", Integer.class, copyId));
    }

    @Test
    void plateWithMultipleFilmsStoresEveryCopyIdAndWashKeepsThem() {
        var first = issue(v1, List.of(1L), "op-multi-a");
        var second = issue(v1, List.of(2L), "op-multi-b");
        long copyA = copyId(first), copyB = copyId(second);
        assertNotEquals(copyA, copyB);
        long requestA = ((Number) ((Map<?, ?>) first).get("requestId")).longValue();
        long requestB = ((Number) ((Map<?, ?>) second).get("requestId")).longValue();
        tx.execute(s -> copies.receive(10, requestA, new FilmCommands.Receive(null, List.of(
                new FilmCommands.CopyInput(null, "柜A", "300 × 200 mm", null, null, copyA, 0)), "op-recv-a")));
        tx.execute(s -> copies.receive(10, requestB, new FilmCommands.Receive(null, List.of(
                new FilmCommands.CopyInput(null, "柜B", "300 × 200 mm", null, null, copyB, 0)), "op-recv-b")));
        assertEquals("AVAILABLE", db.queryForObject("SELECT status FROM film_copy WHERE copy_id=?", String.class, copyA));
        assertEquals("300 × 200 mm", db.queryForObject("SELECT size FROM film_copy WHERE copy_id=?", String.class, copyA));
        db.update("INSERT INTO engineering_screen_frame(frame_id,frame_no,status,v2_registered,del_flag) VALUES(41,'FR41','READY',1,'0')");
        db.update("INSERT INTO print_frame_stretch(stretch_id,frame_id,mesh,tension_n_cm,qualified,stretch_time) VALUES(51,41,200,20,1,NOW(3))");
        long low = Math.min(copyA, copyB), high = Math.max(copyA, copyB);
        String sources = "[{\"model\":\"FILM\",\"copyId\":" + low + ",\"styles\":[{\"styleId\":1}]},"
                + "{\"model\":\"FILM\",\"copyId\":" + high + ",\"styles\":[{\"styleId\":2}]}]";
        var created = plateAction("maker", 0, "create", command(0, Map.of(
                "frameId", 41, "stretchId", 51, "position", "面板", "plateNo", "P-MULTI",
                "sourcesJson", sources)));
        long plateId = ((Number) created.get("plateId")).longValue();
        String stored = db.queryForObject("SELECT sources_json FROM engineering_screen_plate WHERE plate_id=?", String.class, plateId);
        JsonNode captured = read(stored);
        assertEquals(2, captured.size());
        assertEquals(low, captured.get(0).path("copyId").asLong());
        assertEquals(1, captured.get(0).path("styles").get(0).path("styleId").asLong());
        assertEquals(high, captured.get(1).path("copyId").asLong());
        assertEquals(2, captured.get(1).path("styles").get(0).path("styleId").asLong());
        plateAction("inspector", plateId, "release", command(0, Map.of("inspection", "检验通过")));
        plateAction("washer", plateId, "wash", command(1, Map.of("reason", "换版洗版")));
        assertEquals(stored, db.queryForObject("SELECT sources_json FROM engineering_screen_plate WHERE plate_id=?", String.class, plateId));
        assertEquals(2, read(db.queryForObject("SELECT sources_json FROM engineering_screen_plate WHERE plate_id=?", String.class, plateId)).size());
        assertEquals("AVAILABLE", db.queryForObject("SELECT status FROM film_copy WHERE copy_id=?", String.class, copyA));
        assertEquals("AVAILABLE", db.queryForObject("SELECT status FROM film_copy WHERE copy_id=?", String.class, copyB));
    }

    @Test
    void concurrentSameOperationCreatesOneRequest() throws Exception {
        var manager = new DataSourceTransactionManager(dataSource);
        var concurrent = new TransactionTemplate(manager);
        concurrent.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        var start = new CountDownLatch(1);
        Callable<Map<String, Object>> call = () -> {
            assertTrue(start.await(10, TimeUnit.SECONDS));
            try (var local = mockStatic(SecurityUtils.class)) {
                local.when(SecurityUtils::getUsername).thenReturn("concurrent");
                return concurrent.execute(s -> copies.issueVersion(10, v1,
                        new FilmCommands.IssueVersion(BigDecimal.ONE, "张", null, null, List.of(1L), "op-concurrent")));
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(call);
            var second = pool.submit(call);
            start.countDown();
            var left = first.get(20, TimeUnit.SECONDS);
            var right = second.get(20, TimeUnit.SECONDS);
            assertEquals(((Number) left.get("requestId")).longValue(), ((Number) right.get("requestId")).longValue());
        }
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM biz_request", Integer.class));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM film_copy", Integer.class));
    }

    private JsonNode read(Object raw) {
        try {
            return json.readTree(Objects.toString(raw, "{}"));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }
}
