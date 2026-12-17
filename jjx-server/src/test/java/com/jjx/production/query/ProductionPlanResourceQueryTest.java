package com.jjx.production.query;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProductionPlanResourceQueryTest {
    @Test
    void activeStockReservesUsesMaterialSnapshotColumnsAndKeepsProductFieldNames() {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:mem:planresource_" + java.util.UUID.randomUUID()
                        + ";MODE=MySQL;DATABASE_TO_UPPER=FALSE;DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("CREATE TABLE sales_order_stock_reserve("
                + "id BIGINT PRIMARY KEY,order_id BIGINT,product_id BIGINT,"
                + "material_code VARCHAR(50),material_name VARCHAR(200),"
                + "reserve_quantity DECIMAL(12,4),reserve_type TINYINT,status TINYINT,create_time TIMESTAMP)");
        jdbc.update("INSERT INTO sales_order_stock_reserve VALUES"
                + "(1,1,100,'P001','产品A',3.5000,1,0,TIMESTAMP '2026-12-17 10:00:00'),"
                + "(2,1,101,'P002','产品B',1.2500,2,0,TIMESTAMP '2026-12-17 10:00:01'),"
                + "(3,2,200,'P003','产品C',2.0000,1,1,TIMESTAMP '2026-12-17 10:00:02')");
        var query = new ProductionPlanResourceQuery(jdbc);
        Map<Long, List<Map<String, Object>>> result = query.activeStockReserves(List.of(1L));
        assertEquals(1, result.size());
        List<Map<String, Object>> rows = result.get(1L);
        assertEquals(2, rows.size());
        assertEquals("P001", rows.get(0).get("productCode"));
        assertEquals("产品A", rows.get(0).get("productName"));
        assertEquals(0, new BigDecimal("3.5000").compareTo((BigDecimal) rows.get(0).get("reserveQuantity")));
        assertEquals(1, ((Number) rows.get(0).get("reserveType")).intValue());
        assertEquals("P002", rows.get(1).get("productCode"));
        assertEquals("产品B", rows.get(1).get("productName"));
        assertEquals(2, ((Number) rows.get(1).get("reserveType")).intValue());
    }
}
