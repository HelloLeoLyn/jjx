package com.jjx.engineering.printing.film;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 色版库挑选读模型（任务码 dev-20261209-011）：随机隔离 schema + 真实 MySQL，验证跨产品分页、
 * 色版号/名称/色号/产品关键字、来源产品与真实状态、草稿未定版改动标记；只读不写业务表。
 * 任务码 dev-20261218-012：可选 productId 机种过滤同时作用于总数与分页，不传时保持跨产品查询。
 */
@Timeout(120)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_STYLE_LIBRARY_MYSQL", matches = "1")
class FilmStyleLibraryMysqlTest {
    static final List<String> BASE_TABLES = List.of("product", "style", "film_master", "film_version");
    static String schema;
    static JdbcTemplate admin, db;
    static TransactionTemplate tx;
    static FilmStyleLibraryService service;

    @BeforeAll
    static void migrate() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "jjx_film_style_library_test_" + suffix;
        admin = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        db = schemaDb(schema);
        seed();
        service = new FilmStyleLibraryService(new FilmStyleLibraryQuery(db),
            new FilmVersionSnapshot(new ObjectMapper()));
        tx = new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
    }

    static JdbcTemplate schemaDb(String name) {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/" + name + "?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        for (String table : BASE_TABLES) jdbc.execute("CREATE TABLE " + table + " LIKE jjx_erp_db." + table);
        return jdbc;
    }

    static void seed() {
        db.update("INSERT INTO product(product_id,product_code,product_name) VALUES"
            + "(1,'P1','抽屉盒'),(2,'P2','手提袋')");
        db.update("INSERT INTO style(style_id,style_no,name,product_id,color_no,print_side,finish,mesh,status,image_file_id) VALUES"
            + "(1,'ST1','覆黑',1,'9001','反印','哑光',300,'ACTIVE',9001),"
            + "(2,'ST2','烫金',1,'9002','烫金','亮光',200,'ACTIVE',9002),"
            + "(3,'ST3','覆红',2,'9003','反印',NULL,300,'DISABLED',9003),"
            + "(4,'ST4','覆银',2,'9004','反印',NULL,300,'VOID',9004)");
        db.update("INSERT INTO film_master(master_id,product_id,revision) VALUES(1,1,2),(2,2,1)");
        // 产品一有草稿：ST1 改名（未定版=变更中）；ST2 原样复制（不算改动）。产品二无草稿。
        db.update("INSERT INTO film_version(version_id,master_id,version_no,status,content_snapshot) VALUES"
                + "(101,1,1,'PUBLISHED',?),(102,1,2,'DRAFT',?),(201,2,1,'PUBLISHED',?)",
            published(1, "覆黑"), draft(1, "覆黑改"), published(2, "覆红"));
    }

    static String style(long styleId, long productId, String name, String colorNo, String printSide,
                        String finish, int mesh, long imageFileId) {
        return "{\"styleId\":" + styleId + ",\"styleNo\":\"ST" + styleId + "\",\"productId\":" + productId
            + ",\"name\":\"" + name + "\",\"colorNo\":\"" + colorNo + "\",\"printSide\":\"" + printSide
            + "\",\"finish\":\"" + finish + "\",\"mesh\":" + mesh + ",\"imageFileId\":" + imageFileId
            + ",\"inkColor\":\"" + colorNo + "\"}";
    }

    static String published(long productId, String firstName) {
        String rows = productId == 1
            ? style(1, 1, firstName, "9001", "反印", "哑光", 300, 9001) + ","
                + style(2, 1, "烫金", "9002", "烫金", "亮光", 200, 9002)
            : style(3, 2, firstName, "9003", "反印", "", 300, 9003) + ","
                + style(4, 2, "覆银", "9004", "反印", "", 300, 9004);
        return "{\"schemaVersion\":1,\"productId\":" + productId + ",\"styles\":[" + rows + "]}";
    }

    static String draft(long productId, String firstName) {
        return "{\"schemaVersion\":1,\"productId\":" + productId + ",\"styles\":["
            + style(1, 1, firstName, "9001", "反印", "哑光", 300, 9001) + ","
            + style(2, 1, "烫金", "9002", "烫金", "亮光", 200, 9002) + "]}";
    }

    @AfterAll
    static void dropSchema() {
        if (admin != null && schema != null && schema.matches("jjx_film_style_library_test_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> page(String keyword, Long productId, Integer pageNum, Integer pageSize) {
        return tx.execute(status -> service.page(keyword, productId, pageNum, pageSize));
    }

    Map<String, Object> page(String keyword, Integer pageNum, Integer pageSize) {
        return page(keyword, null, pageNum, pageSize);
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> records(Map<String, Object> page) {
        return (List<Map<String, Object>>) page.get("records");
    }

    @Test
    void returnsRealRowsAcrossProductsWithSourceAndStatus() {
        var page = page(null, 1, 10);
        assertEquals(4L, ((Number) page.get("total")).longValue());
        var rows = records(page);
        assertEquals(4, rows.size());
        // 按 style_id 倒序，最新色版号在前
        assertEquals(4L, ((Number) rows.get(0).get("styleId")).longValue());
        assertEquals("VOID", rows.get(0).get("status"));
        assertEquals("P2", rows.get(0).get("productCode"));
        assertEquals("手提袋", rows.get(0).get("productName"));
        assertEquals("DISABLED", rows.get(1).get("status"));
        assertEquals("P2", rows.get(1).get("productCode"));
        assertEquals("ACTIVE", rows.get(2).get("status"));
        assertEquals(2L, ((Number) rows.get(2).get("styleId")).longValue());
        assertEquals("ACTIVE", rows.get(3).get("status"));
        assertEquals("9001", rows.get(3).get("colorNo"));
        assertEquals(9001L, ((Number) rows.get(3).get("imageFileId")).longValue());
        assertEquals("反印", rows.get(3).get("printSide"));
        assertEquals(300, ((Number) rows.get(3).get("mesh")).intValue());
    }

    @Test
    void searchesByStyleNoNameColorNoAndProduct() {
        assertEquals(1, records(page("ST2", 1, 10)).size());
        assertEquals(1, records(page("烫金", 1, 10)).size());
        assertEquals(1, records(page("9003", 1, 10)).size());
        // 按来源产品命中：产品二两行
        assertEquals(2, records(page("手提袋", 1, 10)).size());
        assertEquals(2, records(page("P2", 1, 10)).size());
        assertEquals(0, records(page("没有这个色版", 1, 10)).size());
    }

    @Test
    void pagesWithoutPullingWholeTable() {
        var first = page(null, 1, 2);
        assertEquals(4L, ((Number) first.get("total")).longValue());
        assertEquals(2, ((Number) first.get("pageSize")).intValue());
        assertEquals(2, records(first).size());
        assertEquals(4L, ((Number) records(first).get(0).get("styleId")).longValue());

        var second = page(null, 2, 2);
        assertEquals(2, records(second).size());
        assertEquals(2L, ((Number) records(second).get(0).get("styleId")).longValue());

        var over = page(null, 9, 2);
        assertEquals(0, records(over).size());
        assertEquals(4L, ((Number) over.get("total")).longValue());
    }

    @Test
    void productFilterAppliesToTotalAndPagesWithoutChangingUnfilteredQuery() {
        var filteredFirst = page(null, 1L, 1, 1);
        assertEquals(2L, ((Number) filteredFirst.get("total")).longValue());
        assertEquals(1, records(filteredFirst).size());
        assertEquals(2L, ((Number) records(filteredFirst).get(0).get("styleId")).longValue());
        assertEquals(1L, ((Number) records(filteredFirst).get(0).get("productId")).longValue());

        var filteredSecond = page(null, 1L, 2, 1);
        assertEquals(2L, ((Number) filteredSecond.get("total")).longValue());
        assertEquals(1, records(filteredSecond).size());
        assertEquals(1L, ((Number) records(filteredSecond).get(0).get("styleId")).longValue());
        assertEquals(2L, ((Number) filteredSecond.get("total")).longValue());

        var otherProduct = page(null, 2L, 1, 10);
        assertEquals(2L, ((Number) otherProduct.get("total")).longValue());
        assertEquals(2, records(otherProduct).size());
        assertEquals(List.of(4L, 3L), records(otherProduct).stream()
            .map(row -> ((Number) row.get("styleId")).longValue()).toList());

        // 关键字与机种同时命中时取交集；关键字命中其它来源产品不越出机种过滤。
        assertEquals(1L, ((Number) page("覆", 1L, 1, 10).get("total")).longValue());
        assertEquals(2L, ((Number) page("覆", 2L, 1, 10).get("total")).longValue());
        assertEquals(0L, ((Number) page("手提袋", 1L, 1, 10).get("total")).longValue());

        // 不传机种（或传 0）保持原跨产品查询。
        assertEquals(4L, ((Number) page(null, 1, 10).get("total")).longValue());
        assertEquals(4L, ((Number) page(null, 0L, 1, 10).get("total")).longValue());
    }

    @Test
    void draftChangedOnlyMarksRowsTheDraftActuallyChanges() {
        var rows = records(page(null, 1, 10));
        Map<Long, Boolean> changed = new java.util.LinkedHashMap<>();
        for (var row : rows) changed.put(((Number) row.get("styleId")).longValue(), (Boolean) row.get("draftChanged"));
        // 产品一草稿把 ST1 改名：变更中；ST2 原样：已生效
        assertEquals(true, changed.get(1L));
        assertEquals(false, changed.get(2L));
        // 产品二没有草稿：两行都已生效
        assertEquals(false, changed.get(3L));
        assertEquals(false, changed.get(4L));
    }
}
