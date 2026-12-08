package com.jjx.engineering.printing.film;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.MockedStatic;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 拼版全流程真实库用例（任务码 dev-20261208-160），对应卡面验收 A/B/D：
 * A）YL-001 三行 + YL-002 两行组成拼版出 1 张，详情覆盖 2 个产品、行数正确、每行版本 = 出片时版本；
 * B）拼版内某行升版后再出片，旧片覆盖与快照不变；
 * D）晒版只勾实际覆盖子集，来源 sourcesJson 带拼版号。
 * 随机隔离 schema，结束销毁；不写正式业务库，不启动任何服务。
 */
@EnabledIfEnvironmentVariable(named = "JJX_FILM_IMPOSITION_MYSQL", matches = "1")
class FilmImpositionFlowMysqlTest {
    static final ObjectMapper JSON = new ObjectMapper();
    static final String SCHEMA_PREFIX = "jjx_film_imposition_flow_";
    static String schema;
    static JdbcTemplate admin;
    static JdbcTemplate db;
    static MockedStatic<SecurityUtils> security;
    static FilmImpositionService service;
    static FilmPlateService plates;

    @BeforeAll
    static void migrate() throws Exception {
        schema = SCHEMA_PREFIX + UUID.randomUUID().toString().replace("-", "");
        String url = "jdbc:mysql://127.0.0.1:3306/";
        admin = new JdbcTemplate(new DriverManagerDataSource(
                url + "?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        for (String table : List.of("product", "style", "film", "film_style_rel", "film_master",
                "film_version", "film_imposition", "film_imposition_line", "film_copy",
                "film_copy_style", "biz_request", "engineering_resource_maintenance")) {
            admin.execute("CREATE TABLE " + schema + "." + table + " LIKE jjx_erp_db." + table);
        }
        db = new JdbcTemplate(new DriverManagerDataSource(
                url + schema + "?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456")));
        for (String migration : List.of("466_film_imposition.sql", "467_film_imposition_design.sql")) {
            Path path = migrationFile(migration);
            if (path == null) continue;
            try (var connection = db.getDataSource().getConnection()) {
                ScriptUtils.executeSqlScript(connection, new FileSystemResource(path));
            }
        }
        // 两个产品：YL-001-MEOO 三个色版行、YL-002-MEOO 四个色版行（拼版取其中两行）。
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES"
                + "(1,'YL-001-MEOO','抽屉盒'),(2,'YL-002-MEOO','手提袋')");
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,print_side,status) VALUES"
                + "(11,'ST-11','覆黑',1,'PANTONE-1','正面','ACTIVE'),"
                + "(12,'ST-12','烫金',1,'PANTONE-2','正面','ACTIVE'),"
                + "(13,'ST-13','专色',1,'PANTONE-3','正面','ACTIVE'),"
                + "(21,'ST-21','覆膜',2,'PANTONE-4','正面','ACTIVE'),"
                + "(22,'ST-22','UV',2,'PANTONE-5','正面','ACTIVE'),"
                + "(23,'ST-23','烫银',2,'PANTONE-6','正面','ACTIVE'),"
                + "(24,'ST-24','击凸',2,'PANTONE-7','正面','ACTIVE')");
        db.update("INSERT INTO film(film_id,film_no,name,status) VALUES"
                + "(101,'FL-101','抽屉盒档案','ACTIVE'),(102,'FL-102','手提袋档案','ACTIVE')");
        db.update("INSERT INTO film_master(master_id,product_id) VALUES(51,1),(52,2)");
        insertVersion(31, 51, 2, "PUBLISHED", 1, 101, "FL-101", List.of(11L, 12L, 13L));
        insertVersion(32, 52, 3, "PUBLISHED", 2, 102, "FL-102", List.of(21L, 22L, 23L, 24L));
        db.update("INSERT INTO film_imposition(imposition_id,imposition_no,name,status) VALUES"
                + "(7,'IM-2612-0001','双产品拼版','ACTIVE')");
        db.update("INSERT INTO film_imposition_line(line_id,imposition_id,style_id,film_version_id,version_no,x,y,rotation,sort_no) VALUES"
                + "(1,7,11,31,2,0,0,0,1),(2,7,12,31,2,80,0,0,2),(3,7,13,31,2,160,0,0,3),"
                + "(4,7,21,32,3,0,120,0,4),(5,7,22,32,3,80,120,90,5)");
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("tester");
        var numbers = mock(RedisSequenceService.class);
        var sequence = new AtomicInteger();
        when(numbers.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenAnswer(invocation -> "FC-2612-" + String.format("%04d", sequence.incrementAndGet()));
        var repository = new FilmEngineeringRepository(db);
        var versions = new FilmVersionService(new FilmVersionRepository(db), new FilmVersionQuery(db),
                new FilmVersionSnapshot(JSON));
        service = new FilmImpositionService(new FilmImpositionRepository(db), new FilmImpositionQuery(db),
                new FilmCopyLifecycleRepository(db), versions, new StyleDeletionRepository(db),
                new MaintenanceAuditRepository(db), numbers, mock(ISysAttachmentService.class));
        bindDesignFingerprint();
        plates = new FilmPlateService(new FilmEngineeringQuery(db), repository,
                new FilmEngineeringService(new FilmQuery(db), repository, JSON), JSON);
    }

    static void insertVersion(long versionId, long masterId, int versionNo, String status,
                              long productId, long filmId, String filmNo, List<Long> styleIds) {
        ObjectNode content = JSON.createObjectNode();
        content.put("schemaVersion", 1);
        content.put("productId", productId);
        var film = content.putObject("sourceFilm");
        film.put("filmId", filmId);
        film.put("filmNo", filmNo);
        film.put("filmName", filmNo + "档案");
        film.putNull("designFileId");
        var styles = content.putArray("styles");
        for (Long styleId : styleIds) {
            var style = styles.addObject();
            style.put("styleId", styleId);
            style.put("styleNo", "ST-" + styleId);
            style.put("name", "色版" + styleId);
            style.put("productId", productId);
            style.put("colorNo", "PANTONE-" + styleId);
            style.put("printSide", "正面");
            style.put("finish", "光油");
            style.put("mesh", 305);
            style.put("imageFileId", (Long) null);
            style.put("revision", 0);
            style.put("inkColor", "PANTONE-" + styleId);
        }
        db.update("INSERT INTO film_version(version_id,master_id,version_no,status,content_snapshot,create_by)"
                + " VALUES(?,?,?,?,?,'tester')", versionId, masterId, versionNo, status, content.toString());
    }

    /** 拼版图已上传且指纹与当前行一致；测试直接写两列，模拟上传绑定结果。 */
    static void bindDesignFingerprint() {
        String fingerprint = FilmImpositionService.designFingerprint(new FilmImpositionQuery(db).lines(7L));
        db.update("UPDATE film_imposition SET design_file_id=?,design_fingerprint=? WHERE imposition_id=7",
                9001L, fingerprint);
    }

    static Path migrationFile(String name) {
        List<String> files = List.of("jjx-docs/sql/migrations/" + name,
                "jjx-docs/sql/migrations/applied/" + name);
        for (Path base : List.of(Path.of(System.getProperty("jjx.repo.root", ".")), Path.of(".."), Path.of(".")))
            for (String file : files) {
                Path path = base.resolve(file).normalize();
                if (Files.isRegularFile(path)) return path;
            }
        return null;
    }

    @AfterAll
    static void dropSchema() {
        if (security != null) security.close();
        if (admin != null && schema != null && schema.matches(SCHEMA_PREFIX + "[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    @Test
    void acceptanceIssueFreezeReissueAndPlateCapture() throws Exception {
        // ---- A）两产品拼版出 1 张：覆盖 5 行 / 2 个产品，每行版本 = 出片时版本 ----
        var issued = service.issue(7L, new FilmImpositionCommands.Issue(
                BigDecimal.ONE, "张", null, "首张", "op-A", null, null));
        assertEquals(1, ((List<?>) issued.get("copyIds")).size());
        assertEquals(5, issued.get("styleCount"));
        assertEquals(2L, issued.get("productCount"));
        long firstCopy = ((List<Long>) issued.get("copyIds")).getFirst();

        var copy = db.queryForMap("SELECT film_id,imposition_id,design_file_id,status,content_snapshot FROM film_copy WHERE copy_id=?", firstCopy);
        assertNull(copy.get("film_id"));
        assertEquals(7L, ((Number) copy.get("imposition_id")).longValue());
        assertEquals(9001L, ((Number) copy.get("design_file_id")).longValue());
        assertEquals("AVAILABLE", copy.get("status"));
        var firstSnapshot = JSON.readTree(String.valueOf(copy.get("content_snapshot")));
        var lines = firstSnapshot.path("lines");
        assertEquals(5, lines.size());
        var versionByStyle = new LinkedHashMap<Long, Integer>();
        for (var line : lines) versionByStyle.put(line.path("styleId").asLong(), line.path("versionNo").asInt());
        assertEquals(Map.of(11L, 2, 12L, 2, 13L, 2, 21L, 3, 22L, 3), versionByStyle);
        assertEquals(1L, firstSnapshot.path("lines").get(0).path("productId").asLong());
        assertEquals(2L, firstSnapshot.path("lines").get(3).path("productId").asLong());
        assertEquals(2, db.queryForObject("SELECT COUNT(DISTINCT s.product_id) FROM film_copy_style cs"
                + " JOIN style s ON s.style_id=cs.style_id WHERE cs.copy_id=?", Integer.class, firstCopy));
        assertEquals(5, db.queryForObject("SELECT COUNT(*) FROM film_copy_style WHERE copy_id=?", Integer.class, firstCopy));

        // ---- D）晒版只勾实际覆盖子集：来源 sourcesJson 带拼版号，未勾选色版不出现 ----
        var sources = plates.captureSources("[{\"copyId\":" + firstCopy
                + ",\"styles\":[{\"styleId\":11},{\"styleId\":21}]}]");
        assertEquals(1, sources.size());
        var source = sources.get(0);
        assertEquals("FILM", source.path("model").asText());
        assertEquals("FILM_IMPOSITION", source.path("sourceModel").asText());
        assertEquals("IM-2612-0001", source.path("impositionNo").asText());
        assertEquals(7, source.path("impositionId").asLong());
        assertEquals(2, source.path("styles").size());
        assertEquals("ST-11", source.path("styles").get(0).path("styleNo").asText());
        assertEquals(2, source.path("styles").get(0).path("versionNo").asInt());
        assertEquals("ST-21", source.path("styles").get(1).path("styleNo").asText());
        assertEquals(3, source.path("styles").get(1).path("versionNo").asInt());

        // ---- B）拼版内某行升版后再出片：旧片覆盖与快照不变 ----
        db.update("UPDATE film_version SET status='SUPERSEDED' WHERE version_id=32");
        insertVersion(33, 52, 4, "PUBLISHED", 2, 102, "FL-102", List.of(21L, 22L, 23L, 24L));
        db.update("UPDATE film_imposition_line SET film_version_id=33,version_no=4 WHERE imposition_id=7 AND style_id=21");
        // 版式变了、拼版图还是旧图：必须 409 拦下，不允许用旧图出片。
        var stale = assertThrows(com.jjx.common.exception.BusinessException.class, () -> service.issue(7L,
                new FilmImpositionCommands.Issue(BigDecimal.ONE, "张", null, "旧图", "op-B0", null, null)));
        assertTrue(stale.getMessage().contains("待更新"));
        bindDesignFingerprint();
        var reissued = service.issue(7L, new FilmImpositionCommands.Issue(
                BigDecimal.ONE, "张", null, "升版后重出", "op-B", null, null));
        long secondCopy = ((List<Long>) reissued.get("copyIds")).getFirst();
        var secondSnapshot = JSON.readTree(String.valueOf(
                db.queryForObject("SELECT content_snapshot FROM film_copy WHERE copy_id=?", String.class, secondCopy)));
        assertEquals(4, secondSnapshot.path("lines").get(3).path("versionNo").asInt());
        assertEquals(33L, secondSnapshot.path("lines").get(3).path("filmVersionId").asLong());
        assertEquals("11:31:2,12:31:2,13:31:2,21:33:4,22:32:3",
                secondSnapshot.path("linesSignature").asText());

        var oldAfter = JSON.readTree(String.valueOf(
                db.queryForObject("SELECT content_snapshot FROM film_copy WHERE copy_id=?", String.class, firstCopy)));
        assertEquals(firstSnapshot, oldAfter, "旧片快照不得被后续改色/升版改写");
        assertEquals(5, db.queryForObject("SELECT COUNT(*) FROM film_copy_style WHERE copy_id=?", Integer.class, firstCopy));
        var oldStyles = db.queryForList("SELECT style_id FROM film_copy_style WHERE copy_id=? ORDER BY style_id",
                Long.class, firstCopy);
        assertEquals(List.of(11L, 12L, 13L, 21L, 22L), oldStyles);
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM film_copy WHERE imposition_id=7", Integer.class));

        // 同版本组合再出片必须填原因；强制后允许，且旧片仍不被改写。
        var blocked = assertThrows(com.jjx.common.exception.BusinessException.class, () -> service.issue(7L,
                new FilmImpositionCommands.Issue(BigDecimal.ONE, "张", null, "重出", "op-C", null, null)));
        assertTrue(blocked.getMessage().contains("已存在可用底片"));
        service.issue(7L, new FilmImpositionCommands.Issue(
                BigDecimal.ONE, "张", null, "客户补单", "op-D", true, "客户补单"));
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM film_copy WHERE imposition_id=7", Integer.class));
        assertEquals(firstSnapshot, JSON.readTree(String.valueOf(
                db.queryForObject("SELECT content_snapshot FROM film_copy WHERE copy_id=?", String.class, firstCopy))));
    }
}
