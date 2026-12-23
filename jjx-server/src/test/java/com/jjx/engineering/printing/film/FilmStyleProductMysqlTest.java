package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;

class FilmStyleProductMysqlTest {
    @Test void requiresFilmViewPermission() throws Exception {
        var method=FilmStyleProductController.class.getMethod("search",String.class,int.class);
        assertArrayEquals(new String[]{"engineering:film:view"},method.getAnnotation(SaCheckPermission.class).value());
    }
    /** 仅连接级临时表，关闭连接即清理，不写真实产品或色版。 */
    @Test @EnabledIfEnvironmentVariable(named="JJX_STYLE_PRODUCT_MYSQL",matches="1")
    void searchesAllSourceProductsBeforeLimitingWithoutReleaseRestriction() throws Exception {
        try(var connection=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER","root"),System.getenv().getOrDefault("DB_PASS","123456"))) {
            var db=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
            db.execute("CREATE TEMPORARY TABLE product(product_id BIGINT PRIMARY KEY,product_code VARCHAR(80),product_name VARCHAR(100),machine_model VARCHAR(80),product_status INT) ENGINE=InnoDB");
            db.execute("CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY,product_id BIGINT,KEY(product_id)) ENGINE=InnoDB");
            db.update("INSERT INTO product VALUES(1,'GF-001-MEOL','名称甲','机种甲',1),(2,'GF-002-MEOO','名称乙','机种乙',7),(3,'GF-003-MEOO','名称丙','机种丙',8),(4,'NOT-SOURCE','无色版','无',6)");
            db.update("INSERT INTO style VALUES(1,1),(2,1),(3,2),(4,3),(5,NULL),(6,999)");
            var query=new FilmStyleProductQuery(db);
            assertEquals(3,query.search(null,50).size());
            assertEquals(2L,query.get(2L).productId());
            assertThrows(com.jjx.common.exception.BusinessException.class,()->query.get(4L));
            assertEquals(1L,query.search("机种甲",50).getFirst().productId());
            assertEquals(2L,query.search("GF-002",50).getFirst().productId());
            assertEquals(3L,query.search("名称丙",50).getFirst().productId());
            assertTrue(query.search("NOT-SOURCE",50).isEmpty());
            assertTrue(query.search("' OR 1=1 --",50).isEmpty());
            for(int i=10;i<120;i++) {
                db.update("INSERT INTO product VALUES(?,?,?,?,1)",i,"P"+i,"新增产品","MODEL"+i);
                db.update("INSERT INTO style VALUES(?,?)",i,i);
            }
            assertEquals(113L,query.page(null,1,20).get("total"));
            assertEquals(20,((java.util.List<?>)query.page(null,2,20).get("records")).size());
            assertEquals(13,((java.util.List<?>)query.page(null,6,20).get("records")).size());
            assertEquals(1L,query.page("MODEL119",1,20).get("total"));
            assertEquals(50,query.search(null,50).size());
            assertEquals(100,query.search(null,1000).size());
            assertEquals(119L,query.search("MODEL119",1).getFirst().productId());
            db.update("DELETE FROM style");assertTrue(query.search(null,50).isEmpty());
        }
    }
}
