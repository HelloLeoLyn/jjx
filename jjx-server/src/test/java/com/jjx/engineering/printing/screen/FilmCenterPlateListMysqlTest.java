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
    ScreenPlateQuery repo;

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
        db.execute("CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY,style_no VARCHAR(80),name VARCHAR(80),product_id BIGINT,co_plate_group_id BIGINT,KEY(product_id),KEY(co_plate_group_id)) ENGINE=InnoDB");
        db.execute("CREATE TEMPORARY TABLE product(product_id BIGINT PRIMARY KEY,product_code VARCHAR(80),product_name VARCHAR(80)) ENGINE=InnoDB");
        repo = new ScreenPlateQuery(db,new com.jjx.engineering.printing.film.FilmStyleCoPlateQuery(db));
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
    @Test
    void productFilterCoversNestedAndTopLevelIdsBeforePagingWithoutDuplicates() {
        for (int i = 0; i < 251; i++) {
            String source = i < 230
                ? "[{\"model\":\"FILM\",\"copyId\":77,\"styles\":[{\"styleId\":11,\"productId\":1},{\"styleId\":12,\"productId\":1}]}]"
                : i < 250 ? "[{\"model\":\"FILM\",\"copyId\":88,\"productId\":2,\"styles\":[]}]"
                : "[{\"model\":\"FILM\",\"copyId\":89,\"productId\":11,\"styles\":[]}]";
            db.update("INSERT INTO engineering_screen_plate(plate_id,plate_no,frame_id,status,sources_json,v2_registered,revision) VALUES(?,?,?,?,?,1,0)",
                1000+i,"PL-NEW-"+i,7,"RELEASED",source);
        }
        var first = repo.listPlates(null, "RELEASED", 1L, 1, 200);
        var second = repo.listPlates(null, "RELEASED", 1L, 2, 200);
        assertEquals(230, first.get("total"));
        assertEquals(200, ((List<?>) first.get("records")).size());
        assertEquals(30, ((List<?>) second.get("records")).size());
        assertEquals(20, repo.listPlates(null, null, 2L, 1, 20).get("total"));
        assertEquals(1, repo.listPlates(null, null, 11L, 1, 20).get("total"));
        assertEquals(0, repo.listPlates("FC-NOT-FOUND", null, 1L, 1, 20).get("total"));
        db.update("INSERT INTO engineering_screen_plate(plate_id,plate_no,frame_id,status,sources_json,v2_registered,revision) VALUES(2000,'PL-TEXT',7,'RELEASED',?,1,0)",
            "[{\"model\":\"FILM\",\"copyId\":77,\"productId\":\"1\",\"styles\":[]}]");
        assertEquals(231, repo.listPlates(null, null, 1L, 1, 20).get("total"));
    }

    @Test void filtersSharedProductsBeforePagingAndKeepsOriginalSources() {
        db.update("INSERT INTO style VALUES(11,'ST11','原色版',1,9),(12,'ST12','共版',2,9),(13,'ST13','无关联',3,NULL)");
        db.update("INSERT INTO product VALUES(1,'P1','产品一'),(2,'P2','产品二'),(3,'P3','产品三')");
        var page = repo.listPlates(null,null,2L,1,1);
        assertEquals(3,page.get("total"));
        var row = ((List<Map<String,Object>>)page.get("records")).getFirst();
        assertEquals(1,((List<?>)row.get("sharedStyles")).size());
        String original = row.get("sourcesJson").toString();
        assertFalse(original.contains("P2"));
        assertEquals(0,repo.listPlates(null,null,3L,1,20).get("total"));
        db.update("UPDATE style SET co_plate_group_id=NULL WHERE style_id=12");
        // 动态解除共版立即收窄筛选，原始来源仍保留。
        assertEquals(1,repo.listPlates(null,null,2L,1,20).get("total"));
        assertEquals(original,db.queryForObject("SELECT sources_json FROM engineering_screen_plate WHERE plate_id=?",String.class,row.get("plateId")));
    }

    @AfterEach void closeConnection() throws Exception {
        if (db != null) ((SingleConnectionDataSource) db.getDataSource()).destroy();
    }

}
