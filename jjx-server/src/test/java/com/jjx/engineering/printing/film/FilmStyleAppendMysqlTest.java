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
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 已有菲林规范增补色版行（任务码 dev-20261208-135）：随机隔离 schema + 真实迁移 455/460，
 * 覆盖「全部行已作废」的产品从台账加一行并发布 V2：新行 ACTIVE 且指针指 V2，旧行状态与指针原样不变，
 * V1 转 SUPERSEDED；重复提交、脏入参、附件失败都不留半条数据。只销毁自己的 schema，不写正式库。
 */
@Timeout(120)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_APPEND_MYSQL", matches = "1")
class FilmStyleAppendMysqlTest {
    static final List<String> BASE_TABLES = List.of("product", "film", "style", "film_style_rel", "sys_attachment",
        "film_copy", "film_copy_style", "engineering_screen_plate");
    static String schema;
    static JdbcTemplate admin, db;
    static TransactionTemplate tx;
    static FilmProductArchiveService archiveService;
    static FilmStyleAppendService appendService;
    static FilmVersionService versionService;
    static FilmLedgerService ledgerService;
    static ISysAttachmentService attachments;
    static org.mockito.MockedStatic<SecurityUtils> security;
    static AtomicLong fileIds = new AtomicLong(900000);
    static AtomicInteger sequence = new AtomicInteger();
    static final ObjectMapper json = new ObjectMapper();

    @BeforeAll
    static void migrate() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "jjx_film_append_test_" + suffix;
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
                if (file.getOriginalFilename() != null && file.getOriginalFilename().startsWith("fail"))
                    throw new BusinessException(500, "模拟附件上传失败");
                long id = fileIds.incrementAndGet();
                db.update("INSERT INTO sys_attachment(id,biz_type,biz_id,file_name,file_path,file_type,deleted,upload_state)"
                        + " VALUES(?,?,?,?,?,?,0,'BOUND')",
                    id, bizType, bizId, file.getOriginalFilename(), "/tmp/" + id, file.getContentType());
                return id;
            });
        RedisSequenceService numbers = mock(RedisSequenceService.class);
        when(numbers.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
            .thenAnswer(invocation -> invocation.getArgument(1) + "T" + sequence.incrementAndGet());
        versionService = new FilmVersionService(versionRepository, versionQuery, snapshot);
        archiveService = new FilmProductArchiveService(new FilmProductArchiveRepository(db), versionRepository,
            versionService, attachments, numbers);
        appendService = new FilmStyleAppendService(new FilmProductArchiveRepository(db), versionRepository,
            versionQuery, snapshot, attachments, numbers);
        ledgerService = new FilmLedgerService(new FilmLedgerQuery(db));
        tx = new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("append-test");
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
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES"
            + "(1,'P-2612-003','抽屉盒'),(2,'P-2612-004','手提袋')");
    }

    @AfterAll
    static void dropSchema() {
        if (security != null) security.close();
        if (admin != null && schema != null && schema.matches("jjx_film_append_test_[0-9a-f]{32}"))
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

    /** 建一版 V1（两行）+ 全部分配图案，再由业务把它行全部置作废，模拟 YL-001 现状。 */
    Map<String, Object> seedAllVoidedArchive() {
        var rows = new ArrayList<FilmCommands.StyleRow>();
        rows.add(new FilmCommands.StyleRow(null, "反印蓝色", "9003", "黑墨", "丝印", "哑光", 300));
        rows.add(new FilmCommands.StyleRow(null, "烫金", "9009", "金墨", "烫金", "亮光", 250));
        Map<String, Object> archive = tx.execute(status -> archiveService.create(
            new FilmCommands.ProductArchive(1L, "抽屉盒菲林", rows), design(),
            List.of(image("a.png"), image("b.png")), List.of(0, 1)));
        long versionId = ((Number) archive.get("versionId")).longValue();
        db.update("UPDATE style SET status='VOID', lock_version=lock_version+1");
        return archive;
    }

    static List<Long> styleIdsOf(Map<String, Object> archive) {
        List<Long> ids = new ArrayList<>();
        for (Object id : (List<?>) archive.get("styleIds")) ids.add(((Number) id).longValue());
        return ids;
    }

    static MultipartFile image(String name) {
        return new MockMultipartFile("image", name, "image/png", new byte[]{1, 2, 3});
    }

    static MultipartFile design() {
        return new MockMultipartFile("design", "design.png", "image/png", new byte[]{9, 8, 7});
    }

    static FilmCommands.AppendStyle command(long productId, long expectedVersionId, int expectedRevision, String name,
                                            String colorNo) {
        return new FilmCommands.AppendStyle(productId, name, colorNo, "黑墨", "丝印", "哑光", 300,
            expectedRevision, expectedVersionId);
    }

    Map<String, Object> append(FilmCommands.AppendStyle command, MultipartFile image) {
        return tx.execute(status -> appendService.append(command, image));
    }

    long currentVersionId() {
        return db.queryForObject("SELECT version_id FROM film_version WHERE status='PUBLISHED'", Long.class);
    }

    int masterRevision() {
        return db.queryForObject("SELECT revision FROM film_master WHERE product_id=1", Integer.class);
    }

    int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    Map<Long, Long> pointers() {
        Map<Long, Long> result = new java.util.LinkedHashMap<>();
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
    @SuppressWarnings("unchecked")
    void appendsStyleToPublishedVersionKeepingVoidedRowsAndPointers() {
        var archive = seedAllVoidedArchive();
        long masterId = ((Number) archive.get("masterId")).longValue();
        long v1 = ((Number) archive.get("versionId")).longValue();
        List<Long> oldStyleIds = styleIdsOf(archive);
        assertEquals(2, oldStyleIds.size());
        for (long oldStyleId : oldStyleIds)
            assertEquals("VOID", db.queryForObject(
                "SELECT status FROM style WHERE style_id=?", String.class, oldStyleId));
        Map<Long, Long> before = pointers();
        int revision = masterRevision();
        List<Map<String, Object>> oldRows = db.queryForList(
            "SELECT style_id,status,lock_version,image_file_id FROM style WHERE style_id IN (?,?) ORDER BY style_id",
            oldStyleIds.get(0), oldStyleIds.get(1));

        var result = append(command(1L, v1, revision, "局部光油", "9011"), image("new.png"));

        long v2 = ((Number) result.get("versionId")).longValue();
        long newStyleId = ((Number) result.get("styleId")).longValue();
        assertEquals(2, result.get("versionNo"));
        assertEquals("PUBLISHED", result.get("status"));
        assertTrue(String.valueOf(result.get("styleNo")).startsWith("ST-"));

        // 色版行：只新增 1 行 ACTIVE 且带图案；原两行状态、锁版本、图片与指针都原样不动。
        assertEquals(3, count("style"));
        var created = db.queryForMap("SELECT style_no,name,color_no,status,image_file_id,product_id"
            + " FROM style WHERE style_id=?", newStyleId);
        assertEquals(result.get("styleNo"), created.get("style_no"));
        assertEquals("局部光油", created.get("name"));
        assertEquals("9011", created.get("color_no"));
        assertEquals("ACTIVE", created.get("status"));
        assertNotNull(created.get("image_file_id"));
        assertEquals(1L, ((Number) created.get("product_id")).longValue());
        assertEquals(oldRows, db.queryForList(
            "SELECT style_id,status,lock_version,image_file_id FROM style WHERE style_id IN (?,?) ORDER BY style_id",
            oldStyleIds.get(0), oldStyleIds.get(1)));

        // 版本：V1 转 SUPERSEDED，V2 是唯一 PUBLISHED；V2 内容 = V1 原样 + 1 行。
        assertEquals("SUPERSEDED", db.queryForObject(
            "SELECT status FROM film_version WHERE version_id=?", String.class, v1));
        assertEquals(v2, currentVersionId());
        JsonNode oldContent = snapshot(v1);
        JsonNode newContent = snapshot(v2);
        assertEquals(oldContent.path("styles").size() + 1, newContent.path("styles").size());
        for (int index = 0; index < oldContent.path("styles").size(); index += 1)
            assertEquals(oldContent.path("styles").get(index), newContent.path("styles").get(index));
        JsonNode newRow = newContent.path("styles").get(newContent.path("styles").size() - 1);
        assertEquals(newStyleId, newRow.path("styleId").asLong());
        assertEquals(result.get("styleNo"), newRow.path("styleNo").asText());
        assertEquals("局部光油", newRow.path("name").asText());
        assertEquals("9011", newRow.path("colorNo").asText());
        assertEquals("9011", newRow.path("inkColor").asText());
        assertEquals(1L, newRow.path("productId").asLong());
        assertTrue(newRow.path("imageFileId").asLong() > 0);
        assertEquals(oldContent.path("schemaVersion"), newContent.path("schemaVersion"));
        assertEquals(oldContent.path("sourceFilm"), newContent.path("sourceFilm"));

        // 指针：旧行仍指 V1，只有新行指 V2。
        Map<Long, Long> after = pointers();
        for (long oldStyleId : oldStyleIds) {
            assertEquals(before.get(oldStyleId), after.get(oldStyleId));
            assertEquals(v1, after.get(oldStyleId));
        }
        assertEquals(v2, after.get(newStyleId));
        assertEquals(3, count("film_style_rel"));
        assertEquals(3, count("film_style_current"));
        assertEquals(revision + 1, masterRevision());

        // 刷新后的台账：新行出现且生效版本 V2；旧行仍是 V1。
        var ledger = ledgerService.ledger(1L);
        assertEquals(3, ((Number) ((Map<?, ?>) ledger.get("summary")).get("styleCount")).intValue());
        assertEquals(v2, ((Number) ((Map<?, ?>) ledger.get("currentVersion")).get("versionId")).longValue());
        for (var row : (List<Map<String, Object>>) ledger.get("styles")) {
            long styleId = ((Number) row.get("styleId")).longValue();
            if (styleId == newStyleId) assertEquals(2, ((Number) row.get("effectiveVersionNo")).intValue());
            else assertEquals(1, ((Number) row.get("effectiveVersionNo")).intValue());
        }
        var effective = versionService.effectiveVersion(1L, newStyleId);
        assertEquals(v2, effective.versionId());
        assertEquals(FilmVersionModels.EffectiveSource.POINTER, effective.source());
    }

    @Test
    void secondAppendKeepsUnchangedStylesOnTheirCurrentPointers() {
        var archive = seedAllVoidedArchive();
        long v1 = ((Number) archive.get("versionId")).longValue();
        var first = append(command(1L, v1, masterRevision(), "局部光油", "9011"), image("new1.png"));
        long firstStyleId = ((Number) first.get("styleId")).longValue();
        long v2 = ((Number) first.get("versionId")).longValue();

        var second = append(command(1L, v2, masterRevision(), "击凸", "9012"), image("new2.png"));
        long secondStyleId = ((Number) second.get("styleId")).longValue();
        long v3 = ((Number) second.get("versionId")).longValue();
        assertEquals(3, second.get("versionNo"));

        List<Long> oldStyleIds = styleIdsOf(archive);
        Map<Long, Long> pointers = pointers();
        for (long oldStyleId : oldStyleIds) assertEquals(v1, pointers.get(oldStyleId));
        assertEquals(v2, pointers.get(firstStyleId));
        assertEquals(v3, pointers.get(secondStyleId));
        assertEquals("SUPERSEDED", db.queryForObject(
            "SELECT status FROM film_version WHERE version_id=?", String.class, v2));
        assertEquals(3, count("film_version"));
        assertEquals(4, count("style"));
    }

    @Test
    void staleVersionOrRevisionIsRejectedAsDuplicateSubmit() {
        var archive = seedAllVoidedArchive();
        long v1 = ((Number) archive.get("versionId")).longValue();
        int revision = masterRevision();
        append(command(1L, v1, revision, "局部光油", "9011"), image("new1.png"));
        long v2 = currentVersionId();

        BusinessException duplicate = assertThrows(BusinessException.class,
            () -> append(command(1L, v1, masterRevision(), "重复提交", "9013"), image("again.png")));
        assertEquals(409, duplicate.getCode());
        assertTrue(duplicate.getMessage().contains("已提交过"));

        BusinessException staleRevision = assertThrows(BusinessException.class,
            () -> append(command(1L, v2, revision, "过期主档", "9014"), image("again2.png")));
        assertEquals(409, staleRevision.getCode());
        assertTrue(staleRevision.getMessage().contains("菲林主档"));

        assertEquals(3, count("style"));
        assertEquals(2, count("film_version"));
        assertEquals(3, count("film_style_rel"));
    }

    @Test
    void attachmentFailureRollsBackStyleVersionAndPointers() {
        var archive = seedAllVoidedArchive();
        long v1 = ((Number) archive.get("versionId")).longValue();
        int revision = masterRevision();
        Map<Long, Long> before = pointers();

        BusinessException error = assertThrows(BusinessException.class,
            () -> append(command(1L, v1, revision, "局部光油", "9011"), image("fail-new.png")));

        assertTrue(error.getMessage().contains("模拟附件上传失败"));
        assertEquals(2, count("style"));
        assertEquals(1, count("film_version"));
        assertEquals(2, count("film_style_rel"));
        assertEquals(before, pointers());
        assertEquals(v1, currentVersionId());
        assertEquals(revision, masterRevision());
    }

    @Test
    void invalidRowOrMissingArchiveIsRejectedWithoutWrites() {
        var archive = seedAllVoidedArchive();
        long v1 = ((Number) archive.get("versionId")).longValue();
        int revision = masterRevision();

        BusinessException noName = assertThrows(BusinessException.class,
            () -> append(command(1L, v1, revision, " ", "9011"), image("a.png")));
        assertEquals(422, noName.getCode());
        BusinessException noColor = assertThrows(BusinessException.class,
            () -> append(command(1L, v1, revision, "局部光油", " "), image("a.png")));
        assertEquals(422, noColor.getCode());
        BusinessException noImage = assertThrows(BusinessException.class,
            () -> append(command(1L, v1, revision, "局部光油", "9011"), null));
        assertEquals(422, noImage.getCode());
        BusinessException badMesh = assertThrows(BusinessException.class,
            () -> append(new FilmCommands.AppendStyle(1L, "局部光油", "9011", null, "丝印", null, 0,
                revision, v1), image("a.png")));
        assertEquals(422, badMesh.getCode());

        BusinessException noArchive = assertThrows(BusinessException.class,
            () -> append(command(2L, v1, revision, "局部光油", "9011"), image("a.png")));
        assertEquals(409, noArchive.getCode());

        assertEquals(2, count("style"));
        assertEquals(1, count("film_version"));
        assertEquals(2, count("film_style_current"));
    }

    @Test
    void masterWithoutPublishedVersionCannotAppend() {
        db.update("INSERT INTO film_master(master_id,product_id) VALUES(1,1)");
        BusinessException error = assertThrows(BusinessException.class,
            () -> append(command(1L, 1L, 0, "局部光油", "9011"), image("a.png")));
        assertEquals(409, error.getCode());
        assertEquals(0, count("style"));
        assertEquals(0, count("film_version"));
    }
}
