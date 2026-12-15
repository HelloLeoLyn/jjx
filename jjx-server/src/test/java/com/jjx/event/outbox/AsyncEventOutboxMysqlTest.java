package com.jjx.event.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 真库验证 outbox 入队合并、抢占、成功释放同键、失败重试与人工重试（仅清理本测试唯一前缀）。 */
@EnabledIfEnvironmentVariable(named = "JJX_TEST_MYSQL", matches = "1")
class AsyncEventOutboxMysqlTest {
    private JdbcTemplate jdbc;
    private AsyncEventOutboxService outbox;
    private String prefix;
    private long orderId;

    @BeforeEach
    void setup() {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        ds.setUrl(System.getenv().getOrDefault("JJX_TEST_MYSQL_URL",
                "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"));
        ds.setUsername(System.getenv().getOrDefault("DB_USER", "root"));
        ds.setPassword(System.getenv().getOrDefault("DB_PASS", "123456"));
        jdbc = new JdbcTemplate(ds);
        outbox = new AsyncEventOutboxService(jdbc, new ObjectMapper());
        prefix = "TESTBOX" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        orderId = System.nanoTime();
    }

    @AfterEach
    void cleanup() {
        if (jdbc != null && prefix != null) {
            jdbc.update("DELETE FROM sys_event_outbox WHERE dedupe_key LIKE ?", prefix + "%");
        }
    }

    private int rowCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sys_event_outbox WHERE dedupe_key LIKE ?",
                Integer.class, prefix + "%");
    }

    private long onlyId() {
        return jdbc.queryForObject("SELECT id FROM sys_event_outbox WHERE dedupe_key LIKE ?",
                Long.class, prefix + "%");
    }

    @Test
    void pendingEventCoalescesThenSuccessAllowsEnqueueAgain() {
        String key = prefix + ":order.approved:" + orderId;
        outbox.enqueue(AsyncEventOutboxService.ORDER_APPROVED, "order", orderId, "SO-TEST",
                Map.of("bizId", orderId), key);
        outbox.enqueue(AsyncEventOutboxService.ORDER_APPROVED, "order", orderId, "SO-TEST",
                Map.of("bizId", orderId), key);
        assertEquals(1, rowCount());

        long id = onlyId();
        assertTrue(outbox.findDueIds(20).contains(id));
        assertTrue(outbox.claim(id));
        var event = outbox.load(id);
        assertEquals(AsyncEventOutboxService.ORDER_APPROVED, event.eventCode());
        assertEquals(orderId, event.bizId());
        assertTrue(outbox.load(id).payload().contains(String.valueOf(orderId)));
        outbox.markSuccess(id);

        List<Map<String, Object>> listed = outbox.listByOrder(orderId);
        assertEquals(1, listed.size());
        assertEquals(2, ((Number) listed.get(0).get("status")).intValue());
        assertEquals(false, listed.get(0).get("failed"));

        // 成功后 active_key 释放，同一 dedupe_key 可再次入队（如驳回重提再审核）。
        outbox.enqueue(AsyncEventOutboxService.ORDER_APPROVED, "order", orderId, "SO-TEST",
                Map.of("bizId", orderId), key);
        assertEquals(2, rowCount());
    }

    @Test
    void exhaustedFailureIsVisibleAndManualRetryResetsOnlyFailedRows() {
        String key = prefix + ":order.sample.create:" + orderId;
        outbox.enqueue(AsyncEventOutboxService.ORDER_SAMPLE_CREATE, "order", orderId, "SO-TEST",
                Map.of("bizId", orderId), key);
        long id = onlyId();
        jdbc.update("UPDATE sys_event_outbox SET max_retry=1 WHERE id=?", id);
        assertTrue(outbox.claim(id));
        outbox.markRetry(id, "模拟生成样品单失败");

        var failed = outbox.listByOrder(orderId).get(0);
        assertEquals(3, ((Number) failed.get("status")).intValue());
        assertEquals(true, failed.get("failed"));
        assertEquals("模拟生成样品单失败", failed.get("lastError"));

        assertEquals(1, outbox.retryFailedForOrder(orderId));
        var reset = outbox.listByOrder(orderId).get(0);
        assertEquals(0, ((Number) reset.get("status")).intValue());
        assertEquals(0, ((Number) reset.get("retryCount")).intValue());
    }
}
