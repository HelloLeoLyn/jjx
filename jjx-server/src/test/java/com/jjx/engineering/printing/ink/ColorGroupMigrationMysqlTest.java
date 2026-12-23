package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;
import static org.junit.jupiter.api.Assertions.*;

class ColorGroupMigrationMysqlTest {
    private static final Path ROOT=Path.of("..");
    private static final Path MIGRATION=ROOT.resolve("jjx-docs/sql/migrations/applied/549_ink_color_family_groups.sql");

    @Test void mappingCoversExactlyTheExistingCatalogAndHonoursExplicitNamedColours() throws Exception {
        var expected=new HashSet<String>();
        var json=new ObjectMapper();
        for(String file:List.of("ral-classic.json","pantone-c.json","pantone-u.json"))
            for(var row:json.readTree(ROOT.resolve("jjx-web/src/data/color-reference/"+file).toFile()))
                assertTrue(expected.add(row.path("code").asText()));
        var actual=new HashSet<String>();
        var mapping=new java.util.HashMap<String,String>();
        var matcher=Pattern.compile("\\('([^']+)','([^']+)','([^']+)'\\)").matcher(Files.readString(MIGRATION));
        while(matcher.find()) {assertTrue(actual.add(matcher.group(1)));mapping.put(matcher.group(1),matcher.group(2));}
        assertEquals(2897,actual.size());assertEquals(expected,actual);
        assertEquals("黄",mapping.get("RAL 1000"));
        assertEquals("绿",mapping.get("PANTONE GREEN C"));
        assertEquals("绿",mapping.get("PANTONE BRIGHT GREEN U"));
        assertEquals("紫",mapping.get("PANTONE PURPLE C"));
        assertEquals("荧光",mapping.get("PANTONE 801 C"));
        assertEquals("金属",mapping.get("PANTONE 871 U"));
    }

    /** 只创建连接级临时字典，验证批量迁移的保护边界和幂等，不触及业务表。 */
    @Test @EnabledIfEnvironmentVariable(named="JJX_COLOR_ARCHIVE_MYSQL",matches="1")
    void fillsOnlyEmptyActiveReferenceGroupsAndPreservesManualEditsOnRerun() throws Exception {
        try(var connection=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true","root","123456")) {
            var db=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
            db.execute("CREATE TEMPORARY TABLE sys_dict_item(item_id BIGINT PRIMARY KEY,dict_code VARCHAR(50),item_value VARCHAR(100),remark VARCHAR(500),ext_data JSON,is_active INT,deleted INT,tenant_id BIGINT) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
            int id=0;
            for(String code:List.of("RAL 1000","RAL 1001","RAL 1002","RAL 1003","RAL 1004","RAL 1005","RAL 1006","PANTONE GREEN C","PANTONE PURPLE U","PANTONE 801 C","PANTONE 871 U","CUSTOM")) {
                id++;
                String book=code.startsWith("RAL")?"RAL Classic":code.endsWith(" U")?"PANTONE U":"PANTONE C";
                if(id==6)book="OTHER";
                String ext="{\"book\":\""+book+"\",\"source\":\""+(id==3?"MANUAL":"REFERENCE")+"\",\"hex\":\"#AABBCC\"}";
                db.update("INSERT INTO sys_dict_item VALUES(?,'engineering_color',?,?,?,?,?,?)",id,code,id==2?"客户手填":id==8?"  ":null,ext,id==4?0:1,id==7?1:0,id==5?2:1);
            }
            // 同色号属于其他字典时也不应被修改。
            db.update("INSERT INTO sys_dict_item VALUES(99,'other','RAL 1000',NULL,?,1,0,1)","{\"book\":\"RAL Classic\",\"source\":\"REFERENCE\"}");
            var before=db.queryForList("SELECT item_id,dict_code,item_value,ext_data,is_active,deleted,tenant_id FROM sys_dict_item ORDER BY item_id");
            ScriptUtils.executeSqlScript(connection,new FileSystemResource(MIGRATION));
            assertEquals("黄",db.queryForObject("SELECT remark FROM sys_dict_item WHERE item_id=1",String.class));
            assertEquals("客户手填",db.queryForObject("SELECT remark FROM sys_dict_item WHERE item_id=2",String.class));
            for(int protectedId:List.of(3,4,5,6,7,12,99))
                assertNull(db.queryForObject("SELECT remark FROM sys_dict_item WHERE item_id=?",String.class,protectedId));
            assertEquals("绿",db.queryForObject("SELECT remark FROM sys_dict_item WHERE item_id=8",String.class));
            assertEquals(before,db.queryForList("SELECT item_id,dict_code,item_value,ext_data,is_active,deleted,tenant_id FROM sys_dict_item ORDER BY item_id"));
            db.update("UPDATE sys_dict_item SET remark='人工调整' WHERE item_id=1");
            var first=db.queryForList("SELECT item_id,remark FROM sys_dict_item ORDER BY item_id");
            ScriptUtils.executeSqlScript(connection,new FileSystemResource(MIGRATION));
            assertEquals(first,db.queryForList("SELECT item_id,remark FROM sys_dict_item ORDER BY item_id"));
        }
    }
}
