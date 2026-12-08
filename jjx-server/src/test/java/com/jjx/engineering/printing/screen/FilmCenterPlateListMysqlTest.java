package com.jjx.engineering.printing.screen;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.DriverManager;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** film-center 网版列表只读模型（任务码 dev-20261208-149）：MySQL 临时表遮蔽正式表，不写业务数据。 */
@EnabledIfEnvironmentVariable(named = "JJX_FILM_LIFECYCLE_MYSQL_TEST", matches = "1")
class FilmCenterPlateListMysqlTest {
    JdbcTemplate db;
    ScreenRepository repo;

    @BeforeEach
    void setup() throws Exception {
        var ds = new SingleConnectionDataSource(
                DriverManager.getConnection(
                        "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                        System.getenv().getOrDefault("DB_USER", "root"),
                        System.getenv().getOrDefault("DB_PASS", "123456")),
                true);
        db = new JdbcTemplate(ds);
        db.execute("CREATE TEMPORARY TABLE engineering_screen_frame(frame_id BIGINT PRIMARY KEY,"
                + "frame_no VARCHAR(50),status VARCHAR(20),del_flag CHAR(1),v2_registered TINYINT) ENGINE=InnoDB");
        db.execute("CREATE TEMPORARY TABLE engineering_screen_plate(plate_id BIGINT PRIMARY KEY,"
                + "plate_no VARCHAR(80),frame_id BIGINT,stretch_id BIGINT,position VARCHAR(100),"
                + "status VARCHAR(20),sources_json JSON,released_by VARCHAR(64),released_time DATETIME(3),"
                + "washed_time DATETIME(3),end_reason VARCHAR(500),revision INT,create_by VARCHAR(64),"
                + "create_time DATETIME(3),v2_registered TINYINT,version_id BIGINT) ENGINE=InnoDB");
        db.update("INSERT INTO engineering_screen_frame(frame_id,frame_no,status,del_flag,v2_registered)"
                + " VALUES(7,'F-7','READY','0',1)");
        String film77 = "[{\"model\":\"FILM\",\"copyId\":77,\"copyNo\":\"FC-77\",\"filmVersionNo\":2,"
                + "\"styles\":[{\"styleId\":11,\"styleNo\":\"ST11\"}]}]";
        String film88 = "[{\"model\":\"FILM\",\"copyId\":88,\"copyNo\":\"FC-88\",\"filmVersionNo\":2,"
                + "\"styles\":[{\"styleId\":12,\"styleNo\":\"ST12\"}]}]";
        String legacy = "[{\"model\":\"LEGACY\",\"copyId\":89}]";
        db.update("INSERT INTO engineering_screen_plate(plate_id,plate_no,frame_id,stretch_id,position,status,"
                + "sources_json,released_by,released_time,washed_time,revision,v2_registered,version_id) VALUES"
                + "(1,'PL-1',7,3,'居中','RELEASED',?,'张三','2026-12-08 10:00:00',NULL,0,1,NULL),"
                + "(2,'PL-2',7,3,'居中','WASHED',?,'张三','2026-12-08 10:00:00','2026-12-08 11:00:00',1,1,NULL),"
                + "(3,'PL-3',7,3,'居中','RELEASED',?,'李四','2026-12-08 12:00:00',NULL,0,1,NULL),"
                + "(4,'PL-4',7,3,'居中','RELEASED',?,'李四','2026-12-08 12:00:00',NULL,0,1,99),"
                + "(5,'PL-5',7,3,'居中','RELEASED',?,NULL,NULL,NULL,0,1,NULL)",
                film77, film77, film88, film88, legacy);
        repo = new ScreenRepository(db);
    }

    @Test
    void listPlatesOnlyReturnsFilmSourcedV2Plates() {
        Map<String, Object> page = repo.listPlates(null, null, 1, 20);
        assertEquals(3, page.get("total"));
        assertEquals(3, ((List<?>) page.get("records")).size());
        var plates = ((List<Map<String, Object>>) page.get("records"));
        assertEquals(List.of(3L, 2L, 1L), plates.stream().map(row -> ((Number) row.get("plateId")).longValue()).toList());
        assertEquals("F-7", plates.getFirst().get("frameNo"));
        assertNotNull(plates.getFirst().get("sourcesJson"));
    }

    @Test
    void listPlatesFiltersByStatusKeywordAndPages() {
        assertEquals(1, repo.listPlates("FC-77", "RELEASED", 1, 20).get("total"));
        var washed = repo.listPlates(null, "WASHED", 1, 20);
        assertEquals(1, washed.get("total"));
        var washedRow = ((List<Map<String, Object>>) washed.get("records")).getFirst();
        assertEquals("PL-2", washedRow.get("plateNo"));
        assertNotNull(washedRow.get("washedTime"));

        var first = repo.listPlates(null, "RELEASED", 1, 1);
        var second = repo.listPlates(null, "RELEASED", 2, 1);
        assertEquals(2, first.get("total"));
        assertEquals(1, ((List<?>) first.get("records")).size());
        assertEquals(1, ((List<?>) second.get("records")).size());
        assertNotEquals(
                ((List<Map<String, Object>>) first.get("records")).getFirst().get("plateId"),
                ((List<Map<String, Object>>) second.get("records")).getFirst().get("plateId"));
        assertEquals(0, repo.listPlates("没有这张", null, 1, 20).get("total"));
    }
}
