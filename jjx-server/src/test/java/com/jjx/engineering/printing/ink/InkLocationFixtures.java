package com.jjx.engineering.printing.ink;

import org.springframework.jdbc.core.JdbcTemplate;

/** 只创建当前连接临时表，不执行501、不修改正式主数据。 */
final class InkLocationFixtures {
    static void setup(JdbcTemplate db) {
        db.execute("CREATE TEMPORARY TABLE inventory_warehouse(warehouse_id BIGINT PRIMARY KEY,warehouse_code VARCHAR(50),status CHAR(1))");
        db.update("INSERT INTO inventory_warehouse VALUES(3,'WH-INK','1'),(4,'OTHER','1')");
        db.execute("CREATE TEMPORARY TABLE inventory_storage_location(location_id BIGINT PRIMARY KEY,warehouse_id BIGINT,location_code VARCHAR(50) UNIQUE,location_name VARCHAR(100),parent_id BIGINT,status CHAR(1),sort_order INT DEFAULT 0,used_capacity DECIMAL(12,2) DEFAULT 17) COLLATE utf8mb4_unicode_ci");
        db.execute("CREATE TEMPORARY TABLE ink_location(location_id BIGINT PRIMARY KEY,area VARCHAR(100),capacity INT DEFAULT 99)");
        db.execute("CREATE TEMPORARY TABLE ink_location_move(move_id BIGINT AUTO_INCREMENT PRIMARY KEY,batch_id BIGINT,from_location_id BIGINT,to_location_id BIGINT,from_code VARCHAR(64),to_code VARCHAR(50),from_slot INT,to_slot INT,operator VARCHAR(64),reason VARCHAR(300),move_time DATETIME(3))");
        String[] codes={"T1","T2","T3","T9","ROLLBACK","A1"};
        for(int i=0;i<codes.length;i++) {db.update("INSERT INTO inventory_storage_location(location_id,warehouse_id,location_code,location_name,status) VALUES(?,3,?,?,'0')",i+1,codes[i],codes[i]);db.update("INSERT INTO ink_location VALUES(?,'A区',99)",i+1);}
        db.execute("ALTER TABLE ink_batch ADD COLUMN active_location_code VARCHAR(64) GENERATED ALWAYS AS (CASE WHEN status='AVAILABLE' THEN tank_no ELSE NULL END) STORED,ADD UNIQUE KEY uk_ink_active_location(active_location_code)");
    }
}
