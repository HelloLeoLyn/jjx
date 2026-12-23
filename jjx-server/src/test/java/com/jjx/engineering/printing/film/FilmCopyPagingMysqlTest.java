package com.jjx.engineering.printing.film;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import java.sql.DriverManager;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** 连接级临时表验证先筛选后分页；不写正式业务表。 */
@EnabledIfEnvironmentVariable(named="JJX_FILM_LIST_PAGING_MYSQL",matches="1")
class FilmCopyPagingMysqlTest {
    @Test void filtersBeforePagingAndPreservesSourcesAndLegacySearches() throws Exception {
        try (var connection=DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER","root"),System.getenv().getOrDefault("DB_PASS","123456"))) {
            var db=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
            db.execute("CREATE TEMPORARY TABLE film_copy(copy_id BIGINT PRIMARY KEY,copy_no VARCHAR(80),status VARCHAR(20),location VARCHAR(100),location_id BIGINT,slot_no INT,parent_copy_id BIGINT,lock_version INT DEFAULT 0,request_id BIGINT,create_time DATETIME,create_by VARCHAR(64),received_time DATETIME,size VARCHAR(50),film_version_id BIGINT,content_snapshot JSON,design_source_json JSON,film_id BIGINT,imposition_id BIGINT) ENGINE=InnoDB");
            db.execute("CREATE TEMPORARY TABLE film(film_id BIGINT PRIMARY KEY,film_no VARCHAR(80),name VARCHAR(100)) ENGINE=InnoDB");
            db.execute("CREATE TEMPORARY TABLE film_imposition(imposition_id BIGINT PRIMARY KEY,imposition_no VARCHAR(80),name VARCHAR(100)) ENGINE=InnoDB");
            db.execute("CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY,style_no VARCHAR(80),name VARCHAR(100),color_no VARCHAR(50),product_id BIGINT,KEY(product_id)) ENGINE=InnoDB");
            db.execute("CREATE TEMPORARY TABLE product(product_id BIGINT PRIMARY KEY,product_code VARCHAR(80),product_name VARCHAR(100)) ENGINE=InnoDB");
            db.execute("CREATE TEMPORARY TABLE film_copy_style(copy_id BIGINT,style_id BIGINT,PRIMARY KEY(copy_id,style_id),KEY(style_id)) ENGINE=InnoDB");
            db.execute("CREATE TEMPORARY TABLE biz_request(request_id BIGINT PRIMARY KEY,request_no VARCHAR(80)) ENGINE=InnoDB");
            db.execute("CREATE TEMPORARY TABLE inventory_storage_location(location_id BIGINT PRIMARY KEY,location_code VARCHAR(80),location_name VARCHAR(100)) ENGINE=InnoDB");
            db.execute("CREATE TEMPORARY TABLE engineering_resource_maintenance(maintenance_id BIGINT PRIMARY KEY,resource_id BIGINT,resource_type VARCHAR(30),action_type VARCHAR(30),operator VARCHAR(50),operate_time DATETIME) ENGINE=InnoDB");
            db.update("INSERT INTO film VALUES(1,'PF1','面板菲林')");
            db.update("INSERT INTO film_imposition VALUES(7,'IM-MIX','拼版片')");
            db.update("INSERT INTO style VALUES(11,'ST1','版一','C1',1),(12,'ST2','版二','C2',2),(13,'ST-ONLY-OLDEST','旧版','C1',1),(14,'ST11','版十一','C11',11)");
            db.update("INSERT INTO product VALUES(1,'P1','产品一'),(2,'P2','产品二'),(11,'P11','产品十一')");
            db.update("INSERT INTO biz_request VALUES(1,'BR-OLDEST')");
            db.update("INSERT INTO inventory_storage_location VALUES(9,'FL-A1','菲林一格')");
            for(int i=1;i<=225;i++) {
                db.update("INSERT INTO film_copy(copy_id,copy_no,status,location_id,slot_no,request_id,film_id,imposition_id,film_version_id,content_snapshot) VALUES(?,?,?,?,?,?,?,?,?,?)",
                    i,"CP"+i,i%2==0?"AVAILABLE":"REQUESTED",9,2,i==1?1:null,i%10==0?null:1,i%10==0?7:null,10,"{\"versionNo\":3}");
                db.update("INSERT INTO film_copy_style VALUES(?,?)",i,i==225?14:i<=160?11:12);
            }
            db.update("INSERT INTO film_copy_style VALUES(1,13)");
            var query=new FilmQuery(db);
            db.update("UPDATE film_copy SET status='REMAINING' WHERE copy_id=1");
            var usable=query.copyListFilter(null,null,null,null,null,true);
            assertEquals(113,query.copyCountAll(usable));
            assertEquals(13,query.copies(usable,20,100).size());
            assertTrue(query.copies(usable,20,100).stream().allMatch(row -> List.of("AVAILABLE","REMAINING").contains(row.get("status"))));
            assertEquals(1,query.copyCountAll(query.copyListFilter("ST-ONLY-OLDEST",null,null,null,null,true)));
            var all=query.copyListFilter(null,null,null,null,null);
            assertEquals(225,query.copyCountAll(all));
            assertEquals(25,query.copies(all,100,200).size());
            var product=query.copyListFilter(null,null,null,null,1L);
            assertEquals(160,query.copyCountAll(product));
            assertEquals(60,query.copies(product,100,100).size());
            assertEquals(160L,((Number)query.copies(product,20,0).getFirst().get("copyId")).longValue());
            var filtered=query.copyListFilter(null,"AVAILABLE",null,null,1L);
            assertEquals(80,query.copyCountAll(filtered));
            assertEquals(20,query.copies(filtered,20,60).size());
            var byStyle=query.copyListFilter("ST-ONLY-OLDEST",null,null,null,null);
            assertEquals(1,query.copyCountAll(byStyle));
            var oldest=query.copies(byStyle,20,0).getFirst();
            assertEquals(1L,((Number)oldest.get("copyId")).longValue());
            assertEquals("PF1",oldest.get("filmNo"));assertEquals("面板菲林",oldest.get("filmName"));
            assertEquals("BR-OLDEST",oldest.get("requestNo"));assertEquals("FL-A1",oldest.get("locationCode"));
            assertEquals(2,query.coversOfCopies(List.of(1L)).get(1L).size());
            assertEquals(1,query.copyCountAll(query.copyListFilter("BR-OLDEST",null,null,null,1L)));
            assertEquals(0,query.copyCountAll(query.copyListFilter("BR-OLDEST",null,null,null,2L)));
            var imposition=query.copyListFilter("IM-MIX",null,null,null,null);
            assertEquals(22,query.copyCountAll(imposition));
            assertEquals("IM-MIX",query.copies(imposition,20,0).getFirst().get("impositionNo"));
            assertEquals(22,query.copyCountAll(null,null,null,7L));
            assertEquals(203,query.copyCountAll("面板",null,1L));
            assertEquals(1,query.copyCountAll(query.copyListFilter(null,null,null,null,11L)));
            assertEquals(0,query.copyCountAll(query.copyListFilter(null,null,null,null,999L)));
        }
    }
}
