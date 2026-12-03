package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.DriverManager;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 连接内临时表遮蔽同名正式表，验证新建/编辑实际SQL；不读写正式业务行。 */
@EnabledIfEnvironmentVariable(named = "JJX_FILM_PICKER_MYSQL_TEST", matches = "1")
class FilmStyleSelectionTest {
    SingleConnectionDataSource source;
    JdbcTemplate db;
    FilmService service;
    TransactionTemplate tx;
    org.mockito.MockedStatic<SecurityUtils> security;
    @BeforeEach void setup() throws Exception {
        source = new SingleConnectionDataSource(DriverManager.getConnection(
            "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
            System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")), true);
        db = new JdbcTemplate(source);
        db.execute("""
            CREATE TEMPORARY TABLE film(film_id BIGINT AUTO_INCREMENT PRIMARY KEY,film_no VARCHAR(64),
                name VARCHAR(200),design_file_id BIGINT,design_source_json JSON,parent_film_id BIGINT,
                status VARCHAR(24),lock_version INT DEFAULT 0,create_by VARCHAR(64),create_time DATETIME(3),
                update_by VARCHAR(64),update_time DATETIME(3))
            """);
        db.execute("CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY,status VARCHAR(24))");
        db.execute("CREATE TEMPORARY TABLE film_style_rel(film_id BIGINT,style_id BIGINT,create_by VARCHAR(64),create_time DATETIME(3),PRIMARY KEY(film_id,style_id))");
        db.update("INSERT INTO style VALUES(1,'DRAFT'),(2,'ACTIVE'),(3,'DISABLED')");
        service = new FilmService(db, mock(RedisSequenceService.class), new FilmQuery(db), new StyleDeletionRepository(db));
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("picker-test");
    }
    @AfterEach void cleanup() {
        if (security != null) security.close();
        if (source != null) source.destroy();
    }
    FilmCommands.StyleInput style(long id) {
        return new FilmCommands.StyleInput(id,null,null,null,null,null,null,null,null,null,null,null,null,null);
    }
    List<FilmCommands.StyleInput> allStyles() { return List.of(style(1),style(2),style(3)); }
    long create(List<FilmCommands.StyleInput> styles) {
        var result = tx.execute(s -> service.create(new FilmCommands.Create("TEST-FILM","测试档案",null,styles,null)));
        return ((Number)result.get("filmId")).longValue();
    }
    List<Long> linked(long filmId) {
        return db.queryForList("SELECT style_id FROM film_style_rel WHERE film_id=? ORDER BY style_id",Long.class,filmId);
    }
    @Test void createAcceptsDraftAndActiveButRejectsDisabled() {
        long id = create(List.of(style(1),style(2),style(1)));
        assertEquals(List.of(1L,2L),linked(id));
        assertThrows(BusinessException.class,()->create(List.of(style(3))));
    }
    @Test void editRejectsNewDisabledReferenceButPreservesExistingHistory() {
        long id = create(List.of(style(2)));
        assertThrows(BusinessException.class,()->tx.execute(s -> service.update(id,new FilmCommands.Update("修改",null,allStyles(),0))));
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(?,3)",id);
        var saved = tx.execute(s -> service.update(id,new FilmCommands.Update("修改",null,allStyles(),0)));
        assertEquals(List.of(1L,2L,3L),saved.get("styleIds"));
        assertEquals(List.of(1L,2L,3L),linked(id));
        assertEquals(List.of(1L,2L,3L),new FilmQuery(db).styleIdsOfFilms(List.of(id)));
        tx.executeWithoutResult(s -> service.update(id,new FilmCommands.Update("再保存",null,allStyles(),1)));
        assertEquals(List.of(1L,2L,3L),linked(id));
    }
    @Test void nonexistentStyleStillRejectsCreateAndRollsBackWholeFilm() {
        assertThrows(BusinessException.class, () -> create(List.of(style(1),style(99))));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM film",Integer.class));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM film_style_rel",Integer.class));
    }
    @Test void nonexistentStyleRejectsEditAndPreservesOriginalRevisionAndRelations() {
        long id = create(List.of(style(2)));
        assertThrows(BusinessException.class, () -> tx.executeWithoutResult(s -> service.update(id,
            new FilmCommands.Update("失败修改",null,List.of(style(2),style(99)),0))));
        assertEquals(List.of(2L),linked(id));
        assertEquals(0,db.queryForObject("SELECT lock_version FROM film WHERE film_id=?",Integer.class,id));
        assertEquals("测试档案",db.queryForObject("SELECT name FROM film WHERE film_id=?",String.class,id));
    }
}
