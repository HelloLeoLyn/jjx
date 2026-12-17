package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.jjx.engineering.printing.ink.InkDemandCommands.*;
import static com.jjx.engineering.printing.ink.InkUsageCommands.*;
import static org.junit.jupiter.api.Assertions.*;

/** 003：真实 MySQL 临时表验证打样来源/领用/退回/关闭释放与事务回滚，不触碰正式业务数据。 */
@EnabledIfEnvironmentVariable(named = "JJX_INK_MYSQL_TEST", matches = "1")
class InkSampleUsageMysqlTest {
    InkDemandMysqlTest base;
    InkBatchMysqlTest batchFixture;
    JdbcTemplate jdbc;
    InkDemandService demands;
    InkDemandQuery demandQuery;
    InkLedgerService ledger;
    InkUsageService usage;
    TransactionTemplate tx;
    long batchId;

    @BeforeEach
    void setup() throws Exception {
        base = new InkDemandMysqlTest();
        base.setup();
        batchFixture = base.f;
        jdbc = batchFixture.jdbc;
        ledger = batchFixture.ledger;
        demands = base.service;
        demandQuery = base.query;
        tx = base.tx;
        jdbc.execute("CREATE TEMPORARY TABLE sales_order(order_id BIGINT PRIMARY KEY,order_no VARCHAR(50),deleted TINYINT DEFAULT 0)");
        jdbc.execute("CREATE TEMPORARY TABLE sales_sample_order(sample_order_id BIGINT PRIMARY KEY,order_id BIGINT,sample_status INT,sample_round INT,deleted TINYINT DEFAULT 0)");
        jdbc.execute("CREATE TEMPORARY TABLE sales_sample_process(process_id BIGINT PRIMARY KEY,order_id BIGINT,round_no INT,major_category VARCHAR(20),process_name VARCHAR(100),custom_process_params JSON,print_requirements JSON)");
        jdbc.execute("""
                CREATE TEMPORARY TABLE ink_usage(usage_id BIGINT AUTO_INCREMENT PRIMARY KEY,request_id VARCHAR(64) NOT NULL,
                  batch_id BIGINT NOT NULL,order_id BIGINT NULL,order_no VARCHAR(50),tank_no VARCHAR(64),color_no VARCHAR(100),
                  grams DECIMAL(15,3),used_by VARCHAR(64),used_at DATETIME(3),remark VARCHAR(300),create_time DATETIME(3),
                  usage_kind VARCHAR(16) NOT NULL DEFAULT 'USE',return_of_usage_id BIGINT NULL,
                  source_type VARCHAR(32) NOT NULL DEFAULT 'PRODUCTION_ORDER',source_id BIGINT NULL,source_no VARCHAR(64),
                  source_round_no INT NULL,source_process_id BIGINT NULL,demand_line_id BIGINT NULL,
                  UNIQUE KEY uk_ink_usage_request(request_id))
                """);
        // 样品单使用与生产工单相同的数值ID 11：生产工单11冻结色号C1，打样工序色号C2，用来证明两套来源不串。
        jdbc.update("INSERT INTO sales_order VALUES(11,'SP-11',0)");
        jdbc.update("INSERT INTO sales_sample_order VALUES(501,11,3,1,0)");
        jdbc.update("INSERT INTO sales_sample_process VALUES(101,11,1,'PRINT','丝印',?,?)",
                "{\"printName\":\"丝印\",\"colorNo\":\"C2\"}", "{\"styles\":[{\"inkColor\":\"C2\"}]}");
        jdbc.update("INSERT INTO sales_sample_process VALUES(102,11,1,'PRINT','移印',?,?)",
                "{\"printName\":\"移印\",\"colorNo\":\"C2\"}", "{\"styles\":[{\"inkColor\":\"C2\"}]}");
        var policy = new InkSampleSourcePolicy(new InkSampleSourceQuery(jdbc), new ObjectMapper());
        demands.setSampleSourcePolicy(policy);
        usage = new InkUsageService(new InkUsageRepository(jdbc), new InkUsageQuery(jdbc), ledger, demands);
        usage.setSampleSource(policy);
        batchId = createBatch("T2", "C2", "100");
    }

    @AfterEach
    void close() {
        if (base != null) base.close();
    }

    long createBatch(String tank, String color, String grams) {
        var save = new InkBatchCommands.Save(tank, color, "#000000", "", "A", null, null, null, null, null,
                "溶剂", "测试员", LocalDate.of(2026, 12, 2), new BigDecimal(grams), InkBatchStatus.AVAILABLE, 0,
                "打样", List.of(new InkBatchCommands.Material(null, "原料一", new BigDecimal(grams))));
        return run(() -> batchFixture.service.create(save)).path("batchId").asLong();
    }

    <T> T run(java.util.function.Supplier<T> work) {
        return tx.execute(status -> work.get());
    }

    void action(Runnable work) {
        run(() -> {
            work.run();
            return null;
        });
    }

    String key() {
        return UUID.randomUUID().toString();
    }

    Map<String, Object> sampleDemand(long processId, String grams) {
        return run(() -> demands.create(new Create(Source.ENGINEERING_SAMPLE, 11L, "客户端伪造单号", Nature.CONSUME,
                key(), "", List.of(new Line("C2", new BigDecimal(grams))), 1, processId)));
    }

    long demandId(Map<String, Object> demand) {
        return ((Number) demand.get("demandId")).longValue();
    }

    long lineOf(Map<String, Object> demand) {
        return ((Number) InkDemandQuery.lines(demand).getFirst().get("lineId")).longValue();
    }

    int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    BigDecimal balance(long batchId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(direction*grams),0) FROM ink_ledger WHERE batch_id=?",
                BigDecimal.class, batchId);
    }

    @Test
    void sampleDemandUsesRealSampleContextAndNeverBorrowsProductionOrder() {
        var d = sampleDemand(101, "5");
        var sampleDemands = demandQuery.sampleDemands(11L, 1, 101L);
        var saved = sampleDemands.getFirst();
        assertEquals("ENGINEERING_SAMPLE", saved.get("sourceType"));
        assertEquals("SP-11", saved.get("sourceNo"));
        assertEquals(1, ((Number) saved.get("sourceRoundNo")).intValue());
        assertEquals(101L, ((Number) saved.get("sourceProcessId")).longValue());
        assertEquals("C2", InkDemandQuery.lines(saved).getFirst().get("colorNo"));
        assertEquals("C2", InkDemandQuery.lines(d).getFirst().get("colorNo"));

        // 同一数值ID的生产工单11冻结色号是C1；打样单11不能用C1冒充打样色号。
        assertThrows(BusinessException.class, () -> run(() -> demands.create(new Create(Source.ENGINEERING_SAMPLE,
                11L, "x", Nature.CONSUME, key(), "", List.of(new Line("C1", BigDecimal.ONE)), 1, 101L))));
        // 原生产需求仍按生产工单冻结色号C1工作。
        var production = run(() -> demands.create(new Create(Source.PRODUCTION_ORDER, 11L, "WO11", Nature.CONSUME,
                key(), "", List.of(new Line("C1", BigDecimal.ONE)))));
        assertEquals("WO11", production.get("sourceNo"));

        // 跨轮次、跨工序、停用色号都拒绝。
        assertThrows(BusinessException.class, () -> run(() -> demands.create(new Create(Source.ENGINEERING_SAMPLE,
                11L, "x", Nature.CONSUME, key(), "", List.of(new Line("C2", BigDecimal.ONE)), 2, 101L))));
        assertThrows(BusinessException.class, () -> run(() -> demands.create(new Create(Source.ENGINEERING_SAMPLE,
                11L, "x", Nature.CONSUME, key(), "", List.of(new Line("C2", BigDecimal.ONE)), 1, 999L))));
        jdbc.update("UPDATE sys_dict_item SET is_active=0 WHERE item_value='C2'");
        assertThrows(BusinessException.class, () -> sampleDemand(101, "1"));
        assertEquals("C2", InkDemandQuery.lines(demandQuery.detail(demandId(d))).getFirst().get("colorNo"));
    }

    @Test
    void sharedTankReservationIsNotDoubleCountedAndSampleCloseReleasesWithoutLedgerChange() {
        var d1 = sampleDemand(101, "100");
        var d2 = sampleDemand(102, "100");
        long l1 = lineOf(d1), l2 = lineOf(d2);
        action(() -> demands.reserve(l1, new Reserve(batchId, new BigDecimal("60"), key())));
        assertThrows(BusinessException.class,
                () -> action(() -> demands.reserve(l2, new Reserve(batchId, new BigDecimal("50"), key()))));
        action(() -> demands.reserve(l2, new Reserve(batchId, new BigDecimal("30"), key())));
        var b1 = demandQuery.batches(l1).getFirst();
        var b2 = demandQuery.batches(l2).getFirst();
        assertEquals(0, new BigDecimal("90").compareTo((BigDecimal) b1.get("reservedGrams")));
        assertEquals(0, new BigDecimal("90").compareTo((BigDecimal) b2.get("reservedGrams")));
        assertEquals(0, new BigDecimal("10").compareTo((BigDecimal) b1.get("freeGrams")));
        assertEquals(0, new BigDecimal("10").compareTo((BigDecimal) b2.get("freeGrams")));
        int ledgerBefore = count("SELECT COUNT(*) FROM ink_ledger");
        action(() -> demands.closeSample(11L, 1, "轮次结束"));
        assertEquals("CLOSED", demandQuery.detail(demandId(d1)).get("status"));
        assertEquals("CLOSED", demandQuery.detail(demandId(d2)).get("status"));
        assertTrue(demandQuery.reservations().isEmpty());
        assertEquals(ledgerBefore, count("SELECT COUNT(*) FROM ink_ledger"));
        assertThrows(BusinessException.class,
                () -> action(() -> demands.reserve(l1, new Reserve(batchId, BigDecimal.ONE, key()))));
    }

    @Test
    void partialUseAndReturnUpdatesLedgerDemandNetAndKeepsOriginal() {
        var d = sampleDemand(101, "5");
        long line = lineOf(d), demandId = demandId(d);
        var used = run(() -> usage.recordSample(new SampleRecord(key(), 11L, 1, 101L, line, batchId,
                new BigDecimal("2"), "首次记用墨")));
        long usageId = ((Number) used.get("usageId")).longValue();
        long outLedgerId = ((Number) used.get("ledgerId")).longValue();
        String useRequest = String.valueOf(used.get("requestId"));
        assertEquals(0, new BigDecimal("98").compareTo(balance(batchId)));
        var out = jdbc.queryForMap("SELECT transaction_type,order_id,source_type,source_id,request_id FROM ink_ledger WHERE ledger_id=?", outLedgerId);
        assertEquals("OUT", out.get("transaction_type"));
        assertNull(out.get("order_id"));
        assertEquals("ENGINEERING_SAMPLE", out.get("source_type"));
        assertEquals(11L, ((Number) out.get("source_id")).longValue());
        assertEquals(useRequest, out.get("request_id"));
        var usageRow = jdbc.queryForMap("SELECT order_id,source_type,source_id,source_round_no,source_process_id,demand_line_id,usage_kind FROM ink_usage WHERE usage_id=?", usageId);
        assertNull(usageRow.get("order_id"));
        assertEquals("ENGINEERING_SAMPLE", usageRow.get("source_type"));
        assertEquals(1, ((Number) usageRow.get("source_round_no")).intValue());
        assertEquals(101L, ((Number) usageRow.get("source_process_id")).longValue());
        assertEquals(line, ((Number) usageRow.get("demand_line_id")).longValue());
        assertEquals("USE", usageRow.get("usage_kind"));
        var afterUse = demandQuery.detail(demandId);
        assertEquals("PARTIAL", afterUse.get("status"));
        assertEquals(0, new BigDecimal("2").compareTo((BigDecimal) InkDemandQuery.lines(afterUse).getFirst().get("fulfilledGrams")));

        String returnKey = key();
        var returned = run(() -> usage.returnSample(usageId, new Return(returnKey, new BigDecimal("0.5"), "退未用")));
        long returnUsageId = ((Number) returned.get("usageId")).longValue();
        var replay = run(() -> usage.returnSample(usageId, new Return(returnKey, new BigDecimal("0.5"), "退未用")));
        assertEquals(returnUsageId, ((Number) replay.get("usageId")).longValue());
        long returnLedgerId = ((Number) returned.get("ledgerId")).longValue();
        assertEquals(1, count("SELECT COUNT(*) FROM ink_ledger WHERE transaction_type='RETURN' AND return_of=?", outLedgerId));
        assertEquals("RETURN", jdbc.queryForObject("SELECT transaction_type FROM ink_ledger WHERE ledger_id=?", String.class, returnLedgerId));
        assertEquals(0, new BigDecimal("98.5").compareTo(balance(batchId)));
        assertEquals(0, count("SELECT COUNT(*) FROM ink_ledger WHERE reverse_of=?", outLedgerId));
        var afterReturn = demandQuery.detail(demandId);
        assertEquals("PARTIAL", afterReturn.get("status"));
        var lineAfter = InkDemandQuery.lines(afterReturn).getFirst();
        assertEquals(0, new BigDecimal("1.5").compareTo((BigDecimal) lineAfter.get("fulfilledGrams")));
        assertEquals(0, new BigDecimal("3.5").compareTo((BigDecimal) lineAfter.get("remainingGrams")));

        assertThrows(BusinessException.class, () -> run(() -> usage.returnSample(usageId,
                new Return(key(), new BigDecimal("1.6"), "超退"))));
        assertThrows(BusinessException.class, () -> run(() -> usage.returnSample(returnUsageId,
                new Return(key(), new BigDecimal("0.1"), "退回流水不能再退"))));
        assertEquals(1, count("SELECT COUNT(*) FROM ink_ledger WHERE ledger_id=? AND reverse_of IS NULL", outLedgerId));
        assertEquals(1, count("SELECT COUNT(*) FROM ink_usage WHERE usage_id=? AND request_id=?", usageId, useRequest));
        var list = usage.sampleList(11L, 1, 101L);
        assertEquals(2, list.size());
        var useRow = list.stream().filter(r -> "USE".equals(r.get("usageKind"))).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("0.5").compareTo((BigDecimal) useRow.get("returnedGrams")));
        assertEquals(0, new BigDecimal("1.5").compareTo((BigDecimal) useRow.get("returnableGrams")));
    }

    @Test
    void crossProcessOrClosedDemandUseIsRejectedWithoutLedgerWrite() {
        var d = sampleDemand(101, "2");
        long line = lineOf(d), demandId = demandId(d);
        int before = count("SELECT COUNT(*) FROM ink_ledger");
        assertThrows(BusinessException.class, () -> run(() -> usage.recordSample(new SampleRecord(key(), 11L, 1,
                102L, line, batchId, BigDecimal.ONE, "跨工序"))));
        assertThrows(BusinessException.class, () -> run(() -> usage.recordSample(new SampleRecord(key(), 11L, 2,
                101L, line, batchId, BigDecimal.ONE, "跨轮"))));
        action(() -> demands.close(demandId, "作废"));
        assertThrows(BusinessException.class, () -> run(() -> usage.recordSample(new SampleRecord(key(), 11L, 1,
                101L, line, batchId, BigDecimal.ONE, "关闭后领用"))));
        assertEquals(before, count("SELECT COUNT(*) FROM ink_ledger"));
        assertEquals(0, count("SELECT COUNT(*) FROM ink_usage"));
        assertTrue(demandQuery.reservations().isEmpty());
    }

    @Test
    void usageFailureRollsBackLedgerUsageAllocationAndDemandAtomically() {
        var d = sampleDemand(101, "5");
        long line = lineOf(d), demandId = demandId(d);
        int ledgerBefore = count("SELECT COUNT(*) FROM ink_ledger");
        int usageBefore = count("SELECT COUNT(*) FROM ink_usage");
        assertThrows(IllegalStateException.class, () -> run(() -> {
            usage.recordSample(new SampleRecord(key(), 11L, 1, 101L, line, batchId, new BigDecimal("2"), "失败回滚"));
            throw new IllegalStateException("模拟后续步骤失败");
        }));
        assertEquals(ledgerBefore, count("SELECT COUNT(*) FROM ink_ledger"));
        assertEquals(usageBefore, count("SELECT COUNT(*) FROM ink_usage"));
        assertEquals(0, new BigDecimal("100").compareTo(balance(batchId)));
        assertEquals("OPEN", demandQuery.detail(demandId).get("status"));
        assertEquals(0, count("SELECT COUNT(*) FROM ink_demand_allocation WHERE line_id=?", line));
    }
}
