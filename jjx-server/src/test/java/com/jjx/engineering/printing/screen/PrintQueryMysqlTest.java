package com.jjx.engineering.printing.screen;

import com.fasterxml.jackson.databind.ObjectMapper;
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
        screens=new ScreenRepository(db);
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

    private static void measure(Runnable operation,List<Double> times) {
        long start=System.nanoTime();operation.run();times.add((System.nanoTime()-start)/1e6);
    }

    /** 仅用于与完整生产查询比较的候选方案；生产是否采用以实测为准。 */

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
