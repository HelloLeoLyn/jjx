package com.jjx.engineering.printing.film;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 迁移 466 与拼版读模型的真实库用例（任务码 dev-20261208-160）：
 * 1）迁移可重复执行；film_copy.film_id 可空且既有单产品片原值不变；
 * 2）明细读模型 LEFT JOIN 后拼版片不漏、单产品片不受影响；
 * 3）按 impositionId 取片、按关键字（拼版号）检索可命中拼版片。
 * 使用随机隔离 schema，结束只销毁自己的 schema，不写正式业务库。
 */
@EnabledIfEnvironmentVariable(named = "JJX_FILM_IMPOSITION_MYSQL", matches = "1")
class FilmImpositionMysqlTest {
    static String schema;
    static JdbcTemplate admin;
    static JdbcTemplate db;

    @BeforeAll
    static void migrate() throws Exception {
        schema = "jjx_film_imposition_test_" + UUID.randomUUID().toString().replace("-", "");
        String url = "jdbc:mysql://127.0.0.1:3306/";
        admin = new JdbcTemplate(new DriverManagerDataSource(
                url + "?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        for (String table : List.of("product", "style", "film", "film_style_rel", "film_master",
                "film_version", "film_imposition", "film_imposition_line", "film_copy",
                "film_copy_style", "biz_request")) {
            admin.execute("CREATE TABLE " + schema + "." + table + " LIKE jjx_erp_db." + table);
        }
        db = new JdbcTemplate(new DriverManagerDataSource(
                url + schema + "?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456")));
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES"
                + "(1,'YL-001-MEOO','抽屉盒'),(2,'YL-002-MEOO','手提袋')");
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,status) VALUES"
                + "(11,'ST-11','覆黑',1,'PANTONE-1','ACTIVE'),(12,'ST-12','烫金',1,'PANTONE-2','ACTIVE'),"
                + "(13,'ST-13','专色',1,'PANTONE-3','ACTIVE'),(21,'ST-21','覆膜',2,'PANTONE-4','ACTIVE'),"
                + "(22,'ST-22','UV',2,'PANTONE-5','ACTIVE')");
        db.update("INSERT INTO film(film_id,film_no,name,status) VALUES(101,'FL-101','抽屉盒档案','ACTIVE')");
        db.update("INSERT INTO biz_request(request_id,request_no,biz_type,biz_id,quantity,status) VALUES"
                + "(500,'BR-2612-0500','PRINT_FILM',101,1,'DONE')");
        // 单产品片（film_id=101）与拼版片（film_id 为空，imposition_id=7）并存，验证 LEFT JOIN 两种来源都在。
        db.update("INSERT INTO film_copy(copy_id,copy_no,film_id,request_id,status,content_snapshot,lock_version) VALUES"
                + "(900,'FC-2612-0900',101,500,'AVAILABLE','{\"origin\":\"REQUEST\"}',0)");
        db.update("INSERT INTO film_copy(copy_id,copy_no,film_id,imposition_id,status,content_snapshot,lock_version) VALUES"
                + "(901,'FC-2612-0901',NULL,7,'AVAILABLE',"
                + "'{\"model\":\"FILM_IMPOSITION\",\"impositionId\":7,\"impositionNo\":\"IM-2612-0001\","
                + "\"linesSignature\":\"11:31:2,21:32:3\",\"lines\":[{\"styleId\":11,\"versionNo\":2},{\"styleId\":21,\"versionNo\":3}]}',0)");
        db.update("INSERT INTO film_copy_style(copy_id,style_id) VALUES(900,11),(901,11),(901,21)");
        db.update("INSERT INTO film_imposition(imposition_id,imposition_no,name,status) VALUES"
                + "(7,'IM-2612-0001','双产品拼版','ACTIVE')");
        db.update("INSERT INTO film_imposition_line(line_id,imposition_id,style_id,film_version_id,version_no,x,y,rotation,sort_no) VALUES"
                + "(1,7,11,31,2,0,0,0,1),(2,7,21,32,3,80,120,90,2)");
        Path migration = migrationFile();
        for (int run = 0; run < 2; run++)
            try (var connection = db.getDataSource().getConnection()) {
                ScriptUtils.executeSqlScript(connection, new FileSystemResource(migration));
            }
    }

    static Path migrationFile() {
        List<String> files = List.of("jjx-docs/sql/migrations/466_film_imposition.sql",
                "jjx-docs/sql/migrations/applied/466_film_imposition.sql");
        for (Path base : List.of(Path.of(System.getProperty("jjx.repo.root", ".")), Path.of(".."), Path.of(".")))
            for (String file : files) {
                Path path = base.resolve(file).normalize();
                if (Files.isRegularFile(path)) return path;
            }
        throw new IllegalStateException("找不到迁移文件 466_film_imposition.sql");
    }

    @AfterAll
    static void dropSchema() {
        if (admin != null && schema != null && schema.matches("jjx_film_imposition_test_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    @Test
    void migrationIsRepeatableAndKeepsExistingRows() {
        assertEquals("YES", db.queryForObject("""
                SELECT IS_NULLABLE FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=? AND TABLE_NAME='film_copy' AND COLUMN_NAME='film_id'
                """, String.class, schema));
        assertEquals("YES", db.queryForObject("""
                SELECT IS_NULLABLE FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA=? AND TABLE_NAME='film_copy' AND COLUMN_NAME='imposition_id'
                """, String.class, schema));
        // 既有单产品片的来源不被迁移改写。
        assertEquals(101L, db.queryForObject("SELECT film_id FROM film_copy WHERE copy_id=900", Long.class));
        assertNull(db.queryForObject("SELECT film_id FROM film_copy WHERE copy_id=901", Long.class));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM film_copy", Integer.class));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM film_imposition_line", Integer.class));
    }

    @Test
    void copyListReadModelKeepsBothSingleProductAndImpositionCopies() {
        var query = new FilmQuery(db);
        var rows = query.copies(null, null, null, 20, 0);
        assertEquals(2, rows.size());
        var imposition = rows.getFirst();
        assertEquals(901L, ((Number) imposition.get("copyId")).longValue());
        assertEquals("IM-2612-0001", imposition.get("impositionNo"));
        assertEquals(7L, ((Number) imposition.get("impositionId")).longValue());
        assertEquals("IMPOSITION", imposition.get("sourceType"));
        assertNull(imposition.get("filmId"));
        var single = rows.getLast();
        assertEquals(900L, ((Number) single.get("copyId")).longValue());
        assertEquals("FL-101", single.get("filmNo"));
        assertEquals("FILM", single.get("sourceType"));
        assertNull(single.get("impositionNo"));
        assertEquals(2L, query.copyCountAll(null, null, null));
    }

    @Test
    void impositionFilterAndKeywordHitOnlyImpositionCopy() {
        var query = new FilmQuery(db);
        var byImposition = query.copies(null, null, null, 7L, 20, 0);
        assertEquals(1, byImposition.size());
        assertEquals(901L, ((Number) byImposition.getFirst().get("copyId")).longValue());
        assertEquals(1L, query.copyCountAll(null, null, null, 7L));

        var byKeyword = query.copies("IM-2612", null, null, 20, 0);
        assertEquals(1, byKeyword.size());
        assertEquals(901L, ((Number) byKeyword.getFirst().get("copyId")).longValue());

        // 按档案筛选仍只命中单产品片，拼版片不会被误算成该档案的片。
        var byFilm = query.copies(null, null, 101L, 20, 0);
        assertEquals(1, byFilm.size());
        assertEquals(900L, ((Number) byFilm.getFirst().get("copyId")).longValue());
    }

    @Test
    void engineeringSnapshotExposesImpositionIdentityForPlateCapture() {
        var snapshot = new FilmEngineeringQuery(db).copySnapshot(901L);
        assertEquals(7L, ((Number) snapshot.get("impositionId")).longValue());
        assertNull(snapshot.get("filmId"));
        assertEquals(2, new FilmEngineeringQuery(db).stylesOfCopy(901L).size());
    }
}
