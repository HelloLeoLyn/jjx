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
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 新建菲林色号历史油墨（任务码 dev-20261208-125）：随机隔离 schema + 真实 ink_* 表结构快照，
 * 验证精确匹配、同罐去重、按油墨去重取最近 5 条、原料名组合与无原料回退罐号。
 * 只销毁自己的 schema；不写正式业务库、不启停服务。
 */
@Timeout(60)
@EnabledIfEnvironmentVariable(named = "JJX_FILM_INK_HISTORY_MYSQL", matches = "1")
class FilmInkHistoryMysqlTest {
    static final List<String> TABLES = List.of("ink_batch", "ink_batch_material", "ink_usage");
    static String schema;
    static JdbcTemplate admin;
    static JdbcTemplate db;
    static FilmInkHistoryQuery query;

    @BeforeAll
    static void migrate() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "jjx_film_ink_history_test_" + suffix;
        admin = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        db = new JdbcTemplate(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/" + schema + "?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")));
        for (String table : TABLES) db.execute("CREATE TABLE " + table + " LIKE jjx_erp_db." + table);
        query = new FilmInkHistoryQuery(db);
    }

    @BeforeEach
    void clean() {
        db.update("DELETE FROM ink_usage");
        db.update("DELETE FROM ink_batch_material");
        db.update("DELETE FROM ink_batch");
    }

    @AfterAll
    static void dropSchema() {
        if (admin != null && schema != null && schema.matches("jjx_film_ink_history_test_[0-9a-f]{32}"))
            admin.execute("DROP DATABASE " + schema);
    }

    @Test
    void recentByColorMatchesExactlyDedupesAndCapsAtFive() {
        long black = batch("T-01", "9001");
        long blackLatest = batch("T-02", "9001");
        long white = batch("T-03", "9001");
        long noMaterial = batch("T-04", "9001");
        long red = batch("T-05", "9002");
        long gold = batch("T-06", "9001");
        long silver = batch("T-07", "9001");
        material(black, 1, "黑墨");
        material(black, 2, "调墨油");
        material(blackLatest, 1, "黑墨");
        material(blackLatest, 2, "调墨油");
        material(white, 1, "白墨");
        material(red, 1, "红墨");
        material(gold, 1, "金墨");
        material(silver, 1, "银墨");

        usage(black, "9001", "T-01", "2026-12-01 08:00:00");
        usage(black, "9001", "T-01", "2026-12-03 08:00:00");
        usage(blackLatest, "9001", "T-02", "2026-12-08 09:00:00");
        usage(white, "9001", "T-03", "2026-12-05 09:00:00");
        usage(noMaterial, "9001", "T-04", "2026-12-04 09:00:00");
        usage(red, "9002", "T-05", "2026-12-07 09:00:00");
        usage(gold, "9001", "T-06", "2026-12-02 09:00:00");
        usage(silver, "9001", "T-07", "2026-11-30 09:00:00");

        List<Map<String, Object>> rows = query.recentByColor("9001", 5);

        assertEquals(5, rows.size(), "同一油墨只留最近一次，最多 5 条");
        assertEquals("黑墨", rows.get(0).get("inkNo"), "按罐内原料逐条展开");
        assertEquals("T-02", rows.get(0).get("tankNo"));
        assertEquals("2026-12-08 09:00", rows.get(0).get("usedAt"));
        assertEquals(blackLatest, ((Number) rows.get(0).get("batchId")).longValue());
        assertEquals("调墨油", rows.get(1).get("inkNo"));
        assertEquals("白墨", rows.get(2).get("inkNo"));
        assertEquals("T-04", rows.get(3).get("inkNo"), "罐内没有原料行时回退罐号");
        assertTrue(rows.stream().noneMatch(row -> "红墨".equals(row.get("inkNo"))), "只按色号精确匹配");
    }

    @Test
    void noMatchOrBlankReturnsEmptyList() {
        usage(batch("T-12", "9001"), "9001", "T-12", "2026-12-08 09:00:00");

        assertTrue(query.recentByColor("900", 5).isEmpty());
        assertTrue(query.recentByColor("  ", 5).isEmpty());
        assertTrue(query.recentByColor(null, 5).isEmpty());
        assertTrue(query.recentByColor("9002", 5).isEmpty());
        assertTrue(query.recentByColor("9".repeat(101), 5).isEmpty(), "超长色号直接返回空，不进查询");
    }

    @Test
    void limitIsRespected() {
        for (int index = 1; index <= 3; index++) {
            long id = batch("T-2" + index, "9300");
            material(id, 1, "墨" + index);
            usage(id, "9300", "T-2" + index, "2026-12-0" + index + " 09:00:00");
        }
        assertEquals(2, query.recentByColor("9300", 2).size());
    }

    static long batch(String tankNo, String colorNo) {
        db.update("INSERT INTO ink_batch(tank_no,color_no,status,remaining_grams,revision,content_json,create_by,update_by,create_time,update_time)"
            + " VALUES(?,?,'AVAILABLE',100,1,'{}','ink-history-test','ink-history-test',NOW(3),NOW(3))", tankNo, colorNo);
        return db.queryForObject("SELECT batch_id FROM ink_batch WHERE tank_no=?", Long.class, tankNo);
    }

    static void material(long batchId, int lineNo, String name) {
        db.update("INSERT INTO ink_batch_material(batch_id,line_no,material_name,weight_grams) VALUES(?,?,?,100)",
            batchId, lineNo, name);
    }

    static void usage(long batchId, String colorNo, String tankNo, String usedAt) {
        db.update("INSERT INTO ink_usage(request_id,batch_id,order_id,tank_no,color_no,grams,used_by,used_at,create_time)"
                + " VALUES(?,?,1,?,?,10,'ink-history-test',?,NOW(3))",
            UUID.randomUUID().toString(), batchId, tankNo, colorNo, usedAt);
    }
}
