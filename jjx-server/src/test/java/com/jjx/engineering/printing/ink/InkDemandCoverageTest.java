package com.jjx.engineering.printing.ink;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.jjx.engineering.printing.ink.InkDemandRepository.decimal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/** 油墨需求读模型有效覆盖：与开工门禁共用 PLANNED/POSTED/ACTIVE 口径，不改需求状态机。 */
class InkDemandCoverageTest {
    JdbcTemplate jdbc;
    InkDemandQuery query;

    @BeforeEach
    void setup() {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:ink_demand_coverage_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE ink_demand(demand_id BIGINT PRIMARY KEY,demand_no VARCHAR(64),source_type VARCHAR(32),source_id BIGINT,source_no VARCHAR(100),nature VARCHAR(32),status VARCHAR(32),remark VARCHAR(500),close_reason VARCHAR(300),create_by VARCHAR(64),create_time TIMESTAMP)");
        jdbc.execute("CREATE TABLE ink_demand_line(line_id BIGINT PRIMARY KEY,demand_id BIGINT,color_no VARCHAR(100),demand_grams DECIMAL(18,3))");
        jdbc.execute("CREATE TABLE ink_demand_allocation(allocation_id BIGINT PRIMARY KEY,line_id BIGINT,batch_id BIGINT,ledger_id BIGINT,grams DECIMAL(18,3),status VARCHAR(32),posted_time TIMESTAMP)");
        jdbc.execute("CREATE TABLE ink_demand_reservation(reservation_id BIGINT PRIMARY KEY,line_id BIGINT,batch_id BIGINT,grams DECIMAL(18,3),used_grams DECIMAL(18,3),status VARCHAR(32),create_by VARCHAR(64),create_time TIMESTAMP)");
        jdbc.execute("CREATE TABLE ink_batch(batch_id BIGINT PRIMARY KEY,batch_no VARCHAR(64),tank_no VARCHAR(32),status VARCHAR(32))");
        jdbc.execute("CREATE TABLE ink_ledger(ledger_id BIGINT PRIMARY KEY,batch_id BIGINT,color_no VARCHAR(100),direction INT,grams DECIMAL(18,3),transaction_type VARCHAR(32),reverse_of BIGINT,return_of BIGINT)");
        query = new InkDemandQuery(jdbc, new InkLedgerQuery(jdbc), mock(InkKitService.class));
    }

    @AfterEach
    void cleanup() {
        jdbc.execute("DROP ALL OBJECTS");
    }

    long demand(long id, long lineId, String color, String grams, String status, String nature, String sourceType, long sourceId) {
        jdbc.update("INSERT INTO ink_demand(demand_id,demand_no,source_type,source_id,source_no,nature,status,create_by,create_time) VALUES(?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP)",
                id, "D-" + id, sourceType, sourceId, "SRC-" + id, nature, status, "tester");
        jdbc.update("INSERT INTO ink_demand_line(line_id,demand_id,color_no,demand_grams) VALUES(?,?,?,?)",
                lineId, id, color, new BigDecimal(grams));
        return lineId;
    }

    long consume(long id, long lineId, String color, String grams, String status) {
        return demand(id, lineId, color, grams, status, "CONSUME", "MANUAL", 0);
    }

    void batch(long id, String status) {
        jdbc.update("INSERT INTO ink_batch(batch_id,batch_no,tank_no,status) VALUES(?,?,?,?)", id, "INK-" + id, "T" + id, status);
    }

    void ledger(long id, String type, String grams, Long reverseOf) {
        jdbc.update("INSERT INTO ink_ledger(ledger_id,batch_id,color_no,direction,grams,transaction_type,reverse_of) VALUES(?,?,?,?,?,?,?)",
                id, 10L, "C1", type.equals("OUT") ? -1 : 1, new BigDecimal(grams), type, reverseOf);
    }

    void allocation(long id, long lineId, long batchId, Long ledgerId, String grams, String status) {
        jdbc.update("INSERT INTO ink_demand_allocation(allocation_id,line_id,batch_id,ledger_id,grams,status) VALUES(?,?,?,?,?,?)",
                id, lineId, batchId, ledgerId, new BigDecimal(grams), status);
    }

    void reservation(long id, long lineId, long batchId, String grams, String used, String status) {
        jdbc.update("INSERT INTO ink_demand_reservation(reservation_id,line_id,batch_id,grams,used_grams,status) VALUES(?,?,?,?,?,?)",
                id, lineId, batchId, new BigDecimal(grams), new BigDecimal(used), status);
    }

    Map<String, Object> line(Map<String, Object> head) {
        return InkDemandQuery.lines(head).getFirst();
    }

    void assertDecimal(String expected, Object actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(decimal(Map.of("v", actual), "v")), expected + " != " + actual);
    }

    @Test
    void plannedOnlyCoverageDoesNotRewriteDemandStatus() {
        batch(10, "AVAILABLE");
        consume(1, 11, "C1", "100", "OPEN");
        allocation(1, 11, 10, null, "100", "PLANNED");
        var head = query.detail(1);
        var line = line(head);
        assertEquals("OPEN", head.get("status"));
        assertDecimal("100", line.get("effectivePlannedGrams"));
        assertDecimal("0", line.get("effectivePostedGrams"));
        assertDecimal("0", line.get("effectiveReservedGrams"));
        assertDecimal("100", line.get("effectiveCoveredGrams"));
        assertDecimal("0", line.get("uncoveredGrams"));
        assertEquals("COVERED", line.get("coverageStatus"));
        assertDecimal("0", line.get("fulfilledGrams"));
    }

    @Test
    void postedOnlyCoverageAndReservationOnlyCoverage() {
        batch(10, "AVAILABLE");
        ledger(100, "OUT", "100", null);
        consume(1, 11, "C1", "100", "OPEN");
        allocation(1, 11, 10, 100L, "100", "POSTED");
        consume(2, 12, "C1", "100", "OPEN");
        reservation(1, 12, 10, "100", "0", "ACTIVE");

        var posted = query.detail(1);
        assertEquals("FULFILLED", posted.get("status"));
        assertEquals("COVERED", line(posted).get("coverageStatus"));
        assertDecimal("100", line(posted).get("effectivePostedGrams"));
        assertDecimal("0", line(posted).get("uncoveredGrams"));

        var reserved = query.detail(2);
        assertEquals("OPEN", reserved.get("status"));
        assertEquals("COVERED", line(reserved).get("coverageStatus"));
        assertDecimal("100", line(reserved).get("effectiveReservedGrams"));
        assertDecimal("0", line(reserved).get("effectivePlannedGrams"));
        assertDecimal("0", line(reserved).get("effectivePostedGrams"));
    }

    @Test
    void combinedAndPartialCoverageUsesSingleSourceStatusesAndNoDoubleCount() {
        batch(10, "AVAILABLE");
        batch(11, "AVAILABLE");
        ledger(100, "OUT", "20", null);
        consume(1, 11, "C1", "110", "OPEN");
        // 预占 100g 已用 20g，剩余有效预占 80g；POSTED 20g 已核销同一部分，不重复计数。
        reservation(1, 11, 10, "100", "20", "ACTIVE");
        allocation(1, 11, 10, 100L, "20", "POSTED");
        allocation(2, 11, 11, null, "10", "PLANNED");

        var head = query.detail(1);
        var line = line(head);
        assertEquals("PARTIAL", head.get("status"));
        assertDecimal("10", line.get("effectivePlannedGrams"));
        assertDecimal("20", line.get("effectivePostedGrams"));
        assertDecimal("80", line.get("effectiveReservedGrams"));
        assertDecimal("110", line.get("effectiveCoveredGrams"));
        assertDecimal("0", line.get("uncoveredGrams"));
        assertEquals("COVERED", line.get("coverageStatus"));

        consume(2, 12, "C2", "100", "OPEN");
        batch(12, "AVAILABLE");
        allocation(3, 12, 12, null, "30", "PLANNED");
        allocation(4, 12, 12, null, "20", "PLANNED");
        reservation(2, 12, 12, "25", "0", "ACTIVE");
        var partial = line(query.detail(2));
        assertDecimal("50", partial.get("effectivePlannedGrams"));
        assertDecimal("25", partial.get("effectiveReservedGrams"));
        assertDecimal("75", partial.get("effectiveCoveredGrams"));
        assertDecimal("25", partial.get("uncoveredGrams"));
        assertEquals("PARTIAL", partial.get("coverageStatus"));
    }

    @Test
    void singlePartialSourceStatusAndUnprocessedStatus() {
        batch(10, "AVAILABLE");
        consume(1, 11, "C1", "100", "OPEN"); // 无任何有效来源
        consume(2, 12, "C1", "100", "OPEN");
        allocation(1, 12, 10, null, "30", "PLANNED");
        consume(3, 13, "C1", "100", "OPEN");
        reservation(1, 13, 10, "30", "0", "ACTIVE");
        ledger(100, "OUT", "30", null);
        consume(4, 14, "C1", "100", "OPEN");
        allocation(2, 14, 10, 100L, "30", "POSTED");

        assertEquals("NONE", line(query.detail(1)).get("coverageStatus"));
        assertEquals("PLANNED", line(query.detail(2)).get("coverageStatus"));
        assertEquals("RESERVED", line(query.detail(3)).get("coverageStatus"));
        assertEquals("POSTED", line(query.detail(4)).get("coverageStatus"));
        var planned = line(query.detail(2));
        assertDecimal("70", planned.get("uncoveredGrams"));
    }

    @Test
    void invalidReleasedAndReversedRecordsAreExcluded() {
        batch(10, "VOID");
        batch(11, "CANCELLED");
        batch(12, "AVAILABLE");
        ledger(100, "OUT", "10", null);
        ledger(101, "OUT", "10", 100L);
        ledger(102, "OUT", "5", null);
        consume(1, 11, "C1", "100", "OPEN");
        allocation(1, 11, 10, null, "30", "PLANNED"); // 无效批次
        allocation(2, 11, 11, null, "20", "PLANNED"); // 撤销批次
        allocation(3, 11, 12, null, "10", "RELEASED"); // 已释放分配
        allocation(4, 11, 12, 100L, "15", "POSTED"); // 流水被红冲
        allocation(5, 11, 12, 102L, "5", "POSTED"); // 唯一有效记录
        reservation(1, 11, 12, "25", "0", "RELEASED"); // 已释放预占
        reservation(2, 11, 11, "10", "0", "ACTIVE"); // 无效批次上的 ACTIVE 预占

        var head = query.detail(1);
        var line = line(head);
        assertDecimal("0", line.get("effectivePlannedGrams"));
        assertDecimal("5", line.get("effectivePostedGrams"));
        assertDecimal("0", line.get("effectiveReservedGrams"));
        assertDecimal("5", line.get("effectiveCoveredGrams"));
        assertDecimal("95", line.get("uncoveredGrams"));
        assertEquals("POSTED", line.get("coverageStatus"));
        assertEquals("PARTIAL", head.get("status"));
    }

    @Test
    void multipleColorsAndPageListCarryPerLineCoverage() {
        batch(10, "AVAILABLE");
        ledger(100, "OUT", "40", null);
        consume(1, 11, "C1", "100", "OPEN");
        allocation(1, 11, 10, null, "60", "PLANNED");
        consume(2, 12, "C2", "80", "OPEN");
        allocation(2, 12, 10, 100L, "40", "POSTED");
        reservation(1, 12, 10, "20", "0", "ACTIVE");

        var page = query.page("", 1, 20);
        @SuppressWarnings("unchecked")
        var records = (List<Map<String, Object>>) page.get("records");
        var c1 = records.stream().filter(row -> "D-1".equals(row.get("demandNo"))).findFirst().orElseThrow();
        var c2 = records.stream().filter(row -> "D-2".equals(row.get("demandNo"))).findFirst().orElseThrow();
        assertDecimal("60", line(c1).get("effectivePlannedGrams"));
        assertDecimal("60", line(c1).get("effectiveCoveredGrams"));
        assertDecimal("40", line(c1).get("uncoveredGrams"));
        assertEquals("PLANNED", line(c1).get("coverageStatus"));
        assertDecimal("40", line(c2).get("effectivePostedGrams"));
        assertDecimal("20", line(c2).get("effectiveReservedGrams"));
        assertDecimal("60", line(c2).get("effectiveCoveredGrams"));
        assertDecimal("20", line(c2).get("uncoveredGrams"));
        assertEquals("PARTIAL", line(c2).get("coverageStatus"));
        assertEquals("C2", line(c2).get("colorNo"));
    }

    @Test
    void coverageMatchesProductionOrderGateReadModelAndReplenishmentHasNoCoverageFields() {
        batch(10, "AVAILABLE");
        ledger(100, "OUT", "20", null);
        demand(1, 11, "C1", "100", "OPEN", "CONSUME", "PRODUCTION_ORDER", 7);
        allocation(1, 11, 10, null, "30", "PLANNED");
        allocation(2, 11, 10, 100L, "20", "POSTED");
        reservation(1, 11, 10, "25", "0", "ACTIVE");

        var detailLine = line(query.detail(1));
        var gateLine = query.productionOrderCoverage(7).getFirst();
        assertDecimal("30", gateLine.get("plannedGrams"));
        assertDecimal("20", gateLine.get("postedGrams"));
        assertDecimal("25", gateLine.get("reservedGrams"));
        assertDecimal("30", detailLine.get("effectivePlannedGrams"));
        assertDecimal("20", detailLine.get("effectivePostedGrams"));
        assertDecimal("25", detailLine.get("effectiveReservedGrams"));
        assertDecimal("75", detailLine.get("effectiveCoveredGrams"));
        assertDecimal("25", detailLine.get("uncoveredGrams"));

        demand(2, 12, "C1", "10", "OPEN", "REPLENISH", "MANUAL", 0);
        var replenishLine = line(query.detail(2));
        assertTrue(replenishLine.containsKey("receivedGrams"));
        assertFalse(replenishLine.containsKey("effectivePlannedGrams"));
        assertFalse(replenishLine.containsKey("effectivePostedGrams"));
        assertFalse(replenishLine.containsKey("effectiveReservedGrams"));
        assertFalse(replenishLine.containsKey("effectiveCoveredGrams"));
        assertFalse(replenishLine.containsKey("uncoveredGrams"));
        assertFalse(replenishLine.containsKey("coverageStatus"));
        assertNotNull(replenishLine.get("remainingGrams"));
    }
}
