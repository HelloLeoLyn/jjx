package com.jjx.engineering.query;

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
 * 网框/刀模最近使用存放位置（任务码 dev-20261212-008）：随机隔离 schema + 真实表结构快照，
 * 验证单表 distinct、trim/忽略大小写去重、最近使用倒序、最多 20 条，且不带出已删记录。
 * 只销毁自己的 schema；不写正式业务库、不启停服务。
 */
@Timeout(60)
@EnabledIfEnvironmentVariable(named = "JJX_STORAGE_LOCATION_MYSQL", matches = "1")
class EngineeringStorageLocationQueryMysqlTest {
    static final List<String> TABLES = List.of("engineering_screen_frame", "engineering_die");
    static String schema;
    static JdbcTemplate admin;
    static JdbcTemplate db;
    static EngineeringStorageLocationQuery query;

    @BeforeAll
    static void migrate() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "jjx_storage_location_test_" + suffix;
        admin = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        db = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/" + schema + "?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        for (String table : TABLES) db.execute("CREATE TABLE " + table + " LIKE jjx_erp_db." + table);
        query = new EngineeringStorageLocationQuery(db);
    }

    @AfterAll
    static void drop() {
        if (admin != null) admin.execute("DROP DATABASE IF EXISTS " + schema);
    }

    @BeforeEach
    void clean() {
        db.update("DELETE FROM engineering_screen_frame");
        db.update("DELETE FROM engineering_die");
    }

    @Test
    void screenFrameLocationsTrimDedupeOrderAndExcludeDeleted() {
        db.update("INSERT INTO engineering_screen_frame(frame_no,location,del_flag,update_time) VALUES('F1','W01-05','0','2026-01-01 10:00:00')");
        // 与 F1 仅大小写/首尾空白不同，归一化后同一位置，不能重复出现
        db.update("INSERT INTO engineering_screen_frame(frame_no,location,del_flag,update_time) VALUES('F2',' w01-05 ','0','2026-01-02 10:00:00')");
        db.update("INSERT INTO engineering_screen_frame(frame_no,location,del_flag,update_time) VALUES('F3','W02-01','0','2026-01-03 10:00:00')");
        db.update("INSERT INTO engineering_screen_frame(frame_no,location,del_flag,update_time) VALUES('F4','DEL-01','1','2026-01-04 10:00:00')");
        db.update("INSERT INTO engineering_screen_frame(frame_no,location,del_flag,update_time) VALUES('F5',NULL,'0','2026-01-05 10:00:00')");
        db.update("INSERT INTO engineering_screen_frame(frame_no,location,del_flag,update_time) VALUES('F6','   ','0','2026-01-06 10:00:00')");

        List<String> values = query.recentScreenFrameLocations(20);
        assertEquals(2, values.size(), values.toString());
        assertEquals("W02-01", values.get(0));
        assertTrue(values.get(1).equalsIgnoreCase("W01-05"), values.toString());
    }

    @Test
    void dieLocationsOrderAndCapTwenty() {
        // 25 条位置：D1..D24 按天递增，D0 最早入账（2025-12-31），前 20 条应只覆盖 D24..D5。
        db.update("INSERT INTO engineering_die(die_no,die_name,location,del_flag,update_time) VALUES('D0','刀模0','DM-L2-05','0','2025-12-31 10:00:00')");
        for (int i = 1; i <= 24; i++) {
            db.update("INSERT INTO engineering_die(die_no,die_name,location,del_flag,update_time) VALUES(?,?,?,?,?)",
                "D" + i, "刀模" + i, "DM-Z" + i, "0", "2026-01-" + String.format("%02d", i) + " 10:00:00");
        }
        db.update("INSERT INTO engineering_die(die_no,die_name,location,del_flag,update_time) VALUES('DX','已删刀模','DM-DEL','1','2026-02-01 10:00:00')");

        List<String> values = query.recentDieLocations(20);
        assertEquals(20, values.size());
        assertEquals("DM-Z24", values.get(0));
        assertEquals("DM-Z5", values.get(19));
        assertTrue(values.stream().noneMatch("DM-DEL"::equals));
        assertTrue(values.stream().noneMatch("DM-L2-05"::equals), "超出最近 20 条的老位置不应出现");
    }
}
