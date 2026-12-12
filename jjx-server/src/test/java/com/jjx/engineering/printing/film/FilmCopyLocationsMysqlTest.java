package com.jjx.engineering.printing.film;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 菲林片最近使用存放位置（任务码 dev-20261212-008）：随机隔离 schema + 真实 film_copy 结构快照，
 * 验证单表 distinct、trim/忽略大小写去重、最近使用倒序、最多 20 条。只销毁自己的 schema。
 */
@Timeout(60)
@EnabledIfEnvironmentVariable(named = "JJX_STORAGE_LOCATION_MYSQL", matches = "1")
class FilmCopyLocationsMysqlTest {
    static String schema;
    static JdbcTemplate admin;
    static JdbcTemplate db;
    static FilmCopyLifecycleQuery query;

    @BeforeAll
    static void migrate() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "jjx_film_copy_location_test_" + suffix;
        admin = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        db = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/" + schema + "?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        db.execute("CREATE TABLE film_copy LIKE jjx_erp_db.film_copy");
        query = new FilmCopyLifecycleQuery(db);
    }

    @AfterAll
    static void drop() {
        if (admin != null) admin.execute("DROP DATABASE IF EXISTS " + schema);
    }

    @BeforeEach
    void clean() {
        db.update("DELETE FROM film_copy");
    }

    @Test
    void copyLocationsTrimDedupeOrderAndSkipBlank() {
        db.update("INSERT INTO film_copy(copy_no,location,update_time) VALUES('C1','FL-B3-12','2026-01-01 10:00:00')");
        // 与 C1 仅大小写/首尾空白不同，归一化后同一位置
        db.update("INSERT INTO film_copy(copy_no,location,update_time) VALUES('C2',' fl-b3-12 ','2026-01-02 10:00:00')");
        db.update("INSERT INTO film_copy(copy_no,location,update_time) VALUES('C3','FL-C1-01','2026-01-03 10:00:00')");
        db.update("INSERT INTO film_copy(copy_no,location,update_time) VALUES('C4',NULL,'2026-01-04 10:00:00')");
        db.update("INSERT INTO film_copy(copy_no,location,update_time) VALUES('C5','   ','2026-01-05 10:00:00')");

        List<String> values = query.recentLocations(20);
        assertEquals(2, values.size(), values.toString());
        assertEquals("FL-C1-01", values.get(0));
        assertTrue(values.get(1).equalsIgnoreCase("FL-B3-12"), values.toString());
    }

    @Test
    void copyLocationsCapTwentyAndKeepLatestFirst() {
        for (int i = 1; i <= 24; i++) {
            db.update("INSERT INTO film_copy(copy_no,location,update_time) VALUES(?,?,?)",
                "C" + i, "FL-Z" + i, "2026-01-" + String.format("%02d", i) + " 10:00:00");
        }
        List<String> values = query.recentLocations(50);
        assertEquals(20, values.size(), "接口上限 20 条");
        assertEquals("FL-Z24", values.get(0));
        assertEquals("FL-Z5", values.get(19));
    }
}
