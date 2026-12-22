package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 菲林规范草稿（任务码 dev-20261208-137）：随机隔离 schema + 真实迁移 455/460 + 121 建档服务，
 * 验证“攒着改、定版才发版”：连续加行版本号不变、定版只 +1 且只换变化行指针、放弃无副作用、作废行定版才终态。
 */
@Timeout(120)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_DRAFT_MYSQL", matches = "1")
class FilmDraftMysqlTest {
    static final List<String> BASE_TABLES = List.of("product", "film", "style", "film_style_rel", "sys_attachment",
        "engineering_routing", "engineering_routing_item");
    static String schema;
    static JdbcTemplate admin, db;
    static TransactionTemplate tx;
    static FilmProductArchiveService archiveService;
    static FilmDraftService draftService;
    static FilmVersionService versionService;
    static ISysAttachmentService attachments;
    static org.mockito.MockedStatic<SecurityUtils> security;
    static AtomicLong fileIds = new AtomicLong(900000);
    static AtomicInteger sequence = new AtomicInteger();
    static final ObjectMapper json = new ObjectMapper();

    @BeforeAll
    static void migrate() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "jjx_film_draft_test_" + suffix;
        admin = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        db = schemaDb(schema);
        run(db, "455_film_version_foundation.sql");
        run(db, "460_film_style_effective_pointer.sql");

        var versionRepository = new FilmVersionRepository(db);
        var versionQuery = new FilmVersionQuery(db);
        var snapshot = new FilmVersionSnapshot(json);
        attachments = mock(ISysAttachmentService.class);
        when(attachments.uploadAttachment(any(MultipartFile.class), anyString(), anyLong(), any()))
            .thenAnswer(invocation -> {
                MultipartFile file = invocation.getArgument(0);
                String bizType = invocation.getArgument(1);
                long bizId = ((Number) invocation.getArgument(2)).longValue();
                long id = fileIds.incrementAndGet();
                db.update("INSERT INTO sys_attachment(id,biz_type,biz_id,file_name,file_path,file_type,deleted,upload_state)"
                        + " VALUES(?,?,?,?,?,?,0,'BOUND')",
                    id, bizType, bizId, file.getOriginalFilename(), "/tmp/" + id, file.getContentType());
                return id;
            });
        when(attachments.deleteAttachment(anyLong())).thenAnswer(invocation -> {
            db.update("UPDATE sys_attachment SET deleted=1 WHERE id=?", ((Number) invocation.getArgument(0)).longValue());
            return true;
        });
        RedisSequenceService numbers = mock(RedisSequenceService.class);
        when(numbers.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
            .thenAnswer(invocation -> invocation.getArgument(1) + "T" + sequence.incrementAndGet());
        versionService = new FilmVersionService(versionRepository, versionQuery, snapshot);
        archiveService = new FilmProductArchiveService(new FilmProductArchiveRepository(db), versionRepository,
            versionService, attachments, numbers);
        draftService = new FilmDraftService(new FilmProductArchiveRepository(db), versionRepository,
            versionQuery, snapshot, attachments, numbers, new FilmAffectedRouteQuery(db));
        ReflectionTestUtils.setField(draftService, "coPlateService",
            new FilmStyleCoPlateService(db, new FilmStyleCoPlateQuery(db)));
        tx = new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("draft-test");
    }

    @BeforeEach
    void clean() {
        fileIds.set(900000);
        sequence.set(0);
        db.execute("SET FOREIGN_KEY_CHECKS=0");
        for (String table : List.of("film_style_current", "film_version", "film_master", "film_style_rel",
                "film", "style", "sys_attachment", "product"))
            db.update("DELETE FROM " + table);
        db.execute("SET FOREIGN_KEY_CHECKS=1");
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES(1,'P-2612-003','抽屉盒')");
    }

    @AfterAll
    static void dropSchema() {
        if (security != null) security.close();
        if (admin != null && schema != null && schema.matches("jjx_film_draft_test_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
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

    static MultipartFile image(String name) {
        return new MockMultipartFile("images", name, "image/png", new byte[]{1, 2, 3});
    }

    static MultipartFile design() {
        return new MockMultipartFile("design", "design.png", "image/png", new byte[]{9, 8, 7});
    }

    /** 用 121 聚合建档建 V1（两行）作为定版基线。 */
    Map<String, Object> seed() {
        var rows = new ArrayList<FilmCommands.StyleRow>();
        rows.add(new FilmCommands.StyleRow(null, "覆黑", "9001", "黑墨", "丝印", "哑光", 300));
        rows.add(new FilmCommands.StyleRow(null, "烫金", "9002", "金墨", "烫金", "亮光", 250));
        return tx.execute(status -> archiveService.create(
            new FilmCommands.ProductArchive(1L, "抽屉盒菲林", rows), design(),
            List.of(image("a.png"), image("b.png")), List.of(0, 1)));
    }

    Map<String, Object> ensure() {
        return tx.execute(status -> draftService.ensure(1L));
    }

    Map<String, Object> save(int revision, List<FilmCommands.DraftStyle> rows,
                             List<MultipartFile> images, List<Integer> slots) {
        return tx.execute(status -> draftService.save(1L,
            new FilmCommands.DraftSave("抽屉盒菲林（改）", null, rows, revision), null, images, slots));
    }

    Map<String, Object> publish(int revision) {
        return tx.execute(status -> draftService.publish(1L, new FilmCommands.DraftPublish(revision)));
    }

    List<FilmCommands.DraftStyle> publishedRows() {
        List<FilmCommands.DraftStyle> rows = new ArrayList<>();
        for (var row : db.queryForList("SELECT style_id,name,color_no,ink_no,print_side,finish,mesh"
                + " FROM style WHERE product_id=1 ORDER BY style_id")) {
            rows.add(new FilmCommands.DraftStyle(((Number) row.get("style_id")).longValue(),
                String.valueOf(row.get("name")), String.valueOf(row.get("color_no")),
                row.get("ink_no") == null ? null : String.valueOf(row.get("ink_no")),
                row.get("print_side") == null ? null : String.valueOf(row.get("print_side")),
                row.get("finish") == null ? null : String.valueOf(row.get("finish")),
                row.get("mesh") == null ? null : ((Number) row.get("mesh")).intValue()));
        }
        return rows;
    }

    static List<FilmCommands.DraftStyle> draftRows(Map<String, Object> draft) {
        List<FilmCommands.DraftStyle> rows = new ArrayList<>();
        for (JsonNode row : (JsonNode) draft.get("styles")) {
            rows.add(new FilmCommands.DraftStyle(row.path("styleId").asLong(), row.path("name").asText(),
                row.path("colorNo").asText(), row.path("inkNo").isTextual() ? row.path("inkNo").asText() : null,
                row.path("printSide").isTextual() ? row.path("printSide").asText() : null,
                row.path("finish").isTextual() ? row.path("finish").asText() : null,
                row.path("mesh").isNumber() ? row.path("mesh").asInt() : null));
        }
        return rows;
    }

    static FilmCommands.DraftStyle draft(String name, String colorNo) {
        return new FilmCommands.DraftStyle(null, name, colorNo, null, "丝印", "哑光", 300);
    }

    long currentVersionId() {
        return db.queryForObject("SELECT version_id FROM film_version WHERE status='PUBLISHED'", Long.class);
    }

    int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    Map<Long, Long> pointers() {
        Map<Long, Long> result = new LinkedHashMap<>();
        for (var row : db.queryForList("SELECT style_id,version_id FROM film_style_current"))
            result.put(((Number) row.get("style_id")).longValue(), ((Number) row.get("version_id")).longValue());
        return result;
    }

    JsonNode snapshot(long versionId) {
        try {
            return json.readTree(db.queryForObject(
                "SELECT content_snapshot FROM film_version WHERE version_id=?", String.class, versionId));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException(error);
        }
    }

    @Test
    void saveAppliesPendingCoPlateForUnsavedRowsToExistingAndSubmittedRows() {
        var archive = seed();
        long existing = ((Number) ((List<?>) archive.get("styleIds")).get(0)).longValue();
        var draft = ensure();
        int revision = ((Number) draft.get("revision")).intValue();
        var rows = new ArrayList<FilmCommands.DraftStyle>();
        rows.add(new FilmCommands.DraftStyle(existing, "覆黑", "9001", "黑墨", "丝印", "哑光", 300));
        rows.add(new FilmCommands.DraftStyle(null, "烫金-共版", "9002", "金墨", "烫金", "亮光", 250,
                null, null, 0));
        rows.add(new FilmCommands.DraftStyle(null, "压凹-共版", "9003", "凹墨", "压凹", "亮光", 250,
                null, existing, null));
        save(revision, rows, List.of(image("c.png"), image("d.png")), List.of(1, 2));

        Long group = db.queryForObject("SELECT co_plate_group_id FROM style WHERE style_id=?", Long.class, existing);
        assertNotNull(group);
        assertEquals(group, db.queryForObject(
                "SELECT co_plate_group_id FROM style WHERE name=?", Long.class, "烫金-共版"));
        assertEquals(group, db.queryForObject(
                "SELECT co_plate_group_id FROM style WHERE name=?", Long.class, "压凹-共版"));
    }

    @Test
    void savingRowsNeverChangesVersionNumberUntilPublish() {
        var archive = seed();
        long v1 = ((Number) archive.get("versionId")).longValue();
        var beforePointers = pointers();
        int beforeVersions = count("film_version");

        var draft = ensure();
        assertEquals(2, ((Number) draft.get("versionNo")).intValue());
        assertEquals("DRAFT", draft.get("status"));
        assertEquals(2, ((Number) draft.get("styleCount")).intValue());
        assertEquals(beforeVersions + 1, count("film_version"));
        assertEquals(v1, currentVersionId());
        assertEquals(beforePointers, pointers());

        var rows = new ArrayList<>(publishedRows());
        rows.add(draft("局部光油", "9011"));
        rows.add(draft("压纹", "9012"));
        rows.add(draft("覆哑", "9013"));
        var first = save(((Number) draft.get("revision")).intValue(), rows,
            List.of(image("c.png"), image("d.png"), image("e.png")), List.of(2, 3, 4));
        assertEquals(5, ((Number) first.get("styleCount")).intValue());
        assertEquals(2, ((Number) first.get("versionNo")).intValue());
        assertEquals(v1, currentVersionId());
        assertEquals(beforeVersions + 1, count("film_version"));
        assertEquals(5, count("style"));
        assertEquals(2, count("film_style_current"));

        var secondRows = new ArrayList<>(draftRows(first));
        secondRows.add(draft("新增第四行", "9014"));
        var second = save(((Number) first.get("revision")).intValue(), secondRows,
            List.of(image("f.png")), List.of(5));
        assertEquals(6, ((Number) second.get("styleCount")).intValue());
        assertEquals(2, ((Number) second.get("versionNo")).intValue());
        assertEquals(v1, currentVersionId());
        assertEquals(beforeVersions + 1, count("film_version"));

        var published = publish(((Number) second.get("revision")).intValue());
        assertEquals(2, ((Number) published.get("versionNo")).intValue());
        assertEquals("PUBLISHED", published.get("status"));
        assertEquals(4, ((Number) published.get("changedRowCount")).intValue());
        assertEquals(6, ((Number) published.get("styleCount")).intValue());
        assertEquals(2, count("film_version"));
        assertEquals(6, count("film_style_current"));
        assertEquals(v1, pointers().get(((Number) ((List<?>) archive.get("styleIds")).get(0)).longValue()));
        assertEquals(2, ((Number) published.get("versionNo")).intValue());
        assertEquals("SUPERSEDED", db.queryForObject(
            "SELECT status FROM film_version WHERE version_id=?", String.class, v1));
        assertEquals(6, snapshot(currentVersionId()).path("styles").size());
        assertEquals(6, count("film_style_rel"));
    }

    @Test
    void discardRestoresPublishedVersionAndDeletesDraftArtifacts() {
        seed();
        long v1 = currentVersionId();
        int versionsBefore = count("film_version");
        int stylesBefore = count("style");
        int attachmentsBefore = db.queryForObject("SELECT COUNT(*) FROM sys_attachment WHERE deleted=0", Integer.class);
        var draft = ensure();
        var rows = new ArrayList<>(publishedRows());
        rows.add(draft("局部光油", "9011"));
        save(((Number) draft.get("revision")).intValue(), rows, List.of(image("c.png")), List.of(2));
        assertEquals(stylesBefore + 1, count("style"));

        var discarded = tx.execute(status -> draftService.discard(1L));
        assertEquals(v1, currentVersionId());
        assertEquals(versionsBefore, count("film_version"));
        assertEquals(stylesBefore, count("style"));
        assertEquals(attachmentsBefore, db.queryForObject("SELECT COUNT(*) FROM sys_attachment WHERE deleted=0", Integer.class));
        assertEquals(2, count("film_style_current"));
        assertEquals(1, ((Number) discarded.get("versionNo")).longValue());
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM film_version WHERE status='DRAFT'", Integer.class));
    }

    @Test
    void voidRowOnlyTakesEffectAtPublish() {
        var archive = seed();
        long v1 = ((Number) archive.get("versionId")).longValue();
        List<?> styleIds = (List<?>) archive.get("styleIds");
        long first = ((Number) styleIds.get(0)).longValue();
        long second = ((Number) styleIds.get(1)).longValue();
        var draft = ensure();
        var rows = new ArrayList<>(publishedRows());
        rows.removeIf((row) -> row.styleId() == second);
        var saved = save(((Number) draft.get("revision")).intValue(), rows, List.of(), List.of());
        assertEquals("ACTIVE", db.queryForObject("SELECT status FROM style WHERE style_id=?", String.class, second));
        assertEquals(1, ((Number) saved.get("styleCount")).intValue());

        var published = publish(((Number) saved.get("revision")).intValue());
        assertEquals("VOID", db.queryForObject("SELECT status FROM style WHERE style_id=?", String.class, second));
        assertEquals(v1, pointers().get(first));
        assertFalse(pointers().containsKey(second));
        assertEquals(2, ((Number) published.get("versionNo")).intValue());
        assertEquals(1, ((Number) published.get("voidedRowCount")).intValue());
    }

    @Test
    void draftCreationSkipsRowsAlreadyVoidedAndKeepsPublishedHistory() {
        var archive = seed();
        long v1 = ((Number) archive.get("versionId")).longValue();
        List<?> styleIds = (List<?>) archive.get("styleIds");
        long second = ((Number) styleIds.get(1)).longValue();
        db.update("UPDATE style SET status='VOID' WHERE style_id=?", second);

        var draft = ensure();
        assertEquals(1, ((Number) draft.get("styleCount")).intValue(), "草稿不再带入已作废行");
        assertEquals(1, ((JsonNode) draft.get("styles")).size());
        assertEquals(2, snapshot(v1).path("styles").size(), "历史版本快照不动");
        assertEquals(v1, pointers().get(second), "作废行历史指针保留");

        var published = publish(((Number) draft.get("revision")).intValue());
        assertEquals(2, ((Number) published.get("versionNo")).intValue());
        assertEquals(1, ((Number) published.get("styleCount")).intValue());
        assertEquals(1, snapshot(currentVersionId()).path("styles").size());
        assertEquals(0, ((Number) published.get("voidedRowCount")).intValue(), "已作废行不重复置终态");
        assertEquals(0, ((Number) published.get("skippedVoidCount")).intValue());
        assertEquals(v1, pointers().get(second), "已作废行历史指针不删");
        assertEquals("VOID", db.queryForObject("SELECT status FROM style WHERE style_id=?", String.class, second));
    }

    @Test
    void publishSkipsRowVoidedDuringEditingAndReportsCount() {
        var archive = seed();
        long v1 = ((Number) archive.get("versionId")).longValue();
        List<?> styleIds = (List<?>) archive.get("styleIds");
        long second = ((Number) styleIds.get(1)).longValue();
        var draft = ensure();
        assertEquals(2, ((Number) draft.get("styleCount")).intValue());

        db.update("UPDATE style SET status='VOID' WHERE style_id=?", second);
        var published = publish(((Number) draft.get("revision")).intValue());

        assertEquals(2, ((Number) published.get("versionNo")).intValue());
        assertEquals(1, ((Number) published.get("styleCount")).intValue());
        assertEquals(1, ((Number) published.get("skippedVoidCount")).intValue(), "发布前自动剔除并计数");
        assertEquals(0, ((Number) published.get("voidedRowCount")).intValue(), "作废行不重复置终态");
        assertEquals(1, snapshot(currentVersionId()).path("styles").size(), "新版本不含作废行");
        assertEquals(v1, pointers().get(second), "作废行历史指针保留");
        assertEquals("VOID", db.queryForObject("SELECT status FROM style WHERE style_id=?", String.class, second));
    }

    @Test
    void publishDoesNotReactivateDisabledRow() {
        var archive = seed();
        List<?> styleIds = (List<?>) archive.get("styleIds");
        long second = ((Number) styleIds.get(1)).longValue();
        var draft = ensure();
        db.update("UPDATE style SET status='DISABLED' WHERE style_id=?", second);

        var published = publish(((Number) draft.get("revision")).intValue());

        assertEquals(2, ((Number) published.get("versionNo")).intValue());
        assertEquals("DISABLED", db.queryForObject("SELECT status FROM style WHERE style_id=?", String.class, second),
                "发布不把停用行回写成启用");
        assertEquals(2, snapshot(currentVersionId()).path("styles").size(), "停用行沿用原内容");
        assertEquals(0, ((Number) published.get("skippedVoidCount")).intValue());
    }

    @Test
    void appendEndpointWritesDraftOnlyAndDiscardLeavesPublishedData() {
        var archive = seed();
        long v1 = ((Number) archive.get("versionId")).longValue();
        var draft = ensure();
        var command = new FilmCommands.AppendStyle(1L, "局部光油", "9011", null, "丝印", null, 300,
            null, v1);
        var result = tx.execute(status -> draftService.appendDraftRow(command, image("c.png")));
        assertEquals(3, ((Number) result.get("styleCount")).intValue());
        assertEquals(2, ((Number) result.get("versionNo")).intValue());
        assertEquals(v1, currentVersionId());
        assertEquals(2, count("film_style_current"));

        tx.execute(status -> draftService.discard(1L));
        assertEquals(2, count("style"));
        assertEquals(1, count("film_version"));
        assertEquals(2, count("film_style_current"));
        assertEquals(v1, currentVersionId());
    }
    @Test
    void printRequirementsPersistFreezeAndOnlyChangedRowSwitchesVersion() throws Exception {
        seed();
        long previous = currentVersionId();
        var previousSnapshot = db.queryForObject("SELECT content_snapshot FROM film_version WHERE version_id=?", String.class, previous);
        var opened = ensure();
        var rows = publishedRows();
        var first = rows.getFirst();
        String options = "{\"direction\":\"反印\",\"tags\":[\"打底\",\"遮光\"]}";
        rows.set(0, new FilmCommands.DraftStyle(first.styleId(), first.name(), first.colorNo(), first.inkNo(),
            first.printSide(), first.finish(), first.mesh(), options));
        var saved = save(((Number)opened.get("revision")).intValue(), rows, List.of(), List.of());
        assertEquals(options, ((JsonNode)saved.get("styles")).get(0).path("printOptions").asText());
        assertNull(db.queryForObject("SELECT print_options FROM style WHERE style_id=?", String.class, first.styleId()));
        var published = publish(((Number)saved.get("revision")).intValue());
        assertEquals(1, published.get("changedRowCount"));
        assertEquals(options, FilmPrintOptions.normalize(db.queryForObject("SELECT print_options FROM style WHERE style_id=?", String.class, first.styleId())));
        assertEquals(previousSnapshot, db.queryForObject("SELECT content_snapshot FROM film_version WHERE version_id=?", String.class, previous));
        assertEquals(((Number)published.get("versionId")).longValue(), pointers().get(first.styleId()));
        assertEquals(previous, pointers().get(rows.get(1).styleId()));
        var frozen = tx.execute(status -> versionService.freezeCurrent(1L, List.of(first.styleId())));
        assertEquals(options, frozen.path("styles").get(0).path("printOptions").asText());
    }

    long insertOrphan(long productId, String styleNo, String status) {
        db.update("INSERT INTO style(style_no,name,product_id,color_no,print_side,finish,mesh,status)"
                + " VALUES(?,?,?,?,?,?,?,?)", styleNo, "路线草稿", productId, "9015", "丝印", "备注", 300, status);
        return db.queryForObject("SELECT style_id FROM style WHERE style_no=?", Long.class, styleNo);
    }

    @Test
    void saveAcceptsSameProductFreeDraftStyleAndPublishVersionsIt() {
        var archive = seed();
        long v1 = ((Number) archive.get("versionId")).longValue();
        var draft = ensure();
        long orphanId = insertOrphan(1L, "ST-ORPHAN-1", "DRAFT");

        var rows = new ArrayList<>(draftRows(draft));
        rows.add(new FilmCommands.DraftStyle(orphanId, "路线草稿", "9015", null, "丝印", "备注", 300));
        var saved = save(((Number) draft.get("revision")).intValue(), rows,
                List.of(image("orphan.png")), List.of(rows.size() - 1));
        assertEquals(3, ((Number) saved.get("styleCount")).intValue());
        boolean found = false;
        for (JsonNode row : (JsonNode) saved.get("styles")) {
            if (row.path("styleId").asLong() == orphanId) found = true;
        }
        assertTrue(found, "游离草稿已纳入草稿快照");
        assertEquals("ST-ORPHAN-1", db.queryForObject("SELECT style_no FROM style WHERE style_id=?", String.class, orphanId));
        assertEquals("DRAFT", db.queryForObject("SELECT status FROM style WHERE style_id=?", String.class, orphanId));
        assertNull(db.queryForObject("SELECT image_file_id FROM style WHERE style_id=?", Long.class, orphanId));

        var published = publish(((Number) saved.get("revision")).intValue());
        assertEquals(2, ((Number) published.get("versionNo")).intValue());
        assertEquals("ACTIVE", db.queryForObject("SELECT status FROM style WHERE style_id=?", String.class, orphanId));
        assertTrue(pointers().containsKey(orphanId), "定版后写入行级生效指针");
        assertEquals(3, count("film_style_current"));
        assertEquals(3, count("film_style_rel"), "纳入的草稿行定版时补档案关联");
        assertEquals(v1, pointers().get(((Number) ((List<?>) archive.get("styleIds")).get(0)).longValue()));
    }

    @Test
    void saveRejectsOrphanStyleFromAnotherProduct() {
        seed();
        var draft = ensure();
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES(2,'P-OTHER','其他')");
        long orphanId = insertOrphan(2L, "ST-OTHER", "DRAFT");
        var rows = new ArrayList<>(draftRows(draft));
        rows.add(new FilmCommands.DraftStyle(orphanId, "他产品草稿", "9016", null, null, null, null));
        BusinessException error = assertThrows(BusinessException.class,
                () -> save(((Number) draft.get("revision")).intValue(), rows, List.of(), List.of()));
        assertTrue(error.getMessage().contains("不属于当前产品"));
    }

    @Test
    void saveRejectsNonDraftOrphanStyle() {
        seed();
        var draft = ensure();
        long activeId = insertOrphan(1L, "ST-ACTIVE", "ACTIVE");
        var rows = new ArrayList<>(draftRows(draft));
        rows.add(new FilmCommands.DraftStyle(activeId, "已启用样式", "9017", null, null, null, null));
        BusinessException error = assertThrows(BusinessException.class,
                () -> save(((Number) draft.get("revision")).intValue(), rows, List.of(), List.of()));
        assertTrue(error.getMessage().contains("只有草稿色版行"));
        assertEquals("ACTIVE", db.queryForObject("SELECT status FROM style WHERE style_id=?", String.class, activeId));
    }

    @Test
    void saveRejectsDuplicateFreeDraftStyle() {
        seed();
        var draft = ensure();
        long orphanId = insertOrphan(1L, "ST-DUP", "DRAFT");
        var rows = new ArrayList<>(draftRows(draft));
        rows.add(new FilmCommands.DraftStyle(orphanId, "重复草稿", "9018", null, null, null, null));
        rows.add(new FilmCommands.DraftStyle(orphanId, "重复草稿", "9018", null, null, null, null));
        BusinessException error = assertThrows(BusinessException.class,
                () -> save(((Number) draft.get("revision")).intValue(), rows,
                        List.of(image("dup.png")), List.of(rows.size() - 2)));
        assertTrue(error.getMessage().contains("不能重复"));
    }

    @Test
    void discardKeepsFreeDraftStyleForRouteBinding() {
        seed();
        var draft = ensure();
        long orphanId = insertOrphan(1L, "ST-KEEP", "DRAFT");
        var rows = new ArrayList<>(draftRows(draft));
        rows.add(new FilmCommands.DraftStyle(orphanId, "保留草稿", "9019", null, null, null, null));
        save(((Number) draft.get("revision")).intValue(), rows, List.of(image("keep.png")), List.of(rows.size() - 1));
        tx.execute(status -> draftService.discard(1L));
        assertEquals("DRAFT", db.queryForObject("SELECT status FROM style WHERE style_id=?", String.class, orphanId));
        assertEquals("ST-KEEP", db.queryForObject("SELECT style_no FROM style WHERE style_id=?", String.class, orphanId));
    }

    @Test
    void initialArchiveStoresPrintRequirementsAndNoteInV1() {
        String options = "{\"direction\":\"反印\",\"tags\":[\"遮光\"]}";
        var row = new FilmCommands.StyleRow(null, "遮光层", "客户色-A", null, "丝印", "注意套位", 300, options);
        tx.execute(status -> archiveService.create(new FilmCommands.ProductArchive(1L, "菲林", List.of(row)),
            design(), List.of(image("a.png")), List.of(0)));
        long id = db.queryForObject("SELECT style_id FROM style", Long.class);
        assertEquals(options, FilmPrintOptions.normalize(db.queryForObject("SELECT print_options FROM style WHERE style_id=?", String.class, id)));
        var frozen = tx.execute(status -> versionService.freezeCurrent(1L, List.of(id)));
        assertEquals(options, FilmPrintOptions.normalize(frozen.path("styles").get(0).path("printOptions").asText()));
        assertEquals("注意套位", frozen.path("styles").get(0).path("finish").asText());
    }

}
