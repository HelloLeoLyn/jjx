package com.jjx.production.service;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.ink.InkDemandQuery;
import com.jjx.engineering.printing.ink.InkKitService;
import com.jjx.engineering.printing.ink.InkLedgerQuery;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 开工油墨需求有效处理门禁：真实读模型SQL(H2 MySQL模式) + mock冻结色号来源。 */
class ProductionStartInkGateTest {
    JdbcTemplate jdbc;
    InkKitService inkKit;
    InkDemandQuery inkDemands;
    ProductionStartInkGate gate;

    @BeforeEach
    void setup() {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:start_ink_gate_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE ink_demand(demand_id BIGINT PRIMARY KEY,demand_no VARCHAR(64),source_type VARCHAR(32),source_id BIGINT,nature VARCHAR(32),status VARCHAR(32))");
        jdbc.execute("CREATE TABLE ink_demand_line(line_id BIGINT PRIMARY KEY,demand_id BIGINT,color_no VARCHAR(100),demand_grams DECIMAL(18,3))");
        jdbc.execute("CREATE TABLE ink_demand_allocation(allocation_id BIGINT PRIMARY KEY,line_id BIGINT,batch_id BIGINT,ledger_id BIGINT,grams DECIMAL(18,3),status VARCHAR(32))");
        jdbc.execute("CREATE TABLE ink_demand_reservation(reservation_id BIGINT PRIMARY KEY,line_id BIGINT,batch_id BIGINT,grams DECIMAL(18,3),used_grams DECIMAL(18,3),status VARCHAR(32))");
        jdbc.execute("CREATE TABLE ink_batch(batch_id BIGINT PRIMARY KEY,status VARCHAR(32))");
        jdbc.execute("CREATE TABLE ink_ledger(ledger_id BIGINT PRIMARY KEY,reverse_of BIGINT,transaction_type VARCHAR(32),return_of BIGINT)");
        inkKit = mock(InkKitService.class);
        inkDemands = new InkDemandQuery(jdbc, mock(InkLedgerQuery.class), inkKit);
        gate = new ProductionStartInkGate(inkKit, inkDemands);
    }

    @AfterEach
    void cleanup() {
        jdbc.execute("DROP ALL OBJECTS");
    }

    void required(String... colors) {
        when(inkKit.requiredColors(1L)).thenReturn(new InkKitService.RequiredColors(true, null, new HashSet<>(Arrays.asList(colors))));
    }

    void productionDemand(long demandId, long lineId, String color, String grams, String status) {
        jdbc.update("INSERT INTO ink_demand(demand_id,demand_no,source_type,source_id,nature,status) VALUES(?,?,?,?,?,?)",
                demandId, "D-" + demandId, "PRODUCTION_ORDER", 1L, "CONSUME", status);
        jdbc.update("INSERT INTO ink_demand_line(line_id,demand_id,color_no,demand_grams) VALUES(?,?,?,?)",
                lineId, demandId, color, new BigDecimal(grams));
    }

    void demand(long lineId, String color, String grams) {
        productionDemand(lineId, lineId, color, grams, "OPEN");
    }

    void batch(long id, String status) {
        jdbc.update("INSERT INTO ink_batch(batch_id,status) VALUES(?,?)", id, status);
    }

    void ledger(long id, Long reverseOf) {
        jdbc.update("INSERT INTO ink_ledger(ledger_id,reverse_of,transaction_type) VALUES(?,?,'OUT')", id, reverseOf);
    }

    void allocation(long id, long lineId, long batchId, Long ledgerId, String grams, String status) {
        jdbc.update("INSERT INTO ink_demand_allocation(allocation_id,line_id,batch_id,ledger_id,grams,status) VALUES(?,?,?,?,?,?)",
                id, lineId, batchId, ledgerId, new BigDecimal(grams), status);
    }

    void reservation(long id, long lineId, long batchId, String grams, String used, String status) {
        jdbc.update("INSERT INTO ink_demand_reservation(reservation_id,line_id,batch_id,grams,used_grams,status) VALUES(?,?,?,?,?,?)",
                id, lineId, batchId, new BigDecimal(grams), new BigDecimal(used), status);
    }

    @Test
    void noInkRequirementIsNotApplicable() {
        when(inkKit.requiredColors(1L)).thenReturn(new InkKitService.RequiredColors(true, null, Set.of()));
        assertDoesNotThrow(() -> gate.requireEffective(1L));
        verify(inkKit).requiredColors(1L);
    }

    @Test
    void unverifiedFrozenSpecBlocks() {
        when(inkKit.requiredColors(1L)).thenReturn(new InkKitService.RequiredColors(false, "规范缺少印刷需求，油墨需求未核验", Set.of()));
        var error = assertThrows(BusinessException.class, () -> gate.requireEffective(1L));
        assertTrue(error.getMessage().contains("油墨需求未核验"));
    }

    @Test
    void missingOrClosedDemandBlocks() {
        required("C1");
        productionDemand(1, 1, "C1", "100", "CLOSED");
        batch(10, "AVAILABLE");
        allocation(1, 1, 10, null, "100", "PLANNED");
        var error = assertThrows(BusinessException.class, () -> gate.requireEffective(1L));
        assertTrue(error.getMessage().contains("C1"));
        assertTrue(error.getMessage().contains("缺少未关闭的生产消耗需求"));
    }

    @Test
    void demandWithZeroCoverageBlocks() {
        required("C1");
        demand(1, "C1", "100");
        var error = assertThrows(BusinessException.class, () -> gate.requireEffective(1L));
        assertTrue(error.getMessage().contains("未覆盖 100g"));
    }

    @Test
    void plannedAllocationFromValidBatchCovers() {
        required("C1");
        demand(1, "C1", "100");
        batch(10, "AVAILABLE");
        allocation(1, 1, 10, null, "100", "PLANNED");
        assertDoesNotThrow(() -> gate.requireEffective(1L));
    }

    @Test
    void activeReservationCoversHeldGrams() {
        required("C1");
        demand(1, "C1", "100");
        batch(10, "AVAILABLE");
        reservation(1, 1, 10, "100", "0", "ACTIVE");
        assertDoesNotThrow(() -> gate.requireEffective(1L));
    }

    @Test
    void postedAllocationWithValidUnreversedLedgerCovers() {
        required("C1");
        demand(1, "C1", "100");
        batch(10, "AVAILABLE");
        ledger(100, null);
        allocation(1, 1, 10, 100L, "100", "POSTED");
        assertDoesNotThrow(() -> gate.requireEffective(1L));
    }

    @Test
    void partialCoverageBlocks() {
        required("C1");
        demand(1, "C1", "100");
        batch(10, "AVAILABLE");
        ledger(100, null);
        allocation(1, 1, 10, 100L, "60", "POSTED");
        var error = assertThrows(BusinessException.class, () -> gate.requireEffective(1L));
        assertTrue(error.getMessage().contains("有效覆盖 60g"));
        assertTrue(error.getMessage().contains("未覆盖 40g"));
    }

    @Test
    void invalidBatchReleasedReservationAndReversedLedgerDoNotCount() {
        required("C1");
        demand(1, "C1", "100");
        batch(10, "VOID");
        batch(11, "CANCELLED");
        batch(12, "AVAILABLE");
        allocation(1, 1, 10, null, "30", "PLANNED");
        allocation(2, 1, 11, null, "20", "PLANNED");
        allocation(3, 1, 99, null, "10", "PLANNED");
        reservation(1, 1, 12, "25", "0", "RELEASED");
        ledger(100, null);
        ledger(101, 100L);
        allocation(4, 1, 12, 100L, "15", "POSTED");
        var error = assertThrows(BusinessException.class, () -> gate.requireEffective(1L));
        assertTrue(error.getMessage().contains("未覆盖 100g"), error.getMessage());
    }

    @Test
    void activeReservationOnInvalidBatchDoesNotCount() {
        required("C1");
        demand(1, "C1", "100");
        batch(10, "VOID");
        reservation(1, 1, 10, "100", "0", "ACTIVE");
        var error = assertThrows(BusinessException.class, () -> gate.requireEffective(1L));
        assertTrue(error.getMessage().contains("未覆盖 100g"));
    }

    @Test
    void reservationUsageIsNotDoubleCountedWithPosted() {
        required("C1");
        demand(1, "C1", "110");
        batch(10, "AVAILABLE");
        reservation(1, 1, 10, "100", "20", "ACTIVE");
        ledger(100, null);
        allocation(1, 1, 10, 100L, "20", "POSTED");
        var error = assertThrows(BusinessException.class, () -> gate.requireEffective(1L));
        assertTrue(error.getMessage().contains("有效覆盖 100g"), error.getMessage());
        assertTrue(error.getMessage().contains("未覆盖 10g"), error.getMessage());
    }

    @Test
    void multipleRequiredColorsMustAllBeCovered() {
        required("C1", "C2");
        demand(1, "C1", "100");
        batch(10, "AVAILABLE");
        allocation(1, 1, 10, null, "100", "PLANNED");
        var error = assertThrows(BusinessException.class, () -> gate.requireEffective(1L));
        assertTrue(error.getMessage().contains("C2"));
        demand(2, "C2", "50");
        reservation(1, 2, 10, "50", "0", "ACTIVE");
        assertDoesNotThrow(() -> gate.requireEffective(1L));
    }

    @Test
    void multipleLinesSameColorAggregateDemandAndCoverage() {
        required("C1");
        productionDemand(1, 1, "C1", "60", "OPEN");
        productionDemand(2, 2, "C1", "40", "PARTIAL");
        batch(10, "AVAILABLE");
        ledger(100, null);
        allocation(1, 1, 10, null, "60", "PLANNED");
        allocation(2, 2, 10, 100L, "40", "POSTED");
        assertDoesNotThrow(() -> gate.requireEffective(1L));
    }
}
