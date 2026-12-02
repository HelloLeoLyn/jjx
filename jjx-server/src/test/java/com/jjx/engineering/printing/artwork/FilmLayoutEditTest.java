package com.jjx.engineering.printing.artwork;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 拼版编辑、已出片数与拆片收紧（dev-20261201-021）的实际 H2 事务验证。
 * schemaReady 用夹具替换（迁移已部署），不冒充 MySQL 迁移验证；页面运行态另验。
 */
class FilmLayoutEditTest {
    static final long EDITABLE = 41L, COVERED = 42L, COUNTED = 43L, SPLIT_EMPTY = 44L, SPLIT_REMAIN = 45L;
    final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    JdbcTemplate db;
    FilmLayoutService service;
    TransactionTemplate tx;

    @BeforeEach void setup() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_UPPER=FALSE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000", "sa", "");
        db = spy(new JdbcTemplate(source));
        doReturn(4).when(db).queryForObject(contains("information_schema.COLUMNS"), eq(Integer.class));
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
        var numbers = mock(RedisSequenceService.class);
        var copies = new AtomicInteger();
        when(numbers.generateBusinessNumberByType("PRINT_FILM_COPY", "FC-", "yyMM'-'", 3))
                .thenAnswer(call -> "FC-NEW-" + copies.incrementAndGet());
        service = new FilmLayoutService(db, numbers, json, new FilmLayoutQuery(db));
        db.execute("CREATE TABLE print_artwork(artwork_id BIGINT PRIMARY KEY,artwork_no VARCHAR(64),name VARCHAR(200))");
        db.execute("CREATE TABLE print_film(film_id BIGINT PRIMARY KEY,film_no VARCHAR(64),name VARCHAR(200),"
                + "status VARCHAR(24),remark VARCHAR(500),lock_version INT DEFAULT 0,create_by VARCHAR(64),"
                + "create_time TIMESTAMP,update_by VARCHAR(64),update_time TIMESTAMP)");
        db.execute("CREATE TABLE print_film_pattern(film_id BIGINT,artwork_id BIGINT,sort_no INT,"
                + "create_by VARCHAR(64),create_time TIMESTAMP,PRIMARY KEY(film_id,artwork_id))");
        db.execute("CREATE TABLE print_film_copy(film_id BIGINT AUTO_INCREMENT PRIMARY KEY,film_no VARCHAR(64),"
                + "print_film_id BIGINT,film_request_id BIGINT,parent_film_id BIGINT,location VARCHAR(200),"
                + "status VARCHAR(24),material VARCHAR(200),thickness_mm DECIMAL(10,3),size VARCHAR(100),"
                + "output_time TIMESTAMP,lock_version INT DEFAULT 0,create_by VARCHAR(64),create_time TIMESTAMP,"
                + "update_by VARCHAR(64),update_time TIMESTAMP)");
        db.execute("CREATE TABLE print_film_copy_pattern(copy_id BIGINT,artwork_id BIGINT,create_by VARCHAR(64),"
                + "create_time TIMESTAMP,PRIMARY KEY(copy_id,artwork_id))");
        db.execute("CREATE TABLE engineering_resource_maintenance(maintenance_id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                + "resource_type VARCHAR(20),resource_id BIGINT,action_type VARCHAR(20),before_status VARCHAR(20),"
                + "after_status VARCHAR(20),operator VARCHAR(64),description VARCHAR(500),"
                + "result_snapshot VARCHAR(16000),operate_time TIMESTAMP)");
        db.update("INSERT INTO print_artwork VALUES(1,'AW-1','面板一'),(2,'AW-2','面板二'),(3,'AW-3','面板三')");
        db.update("INSERT INTO print_film VALUES"
                + "(41,'PF-41',NULL,'DRAFT',NULL,0,NULL,NULL,NULL,NULL),"
                + "(42,'PF-42',NULL,'DRAFT',NULL,0,NULL,NULL,NULL,NULL),"
                + "(43,'PF-43',NULL,'ISSUED',NULL,0,NULL,NULL,NULL,NULL),"
                + "(44,'PF-44',NULL,'DRAFT',NULL,0,NULL,NULL,NULL,NULL),"
                + "(45,'PF-45',NULL,'DRAFT',NULL,0,NULL,NULL,NULL,NULL)");
        db.update("INSERT INTO print_film_pattern VALUES"
                + "(41,1,0,NULL,NULL),(41,2,1,NULL,NULL),"
                + "(42,1,0,NULL,NULL),(42,2,1,NULL,NULL),"
                + "(43,1,0,NULL,NULL),(43,2,1,NULL,NULL),(43,3,2,NULL,NULL),"
                + "(44,1,0,NULL,NULL),(44,2,1,NULL,NULL),"
                + "(45,1,0,NULL,NULL),(45,2,1,NULL,NULL),(45,3,2,NULL,NULL)");
        // 42：母片 FC-42-A 覆盖图案1；拆出的子片 FC-42-B 覆盖图案2（子片同样是实物片覆盖）
        db.update("INSERT INTO print_film_copy(film_id,film_no,print_film_id,parent_film_id,status,material,"
                + "thickness_mm,size,location,lock_version) VALUES"
                + "(100,'FC-42-A',42,NULL,'REMAINING','PET',0.125,'A4','A架',1),"
                + "(101,'FC-42-B',42,100,'AVAILABLE','PET',0.125,'A4','B架',0)");
        db.update("INSERT INTO print_film_copy_pattern VALUES(100,1,NULL,NULL),(101,2,NULL,NULL)");
        // 43：1 张母片 + 2 张拆出的子片，已出片数必须仍是 1
        db.update("INSERT INTO print_film_copy(film_id,film_no,print_film_id,parent_film_id,status,material,"
                + "thickness_mm,size,location,lock_version) VALUES"
                + "(200,'FC-43-A',43,NULL,'REMAINING','PET',0.125,'A4','A架',1),"
                + "(201,'FC-43-B',43,200,'AVAILABLE','PET',0.125,'A4','B架',0),"
                + "(202,'FC-43-C',43,200,'AVAILABLE','PET',0.125,'A4','C架',0)");
        db.update("INSERT INTO print_film_copy_pattern VALUES(200,1,NULL,NULL),(201,2,NULL,NULL),(202,3,NULL,NULL)");
        // 44：可用母片覆盖图案 1、2，拆光即为拆空；45：可用母片覆盖 1、2、3，拆走 1、2 还剩 3
        db.update("INSERT INTO print_film_copy(film_id,film_no,print_film_id,parent_film_id,status,material,"
                + "thickness_mm,size,location,lock_version) VALUES"
                + "(300,'FC-44-A',44,NULL,'AVAILABLE','PET',0.125,'A4','A架',0),"
                + "(400,'FC-45-A',45,NULL,'AVAILABLE','PET',0.125,'A4','A架',0)");
    }

    private <T> T asOperator(java.util.function.Supplier<T> body) {
        try (var mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getUsername).thenReturn("film-layout-test");
            return body.get();
        }
    }

    private static FilmLayoutCommands.Update update(int revision, List<Long> artworkIds, String name, String remark) {
        return new FilmLayoutCommands.Update(name, remark, artworkIds, revision);
    }

    private static FilmLayoutCommands.Child child(String location, long... artworkIds) {
        List<Long> ids = new ArrayList<>();
        for (long artworkId : artworkIds) ids.add(artworkId);
        return new FilmLayoutCommands.Child(null, location, "A4", null, null, ids);
    }

    private static long number(Object value) {
        return ((Number) value).longValue();
    }

    @Test void updateNameRemarkAndPatternsSyncsPatternTableAndReopens() {
        var result = asOperator(() -> tx.execute(status ->
                service.update(EDITABLE, update(0, List.of(2L, 3L), "新拼版名", "改过备注"))));
        assertEquals(1, number(result.get("revision")));
        assertEquals(2, number(result.get("patternCount")));
        assertEquals(List.of(2L, 3L), db.queryForList(
                "SELECT artwork_id FROM print_film_pattern WHERE film_id=? ORDER BY sort_no,artwork_id",
                Long.class, EDITABLE));
        var film = db.queryForMap("SELECT name,remark,lock_version FROM print_film WHERE film_id=?", EDITABLE);
        assertEquals("新拼版名", film.get("name"));
        assertEquals("改过备注", film.get("remark"));
        assertEquals(1, number(film.get("lock_version")));
        assertEquals(1, number(db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance"
                + " WHERE resource_type='FILM' AND action_type='updateFilm' AND resource_id=?", Integer.class, EDITABLE)));
        // 重开回显：详情读到修改后的名称/备注/图案与版本
        var detail = asOperator(() -> service.detail(EDITABLE));
        assertEquals("新拼版名", detail.get("name"));
        assertEquals("改过备注", detail.get("remark"));
        assertEquals(2, number(detail.get("patternCount")));
        assertEquals(1, number(detail.get("revision")));
        assertEquals(2, ((List<?>) detail.get("patterns")).size());
    }

    @Test void staleRevisionIsRejectedWithoutTouchingMasterOrPatterns() {
        var error = assertThrows(BusinessException.class, () -> asOperator(() -> tx.execute(status ->
                service.update(EDITABLE, update(7, List.of(1L), "不该保存", null)))));
        assertEquals(409, error.getCode());
        assertTrue(error.getMessage().contains("刷新"), error.getMessage());
        assertEquals(2, number(db.queryForObject(
                "SELECT COUNT(*) FROM print_film_pattern WHERE film_id=?", Integer.class, EDITABLE)));
        assertEquals(0, number(db.queryForObject(
                "SELECT lock_version FROM print_film WHERE film_id=?", Integer.class, EDITABLE)));
        assertNull(db.queryForObject("SELECT name FROM print_film WHERE film_id=?", String.class, EDITABLE));
        assertEquals(0, number(db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance", Integer.class)));
    }

    @Test void removingPatternCoveredByPhysicalCopyIsRejectedAndNamesTheCopy() {
        var mother = assertThrows(BusinessException.class, () -> asOperator(() -> tx.execute(status ->
                service.update(COVERED, update(0, List.of(2L), null, null)))));
        assertEquals(422, mother.getCode());
        assertTrue(mother.getMessage().contains("FC-42-A"), mother.getMessage());
        assertTrue(mother.getMessage().contains("AW-1"), mother.getMessage());
        // 拆出的子片同样算实物片覆盖，拒绝时指出的是子片
        var child = assertThrows(BusinessException.class, () -> asOperator(() -> tx.execute(status ->
                service.update(COVERED, update(0, List.of(1L), null, null)))));
        assertTrue(child.getMessage().contains("FC-42-B"), child.getMessage());
        assertTrue(child.getMessage().contains("AW-2"), child.getMessage());
        assertEquals(2, number(db.queryForObject(
                "SELECT COUNT(*) FROM print_film_pattern WHERE film_id=?", Integer.class, COVERED)));
        assertEquals(0, number(db.queryForObject(
                "SELECT lock_version FROM print_film WHERE film_id=?", Integer.class, COVERED)));
    }

    @Test void issuedCountExcludesSplitChildrenInListAndDetail() {
        var rows = asOperator(() -> service.list(null, null));
        var counted = rows.stream().filter(item -> number(item.get("filmId")) == COUNTED).findFirst().orElseThrow();
        var covered = rows.stream().filter(item -> number(item.get("filmId")) == COVERED).findFirst().orElseThrow();
        assertEquals(1, number(counted.get("issuedCount")));
        assertEquals(3, number(counted.get("patternCount")));
        assertEquals(1, number(covered.get("issuedCount")));
        var detail = asOperator(() -> service.detail(COUNTED));
        assertEquals(1, number(detail.get("issuedCount")));
        assertEquals(3, ((List<?>) detail.get("copies")).size());
    }

    @Test void splitThatWouldEmptyTheMotherCopyIsRejectedBeforeWriting() {
        var command = new FilmLayoutCommands.Split(0, List.of(child("B架", 1L), child("C架", 2L)));
        var error = assertThrows(BusinessException.class, () -> asOperator(() -> tx.execute(status ->
                service.split(300L, command))));
        assertEquals(422, error.getCode());
        assertTrue(error.getMessage().contains("不能拆空"), error.getMessage());
        assertEquals(0, number(db.queryForObject(
                "SELECT COUNT(*) FROM print_film_copy WHERE parent_film_id=300", Integer.class)));
        assertEquals("AVAILABLE", db.queryForObject("SELECT status FROM print_film_copy WHERE film_id=300", String.class));
        assertEquals(0, number(db.queryForObject(
                "SELECT COUNT(*) FROM print_film_copy_pattern WHERE copy_id=300", Integer.class)));
        assertEquals(0, number(db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance", Integer.class)));
    }

    /** F：先出 1 张片，再拆成 2 张子片，445「已出片数」仍为 1；母片留 1 个图案、状态为剩余可用。 */
    @Test void splitLeavesOnePatternAndIssuedCountStaysOne() {
        var command = new FilmLayoutCommands.Split(0, List.of(child("B架", 1L), child("C架", 2L)));
        var result = asOperator(() -> tx.execute(status -> service.split(400L, command)));
        assertEquals(List.of(3L), result.get("remainingPatterns"));
        assertEquals(FilmLayoutService.COPY_REMAINING, result.get("parentStatus"));
        assertEquals(2, ((List<?>) result.get("childFilmIds")).size());
        assertEquals(2, number(db.queryForObject(
                "SELECT COUNT(*) FROM print_film_copy WHERE parent_film_id=400", Integer.class)));
        assertEquals(List.of(3L), db.queryForList(
                "SELECT artwork_id FROM print_film_copy_pattern WHERE copy_id=400", Long.class));
        var detail = asOperator(() -> service.detail(SPLIT_REMAIN));
        assertEquals(1, number(detail.get("issuedCount")));
        var rows = asOperator(() -> service.list(null, null));
        var row = rows.stream().filter(item -> number(item.get("filmId")) == SPLIT_REMAIN).findFirst().orElseThrow();
        assertEquals(1, number(row.get("issuedCount")));
    }
}
