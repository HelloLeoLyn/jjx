package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.location.LocationHierarchyService;
import com.jjx.inventory.service.InventoryStorageLocationService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 真实 MySQL 临时表验证油墨账本：色号结存=账本重算、作废下降、盘点留痕、多罐合计、移库不动账、领用幂等、机种兜底、红冲。
 * 只建当前连接临时表，不执行迁移 503、不碰正式业务表。
 */
@EnabledIfEnvironmentVariable(named = "JJX_INK_MYSQL_TEST", matches = "1")
class InkLedgerMysqlTest {
    InkBatchMysqlTest fixture;
    InkLedgerService service;
    InkLedgerQuery query;
    TransactionTemplate tx;

    @BeforeEach void setup() throws Exception {
        fixture = new InkBatchMysqlTest();
        fixture.setup();
        service = new InkLedgerService(new InkLedgerRepository(fixture.jdbc), new InkBatchRepository(fixture.jdbc, fixture.json));
        query = new InkLedgerQuery(fixture.jdbc);
        tx = new TransactionTemplate(new DataSourceTransactionManager(fixture.source));
    }

    @AfterEach void close() { fixture.close(); }

    long create(String tank) {
        return tx.execute(s -> fixture.service.create(fixture.input(tank, InkBatchStatus.AVAILABLE, BigDecimal.TEN, 0))
                .path("batchId").asLong());
    }

    int revision(long id) {
        return fixture.jdbc.queryForObject("SELECT revision FROM ink_batch WHERE batch_id=?", Integer.class, id);
    }

    BigDecimal balance(long id) { return serviceBalance(id); }

    private BigDecimal serviceBalance(long id) { return new InkLedgerRepository(fixture.jdbc).balance(id); }

    Map<String, Object> colorSummary(String color) { return query.summary(color).getFirst(); }

    @Test void colorBalanceEqualsLedgerRecomputeAcrossMultipleTanks() {
        long first = create("T1");
        long second = create("T2");
        var summary = colorSummary("C1");
        assertEquals(2, ((Number) summary.get("batchCount")).intValue());
        assertAmount("6", summary.get("inGrams"));
        assertAmount("0", summary.get("outGrams"));
        assertAmount("6", summary.get("balanceGrams"));
        // 盘点 T1 到 1g：差异 -2g 写入 ADJUST，色号结存 4g，= 账本重算值。
        service.adjust(new InkLedgerCommands.Adjust(first, BigDecimal.ONE, revision(first), "盘点实称 1g"));
        assertEquals(0, balance(first).compareTo(BigDecimal.ONE));
        assertEquals(0, balance(second).compareTo(new BigDecimal("3")));
        var after = colorSummary("C1");
        assertAmount("6", after.get("inGrams"));
        assertAmount("2", after.get("outGrams"));
        assertAmount("-2", after.get("adjustGrams"));
        assertAmount("4", after.get("balanceGrams"));
        // 按色号下钻到罐：多罐合计与逐罐结存都来自同一账本。
        var batchRows = query.batches("C1");
        assertEquals(2, batchRows.size());
        assertNull(batchRows.get(0).get("slotNo"), "整格批次没有小格号");
        assertAmount("1", batchRows.get(0).get("balanceGrams"));
        assertAmount("3", batchRows.get(1).get("balanceGrams"));
        // 流水明细读模型（2 表 JOIN）可直接翻页。
        var page = query.list("C1", null, 1, 20);
        assertEquals(3, ((Number) page.get("total")).intValue());
        assertEquals(3, ((List<?>) page.get("records")).size());
        assertNull(((List<Map<String, Object>>) page.get("records")).getFirst().get("slotNo"),
                "整格流水的 slotNo 应为空");
        assertTrue(query.reconcile().isEmpty(), "派生剩余量与账本重算必须一致");
    }

    @Test void voidWritesOffCurrentBalanceAndDropsColorStock() {
        long id = create("T1");
        var balanceBefore = colorSummary("C1");
        assertAmount("3", balanceBefore.get("balanceGrams"));
        fixture.service.update(id, fixture.input("T1", InkBatchStatus.VOID, BigDecimal.TEN, revision(id)));
        var batch = fixture.query.detail(id);
        assertEquals("VOID", batch.path("status").asText());
        assertEquals(0, batch.path("remainingGrams").decimalValue().signum());
        assertAmount("0", colorSummary("C1").get("balanceGrams"));
        assertEquals(1, fixture.jdbc.queryForObject(
                "SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='WRITE_OFF' AND direction=-1", Integer.class, id));
        assertTrue(query.reconcile().isEmpty());
    }

    @Test void stocktakeKeepsTraceAndIsIdempotentPerRequest() {
        long id = create("T1");
        service.adjust(new InkLedgerCommands.Adjust(id, new BigDecimal("5"), revision(id), "盘盈"));
        service.adjust(new InkLedgerCommands.Adjust(id, new BigDecimal("1"), revision(id), "盘亏"));
        assertEquals(0, balance(id).compareTo(BigDecimal.ONE));
        assertEquals(2, fixture.jdbc.queryForObject(
                "SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='ADJUST'", Integer.class, id));
        assertEquals("盘盈", fixture.jdbc.queryForObject(
                "SELECT remark FROM ink_ledger WHERE batch_id=? AND transaction_type='ADJUST' AND direction=1 ORDER BY ledger_id LIMIT 1", String.class, id));
        // 同一盘点请求（批次+版本+目标量）重复提交不再落第二条流水。
        long before = fixture.jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=?", Long.class, id);
        service.adjust(new InkLedgerCommands.Adjust(id, new BigDecimal("5"), 2, "盘盈"));
        assertEquals(before, fixture.jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=?", Long.class, id));
        assertTrue(query.reconcile().isEmpty());
    }

    @Test void moveKeepsLedgerBalanceAndColorTotal() {
        long id = create("T1");
        var before = colorSummary("C1");
        var locationService = new InkLocationService(new InkLocationRepository(fixture.jdbc),
                new InkBatchRepository(fixture.jdbc, fixture.json), mock(LocationHierarchyService.class));
        tx.execute(s -> {
            locationService.move(id, new InkLocationService.Move(2L, revision(id), "调整存放位置"));
            return null;
        });
        assertEquals("T2", fixture.query.detail(id).path("tankNo").asText());
        assertEquals(2L, fixture.query.detail(id).path("locationId").asLong());
        assertEquals(0, balance(id).compareTo(new BigDecimal("3")));
        assertEquals(1, fixture.jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=?", Integer.class, id));
        assertEquals(before.get("balanceGrams"), colorSummary("C1").get("balanceGrams"));
        assertEquals(before.get("inGrams"), colorSummary("C1").get("inGrams"));
    }

    @Test void usageIsIdempotentPerRequestIdAndWritesOutboundLedger() {
        long id = create("T1");
        fixture.jdbc.execute("CREATE TEMPORARY TABLE production_order(order_id BIGINT PRIMARY KEY,order_no VARCHAR(50),product_id BIGINT)");
        fixture.jdbc.update("INSERT INTO production_order VALUES(9,'MO-1',7)");
        fixture.jdbc.execute("CREATE TEMPORARY TABLE ink_usage(usage_id BIGINT AUTO_INCREMENT PRIMARY KEY,request_id VARCHAR(64) UNIQUE,batch_id BIGINT,order_id BIGINT,order_no VARCHAR(50),tank_no VARCHAR(64),color_no VARCHAR(100),grams DECIMAL(15,3),used_by VARCHAR(64),used_at DATETIME(3),remark VARCHAR(300),create_time DATETIME(3))");
        // 009：用墨登记后的需求回填由 InkDemandService 负责；本用例只验证用墨/流水，回填用 mock 隔离。
        var demands = mock(InkDemandService.class);
        when(demands.usageRecorded(anyLong(), anyLong(), anyString(), any())).thenReturn(Map.of());
        var usageService = new InkUsageService(new InkUsageRepository(fixture.jdbc), new InkUsageQuery(fixture.jdbc), service, demands);
        var input = new InkUsageCommands.Record("REQ-1", 9L, id, new BigDecimal("2"), "开机");
        assertTrue(((Number) usageService.record(input).get("usageId")).longValue() > 0);
        usageService.record(input);
        assertEquals(1, fixture.jdbc.queryForObject(
                "SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='OUT' AND request_id='REQ-1'", Integer.class, id));
        assertEquals(0, balance(id).compareTo(BigDecimal.ONE));
        assertEquals(1, fixture.jdbc.queryForObject("SELECT COUNT(*) FROM ink_usage WHERE request_id='REQ-1'", Integer.class));
        assertTrue(query.reconcile().isEmpty());
    }

    @Test void machineModelFillsMachineTypeInsteadOfProductName() {
        fixture.jdbc.execute("CREATE TEMPORARY TABLE product(product_id BIGINT PRIMARY KEY,product_name VARCHAR(100),machine_model VARCHAR(100))");
        fixture.jdbc.update("INSERT INTO product VALUES(7,'产品七','M-700')");
        var save = new InkBatchCommands.Save("T1", "C1", "#000000", "", "", 7L, null, null, null, null,
                "溶剂", "测试员", java.time.LocalDate.of(2026, 12, 2), BigDecimal.ONE, null, 0, "创建",
                List.of(new InkBatchCommands.Material(null, "原料一", BigDecimal.ONE)));
        var created = fixture.service.create(save);
        assertEquals("M-700", created.path("machineType").asText());
        String content = fixture.jdbc.queryForObject("SELECT content_json FROM ink_batch WHERE batch_id=?", String.class,
                created.path("batchId").asLong());
        try {
            assertEquals("M-700", fixture.json.readTree(content).path("machineType").asText());
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            fail(error);
        }
    }

    @Test void reverseRestoresOutboundAndRejectsDoubleReverseAndWriteOff() {
        long id = create("T1");
        service.writeOutbound(id, 9L, "MO-1", "REQ-OUT", new BigDecimal("2"), "领用", "tester");
        assertEquals(0, balance(id).compareTo(BigDecimal.ONE));
        long outId = fixture.jdbc.queryForObject("SELECT ledger_id FROM ink_ledger WHERE request_id='REQ-OUT'", Long.class);
        service.reverse(outId, new InkLedgerCommands.Reverse("领用登记错误"));
        assertEquals(0, balance(id).compareTo(new BigDecimal("3")));
        assertEquals(1, fixture.jdbc.queryForObject(
                "SELECT COUNT(*) FROM ink_ledger WHERE transaction_type='REVERSE' AND reverse_of=?", Integer.class, outId));
        assertThrows(BusinessException.class, () -> service.reverse(outId, new InkLedgerCommands.Reverse("重复红冲")));
        fixture.service.update(id, fixture.input("T1", InkBatchStatus.VOID, BigDecimal.TEN, revision(id)));
        long writeOff = fixture.jdbc.queryForObject("SELECT ledger_id FROM ink_ledger WHERE batch_id=? AND transaction_type='WRITE_OFF'", Long.class, id);
        assertThrows(BusinessException.class, () -> service.reverse(writeOff, new InkLedgerCommands.Reverse("作废红冲")));
        assertTrue(query.reconcile().isEmpty());
    }

    @Test void reconcileDetectsDirectRemainingTamper() {
        long id = create("T1");
        assertTrue(query.reconcile().isEmpty());
        fixture.jdbc.update("UPDATE ink_batch SET remaining_grams=999 WHERE batch_id=?", id);
        var mismatches = query.reconcile();
        assertEquals(1, mismatches.size());
        assertEquals(id, ((Number) mismatches.getFirst().get("batchId")).longValue());
    }

    /** dev-20261216-021：罐与流水读模型带出小格号；整格（空序号）保持 null。 */
    @Test void batchAndLedgerQueriesCarrySlotNoAndKeepWholeCellEmpty() {
        fixture.service.create(fixture.slotInput("T1", 1));
        fixture.service.create(fixture.input("T3", InkBatchStatus.AVAILABLE, BigDecimal.ONE, 0));
        var batchRows = query.batches("C1");
        assertEquals(2, batchRows.size());
        var slotted = batchRows.stream().filter(row -> "T1".equals(row.get("tankNo"))).findFirst().orElseThrow();
        assertEquals(1, ((Number) slotted.get("slotNo")).intValue());
        var whole = batchRows.stream().filter(row -> "T3".equals(row.get("tankNo"))).findFirst().orElseThrow();
        assertNull(whole.get("slotNo"));
        var records = (List<Map<String, Object>>) query.list("C1", null, 1, 20).get("records");
        assertEquals(2, records.size());
        var slottedRecord = records.stream().filter(row -> "T1".equals(row.get("tankNo"))).findFirst().orElseThrow();
        assertEquals(1, ((Number) slottedRecord.get("slotNo")).intValue());
        var wholeRecord = records.stream().filter(row -> "T3".equals(row.get("tankNo"))).findFirst().orElseThrow();
        assertNull(wholeRecord.get("slotNo"));
    }

    private static void assertAmount(String expected, Object actual) {
        assertNotNull(actual, "金额为空");
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(actual.toString())));
    }
}
