package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.sql.DriverManager;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StyleDeletionTest {
    final FilmQuery query = mock(FilmQuery.class);
    final StyleDeletionRepository repository = mock(StyleDeletionRepository.class);
    final FilmService service = new FilmService(mock(JdbcTemplate.class), mock(RedisSequenceService.class), query, repository);
    final StyleDeletionRepository.Style draft = new StyleDeletionRepository.Style(5, "ST5", FilmService.STYLE_DRAFT, 2);
    org.mockito.MockedStatic<SecurityUtils> security;
    @BeforeEach void setup() {
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("delete-test");
        when(repository.lock(5)).thenReturn(draft);
        when(repository.delete(draft)).thenReturn(1);
    }
    @AfterEach void close() { security.close(); }
    @Test void unreferencedDraftIsDeletedAndAudited() {
        service.deleteStyle(5, 2);
        var order = inOrder(repository);
        order.verify(repository).lock(5);
        order.verify(repository).delete(draft);
        order.verify(repository).recordDeletion(draft, "delete-test");
    }
    @Test void missingOrChangedStyleIsRejectedBeforeDeletion() {
        assertThrows(BusinessException.class, () -> service.deleteStyle(5, 1));
        when(repository.lock(5)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.deleteStyle(5, 2));
        verify(repository, never()).delete(any());
    }
    @Test void activeAndDisabledAreRejected() {
        for (String status : List.of("ACTIVE", "DISABLED")) {
            when(repository.lock(5)).thenReturn(new StyleDeletionRepository.Style(5, "ST5", status, 2));
            assertThrows(BusinessException.class, () -> service.deleteStyle(5, 2));
        }
        verify(repository, never()).delete(any());
    }
    @Test void filmCopyAndPlateReferencesEachBlockDeletion() {
        when(query.filmIdsOfStyle(5)).thenReturn(List.of(10L));
        assertThrows(BusinessException.class, () -> service.deleteStyle(5, 2));
        when(query.filmIdsOfStyle(5)).thenReturn(List.of());
        when(query.copyCoverageOfStyle(5)).thenReturn(1L);
        assertThrows(BusinessException.class, () -> service.deleteStyle(5, 2));
        when(query.copyCoverageOfStyle(5)).thenReturn(0L);
        when(query.plateRefCountOfStyle(5, "ST5")).thenReturn(1L);
        assertThrows(BusinessException.class, () -> service.deleteStyle(5, 2));
        verify(repository, never()).delete(any());
    }
    @Test void lostDeleteAndForeignKeyConflictAreReportedWithoutAudit() {
        when(repository.delete(draft)).thenReturn(0);
        assertThrows(BusinessException.class, () -> service.deleteStyle(5, 2));
        when(repository.delete(draft)).thenThrow(new DataIntegrityViolationException("fk"));
        assertThrows(BusinessException.class, () -> service.deleteStyle(5, 2));
        verify(repository, never()).recordDeletion(any(), any());
    }
    @Test void missingOperatorCannotDelete() {
        security.when(SecurityUtils::getUsername).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.deleteStyle(5, 2));
        verifyNoInteractions(repository, query);
    }

    /** 连接内临时表遮蔽同名正式表，连接关闭自动销毁；不读写正式业务行。 */
    @Nested
    @EnabledIfEnvironmentVariable(named = "JJX_STYLE_DELETE_MYSQL_TEST", matches = "1")
    class Mysql {
        SingleConnectionDataSource source;
        JdbcTemplate db;
        FilmService actual;
        TransactionTemplate tx;
        @BeforeEach void database() throws Exception {
            source = new SingleConnectionDataSource(DriverManager.getConnection(
                "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                System.getenv().getOrDefault("DB_USER", "root"), System.getenv().getOrDefault("DB_PASS", "123456")), true);
            db = new JdbcTemplate(source);
            db.execute("CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY,style_no VARCHAR(64),status VARCHAR(24),lock_version INT)");
            db.execute("CREATE TEMPORARY TABLE film_style_rel(film_id BIGINT,style_id BIGINT)");
            db.execute("CREATE TEMPORARY TABLE film_copy_style(copy_id BIGINT,style_id BIGINT)");
            db.execute("CREATE TEMPORARY TABLE engineering_screen_plate(sources_json JSON)");
            db.execute("CREATE TEMPORARY TABLE engineering_resource_maintenance(resource_type VARCHAR(24),resource_id BIGINT,action_type VARCHAR(32),operator VARCHAR(64),description VARCHAR(255),result_snapshot JSON,operate_time DATETIME(3))");
            db.update("INSERT INTO style VALUES(5,'ST5','DRAFT',2)");
            actual = new FilmService(db, mock(RedisSequenceService.class), new FilmQuery(db), new StyleDeletionRepository(db));
            tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        }
        @AfterEach void cleanup() { if (source != null) source.destroy(); }
        @Test void realSqlDeletesAndAuditsButRejectedReferenceLeavesRow() {
            db.update("INSERT INTO engineering_screen_plate VALUES(?)", "[{\"styles\":[{\"styleNo\":\"ST5\"}]}]");
            assertThrows(BusinessException.class, () -> tx.executeWithoutResult(s -> actual.deleteStyle(5, 2)));
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM style", Integer.class));
            db.update("DELETE FROM engineering_screen_plate");
            tx.executeWithoutResult(s -> actual.deleteStyle(5, 2));
            assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM style", Integer.class));
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance WHERE action_type='deleteStyle' AND operator='delete-test'", Integer.class));
        }
        @Test void auditFailureRollsBackDelete() {
            db.execute("ALTER TABLE engineering_resource_maintenance ADD CONSTRAINT reject_audit CHECK(resource_type='OTHER')");
            var error = assertThrows(org.springframework.dao.DataAccessException.class,
                    () -> tx.executeWithoutResult(s -> actual.deleteStyle(5, 2)));
            assertTrue(error.getMostSpecificCause().getMessage().contains("reject_audit"));
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM style", Integer.class));
        }
    }
}
