package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FilmStyleResourceMysqlTest {
    @Test void rejectsInvalidPagingAndUnknownResourceKindsBeforeQuerying() {
        var jdbc = mock(JdbcTemplate.class);
        var query = new FilmStyleResourceQuery(jdbc, mock(FilmLedgerQuery.class));
        assertThrows(BusinessException.class, () -> query.page(1, FilmStyleResourceQuery.Kind.COPY, 0, 10));
        assertThrows(BusinessException.class, () -> query.page(1, FilmStyleResourceQuery.Kind.COPY, 1, 51));
        assertThrows(BusinessException.class, () -> query.page(1, FilmStyleResourceQuery.Kind.COPY, Integer.MAX_VALUE, 10));
        assertThrows(BusinessException.class, () -> new FilmStyleResourceController(query).resources(1, "OTHER", 1, 10));
        verifyNoInteractions(jdbc);
    }

    @Test void resourceReadUsesTheExistingFilmViewPermission() throws Exception {
        var method = FilmStyleResourceController.class.getMethod("resources", long.class, String.class, int.class, int.class);
        assertArrayEquals(new String[]{"engineering:film:view"}, method.getAnnotation(SaCheckPermission.class).value());
    }

    /** 仅连接级临时表，关闭连接自动删除；真实业务表不写入，不改结构。 */
    @Test @EnabledIfEnvironmentVariable(named = "JJX_STYLE_DETAIL_MYSQL", matches = "1")
    void resourcesAreExactDeduplicatedPagedAndUseLedgerAvailability() throws Exception {
        try (var connection = DriverManager.getConnection(
                "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456"))) {
            var jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            jdbc.execute("CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY) ENGINE=InnoDB");
            jdbc.execute("CREATE TEMPORARY TABLE film_copy(copy_id BIGINT PRIMARY KEY,copy_no VARCHAR(80),status VARCHAR(20),location VARCHAR(100),location_id BIGINT,slot_no INT) ENGINE=InnoDB");
            jdbc.execute("CREATE TEMPORARY TABLE film_copy_style(copy_id BIGINT,style_id BIGINT,PRIMARY KEY(copy_id,style_id),KEY(style_id)) ENGINE=InnoDB");
            jdbc.execute("CREATE TEMPORARY TABLE inventory_storage_location(location_id BIGINT PRIMARY KEY,location_code VARCHAR(50),location_name VARCHAR(50)) ENGINE=InnoDB");
            jdbc.execute("CREATE TEMPORARY TABLE engineering_screen_plate(plate_id BIGINT PRIMARY KEY,plate_no VARCHAR(80),status VARCHAR(20),position VARCHAR(100),sources_json JSON) ENGINE=InnoDB");
            jdbc.update("INSERT INTO style VALUES (1),(11)");
            jdbc.update("INSERT INTO inventory_storage_location VALUES (7,'FL-A1','菲林一格')");
            for (int i = 1; i <= 23; i++) {
                jdbc.update("INSERT INTO film_copy VALUES(?,?,?,?,?,?)", i, "CP" + i, i % 2 == 0 ? "AVAILABLE" : "ARCHIVED", "旧位置", 7, i);
                jdbc.update("INSERT INTO film_copy_style VALUES(?,1)", i);
            }
            jdbc.update("INSERT INTO film_copy_style VALUES(1,11)");
            jdbc.update("INSERT INTO film_copy VALUES(30,'OTHER','AVAILABLE',NULL,NULL,NULL)");
            jdbc.update("INSERT INTO film_copy_style VALUES(30,11)");
            jdbc.update("INSERT INTO engineering_screen_plate VALUES(100,'PL100','RELEASED','正面',?)", "[{\"styles\":[{\"styleId\":1},{\"styleId\":1}]}]");
            jdbc.update("INSERT INTO engineering_screen_plate VALUES(101,'PL101','WASHED','背面',?)", "[{\"styles\":[{\"styleId\":1}]}]");
            jdbc.update("INSERT INTO engineering_screen_plate VALUES(102,'PL102','RELEASED',NULL,?)", "[{\"styles\":[{\"styleId\":11}]}]");
            jdbc.update("INSERT INTO engineering_screen_plate VALUES(103,'PL103','RELEASED',NULL,NULL)");
            jdbc.update("INSERT INTO engineering_screen_plate VALUES(104,'PL104','RELEASED',NULL,?)", "[{\"styles\":[{\"styleId\":\"1\"}]}]");
            var query = new FilmStyleResourceQuery(jdbc, new FilmLedgerQuery(jdbc));
            var first = query.page(1, FilmStyleResourceQuery.Kind.COPY, 1, 10);
            var second = query.page(1, FilmStyleResourceQuery.Kind.COPY, 2, 10);
            var last = query.page(1, FilmStyleResourceQuery.Kind.COPY, 3, 10);
            assertEquals(23, first.total()); assertEquals(11, first.availableCount());
            assertEquals(10, first.records().size()); assertEquals(10, second.records().size()); assertEquals(3, last.records().size());
            assertNotEquals(first.records().getFirst().get("id"), second.records().getFirst().get("id"));
            assertEquals("FL-A1", first.records().getFirst().get("locationCode"));
            assertEquals("菲林一格", first.records().getFirst().get("locationName"));
            assertEquals(23, first.records().getFirst().get("slotNo"));
            var plates = query.page(1, FilmStyleResourceQuery.Kind.PLATE, 1, 10);
            assertEquals(3, plates.total()); assertEquals(2, plates.availableCount());
            assertEquals(3, plates.records().size());
            assertTrue(plates.records().stream().anyMatch(row -> "正面".equals(row.get("position"))));
            assertFalse(plates.records().stream().anyMatch(row -> "PL102".equals(row.get("no"))));
            assertEquals(0, query.page(1, FilmStyleResourceQuery.Kind.COPY, 4, 10).records().size());
            assertThrows(BusinessException.class, () -> query.page(99, FilmStyleResourceQuery.Kind.COPY, 1, 10));
        }
    }
}
