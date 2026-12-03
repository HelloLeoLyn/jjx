package com.jjx.engineering.printing;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.jjx.engineering.printing.film.FilmEngineeringQuery;
import com.jjx.product.mapper.EngineeringRoutingItemMapper;
import com.jjx.sales.mapper.SalesSampleProcessMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** 复制真实表结构，故意不建八张旧表，实际执行 MyBatis 查询与附件保护读模型。 */
@EnabledIfEnvironmentVariable(named="JJX_FILM_ENGINEERING_MYSQL",matches="1")
class LegacyPrintingRetirementMysqlTest {
    static String schema;
    static JdbcTemplate admin,db;
    static SqlSessionTemplate session;
    @BeforeAll static void setup() throws Exception {
        schema="jjx_print_retired_test_"+UUID.randomUUID().toString().replace("-","");
        String password=System.getenv().getOrDefault("DB_PASS","123456");
        admin=new JdbcTemplate(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true","root",password));
        admin.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        for(String table:List.of("engineering_routing_item","engineering_standard_process","sales_sample_process","engineering_screen_plate","engineering_screen_frame","film","film_copy","style","print_use_segment","engineering_screen_plate_pattern","sys_attachment_ref","engineering_resource_product_rel"))
            admin.execute("CREATE TABLE "+schema+"."+table+" LIKE jjx_erp_db."+table);
        var source=new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?useSSL=false&allowPublicKeyRetrieval=true","root",password);
        db=new JdbcTemplate(source);
        var config=new MybatisConfiguration();config.setMapUnderscoreToCamelCase(true);
        config.addMapper(EngineeringRoutingItemMapper.class);config.addMapper(SalesSampleProcessMapper.class);
        var factory=new MybatisSqlSessionFactoryBean();factory.setDataSource(source);factory.setConfiguration(config);
        factory.setGlobalConfig(new GlobalConfig().setBanner(false));session=new SqlSessionTemplate(factory.getObject());
    }
    @AfterAll static void cleanup() {
        if(admin!=null && schema!=null && schema.matches("jjx_print_retired_test_[0-9a-f]{32}"))admin.execute("DROP DATABASE "+schema);
    }
    @Test void actualRoutingAndSampleQueriesWorkWithoutOldTables() {
        db.update("INSERT INTO engineering_routing_item(detail_id,routing_id,process_name,major_category,film_id,film_style_json) VALUES(901,801,'新印刷','PRINT',10,?)","{\"model\":\"FILM\",\"filmId\":10}");
        var routing=session.getMapper(EngineeringRoutingItemMapper.class).selectVOsByRoutingId(801L);
        assertEquals(1,routing.size());assertEquals(10L,routing.getFirst().getFilmId());assertNull(routing.getFirst().getArtworkVersionId());
        db.update("INSERT INTO sales_sample_process(process_id,order_id,round_no,process_name,major_category,film_id,film_style_json) VALUES(701,601,1,'新印刷','PRINT',10,?)","{\"model\":\"FILM\",\"filmId\":10}");
        var mapper=session.getMapper(SalesSampleProcessMapper.class);
        var samples=mapper.selectByOrderAndRound(601L,1);
        assertEquals(1,samples.size());assertEquals(10L,samples.getFirst().getFilmId());assertNull(samples.getFirst().getArtworkVersionId());
        assertEquals(1,mapper.selectByOrderId(601L).size());
        assertThrows(com.jjx.common.exception.BusinessException.class,()->mapper.planningVersion(1L,601L));
        assertThrows(com.jjx.common.exception.BusinessException.class,()->mapper.lockArtworkVersion(1L));
    }
    @Test void newHardReferencesRemainProtectedWithoutLegacyTables() {
        var query=new FilmEngineeringQuery(db);
        assertFalse(query.protectsAttachment(348L));
        db.update("INSERT INTO film(film_id,film_no,name,design_file_id) VALUES(10,'RET-FL','设计',348)");
        assertTrue(query.protectsAttachment(348L));
        db.update("INSERT INTO film_copy(copy_id,copy_no,film_id,design_file_id) VALUES(30,'RET-FC',10,349)");
        assertTrue(query.protectsAttachment(349L));
        db.update("INSERT INTO style(style_id,style_no,name,image_file_id) VALUES(20,'RET-ST','正面',350)");
        assertTrue(query.protectsAttachment(350L));assertFalse(query.protectsAttachment(351L));
        assertTrue(query.plateLabels(Arrays.asList(null,999L)).isEmpty());
    }

    private record MysqlResult(int code,String output) {}
    private MysqlResult runDraft(boolean consent) throws Exception {
        var draft=java.nio.file.Path.of("jjx-docs/sql/migrations/drafts/430_retire_legacy_printing.sql");
        var process=new ProcessBuilder("mysql","-h127.0.0.1","-uroot",schema).redirectErrorStream(true);
        process.environment().put("MYSQL_PWD",System.getenv().getOrDefault("DB_PASS","123456"));
        var child=process.start();
        try(var input=child.getOutputStream()) {
            if(consent)input.write("SET @jjx_allow_legacy_printing_retirement=1;\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            input.write(java.nio.file.Files.readAllBytes(draft));
        }
        String output=new String(child.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        return new MysqlResult(child.waitFor(),output);
    }
    @Test void draftStopsOnMissingConsentOrDataThenRetiresOnlyEmptyLegacyTablesAndCanRepeat() throws Exception {
        var old=List.of("print_artwork","print_artwork_version","print_style","print_film","print_film_pattern","print_film_copy","print_film_copy_pattern","print_film_request");
        for(String table:old)db.execute("CREATE TABLE "+table+" LIKE jjx_erp_db."+table);
        var keys=admin.queryForList("""
            SELECT TABLE_NAME AS tableName,CONSTRAINT_NAME AS constraintName,
              GROUP_CONCAT(CONCAT('`',COLUMN_NAME,'`') ORDER BY ORDINAL_POSITION) AS cols,
              REFERENCED_TABLE_NAME AS refTable,
              GROUP_CONCAT(CONCAT('`',REFERENCED_COLUMN_NAME,'`') ORDER BY ORDINAL_POSITION) AS refCols
            FROM information_schema.KEY_COLUMN_USAGE WHERE CONSTRAINT_SCHEMA='jjx_erp_db'
              AND REFERENCED_TABLE_NAME IN ('print_artwork','print_artwork_version','print_style','print_film','print_film_pattern','print_film_copy','print_film_copy_pattern','print_film_request')
            GROUP BY TABLE_NAME,CONSTRAINT_NAME,REFERENCED_TABLE_NAME
            """);
        assertEquals(14,keys.size());
        for(var key:keys)db.execute("ALTER TABLE `"+key.get("tableName")+"` ADD CONSTRAINT `"+key.get("constraintName")+"` FOREIGN KEY ("+key.get("cols")+") REFERENCES `"+key.get("refTable")+"` ("+key.get("refCols")+")");
        var stopped=runDraft(false);assertNotEquals(0,stopped.code());assertTrue(stopped.output().contains("session opt-in"),stopped.output());
        db.update("INSERT INTO print_film(film_no,name) VALUES('STOP-ON-DATA','历史数据不可删除')");
        stopped=runDraft(true);assertNotEquals(0,stopped.code());assertTrue(stopped.output().contains("contain data"),stopped.output());
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM print_film",Integer.class));
        assertEquals(14,db.queryForObject("SELECT COUNT(DISTINCT TABLE_NAME,CONSTRAINT_NAME) FROM information_schema.KEY_COLUMN_USAGE WHERE CONSTRAINT_SCHEMA=? AND REFERENCED_TABLE_NAME LIKE 'print_%'",Integer.class,schema));
        db.update("DELETE FROM print_film WHERE film_no='STOP-ON-DATA'"); // 仅隔离测试夹具
        db.update("INSERT INTO engineering_resource_product_rel(resource_type,resource_id,product_id,is_active) VALUES('ARTWORK',999,1,1)");
        stopped=runDraft(true);assertNotEquals(0,stopped.code());assertTrue(stopped.output().contains("identities remain"),stopped.output());
        db.update("DELETE FROM engineering_resource_product_rel WHERE resource_type='ARTWORK'");
        db.execute("CREATE TABLE retirement_unknown_ref(id BIGINT,CONSTRAINT unreviewed_printing_fk FOREIGN KEY(id) REFERENCES print_film(film_id))");
        stopped=runDraft(true);assertNotEquals(0,stopped.code());assertTrue(stopped.output().contains("Unknown legacy"),stopped.output());
        db.execute("DROP TABLE retirement_unknown_ref");
        var before=new LinkedHashMap<String,Integer>();
        for(String table:List.of("film","style","film_copy","sales_sample_process","engineering_routing_item"))before.put(table,db.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class));
        var result=runDraft(true);assertEquals(0,result.code(),result.output());
        for(String table:old)assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA=? AND TABLE_NAME=?",Integer.class,schema,table));
        for(var row:before.entrySet())assertEquals(row.getValue(),db.queryForObject("SELECT COUNT(*) FROM "+row.getKey(),Integer.class));
        result=runDraft(true);assertEquals(0,result.code(),result.output());
        assertNotNull(session.getMapper(EngineeringRoutingItemMapper.class).selectVOsByRoutingId(801L));
        assertNotNull(session.getMapper(SalesSampleProcessMapper.class).selectByOrderAndRound(601L,1));
    }
}
