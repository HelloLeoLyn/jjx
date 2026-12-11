package com.jjx.product.service;

import com.jjx.product.mapper.ProductWorkSpecMapper;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 真实执行 draftFiles SQL（隔离 H2）：未分类引用也要带出文件名/类型/大小/哈希（dev-20261211-023）。 */
class ProductWorkSpecDraftFilesTest {
    @Test
    void unclassifiedRefsCarryFileMetadataAndExistingRowsStayUnchanged() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=false");
        var config = new Configuration(new Environment("draft-files", new JdbcTransactionFactory(), ds));
        // 与 application-dev/prod.yml 一致：documentType=null 也要作为键出现在行里。
        config.setCallSettersOnNulls(true);
        config.addMapper(ProductWorkSpecMapper.class);
        try (var session = new SqlSessionFactoryBuilder().build(config).openSession(true)) {
            session.getConnection();
            var db = new JdbcTemplate(ds);
            db.execute("CREATE TABLE sys_attachment_type(type_id BIGINT PRIMARY KEY,parent_id BIGINT,type_code VARCHAR(100),type_name VARCHAR(100),deleted TINYINT,is_active TINYINT)");
            db.execute("CREATE TABLE sys_attachment(id BIGINT PRIMARY KEY,file_name VARCHAR(255) NOT NULL,file_type VARCHAR(255),file_size BIGINT,sha256 CHAR(64),deleted TINYINT)");
            db.execute("CREATE TABLE sys_attachment_ref(id BIGINT PRIMARY KEY,attachment_id BIGINT,source_type VARCHAR(50),source_id BIGINT,document_type VARCHAR(100),display_name VARCHAR(255),remark VARCHAR(500),sort_order INT,deleted TINYINT,ref_state VARCHAR(16))");
            db.update("INSERT INTO sys_attachment_type VALUES (1,NULL,'ENGINEERING_DOC','工程技术资料',0,1),"
                + "(2,1,'ENG_STRUCT','结构图',0,1),(3,1,'ENG_INACTIVE','停用子类',0,0),(4,NULL,'OTHER_DOC','其它资料',0,1)");
            db.update("INSERT INTO sys_attachment VALUES (11,'structure.pdf','application/pdf',1024,?,0),"
                + "(12,'uncategorized.dwg','application/acad',2048,?,0),"
                + "(13,'uncategorized.png','image/png',512,?,0),"
                + "(14,'purged.pdf','application/pdf',99,?,1)", sha("a"), sha("b"), sha("c"), sha("d"));
            // 已分类（工程树内）行，行为必须不变。
            db.update("INSERT INTO sys_attachment_ref VALUES (101,11,'work_spec',1,'ENG_STRUCT','结构图-01',NULL,0,0,'active')");
            // 两条未分类（document_type 为空）行，是本次修复的目标。
            db.update("INSERT INTO sys_attachment_ref VALUES (102,12,'work_spec',1,NULL,NULL,NULL,1,0,'active')");
            db.update("INSERT INTO sys_attachment_ref VALUES (103,13,'product',1,NULL,'未分类图片',NULL,2,0,'active')");
            // 以下均不得出现：附件已删、草稿态、引用已删、别的产品、工程树外类型。
            db.update("INSERT INTO sys_attachment_ref VALUES (104,14,'work_spec',1,NULL,NULL,NULL,3,0,'active')");
            db.update("INSERT INTO sys_attachment_ref VALUES (105,12,'work_spec',1,NULL,NULL,NULL,4,0,'draft')");
            db.update("INSERT INTO sys_attachment_ref VALUES (106,12,'work_spec',1,NULL,NULL,NULL,5,1,'active')");
            db.update("INSERT INTO sys_attachment_ref VALUES (107,11,'work_spec',2,NULL,NULL,NULL,6,0,'active')");
            db.update("INSERT INTO sys_attachment_ref VALUES (108,11,'work_spec',1,'OTHER_DOC',NULL,NULL,7,0,'active')");
            // 类型停用（is_active=0）的历史行仍要显示原类型。
            db.update("INSERT INTO sys_attachment_ref VALUES (109,11,'work_spec',1,'ENG_INACTIVE','停用类型历史行',NULL,8,0,'active')");

            var mapper = session.getMapper(ProductWorkSpecMapper.class);
            var rows = mapper.draftFiles(1L);

            assertEquals(List.of(101L, 102L, 103L, 109L),
                rows.stream().map(row -> ((Number) row.get("refId")).longValue()).toList(),
                "未分类引用必须返回，且已分类/停用类型行不得因 LEFT JOIN 丢失或增多");
            var required = List.of("refId", "sourceType", "attachmentId", "documentType", "displayName",
                "remark", "sortOrder", "fileName", "fileType", "fileSize", "sha256");
            for (var row : rows) {
                for (var key : required) assertTrue(row.containsKey(key), "缺少字段 " + key);
                assertFalse(String.valueOf(row.get("fileName")).isBlank(), "fileName 不能为空");
            }
            Map<String, Object> unclassified = rows.get(1);
            assertNull(unclassified.get("documentType"));
            assertEquals("work_spec", unclassified.get("sourceType"));
            assertEquals(12L, ((Number) unclassified.get("attachmentId")).longValue());
            assertEquals("uncategorized.dwg", unclassified.get("fileName"));
            assertEquals("application/acad", unclassified.get("fileType"));
            assertEquals(2048L, ((Number) unclassified.get("fileSize")).longValue());
            assertEquals(sha("b"), unclassified.get("sha256"));
            assertEquals("未分类图片", rows.get(2).get("displayName"));
            assertEquals("ENG_STRUCT", rows.get(0).get("documentType"));
            assertEquals("ENG_INACTIVE", rows.get(3).get("documentType"));
        }
    }

    private static String sha(String prefix) {
        return (prefix + "0".repeat(63)).substring(0, 64);
    }
}