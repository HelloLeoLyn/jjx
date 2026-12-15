package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StyleDetailTest {
    final FilmQuery query = mock(FilmQuery.class);
    final FilmService service = new FilmService(mock(JdbcTemplate.class), mock(RedisSequenceService.class), query,
            mock(StyleDeletionRepository.class));
    @Test void exactDetailKeepsImageRevisionProductAndAllFilmBindings() {
        when(query.style(555)).thenReturn(Map.of("styleId",555L,"styleNo","ST555","name","样式",
                "productId",777L,"imageFileId",888L,"revision",9,"status","DRAFT"));
        List<Long> ids = java.util.stream.LongStream.rangeClosed(1,150).boxed().toList();
        var films = List.<Map<String,Object>>of(Map.of("filmId",150L,"filmNo","FILM150","name","关联档案"));
        when(query.filmIdsOfStyle(555)).thenReturn(ids);
        when(query.filmsByIds(ids)).thenReturn(films);
        when(query.productsByIds(List.of(777L))).thenReturn(List.of(Map.of("productCode","P777","productName","关联产品")));
        var detail = service.styleDetail(555);
        assertEquals(888L,detail.get("imageFileId")); assertEquals(9,detail.get("revision"));
        assertEquals(ids,detail.get("filmIds")); assertEquals(films,detail.get("films"));
        assertEquals("P777",detail.get("productCode")); assertEquals("关联产品",detail.get("productName"));
        verify(query,never()).styles(any(),anyInt(),anyInt());
    }
    @Test void missingStyleCannotFallbackToAnotherSearchResult() {
        when(query.style(999)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.styleDetail(999));
        verify(query).style(999); verifyNoMoreInteractions(query);
    }
    @Test void noProductOrFilmIsReturnedAsEmptyBindings() {
        when(query.style(1)).thenReturn(Map.of("styleId",1L,"revision",0));
        when(query.filmIdsOfStyle(1)).thenReturn(List.of());
        when(query.filmsByIds(List.of())).thenReturn(List.of());
        assertEquals(List.of(),service.styleDetail(1).get("filmIds"));
        verify(query,never()).productsByIds(any());
    }
    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="JJX_STYLE_DETAIL_MYSQL_TEST",matches="1")
    void realReadModelReturnsAllBindingsBeyondSearchPageWithProductAndImage() throws Exception {
        // 连接内临时表遮蔽同名正式表；只读取本测试自己插入的数据。
        var source = new org.springframework.jdbc.datasource.SingleConnectionDataSource(java.sql.DriverManager.getConnection(
            "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER","root"),System.getenv().getOrDefault("DB_PASS","123456")),true);
        try {
            var db = new JdbcTemplate(source);
            db.execute("CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY,style_no VARCHAR(64),name VARCHAR(200),image_file_id BIGINT,product_id BIGINT,color_no VARCHAR(100),ink_no VARCHAR(200),ink_material_id BIGINT,print_side VARCHAR(10), print_options JSON NULL,finish VARCHAR(100),mesh INT,status VARCHAR(24),lock_version INT)");
            db.execute("CREATE TEMPORARY TABLE film(film_id BIGINT PRIMARY KEY,film_no VARCHAR(64),name VARCHAR(200))");
            db.execute("CREATE TEMPORARY TABLE film_style_rel(film_id BIGINT,style_id BIGINT)");
            db.execute("CREATE TEMPORARY TABLE product(product_id BIGINT PRIMARY KEY,product_code VARCHAR(64),product_name VARCHAR(200))");
            db.update("INSERT INTO style(style_id,style_no,name,image_file_id,product_id,status,lock_version) VALUES(555,'ST555','精确样式',888,777,'DRAFT',9)");
            db.update("INSERT INTO product VALUES(777,'P777','关联产品')");
            for (long id=1; id<=150; id++) {
                db.update("INSERT INTO film VALUES(?,?,?)",id,"F"+id,"档案"+id);
                db.update("INSERT INTO film_style_rel VALUES(?,555)",id);
            }
            var actual = new FilmService(db,mock(RedisSequenceService.class),new FilmQuery(db),new StyleDeletionRepository(db));
            var detail = actual.styleDetail(555);
            assertEquals(888L,((Number)detail.get("imageFileId")).longValue());
            assertEquals(9,detail.get("revision")); assertEquals("关联产品",detail.get("productName"));
            assertEquals(150,((List<?>)detail.get("filmIds")).size());
            assertEquals(150,((List<?>)detail.get("films")).size());
            assertThrows(BusinessException.class,()->actual.styleDetail(556));
        } finally { source.destroy(); }
    }
}
