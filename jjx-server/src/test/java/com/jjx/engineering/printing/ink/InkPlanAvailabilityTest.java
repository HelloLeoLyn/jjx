package com.jjx.engineering.printing.ink;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class InkPlanAvailabilityTest {
    @Test void freeStockUsesLedgerNotCachedRemainderAndSubtractsOnlyActiveHoldsOnAvailableBatches() {
        var source=new JdbcDataSource();source.setURL("jdbc:h2:mem:plan_ink_"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1");
        var jdbc=new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE ink_batch(batch_id BIGINT PRIMARY KEY,color_no VARCHAR(100),status VARCHAR(30),remaining_grams DECIMAL(14,3))");
        jdbc.execute("CREATE TABLE ink_ledger(ledger_id BIGINT PRIMARY KEY,batch_id BIGINT,direction INT,grams DECIMAL(14,3))");
        jdbc.execute("CREATE TABLE ink_demand_reservation(batch_id BIGINT,status VARCHAR(30),grams DECIMAL(14,3),used_grams DECIMAL(14,3))");
        jdbc.update("INSERT INTO ink_batch VALUES(1,'C1','AVAILABLE',999),(2,'C1','STOPPED',999),(3,'C2','AVAILABLE',999)");
        jdbc.update("INSERT INTO ink_ledger VALUES(1,1,1,100),(2,1,-1,20),(3,2,1,500),(4,3,1,20)");
        jdbc.update("INSERT INTO ink_demand_reservation VALUES(1,'ACTIVE',50,10),(1,'RELEASED',100,0),(2,'ACTIVE',50,0),(3,'ACTIVE',30,0)");
        var ledger=new InkLedgerQuery(jdbc);var query=new InkDemandQuery(jdbc,ledger,mock(InkKitService.class));
        var rows=query.availability(List.of("c1","C2","C3"));
        assertEquals(3,rows.size());assertDecimal("80",rows.get(0).get("balanceGrams"));assertDecimal("40",rows.get(0).get("reservedGrams"));assertDecimal("40",rows.get(0).get("availableGrams"));
        assertEquals(1,rows.get(0).get("availableBatchCount"));assertDecimal("0",rows.get(1).get("availableGrams"));assertDecimal("0",rows.get(2).get("availableGrams"));
        assertEquals(4,jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger",Integer.class));
    }
    void assertDecimal(String expected,Object actual){assertEquals(0,new BigDecimal(expected).compareTo((BigDecimal)actual));}
}
