package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FilmStyleDetailMysqlTest {
    @Test void rejectsInvalidIdBeforeQuerying() {
        var jdbc = mock(JdbcTemplate.class);
        var query = new FilmStyleDetailQuery(jdbc, mock(FilmStyleCoPlateQuery.class), mock(FilmLedgerQuery.class));
        assertThrows(BusinessException.class, () -> query.detail(0));
        verifyNoInteractions(jdbc);
    }

    /** 实际 MySQL 连接级临时表：不写真实业务数据。 */
    @Test @EnabledIfEnvironmentVariable(named = "JJX_STYLE_DETAIL_MYSQL", matches = "1")
    void showsOnlyOtherGroupMembersAndKeepsEffectiveVersionIndependentOfLatest() throws Exception {
        try (var connection = DriverManager.getConnection(
                "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456"))) {
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            jdbc.execute("CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY,style_no VARCHAR(64),name VARCHAR(100),"
                    + "product_id BIGINT,co_plate_group_id BIGINT,color_no VARCHAR(64),print_side VARCHAR(10),"
                    + "print_options JSON,finish VARCHAR(100),mesh INT,status VARCHAR(24),image_file_id BIGINT) ENGINE=InnoDB");
            jdbc.execute("CREATE TEMPORARY TABLE product(product_id BIGINT PRIMARY KEY,product_code VARCHAR(64),product_name VARCHAR(100)) ENGINE=InnoDB");
            jdbc.execute("CREATE TEMPORARY TABLE film_style_current(style_id BIGINT PRIMARY KEY,version_id BIGINT) ENGINE=InnoDB");
            jdbc.execute("CREATE TEMPORARY TABLE film_master(master_id BIGINT PRIMARY KEY,product_id BIGINT UNIQUE) ENGINE=InnoDB");
            jdbc.execute("CREATE TEMPORARY TABLE film_version(version_id BIGINT PRIMARY KEY,version_no INT,active_master_id BIGINT UNIQUE) ENGINE=InnoDB");
            jdbc.update("INSERT INTO style(style_id,style_no,name,product_id,co_plate_group_id,status) VALUES"
                    + "(1,'ST-01','当前色版',1,7,'ACTIVE'),(2,'ST-02','反印茶色',2,7,'ACTIVE'),"
                    + "(3,'ST-03','缺产品的共版',99,7,'DISABLED'),(4,'ST-04','未共版草稿',NULL,NULL,'DRAFT')");
            jdbc.update("INSERT INTO product VALUES(1,'GF-003','GF-003'),(2,'GF-001','产品一')");
            jdbc.update("INSERT INTO film_master VALUES(10,1)");
            jdbc.update("INSERT INTO film_version VALUES(100,1,NULL),(101,2,10)");
            jdbc.update("INSERT INTO film_style_current VALUES(1,100)");
            var ledger = mock(FilmLedgerQuery.class);
            when(ledger.availableCopyCounts(anyList())).thenReturn(java.util.Map.of(1L, 2));
            when(ledger.availablePlateCounts(anyList())).thenReturn(java.util.Map.of(1L, 1));
            var query = new FilmStyleDetailQuery(jdbc, new FilmStyleCoPlateQuery(jdbc), ledger);
            var detail = query.detail(1);
            assertEquals(2, detail.members().size());
            assertEquals("ST-02", detail.members().getFirst().get("styleNo"));
            assertEquals("GF-001", detail.members().getFirst().get("productCode"));
            assertEquals("反印茶色", detail.members().getFirst().get("name"));
            assertNull(detail.members().getLast().get("productCode"));
            assertTrue(detail.members().stream().noneMatch(row -> ((Number) row.get("styleId")).longValue() == 1));
            assertEquals(1, ((Number) detail.style().get("effectiveVersionNo")).intValue());
            assertEquals(2, detail.latestVersionNo());
            assertEquals(2, detail.style().get("availableCopyCount"));
            var independent = query.detail(4);
            assertTrue(independent.members().isEmpty());
            assertNull(independent.style().get("effectiveVersionId"));
            assertNull(independent.latestVersionNo());
            assertThrows(BusinessException.class, () -> query.detail(999));
            assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM style WHERE co_plate_group_id=7", Integer.class));
        }
    }
}
