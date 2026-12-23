package com.jjx.engineering.printing.screen;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 网版实际占用读模型：开放生产用版段、进行中打样工序、缺资料与读取失败。 */
@EnabledIfEnvironmentVariable(named = "JJX_FILM_LIFECYCLE_MYSQL_TEST", matches = "1")
class ScreenPlateUsageQueryTest {
    JdbcTemplate db;
    ScreenPlateUsageQuery query;

    @BeforeEach
    void setUp() throws Exception {
        var source = new SingleConnectionDataSource(DriverManager.getConnection(
                "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456")), true);
        db = new JdbcTemplate(source);
        createTables();
        query = new ScreenPlateUsageQuery(db);
    }

    private void createTables() {
        db.execute("CREATE TEMPORARY TABLE print_use_segment(segment_id BIGINT PRIMARY KEY,execution_id BIGINT,"
                + "open_plate_id BIGINT,end_time DATETIME(3),start_time DATETIME(3),operator_name VARCHAR(100)) ENGINE=InnoDB");
        db.execute("CREATE TEMPORARY TABLE production_operation_execution(execution_id BIGINT PRIMARY KEY,"
                + "order_id BIGINT,process_name VARCHAR(200),process_order INT) ENGINE=InnoDB");
        db.execute("CREATE TEMPORARY TABLE production_order(order_id BIGINT PRIMARY KEY,order_no VARCHAR(50)) ENGINE=InnoDB");
        db.execute("CREATE TEMPORARY TABLE sales_sample_process(process_id BIGINT PRIMARY KEY,order_id BIGINT,round_no INT,"
                + "process_name VARCHAR(200),status INT,actual_plate_id BIGINT,start_time DATETIME(3)) ENGINE=InnoDB");
        db.execute("CREATE TEMPORARY TABLE sales_order(order_id BIGINT PRIMARY KEY,order_no VARCHAR(50)) ENGINE=InnoDB");
    }

    @Test
    void separatesOpenProductionAndInProgressSampleFromIdle() {
        db.update("INSERT INTO production_order(order_id,order_no) VALUES(301,'WO-301')");
        db.update("INSERT INTO production_operation_execution(execution_id,order_id,process_name,process_order) VALUES(201,301,'印刷',2)");
        db.update("INSERT INTO print_use_segment(segment_id,execution_id,open_plate_id,end_time,start_time,operator_name) VALUES"
                + "(101,201,1,NULL,'2026-12-23 09:30:00','张三'),"
                + "(102,201,6,'2026-12-23 10:30:00','2026-12-23 09:00:00','张三')");
        db.update("INSERT INTO sales_order(order_id,order_no) VALUES(501,'SO-501')");
        db.update("INSERT INTO sales_sample_process(process_id,order_id,round_no,process_name,status,actual_plate_id,start_time) VALUES"
                + "(401,501,1,'打样印刷',1,2,'2026-12-23 11:00:00'),"
                + "(402,501,1,'打样印刷',2,3,'2026-12-23 11:00:00')");

        Map<Long, ScreenPlateUsageQuery.Usage> usage = query.byPlateIds(List.of(1L, 2L, 3L));
        var production = usage.get(1L);
        assertEquals(ScreenPlateUsageQuery.State.IN_USE, production.state());
        assertEquals(1, production.production().size());
        assertEquals("WO-301", production.production().getFirst().orderNo());
        assertEquals("印刷", production.production().getFirst().processName());
        assertEquals("2026-12-23 09:30", production.production().getFirst().startTime());
        assertTrue(production.anomalies().isEmpty());
        assertEquals(List.of(), production.samples());

        var sample = usage.get(2L);
        assertEquals(ScreenPlateUsageQuery.State.IN_USE, sample.state());
        assertEquals(1, sample.samples().size());
        assertEquals("SO-501", sample.samples().getFirst().orderNo());
        assertEquals("打样印刷", sample.samples().getFirst().processName());
        assertTrue(sample.anomalies().isEmpty());
        assertEquals(0, sample.production().size());

        assertEquals(ScreenPlateUsageQuery.State.IDLE, usage.get(3L).state());
    }

    @Test
    void missingSourceDocumentsAreAnomaliesNotIdle() {
        db.update("INSERT INTO production_order(order_id,order_no) VALUES(301,'WO-301')");
        db.update("INSERT INTO production_operation_execution(execution_id,order_id,process_name,process_order) VALUES(201,301,'印刷',2)");
        db.update("INSERT INTO print_use_segment(segment_id,execution_id,open_plate_id,end_time,start_time) VALUES"
                + "(103,999,4,NULL,'2026-12-23 09:00:00'),"
                + "(104,201,5,NULL,'2026-12-23 09:00:00')");
        db.update("INSERT INTO sales_sample_process(process_id,order_id,round_no,process_name,status,actual_plate_id,start_time) VALUES"
                + "(403,999,1,'',1,5,'2026-12-23 11:00:00')");
        db.update("INSERT INTO sales_order(order_id,order_no) VALUES(501,'SO-501')");
        db.update("INSERT INTO sales_sample_process(process_id,order_id,round_no,process_name,status,actual_plate_id,start_time) VALUES"
                + "(404,501,1,'打样印刷',1,5,'2026-12-23 11:00:00')");

        Map<Long, ScreenPlateUsageQuery.Usage> usage = query.byPlateIds(List.of(4L, 5L));
        var missingProduction = usage.get(4L);
        assertEquals(ScreenPlateUsageQuery.State.IN_USE, missingProduction.state());
        assertEquals(1, missingProduction.production().size());
        assertTrue(missingProduction.anomalies().stream().anyMatch(item -> item.contains("生产占用缺少工单或工序资料")));

        var both = usage.get(5L);
        assertEquals(ScreenPlateUsageQuery.State.IN_USE, both.state());
        assertTrue(both.anomalies().stream().anyMatch(item -> item.contains("同时存在生产占用与打样占用")));
        assertTrue(both.anomalies().stream().anyMatch(item -> item.contains("打样占用缺少打样单或工序资料")));
    }

    @Test
    void readFailureIsUnknownAndNeverIdle() {
        db.execute("DROP TEMPORARY TABLE sales_sample_process");
        // 用缺少所需列的临时表遮蔽真实表，确保读模型查询本身失败；不能只依赖真实表为空来判断。
        db.execute("CREATE TEMPORARY TABLE sales_sample_process(process_id BIGINT PRIMARY KEY) ENGINE=InnoDB");

        Map<Long, ScreenPlateUsageQuery.Usage> usage = query.byPlateIds(List.of(3L));

        assertEquals(ScreenPlateUsageQuery.State.UNKNOWN, usage.get(3L).state());
        assertTrue(usage.get(3L).anomalies().contains("打样占用读取失败"));
    }

    @AfterEach
    void closeConnection() throws Exception {
        if (db != null) ((SingleConnectionDataSource) db.getDataSource()).destroy();
    }
}
