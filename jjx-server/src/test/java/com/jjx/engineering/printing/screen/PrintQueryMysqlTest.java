package com.jjx.engineering.printing.screen;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.engineering.printing.artwork.ArtworkRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** 随机隔离库复用真实索引结构；只读开发库结构，所有数据和计时均在夹具库。 */
@EnabledIfEnvironmentVariable(named="JJX_PRINT_STYLE_MYSQL",matches="1")
class PrintQueryMysqlTest {
    static final List<String> TABLES=List.of("print_artwork","print_artwork_version","print_film_copy","print_film_request",
            "engineering_resource_product_rel","product","engineering_screen_frame","print_frame_stretch","engineering_screen_plate");
    static JdbcTemplate admin;
    static String schema;
    CountingJdbc db;
    ScreenRepository screens;
    ArtworkRepository artworks;
    @BeforeAll static void create() {
        admin=new JdbcTemplate(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true","root",System.getenv("DB_PASS")));
        schema="jjx_print006_test_"+UUID.randomUUID().toString().replace("-","");
        admin.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        for(String table:TABLES) admin.execute("CREATE TABLE "+schema+"."+table+" LIKE jjx_erp_db."+table);
    }
    @AfterAll static void cleanup() {
        if(admin!=null && schema!=null && schema.matches("jjx_print006_test_[0-9a-f]{32}")) admin.execute("DROP DATABASE "+schema);
    }
    @BeforeEach void setup() {
        db=new CountingJdbc(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?useSSL=false&allowPublicKeyRetrieval=true","root",System.getenv("DB_PASS")));
        for(String table:TABLES) db.update("DELETE FROM "+table);
        screens=new ScreenRepository(db);artworks=new ArtworkRepository(db,new ObjectMapper());
        db.update("INSERT INTO print_artwork(artwork_id,artwork_no,name,family,default_version_id) VALUES(1,'ART-1','测试','面板',11)");
        db.update("INSERT INTO print_artwork_version(version_id,artwork_id,version_no,status) VALUES(11,1,'V1','RELEASED'),(12,1,'V2','REVIEW')");
        db.update("INSERT INTO print_film_request(request_id,request_no,version_id,requested_quantity,material,thickness_mm,size,due_date,create_by) VALUES(1,'REQ-1',11,3,'PET',0.1,'A4',CURRENT_DATE,'test')");
        db.update("INSERT INTO print_film_copy(film_id,film_no,version_id,status,film_request_id,thickness_mm) VALUES(21,'FL-21',11,'AVAILABLE',1,0.1),(22,'FL-22',11,'ARCHIVED',1,0.1)");
        db.update("INSERT INTO engineering_screen_frame(frame_id,frame_no,status,v2_registered) VALUES(1,'FRAME-1','READY',1)");
        db.update("INSERT INTO print_frame_stretch(stretch_id,frame_id,mesh,tension_n_cm,qualified,stretch_time) VALUES(1,1,200,20,1,NOW())");
        db.update("INSERT INTO engineering_screen_plate(plate_id,plate_no,frame_id,version_id,film_copy_id,stretch_id,position,status,v2_registered,sources_json,released_by,released_time) VALUES(1,'PLATE-1',1,11,21,1,'面板','RELEASED',1,?,'test',NOW())",
                "[{\"versionId\":11,\"filmId\":21,\"styles\":[{\"styleNo\":\"A\",\"name\":\"正面\",\"inkColor\":\"RED\"}]}]");
    }

    @Test void framePageContainsCurrentSummariesWithTwoQueriesAndNoHistories() {
        db.reset();var page=screens.listFrames(null,null,1,20);
        assertEquals(2,db.queries);
        var row=((List<Map<String,Object>>)page.get("records")).getFirst();
        var plate=(Map<String,Object>)row.get("currentPlate");var stretch=(Map<String,Object>)row.get("currentStretch");
        assertEquals("RELEASED",plate.get("status"));assertEquals(1L,((Number)plate.get("frameId")).longValue());
        assertTrue(plate.get("sourcesJson").toString().contains("正面"));assertFalse(plate.containsKey("history"));
        assertEquals(0,new java.math.BigDecimal("20").compareTo((java.math.BigDecimal)stretch.get("tensionNcm")));
        db.update("UPDATE engineering_screen_plate SET status='WASHED',washed_time=NOW() WHERE plate_id=1");
        var empty=((List<Map<String,Object>>)screens.listFrames(null,null,1,20).get("records")).getFirst();
        assertNull(empty.get("currentPlate"));assertNotNull(empty.get("currentStretch"));
    }

    @Test void batchCounterReadsOnceAndKeepsPerProcessRequirementsAndRequestFreshness() {
        var service=new ScreenService(screens,new ObjectMapper());
        db.reset();var counter=service.usablePlateCounter(List.of(11L,11L,12L));
        assertEquals(1,db.queries);
        String required="{\"meshMin\":100,\"styles\":[{\"versionId\":11,\"styleNo\":\"A\"}]}";
        for(int i=0;i<20;i++) assertEquals(1,counter.apply(11L,required));
        assertEquals(0,counter.apply(11L,required.replace("100","201")));assertEquals(0,counter.apply(12L,required));
        assertEquals(0,counter.apply(11L,"{}"));
        assertEquals(1,db.queries);
        db.update("UPDATE engineering_screen_plate SET status='WASHED',washed_time=NOW() WHERE plate_id=1");
        assertEquals(0,service.usablePlateCounter(List.of(11L)).apply(11L,required));
        System.out.println("PERF006 kit: 20 per-process candidate reads -> 1 batch read; frozen requirements remain independent");
    }

    @Test void artworkPageStatsKeepCountsPendingPartialReceiptsAndLatestStatus() {
        db.reset();var page=artworks.listArtworks(null,null,null,1,20);
        var row=((List<Map<String,Object>>)page.get("records")).getFirst();
        assertEquals(2,((Number)row.get("versionCount")).intValue());assertEquals(1,((Number)row.get("releasedVersionCount")).intValue());
        assertEquals("REVIEW",row.get("latestStatus"));assertEquals("V1",row.get("defaultVersionNo"));
        assertEquals(2,((Number)row.get("copyCount")).intValue());assertEquals(1,((Number)row.get("pendingFilmCount")).intValue());
        assertEquals(3,db.queries);
        assertEquals(0,((Number)artworks.listArtworks("不存在",null,null,1,20).get("total")).intValue());
    }

    @Test void latestAndCurrentVersionFiltersKeepPartialReceiptsAndOverdueDistinct() {
        db.update("INSERT INTO print_artwork(artwork_id,artwork_no,name,family) VALUES(2,'EMPTY','无版本','面板')");
        var waiting=artworks.listArtworks(null,null,null,"REVIEW",false,false,false,1,1);
        assertEquals(1,((Number)waiting.get("total")).intValue());
        var row=((List<Map<String,Object>>)waiting.get("records")).getFirst();
        assertEquals("V2",row.get("latestVersionNo"));assertEquals("REVIEW",row.get("latestStatus"));assertEquals("V1",row.get("defaultVersionNo"));
        assertEquals(1,((Number)artworks.listArtworks(null,null,null,null,true,false,false,1,20).get("total")).intValue());
        assertEquals(0,((Number)artworks.listArtworks(null,null,null,"RELEASED",false,false,false,1,20).get("total")).intValue());
        assertEquals(1,((Number)artworks.listArtworks(null,null,null,null,false,true,false,1,20).get("total")).intValue());
        assertEquals(0,((Number)artworks.listArtworks(null,null,null,null,false,false,true,1,20).get("total")).intValue());
        db.update("UPDATE print_film_request SET due_date=DATE_SUB(CURRENT_DATE,INTERVAL 1 DAY) WHERE request_id=1");
        var overdue=artworks.listArtworks(null,null,null,null,false,false,true,1,20);
        assertEquals(1,((Number)overdue.get("total")).intValue());
        assertEquals(1,((Number)((List<Map<String,Object>>)overdue.get("records")).getFirst().get("overdueFilmCount")).intValue());
        db.update("INSERT INTO print_film_copy(film_id,film_no,version_id,status,film_request_id,thickness_mm) VALUES(23,'LAST',11,'AVAILABLE',1,0.1)");
        assertEquals(0,((Number)artworks.listArtworks(null,null,null,null,false,true,true,1,20).get("total")).intValue());
    }

    @Test void frameFiltersUseOccupiedPlateStatusAndKeepMaintenanceIndependent() {
        db.update("INSERT INTO engineering_screen_frame(frame_id,frame_no,status,v2_registered) VALUES(2,'FRAME-2','READY',1)");
        assertEquals(1,((Number)screens.listFrames(null,null,"RELEASED",false,1,1).get("total")).intValue());
        assertEquals(0,((Number)screens.listFrames(null,null,"PENDING",false,1,20).get("total")).intValue());
        assertEquals(1,((Number)screens.listFrames(null,null,null,true,1,20).get("total")).intValue());
        db.update("UPDATE engineering_screen_frame SET status='MAINTENANCE' WHERE frame_id=1");
        assertEquals(1,((Number)screens.listFrames(null,"MAINTENANCE","RELEASED",false,1,20).get("total")).intValue());
        db.update("UPDATE engineering_screen_plate SET status='WASHED',washed_time=NOW() WHERE plate_id=1");
        assertEquals(2,((Number)screens.listFrames(null,null,null,true,1,20).get("total")).intValue());
        assertEquals(0,((Number)screens.listFrames(null,null,"RELEASED",false,1,20).get("total")).intValue());
    }

    @Test void compareFullArtworkQueryAndBatchPrototypeOnRepresentativeFixture() {
        var masters=new ArrayList<Object[]>();var versions=new ArrayList<Object[]>();var copies=new ArrayList<Object[]>();var requests=new ArrayList<Object[]>();
        for(long a=2;a<=1001;a++) {
            masters.add(new Object[]{a,"ART-"+a,"测试"+a,"面板",a*10});
            for(int v=0;v<8;v++) {
                long id=a*10+v;versions.add(new Object[]{id,a,"V"+v,v==0?"RELEASED":"DRAFT"});
                long request=id*10;requests.add(new Object[]{request,"REQ-"+id,id,4,"PET",new java.math.BigDecimal("0.1"),"A4"});
                for(int f=0;f<2;f++) copies.add(new Object[]{id*10+f,"FL-"+id+"-"+f,id,"AVAILABLE",request});
            }
        }
        var fixtureTx=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(db.getDataSource()));
        fixtureTx.executeWithoutResult(status->{
            db.batchUpdate("INSERT INTO print_artwork(artwork_id,artwork_no,name,family,default_version_id) VALUES(?,?,?,?,?)",masters);
            db.batchUpdate("INSERT INTO print_artwork_version(version_id,artwork_id,version_no,status) VALUES(?,?,?,?)",versions);
            db.batchUpdate("INSERT INTO print_film_request(request_id,request_no,version_id,requested_quantity,material,thickness_mm,size,due_date,create_by) VALUES(?,?,?,?,?,?,?,CURRENT_DATE,'test')",requests);
            db.batchUpdate("INSERT INTO print_film_copy(film_id,film_no,version_id,status,film_request_id,thickness_mm) VALUES(?,?,?,?,?,0.1)",copies);
        });
        // 批量造数后显式更新隔离库统计，避免未刷新统计改变连接顺序而误导对比。
        for(String table:TABLES) db.execute("ANALYZE TABLE "+table);
        var actual=(List<Map<String,Object>>)artworks.listArtworks(null,null,null,1,20).get("records");
        assertEquals(20,actual.size());
        for(var row:actual) {
            assertEquals(8,((Number)row.get("versionCount")).intValue());
            assertEquals(1,((Number)row.get("releasedVersionCount")).intValue());
            assertEquals("DRAFT",row.get("latestStatus"));
            assertEquals(16,((Number)row.get("copyCount")).intValue());
            assertEquals(16,((Number)row.get("pendingFilmCount")).intValue());
        }
        var candidate=batchArtworkPrototype();
        for(int i=0;i<20;i++) for(String key:actual.get(i).keySet())
            assertEquals(Objects.toString(actual.get(i).get(key),null),Objects.toString(candidate.get(i).get(key),null),key);
        var tx=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(db.getDataSource()));
        tx.setReadOnly(true);
        Runnable page=()->tx.execute(status->artworks.listArtworks(null,null,null,1,20));
        Runnable batch=()->tx.execute(status->batchArtworkPrototype());
        for(int i=0;i<3;i++){page.run();batch.run();}
        var times=new ArrayList<Double>();var batchTimes=new ArrayList<Double>();
        for(int i=0;i<7;i++) {
            // 交替先后顺序，降低热缓存和计时顺序影响；不设易抖动的耗时断言。
            if(i%2==0){measure(page,times);measure(batch,batchTimes);}
            else{measure(batch,batchTimes);measure(page,times);}
        }
        Collections.sort(times);Collections.sort(batchTimes);
        System.out.println("PERF006 full artwork fixture: 1001 artworks,8002 versions,16002 copies,8001 requests; page20; analyzed statistics; read-only transaction; original medianMs="+times.get(3)+", batch prototype medianMs="+batchTimes.get(3));
        db.reset();artworks.listArtworks(null,null,null,1,20);var pageSql=new ArrayList<>(db.statements);
        assertEquals(3,db.queries);
        System.out.println("PERF006 artwork fixed queries="+db.queries);
        for(String sql:pageSql) if(sql.contains("ORDER BY a.update_time")) {
            for(var plan:db.queryForList("EXPLAIN ANALYZE "+sql,20,0)) System.out.println("PERF006 retained-artwork-plan "+plan.values().iterator().next());
        }
    }

    private static void measure(Runnable operation,List<Double> times) {
        long start=System.nanoTime();operation.run();times.add((System.nanoTime()-start)/1e6);
    }

    /** 仅用于与完整生产查询比较的候选方案；生产是否采用以实测为准。 */
    private List<Map<String,Object>> batchArtworkPrototype() {
        db.queryForObject("SELECT COUNT(*) FROM print_artwork",Integer.class);
        db.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND ((TABLE_NAME='print_film_request' AND COLUMN_NAME='request_id') OR (TABLE_NAME='print_film_copy' AND COLUMN_NAME='film_request_id'))",Integer.class);
        var rows=db.queryForList("""
            SELECT a.artwork_id AS artworkId,a.artwork_no AS artworkNo,a.name,a.purpose,a.family,a.set_code AS setCode,
                   a.default_version_id AS defaultVersionId,dv.version_no AS defaultVersionNo,a.update_time AS updateTime,
                   lv.version_id AS latestVersionId,lv.version_no AS latestVersionNo,lv.status AS latestStatus
            FROM print_artwork a LEFT JOIN print_artwork_version dv ON dv.version_id=a.default_version_id
            LEFT JOIN print_artwork_version lv ON lv.version_id=(SELECT MAX(v.version_id) FROM print_artwork_version v WHERE v.artwork_id=a.artwork_id)
            ORDER BY a.update_time IS NULL,a.update_time DESC,a.artwork_id DESC LIMIT 20
            """);
        var index=new LinkedHashMap<Long,Map<String,Object>>();
        for(var row:rows){index.put(((Number)row.get("artworkId")).longValue(),row);row.put("productsText",null);}
        var ids=index.keySet().toArray();String marks=String.join(",",Collections.nCopies(ids.length,"?"));
        for(String sql:List.of("""
            SELECT counts.artworkId,counts.versionCount,counts.releasedVersionCount,last.status AS latestStatus
            FROM (SELECT artwork_id AS artworkId,COUNT(*) AS versionCount,SUM(status='RELEASED') AS releasedVersionCount,
                         MAX(version_id) AS lastId FROM print_artwork_version WHERE artwork_id IN (%s) GROUP BY artwork_id) counts
            JOIN print_artwork_version last ON last.version_id=counts.lastId
            ""","""
            SELECT v.artwork_id AS artworkId,COUNT(*) AS copyCount FROM print_artwork_version v
            JOIN print_film_copy f ON f.version_id=v.version_id
            WHERE v.artwork_id IN (%s) AND f.status IN ('AVAILABLE','ARCHIVED','DESTROYED') GROUP BY v.artwork_id
            ""","""
            SELECT pending.artworkId,SUM(pending.remaining) AS pendingFilmCount,
                SUM(CASE WHEN pending.due_date<CURRENT_DATE THEN GREATEST(0,pending.remaining) ELSE 0 END) AS overdueFilmCount FROM (
                SELECT v.artwork_id AS artworkId,r.request_id,r.due_date,r.requested_quantity-COUNT(c.film_id) AS remaining
                FROM print_artwork_version v JOIN print_film_request r ON r.version_id=v.version_id
                LEFT JOIN print_film_copy c ON c.film_request_id=r.request_id
                WHERE v.artwork_id IN (%s) GROUP BY v.artwork_id,r.request_id,r.due_date,r.requested_quantity
            ) pending GROUP BY pending.artworkId
            ""","""
            SELECT rel.resource_id AS artworkId,
                GROUP_CONCAT(CONCAT(p.product_code,' ',p.product_name) ORDER BY p.product_code SEPARATOR ' / ') AS productsText
            FROM engineering_resource_product_rel rel JOIN product p ON p.product_id=rel.product_id
            WHERE rel.resource_type='ARTWORK' AND rel.is_active=1 AND rel.resource_id IN (%s) GROUP BY rel.resource_id
            """)) for(var stats:db.queryForList(sql.formatted(marks),ids)) index.get(((Number)stats.get("artworkId")).longValue()).putAll(stats);
        return rows;
    }

    static class CountingJdbc extends JdbcTemplate {
        int queries;List<String> statements=new ArrayList<>();
        CountingJdbc(DriverManagerDataSource source){super(source);}
        void reset(){queries=0;statements.clear();}
        @Override public List<Map<String,Object>> queryForList(String sql,Object... args){queries++;statements.add(sql);return super.queryForList(sql,args);}
        @Override public List<Map<String,Object>> queryForList(String sql){queries++;statements.add(sql);return super.queryForList(sql);}
        @Override public <T>T queryForObject(String sql,Class<T> type,Object... args){queries++;statements.add(sql);return super.queryForObject(sql,type,args);}
        @Override public <T>T queryForObject(String sql,Class<T> type){queries++;statements.add(sql);return super.queryForObject(sql,type);}
    }
}
