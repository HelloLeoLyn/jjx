package com.jjx.sales.confirmation;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CustomerReceiptQueryTest {
    @Test
    void unsignedOrdersIncludeNeverSentAndSentWithoutLatestReceiptAndExcludeClosedAndTerminalOrders() {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:mem:receiptquery_" + java.util.UUID.randomUUID()
                        + ";MODE=MySQL;DATABASE_TO_UPPER=FALSE;DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("CREATE TABLE sales_order_product(order_id BIGINT, product_id BIGINT)");
        jdbc.execute("CREATE TABLE sales_order_confirmation_document(id BIGINT, order_id BIGINT, version_no INT, sent_time TIMESTAMP)");
        jdbc.execute("CREATE TABLE sales_order_customer_receipt(id BIGINT, order_id BIGINT, document_id BIGINT)");
        jdbc.execute("CREATE TABLE sales_order(order_id BIGINT, order_no VARCHAR(50), order_status INT, deleted INT)");
        jdbc.update("INSERT INTO sales_order_product VALUES"
                + "(1,100),(2,100),(3,100),(4,100),(5,100),(6,100),(7,100),(8,100)");
        jdbc.update("INSERT INTO sales_order_confirmation_document VALUES"
                + "(10,1,1,TIMESTAMP '2026-12-17 10:00:00'),"
                + "(20,2,1,TIMESTAMP '2026-12-17 10:00:00'),"
                + "(30,3,1,TIMESTAMP '2026-12-17 10:00:00'),(31,3,2,TIMESTAMP '2026-12-17 11:00:00'),"
                + "(40,4,1,TIMESTAMP '2026-12-17 10:00:00'),"
                + "(50,5,1,TIMESTAMP '2026-12-17 10:00:00'),"
                + "(60,6,1,TIMESTAMP '2026-12-17 10:00:00'),"
                + "(80,8,1,TIMESTAMP '2026-12-17 10:00:00')");
        // 订单7从未发送确认书且无回签；订单8已删除，均不应被误判。
        jdbc.update("INSERT INTO sales_order_customer_receipt VALUES(1,2,20),(2,3,30)");
        jdbc.update("INSERT INTO sales_order VALUES"
                + "(1,'SO1',4,0),(2,'SO2',4,0),(3,'SO3',4,0),(4,'SO4',8,0),"
                + "(5,'SO5',9,0),(6,'SO6',10,0),(7,'SO7',6,0),(8,'SO8',4,1)");
        var query = new CustomerReceiptQuery(jdbc, new ObjectMapper());
        List<Map<String, Object>> result = query.unsignedOrdersForProduct(100L);
        assertEquals(List.of(1L, 3L, 7L),
                result.stream().map(row -> ((Number) row.get("orderId")).longValue()).toList());
    }
}
