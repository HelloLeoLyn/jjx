package com.jjx.engineering.printing.film;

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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 产品菲林聚合建单（任务码 dev-20261208-121）：随机隔离 schema + 真实迁移 455/460，
 * 验证一次事务落五张表、V1 为 PUBLISHED 且行级指针全部指向 V1；重复/缺图/缺名/跨产品被拒且不留半条数据。
 * 只销毁自己的 schema；不启停服务、不写正式业务库。
 */
@Timeout(120)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_ARCHIVE_MYSQL", matches = "1")
class FilmProductArchiveMysqlTest {
    static final List<String> BASE_TABLES = List.of("product", "film", "style", "film_style_rel", "sys_attachment");
    static String schema;
    static JdbcTemplate admin, db;
    static TransactionTemplate tx;
    static FilmProductArchiveService service;
    static ISysAttachmentService attachments;
    static RedisSequenceService numbers;
    static org.mockito.MockedStatic<SecurityUtils> security;
    static AtomicLong fileIds = new AtomicLong(900000);
    static AtomicInteger sequence = new AtomicInteger();

    @BeforeAll
    static void migrate() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "jjx_film_archive_test_" + suffix;
        admin = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        db = schemaDb(schema);
        run(db, "455_film_version_foundation.sql");
        run(db, "460_film_style_effective_pointer.sql");

        var json = new ObjectMapper();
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
        numbers = mock(RedisSequenceService.class);
        when(numbers.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
            .thenAnswer(invocation -> invocation.getArgument(1) + "T" + sequence.incrementAndGet());
        var versionService = new FilmVersionService(versionRepository, versionQuery, snapshot);
        service = new FilmProductArchiveService(new FilmProductArchiveRepository(db), versionRepository,
            versionService, attachments, numbers);
        ReflectionTestUtils.setField(service, "coPlateService",
            new FilmStyleCoPlateService(db, new FilmStyleCoPlateQuery(db)));
        tx = new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("archive-test");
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
        if (admin != null && schema != null && schema.matches("jjx_film_archive_test_[0-9a-f]{32}"))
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

    static FilmCommands.ProductArchive command(long productId, String... names) {
        List<FilmCommands.StyleRow> rows = new ArrayList<>();
        for (int index = 0; index < names.length; index += 1)
            rows.add(new FilmCommands.StyleRow(null, names[index], "C" + (index + 1), null, "丝印", "哑光", 300));
        return new FilmCommands.ProductArchive(productId, "抽屉盒菲林", rows);
    }

    static MultipartFile image(String name) {
        return new MockMultipartFile("images", name, "image/png", new byte[]{1, 2, 3});
    }

    static MultipartFile design() {
        return new MockMultipartFile("design", "design.png", "image/png", new byte[]{9, 8, 7});
    }

    Map<String, Object> create(FilmCommands.ProductArchive command, MultipartFile design,
                               List<MultipartFile> images, List<Integer> slots) {
        return tx.execute(status -> service.create(command, design, images, slots));
    }

    int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    @Test
    void createsLeafArchiveWithPublishedV1StylesLinksAndPointers() {
        var result = create(command(1, "覆黑", "烫金"), design(),
            List.of(image("a.png"), image("b.png")), List.of(0, 1));

        long filmId = ((Number) result.get("filmId")).longValue();
        long masterId = ((Number) result.get("masterId")).longValue();
        long versionId = ((Number) result.get("versionId")).longValue();
        assertEquals(1, result.get("versionNo"));
        assertEquals("PUBLISHED", result.get("status"));
        assertEquals("LEAF", result.get("kind"));
        List<?> styleIds = (List<?>) result.get("styleIds");
        assertEquals(2, styleIds.size());

        assertEquals(1, count("film"));
        assertEquals(1, count("film_master"));
        assertEquals(1, count("film_version"));
        assertEquals(2, count("style"));
        assertEquals(2, count("film_style_rel"));
        assertEquals(2, count("film_style_current"));
        assertEquals(3, count("sys_attachment"));

        assertNull(db.queryForObject("SELECT parent_film_id FROM film WHERE film_id=?", Integer.class, filmId));
        assertEquals(masterId, db.queryForObject("SELECT master_id FROM film_master WHERE product_id=1", Long.class));
        assertEquals(2, db.queryForObject("SELECT revision FROM film_master WHERE product_id=1", Integer.class));
        assertEquals("PUBLISHED", db.queryForObject(
            "SELECT status FROM film_version WHERE version_id=?", String.class, versionId));
        assertEquals(1, db.queryForObject(
            "SELECT version_no FROM film_version WHERE version_id=?", Integer.class, versionId));
        assertEquals(2, db.queryForObject(
            "SELECT JSON_LENGTH(content_snapshot,'$.styles') FROM film_version WHERE version_id=?",
            Integer.class, versionId));
        assertEquals("1", db.queryForObject(
            "SELECT JSON_UNQUOTE(JSON_EXTRACT(content_snapshot,'$.productId')) FROM film_version WHERE version_id=?",
            String.class, versionId));

        for (var row : db.queryForList("SELECT style_id AS styleId,product_id AS productId,status,image_file_id AS imageFileId"
                + " FROM style ORDER BY style_id")) {
            assertEquals(1L, ((Number) row.get("productId")).longValue());
            assertEquals("ACTIVE", row.get("status"));
            assertNotNull(row.get("imageFileId"));
        }
        assertEquals(2, db.queryForObject(
            "SELECT COUNT(*) FROM film_style_current WHERE master_id=? AND version_id=?", Integer.class, masterId, versionId));
        assertEquals(2, db.queryForObject(
            "SELECT COUNT(*) FROM sys_attachment WHERE biz_type='film-style' AND deleted=0 AND upload_state='BOUND'",
            Integer.class));
        assertEquals(1, db.queryForObject(
            "SELECT COUNT(*) FROM sys_attachment WHERE biz_type='print_film' AND biz_id=? AND deleted=0",
            Integer.class, filmId));

        // 刷新后仍能读到：版本列表与详情直接来自库，不依赖本次返回值。
        var versionService = new FilmVersionService(new FilmVersionRepository(db), new FilmVersionQuery(db),
            new FilmVersionSnapshot(new ObjectMapper()));
        var page = versionService.list(1, 1, 20);
        assertEquals(1L, page.get("total"));
        var detail = versionService.detail(1, versionId);
        assertEquals(2, ((com.fasterxml.jackson.databind.JsonNode) detail.get("content")).path("styles").size());
        var effective = versionService.effectiveVersion(1, ((Number) styleIds.getFirst()).longValue());
        assertEquals(versionId, effective.versionId());
        assertEquals(FilmVersionModels.EffectiveSource.POINTER, effective.source());
    }

    @Test
    void pendingCoPlateJoinsExistingStyleAndSubmittedRowInSameArchive() {
        var first = create(command(1, "覆黑"), design(), List.of(image("a.png")), List.of(0));
        long existingStyle = ((Number) ((List<?>) first.get("styleIds")).getFirst()).longValue();
        List<FilmCommands.StyleRow> rows = List.of(
                new FilmCommands.StyleRow(null, "烫金", "C2", null, "丝印", "哑光", 300, null, existingStyle, null),
                new FilmCommands.StyleRow(null, "压凹", "C3", null, "丝印", "哑光", 300, null, null, 0));
        var result = create(new FilmCommands.ProductArchive(2L, "手提袋菲林", rows), design(),
                List.of(image("b.png"), image("c.png")), List.of(0, 1));
        long firstStyle = ((Number) ((List<?>) result.get("styleIds")).get(0)).longValue();
        long secondStyle = ((Number) ((List<?>) result.get("styleIds")).get(1)).longValue();
        Long group = db.queryForObject("SELECT co_plate_group_id FROM style WHERE style_id=?", Long.class, existingStyle);
        assertNotNull(group);
        assertEquals(group, db.queryForObject(
                "SELECT co_plate_group_id FROM style WHERE style_id=?", Long.class, firstStyle));
        assertEquals(group, db.queryForObject(
                "SELECT co_plate_group_id FROM style WHERE style_id=?", Long.class, secondStyle));
    }

    @Test
    void pendingCoPlateSelfRowReferenceIsRejectedAndRollsBack() {
        List<FilmCommands.StyleRow> rows = List.of(
                new FilmCommands.StyleRow(null, "覆黑", "C1", null, "丝印", "哑光", 300, null, null, 0));
        BusinessException error = assertThrows(BusinessException.class,
                () -> create(new FilmCommands.ProductArchive(1L, "抽屉盒菲林", rows), design(),
                        List.of(image("a.png")), List.of(0)));
        assertEquals(422, error.getCode());
        assertEquals(0, count("film"));
        assertEquals(0, count("film_master"));
        assertEquals(0, count("style"));
        assertEquals(0, count("sys_attachment"));
    }

    @Test
    void duplicateProductArchiveIsRejectedWithoutOverwrite() {
        var first = create(command(1, "覆黑"), design(), List.of(image("a.png")), List.of(0));
        long versionId = ((Number) first.get("versionId")).longValue();

        BusinessException error = assertThrows(BusinessException.class,
            () -> create(command(1, "再来一张"), design(), List.of(image("b.png")), List.of(0)));

        assertEquals(409, error.getCode());
        assertEquals(1, count("film"));
        assertEquals(1, count("film_master"));
        assertEquals(1, count("film_version"));
        assertEquals(1, count("style"));
        assertEquals(1, count("film_style_rel"));
        assertEquals(1, count("film_style_current"));
        assertEquals(versionId, db.queryForObject(
            "SELECT version_id FROM film_version WHERE status='PUBLISHED'", Long.class));
    }

    @Test
    void missingDesignOrStyleImageOrNameOrColorIsRejectedWithoutRows() {
        BusinessException noDesign = assertThrows(BusinessException.class,
            () -> create(command(1, "覆黑"), null, List.of(image("a.png")), List.of(0)));
        assertEquals(422, noDesign.getCode());

        BusinessException emptyDesign = assertThrows(BusinessException.class,
            () -> create(command(1, "覆黑"), new MockMultipartFile("design", new byte[0]), List.of(image("a.png")), List.of(0)));
        assertEquals(422, emptyDesign.getCode());

        BusinessException noImage = assertThrows(BusinessException.class,
            () -> create(command(1, "覆黑"), design(), List.of(), List.of()));
        assertEquals(422, noImage.getCode());

        BusinessException noName = assertThrows(BusinessException.class,
            () -> create(command(1, " "), design(), List.of(image("a.png")), List.of(0)));
        assertTrue(noName.getMessage().contains("色版名称"));

        BusinessException noColor = assertThrows(BusinessException.class,
            () -> create(commandWithColor(1, "覆黑", " "), design(), List.of(image("a.png")), List.of(0)));
        assertTrue(noColor.getMessage().contains("色号"));

        assertEquals(0, count("film"));
        assertEquals(0, count("film_master"));
        assertEquals(0, count("film_version"));
        assertEquals(0, count("style"));
        assertEquals(0, count("film_style_rel"));
        assertEquals(0, count("film_style_current"));
        assertEquals(0, count("sys_attachment"));
    }

    @Test
    void failureDuringUploadRollsBackWholeArchive() {
        BusinessException error = assertThrows(BusinessException.class,
            () -> create(command(1, "覆黑", "烫金"), design(),
                List.of(image("a.png"), image("fail-b.png")), List.of(0, 1)));

        assertTrue(error.getMessage().contains("模拟附件上传失败"));
        assertEquals(0, count("film"));
        assertEquals(0, count("film_master"));
        assertEquals(0, count("film_version"));
        assertEquals(0, count("style"));
        assertEquals(0, count("film_style_rel"));
        assertEquals(0, count("film_style_current"));
        assertEquals(0, count("sys_attachment"));
    }

    @Test
    void crossProductStyleRowIsRejectedBeforeWriting() {
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,status,image_file_id)"
            + " VALUES(900,'ST900','他产品色版',2,'C9','ACTIVE',99001)");
        db.update("INSERT INTO sys_attachment(id,biz_type,biz_id,file_name,file_path,file_type,deleted,upload_state)"
            + " VALUES(99001,'film-style',900,'x.png','/tmp/x.png','image/png',0,'BOUND')");

        var rows = new ArrayList<FilmCommands.StyleRow>();
        rows.add(new FilmCommands.StyleRow(900L, null, null, null, null, null, null));
        BusinessException error = assertThrows(BusinessException.class,
            () -> create(new FilmCommands.ProductArchive(1L, "抽屉盒菲林", rows), design(), List.of(), List.of()));

        assertEquals(409, error.getCode());
        assertEquals(0, count("film"));
        assertEquals(0, count("film_master"));
        assertEquals(0, count("film_version"));
        assertEquals(1, count("style"));
        assertEquals(0, count("film_style_rel"));
        assertEquals(0, count("film_style_current"));
    }

    @Test
    void sameProductStyleCanBeReusedWithoutNewStyleOrImage() {
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,status,image_file_id)"
            + " VALUES(800,'ST800','复用色版',1,'C8','ACTIVE',98001)");
        db.update("INSERT INTO sys_attachment(id,biz_type,biz_id,file_name,file_path,file_type,deleted,upload_state)"
            + " VALUES(98001,'film-style',800,'x.png','/tmp/x.png','image/png',0,'BOUND')");

        var rows = new ArrayList<FilmCommands.StyleRow>();
        rows.add(new FilmCommands.StyleRow(800L, null, null, null, null, null, null));
        rows.add(new FilmCommands.StyleRow(null, "烫金", "C2", null, "丝印", null, 300));
        var result = create(new FilmCommands.ProductArchive(1L, "抽屉盒菲林", rows), design(),
            List.of(image("b.png")), List.of(1));

        assertEquals(2, count("style"));
        List<?> reusedIds = (List<?>) result.get("styleIds");
        assertEquals(2, reusedIds.size());
        assertEquals(800L, ((Number) reusedIds.getFirst()).longValue());
        assertTrue(((Number) reusedIds.get(1)).longValue() > 0);
        assertEquals(2, count("film_style_rel"));
        assertEquals(2, count("film_style_current"));
        assertEquals(2, db.queryForObject(
            "SELECT COUNT(*) FROM sys_attachment WHERE biz_type='film-style'", Integer.class));
    }

    static FilmCommands.ProductArchive commandWithColor(long productId, String name, String colorNo) {
        var rows = new ArrayList<FilmCommands.StyleRow>();
        rows.add(new FilmCommands.StyleRow(null, name, colorNo, null, "丝印", null, 300));
        return new FilmCommands.ProductArchive(productId, "抽屉盒菲林", rows);
    }
}
