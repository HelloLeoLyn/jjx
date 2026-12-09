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

import java.math.BigDecimal;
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
 * 底片出片单一流程（任务码 dev-20261208-165）：随机隔离 schema + 真实迁移 455/460 + 121 建档服务，
 * 验证单产品全选取档案设计图、部分选/多产品必须上传、每行按 film_style_current 冻结、覆盖行与来源正确。
 */
@Timeout(120)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_MULTI_ISSUE_MYSQL", matches = "1")
class FilmMultiIssueMysqlTest {
    static final List<String> BASE_TABLES = List.of("product", "film", "style", "film_style_rel", "sys_attachment",
        "biz_request", "film_copy", "film_copy_style", "engineering_resource_maintenance",
        "engineering_routing_item", "engineering_routing");
    static String schema;
    static JdbcTemplate admin, db;
    static TransactionTemplate tx;
    static FilmProductArchiveService archiveService;
    static FilmDraftService draftService;
    static FilmMultiIssueService issueService;
    static ISysAttachmentService attachments;
    static org.mockito.MockedStatic<SecurityUtils> security;
    static AtomicLong fileIds = new AtomicLong(900000);
    static AtomicInteger sequence = new AtomicInteger();
    static final ObjectMapper json = new ObjectMapper();

    @BeforeAll
    static void migrate() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "jjx_film_multi_issue_test_" + suffix;
        admin = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        db = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/" + schema + "?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        for (String table : BASE_TABLES) db.execute("CREATE TABLE " + table + " LIKE jjx_erp_db." + table);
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
        RedisSequenceService numbers = mock(RedisSequenceService.class);
        when(numbers.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
            .thenAnswer(invocation -> invocation.getArgument(1) + "T" + sequence.incrementAndGet());
        var versionService = new FilmVersionService(versionRepository, versionQuery, snapshot);
        archiveService = new FilmProductArchiveService(new FilmProductArchiveRepository(db), versionRepository,
            versionService, attachments, numbers);
        draftService = new FilmDraftService(new FilmProductArchiveRepository(db), versionRepository,
            versionQuery, snapshot, attachments, numbers, new FilmAffectedRouteQuery(db));
        issueService = new FilmMultiIssueService(versionRepository, versionQuery, snapshot,
            new StyleDeletionRepository(db), new FilmRequestRepository(db),
            new FilmCopyLifecycleRepository(db),
            new MaintenanceAuditRepository(db), numbers, attachments);
        tx = new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("multi-issue-test");
    }

    @BeforeEach
    void clean() {
        fileIds.set(900000);
        sequence.set(0);
        db.execute("SET FOREIGN_KEY_CHECKS=0");
        for (String table : List.of("film_copy_style", "film_copy", "biz_request", "film_style_current", "film_version",
                "film_master", "film_style_rel", "film", "style", "sys_attachment",
                "engineering_resource_maintenance", "product"))
            db.update("DELETE FROM " + table);
        db.execute("SET FOREIGN_KEY_CHECKS=1");
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES"
            + "(1,'P-2612-003','抽屉盒'),(2,'P-2612-004','手提袋')");
    }

    @AfterAll
    static void dropSchema() {
        if (security != null) security.close();
        if (admin != null && schema != null && schema.matches("jjx_film_multi_issue_test_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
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

    Map<String, Object> seed(long productId, String filmName) {
        var rows = new ArrayList<FilmCommands.StyleRow>();
        rows.add(new FilmCommands.StyleRow(null, "覆黑", "9001", "黑墨", "丝印", "哑光", 300));
        rows.add(new FilmCommands.StyleRow(null, "烫金", "9002", "金墨", "烫金", "亮光", 250));
        return tx.execute(status -> archiveService.create(
            new FilmCommands.ProductArchive(productId, filmName, rows), design(),
            List.of(image("a.png"), image("b.png")), List.of(0, 1)));
    }

    static List<Long> styleIds(Map<String, Object> seed) {
        @SuppressWarnings("unchecked")
        List<Number> ids = (List<Number>) seed.get("styleIds");
        return ids.stream().map(Number::longValue).toList();
    }

    Map<String, Object> issue(List<FilmCommands.MultiIssueProduct> products, MultipartFile design, String operation) {
        return tx.execute(status -> issueService.apply(
            new FilmCommands.MultiIssue(products, BigDecimal.ONE, "张", null, null, operation), design));
    }

    JsonNode snapshot(long copyId) {
        try {
            return json.readTree(db.queryForObject("SELECT content_snapshot FROM film_copy WHERE copy_id=?",
                String.class, copyId));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException(error);
        }
    }

    JsonNode source(long copyId) {
        try {
            return json.readTree(db.queryForObject("SELECT design_source_json FROM film_copy WHERE copy_id=?",
                String.class, copyId));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException(error);
        }
    }

    @Test
    void singleProductFullSelectionUsesArchiveDesignAndFreezesEachRow() {
        var seed = seed(1L, "抽屉盒菲林");
        long filmId = ((Number) seed.get("filmId")).longValue();
        long versionId = ((Number) seed.get("versionId")).longValue();
        int versionNo = ((Number) seed.get("versionNo")).intValue();
        List<Long> styles = styleIds(seed);
        long archiveDesign = db.queryForObject("SELECT design_file_id FROM film WHERE film_id=?", Long.class, filmId);

        var result = issue(List.of(new FilmCommands.MultiIssueProduct(1L, styles)), null, "multi-full");

        @SuppressWarnings("unchecked")
        List<Number> copyIds = (List<Number>) result.get("copyIds");
        assertEquals(1, copyIds.size());
        long copyId = copyIds.getFirst().longValue();
        Map<String, Object> copy = db.queryForMap(
            "SELECT film_id,design_file_id,film_version_id,status,request_id FROM film_copy WHERE copy_id=?", copyId);
        assertEquals(filmId, ((Number) copy.get("film_id")).longValue());
        assertEquals(archiveDesign, ((Number) copy.get("design_file_id")).longValue());
        assertEquals(versionId, ((Number) copy.get("film_version_id")).longValue());
        assertEquals("REQUESTED", copy.get("status"));
        long requestId = ((Number) copy.get("request_id")).longValue();
        Map<String, Object> request = db.queryForMap(
            "SELECT biz_type,status,quantity FROM biz_request WHERE request_id=?", requestId);
        assertEquals("PRINT_FILM", request.get("biz_type"));
        assertEquals("PENDING", request.get("status"));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM film_copy_style WHERE copy_id=?",
            Integer.class, copyId).intValue());

        JsonNode designSource = source(copyId);
        assertEquals("ARCHIVE", designSource.path("source").asText());
        assertEquals(filmId, designSource.path("filmId").asLong());
        assertEquals(archiveDesign, designSource.path("designFileId").asLong());
        assertEquals(versionId, designSource.path("versionId").asLong());
        assertEquals(versionNo, designSource.path("versionNo").asInt());

        JsonNode frozen = snapshot(copyId);
        assertEquals("MULTI_ISSUE", frozen.path("model").asText());
        assertEquals(2, frozen.path("styles").size());
        frozen.path("styles").forEach(row -> assertEquals(versionId, row.path("filmVersionId").asLong()));
    }

    @Test
    void singleProductPartialSelectionWithoutUploadIsRejected() {
        var seed = seed(1L, "抽屉盒菲林");
        List<Long> styles = styleIds(seed);
        BusinessException error = assertThrows(BusinessException.class,
            () -> issue(List.of(new FilmCommands.MultiIssueProduct(1L, List.of(styles.getFirst()))), null, "multi-partial"));
        assertTrue(error.getMessage().contains("请上传本次出片的底片图"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM film_copy", Integer.class).intValue());
    }

    @Test
    void multiProductRequiresUploadAndRecordsSourceVersions() {
        var first = seed(1L, "抽屉盒菲林");
        var second = seed(2L, "手提袋菲林");
        long firstStyle = styleIds(first).getFirst();
        long secondStyle = styleIds(second).getFirst();

        BusinessException error = assertThrows(BusinessException.class, () -> issue(List.of(
            new FilmCommands.MultiIssueProduct(1L, List.of(firstStyle)),
            new FilmCommands.MultiIssueProduct(2L, List.of(secondStyle))), null, "multi-no-design"));
        assertTrue(error.getMessage().contains("请上传本次出片的底片图"));

        var result = issue(List.of(
            new FilmCommands.MultiIssueProduct(1L, List.of(firstStyle)),
            new FilmCommands.MultiIssueProduct(2L, List.of(secondStyle))), design(), "multi-with-design");
        @SuppressWarnings("unchecked")
        List<Number> copyIds = (List<Number>) result.get("copyIds");
        assertEquals(1, copyIds.size());
        long copyId = copyIds.getFirst().longValue();
        Map<String, Object> copy = db.queryForMap(
            "SELECT film_id,design_file_id,status FROM film_copy WHERE copy_id=?", copyId);
        assertNull(copy.get("film_id"));
        long designFileId = ((Number) copy.get("design_file_id")).longValue();
        assertEquals("REQUESTED", copy.get("status"));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM film_copy_style WHERE copy_id=?",
            Integer.class, copyId).intValue());
        assertEquals("film_copy", db.queryForObject("SELECT biz_type FROM sys_attachment WHERE id=?",
            String.class, designFileId));
        assertEquals(copyId, db.queryForObject("SELECT biz_id FROM sys_attachment WHERE id=?",
            Long.class, designFileId).longValue());

        JsonNode designSource = source(copyId);
        assertEquals("UPLOAD", designSource.path("source").asText());
        assertEquals(designFileId, designSource.path("designFileId").asLong());
        assertEquals(2, designSource.path("versions").size());

        JsonNode frozen = snapshot(copyId);
        assertEquals(2, frozen.path("styles").size());
        assertEquals(2, frozen.path("products").size());
        assertEquals(((Number) first.get("versionId")).longValue(),
            frozen.path("styles").get(0).path("filmVersionId").asLong());
    }

    @Test
    void issueFreezesUnchangedRowAtItsOwnEffectiveVersion() {
        var seed = seed(1L, "抽屉盒菲林");
        long v1 = ((Number) seed.get("versionId")).longValue();
        List<Long> styles = styleIds(seed);
        long first = styles.get(0);
        long second = styles.get(1);

        var draft = tx.execute(status -> draftService.ensure(1L));
        var rows = new ArrayList<FilmCommands.DraftStyle>();
        rows.add(new FilmCommands.DraftStyle(first, "覆黑改", "9001", "黑墨", "丝印", "哑光", 300));
        rows.add(new FilmCommands.DraftStyle(second, "烫金", "9002", "金墨", "烫金", "亮光", 250));
        var saved = tx.execute(status -> draftService.save(1L,
            new FilmCommands.DraftSave("抽屉盒菲林（改）", null, rows, ((Number) draft.get("revision")).intValue()),
            null, List.of(), List.of()));
        var published = tx.execute(status -> draftService.publish(1L,
            new FilmCommands.DraftPublish(((Number) saved.get("revision")).intValue())));
        long v2 = ((Number) published.get("versionId")).longValue();

        var result = issue(List.of(new FilmCommands.MultiIssueProduct(1L, List.of(first, second))), null, "multi-pointer");
        @SuppressWarnings("unchecked")
        List<Number> copyIds = (List<Number>) result.get("copyIds");
        JsonNode frozen = snapshot(copyIds.getFirst().longValue());
        long firstVersion = frozen.path("styles").get(0).path("filmVersionId").asLong();
        long secondVersion = frozen.path("styles").get(1).path("filmVersionId").asLong();
        assertEquals(v2, firstVersion, "改过的行指向新版本");
        assertEquals(v1, secondVersion, "未改的行保持原生效版本");
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM film_copy_style WHERE style_id=? AND copy_id=?",
            Integer.class, second, copyIds.getFirst().longValue()).intValue());
    }
}
