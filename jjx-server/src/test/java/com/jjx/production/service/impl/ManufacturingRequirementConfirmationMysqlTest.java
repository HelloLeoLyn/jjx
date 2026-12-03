package com.jjx.production.service.impl;

import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;
import java.util.UUID;

/** 显式启用的真实MySQL隔离事务；随机独立schema，绝不写正式业务库。 */
@EnabledIfEnvironmentVariable(named="JJX_BOM_MYSQL_TEST",matches="1")
class ManufacturingRequirementConfirmationMysqlTest extends ManufacturingRequirementConfirmationTest {
    private String schema;
    private JdbcTemplate admin;
    @Override protected boolean mysql() {return true;}
    @Override protected DataSource requirementTestDataSource() {
        String user=System.getenv().getOrDefault("DB_USER","root");String password=System.getenv().getOrDefault("DB_PASS","123456");
        String options="?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai";
        admin=new JdbcTemplate(new UnpooledDataSource("com.mysql.cj.jdbc.Driver","jdbc:mysql://127.0.0.1:3306/"+options,user,password));
        schema="jjx_bom023_test_"+UUID.randomUUID().toString().replace("-","");
        admin.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        return new UnpooledDataSource("com.mysql.cj.jdbc.Driver","jdbc:mysql://127.0.0.1:3306/"+schema+options,user,password);
    }
    @AfterEach void removeIsolatedSchema() {
        if(schema!=null) {
            if(!schema.matches("jjx_bom023_test_[a-f0-9]{32}"))throw new IllegalStateException("拒绝清理非本测试schema");
            admin.execute("DROP DATABASE "+schema);
        }
    }
}
