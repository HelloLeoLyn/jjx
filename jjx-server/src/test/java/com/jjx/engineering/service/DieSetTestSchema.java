package com.jjx.engineering.service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.jdbc.core.ConnectionCallback;
import java.util.*;
/** 仅隔离schema或调用方刚建的连接级临时表，绝不迁移正式业务表。 */
final class DieSetTestSchema {
    static void isolated(JdbcTemplate jdbc) {
        String schema=jdbc.queryForObject("SELECT DATABASE()",String.class);
        if(schema==null||!schema.startsWith("jjx_die")||schema.equals("jjx_erp_db"))throw new IllegalStateException("not isolated test schema");
        jdbc.execute((ConnectionCallback<Void>) connection->{ScriptUtils.executeSqlScript(connection,new FileSystemResource("../jjx-docs/sql/migrations/544_die_set_management.sql"));return null;});
    }
    static void temporary(JdbcTemplate jdbc) {
        for(String table:List.of("engineering_die","engineering_die_usage")) {
            var names=new HashSet<String>();for(var row:jdbc.queryForList("SHOW COLUMNS FROM "+table))names.add(row.get("Field").toString());
            if(!names.contains("management_mode"))jdbc.execute("ALTER TABLE "+table+" ADD COLUMN management_mode VARCHAR(12) NULL");
            if(!names.contains("set_label"))jdbc.execute("ALTER TABLE "+table+" ADD COLUMN set_label VARCHAR(50) NULL");
            if(table.equals("engineering_die")&&!names.contains("members_json"))jdbc.execute("ALTER TABLE "+table+" ADD COLUMN members_json JSON NULL");
        }
        jdbc.execute("CREATE TEMPORARY TABLE engineering_die_return(return_id BIGINT AUTO_INCREMENT PRIMARY KEY,usage_id BIGINT,quantity INT NOT NULL,request_id VARCHAR(64),remark VARCHAR(500),operator VARCHAR(64),return_time DATETIME DEFAULT CURRENT_TIMESTAMP,UNIQUE KEY uk_request(usage_id,request_id))");
    }
}
