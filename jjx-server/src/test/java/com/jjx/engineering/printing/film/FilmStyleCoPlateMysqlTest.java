package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.DriverManager;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 手动共版关系与资源读取（任务码 dev-20261222-010）；仅临时表，不触碰真实业务表。 */
class FilmStyleCoPlateMysqlTest {

    private JdbcTemplate connect() throws Exception {
        var connection = DriverManager.getConnection(
                "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"),
                System.getenv().getOrDefault("DB_PASS", "123456"));
        return new JdbcTemplate(new SingleConnectionDataSource(connection, true));
    }

    private void styleTable(JdbcTemplate jdbc) {
        jdbc.execute("CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY, style_no VARCHAR(64), "
                + "name VARCHAR(100), product_id BIGINT NULL, co_plate_group_id BIGINT NULL, update_by VARCHAR(64), update_time DATETIME(3)) ENGINE=InnoDB");
        jdbc.update("INSERT INTO style(style_id,style_no) VALUES(1,'ST-01'),(2,'ST-02'),(3,'ST-03')");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "JJX_STYLE_DETAIL_MYSQL", matches = "1")
    void manualGroupIsSharedBothWaysAndDoesNotNeedPatternOrColourData() throws Exception {
        JdbcTemplate jdbc = connect();
        styleTable(jdbc);
        var groups = new FilmStyleCoPlateQuery(jdbc);
        var service = new FilmStyleCoPlateService(jdbc, groups);

        Map<String, Object> joined = service.set(2, new FilmCommands.CoPlate(1L));
        assertEquals(1L, ((Number) joined.get("coPlateGroupId")).longValue());
        assertEquals(Set.of(1L, 2L), groups.expand(List.of(2L)));
        assertEquals(Set.of(1L, 2L), groups.expand(List.of(1L)));
        assertEquals(Set.of(3L), groups.expand(List.of(3L)));

        service.set(3, new FilmCommands.CoPlate(2L));
        assertEquals(Set.of(1L, 2L, 3L), groups.expand(List.of(3L)));

        service.set(2, new FilmCommands.CoPlate(null));
        assertEquals(Set.of(1L, 3L), groups.expand(List.of(1L)));
        assertEquals(Set.of(2L), groups.expand(List.of(2L)));
        assertNull(groups.groups(List.of(2L)).get(2L).groupId());

        service.set(1, new FilmCommands.CoPlate(null));
        assertEquals(Set.of(3L), groups.expand(List.of(3L)));
        assertNull(groups.groups(List.of(3L)).get(3L).groupId());

        assertThrows(BusinessException.class, () -> service.set(1, new FilmCommands.CoPlate(1L)));
        assertThrows(BusinessException.class, () -> service.set(1, new FilmCommands.CoPlate(999L)));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "JJX_STYLE_DETAIL_MYSQL", matches = "1")
    void resourceViewsUseTheManualGroupWithoutChangingResourceCoverage() throws Exception {
        JdbcTemplate jdbc = connect();
        styleTable(jdbc);
        jdbc.execute("CREATE TEMPORARY TABLE film_copy(copy_id BIGINT PRIMARY KEY,copy_no VARCHAR(80),status VARCHAR(20),"
                + "location VARCHAR(100),location_id BIGINT,slot_no INT) ENGINE=InnoDB");
        jdbc.execute("CREATE TEMPORARY TABLE film_copy_style(copy_id BIGINT,style_id BIGINT,"
                + "PRIMARY KEY(copy_id,style_id),KEY(style_id)) ENGINE=InnoDB");
        jdbc.execute("CREATE TEMPORARY TABLE engineering_screen_plate(plate_id BIGINT PRIMARY KEY,plate_no VARCHAR(80),"
                + "status VARCHAR(20),position VARCHAR(100),sources_json JSON) ENGINE=InnoDB");
        jdbc.update("INSERT INTO film_copy VALUES(10,'FC-1','AVAILABLE',NULL,NULL,NULL)");
        jdbc.update("INSERT INTO film_copy_style VALUES(10,1)");
        jdbc.update("INSERT INTO engineering_screen_plate VALUES(20,'PL-1','RELEASED',NULL,?)",
                "[{\"model\":\"FILM\",\"styles\":[{\"styleId\":1}]}]");

        var groups = new FilmStyleCoPlateQuery(jdbc);
        var ledger = new FilmLedgerQuery(jdbc);
        ReflectionTestUtils.setField(ledger, "coPlateQuery", groups);
        var resources = new FilmStyleResourceQuery(jdbc, ledger);
        ReflectionTestUtils.setField(resources, "coPlateQuery", groups);

        assertEquals(0, ledger.availableCopyCounts(List.of(2L)).get(2L));
        assertEquals(0, resources.page(2, FilmStyleResourceQuery.Kind.COPY, 1, 10).total());

        new FilmStyleCoPlateService(jdbc, groups).set(2, new FilmCommands.CoPlate(1L));
        assertEquals(1, ledger.availableCopyCounts(List.of(2L)).get(2L));
        assertEquals(1, ledger.availablePlateCounts(List.of(2L)).get(2L));
        var copies = resources.page(2, FilmStyleResourceQuery.Kind.COPY, 1, 10);
        assertEquals(1, copies.total());
        assertEquals("FC-1", copies.records().getFirst().get("no"));
        var plates = resources.page(2, FilmStyleResourceQuery.Kind.PLATE, 1, 10);
        assertEquals(1, plates.total());
        assertEquals("PL-1", plates.records().getFirst().get("no"));

        // 共版只增加引用视图，不改 film_copy_style 与网版来源原始记录。
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM film_copy_style WHERE style_id=1", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM engineering_screen_plate", Integer.class));
    }
}
