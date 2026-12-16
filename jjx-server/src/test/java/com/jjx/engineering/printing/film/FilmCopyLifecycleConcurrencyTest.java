package com.jjx.engineering.printing.film;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.query.EngineeringStorageLocationQuery;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.service.ISysAttachmentService;
import com.jjx.system.utils.SecurityUtils;

import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.math.BigDecimal;

/** 独立H2事务库模拟并发回片/取消；不启动服务，不代表正式库并发验收。 */
@Timeout(15)
class FilmCopyLifecycleConcurrencyTest {
    JdbcTemplate db;
    TransactionTemplate tx;
    FilmCopyLifecycleService service;

    @BeforeEach
    void setup() {
        var ds =
                new DriverManagerDataSource(
                        "jdbc:h2:mem:film_"
                                + UUID.randomUUID()
                                + ";MODE=MySQL;DATABASE_TO_UPPER=FALSE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000",
                        "sa",
                        "");
        db = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        db.execute(
                "CREATE TABLE biz_request(request_id BIGINT AUTO_INCREMENT PRIMARY KEY,request_no"
                    + " VARCHAR(64),biz_type VARCHAR(40),biz_id BIGINT,quantity"
                    + " DECIMAL(18,4),unit VARCHAR(20),due_date DATE,remark VARCHAR(500),create_by VARCHAR(64),create_time DATETIME(3),status VARCHAR(24),lock_version INT DEFAULT 0,update_by"
                    + " VARCHAR(64),update_time DATETIME(3))");
        db.execute(
                "CREATE TABLE film_copy(copy_id BIGINT AUTO_INCREMENT PRIMARY KEY,copy_no VARCHAR(64),film_id"
                    + " BIGINT,imposition_id BIGINT,request_id BIGINT,parent_copy_id BIGINT,design_file_id BIGINT,design_source_json VARCHAR(1000),film_version_id BIGINT,status"
                    + " VARCHAR(24),location VARCHAR(200),location_id BIGINT,slot_no INT,size VARCHAR(100),material"
                    + " VARCHAR(200),thickness_mm DECIMAL(10,3),lock_version INT DEFAULT"
                    + " 0,content_snapshot VARCHAR(10000),received_time DATETIME(3),create_time"
                    + " DATETIME(3),create_by VARCHAR(64),update_by VARCHAR(64),update_time DATETIME(3))");
        db.execute(
                "CREATE TABLE film_copy_style(copy_id BIGINT,style_id BIGINT,create_by VARCHAR(64),create_time DATETIME(3),PRIMARY"
                    + " KEY(copy_id,style_id))");
        db.execute(
                "CREATE TABLE engineering_resource_maintenance(maintenance_id BIGINT AUTO_INCREMENT"
                    + " PRIMARY KEY,resource_type VARCHAR(20),resource_id BIGINT,action_type"
                    + " VARCHAR(20),before_status VARCHAR(24),after_status VARCHAR(24),description"
                    + " VARCHAR(500),operator VARCHAR(64),operate_time DATETIME(3) DEFAULT"
                    + " CURRENT_TIMESTAMP(3),request_id VARCHAR(64) UNIQUE,request_hash"
                    + " CHAR(64),batch_request_id VARCHAR(64),result_snapshot VARCHAR(20000))");
        db.update(
                "INSERT INTO biz_request(request_id,request_no,biz_type,biz_id,quantity,status)"
                    + " VALUES(1,'BR1','PRINT_FILM',1,1,'PENDING')");
        db.update(
                "INSERT INTO"
                    + " film_copy(copy_id,copy_no,film_id,request_id,status,content_snapshot,create_time)"
                    + " VALUES(1,'FC1',1,1,'REQUESTED','{\"origin\":\"REQUEST\",\"styles\":[{\"styleId\":11}]}',NOW())");
        db.update("INSERT INTO film_copy_style(copy_id,style_id) VALUES(1,11)");
        service =
                new FilmCopyLifecycleService(
                        mock(FilmQuery.class),
                        mock(FilmStyleImpactRepository.class),
                        mock(StyleDeletionRepository.class),
                        new FilmCopyLifecycleRepository(db),
                        new FilmCopyLifecycleQuery(db),
                        new FilmRequestRepository(db),
                        new MaintenanceAuditRepository(db),
                        mock(RedisSequenceService.class),
                        mock(FilmVersionService.class),
                        mock(ISysAttachmentService.class),
                        mock(EngineeringStorageLocationQuery.class));
    }

    @AfterEach
    void cleanup() {
        db.execute("DROP ALL OBJECTS");
        db.execute("SHUTDOWN");
    }

    Map<String, Object> receive(String operation) {
        return tx.execute(
                s ->
                        service.receive(
                                1,
                                1,
                                new FilmCommands.Receive(
                                        null,
                                        List.of(
                                                new FilmCommands.CopyInput(
                                                        "FC1", "柜A", null, null, null, 1L, 0)),
                                        operation)));
    }

    Callable<Boolean> call(CountDownLatch start, boolean cancel, String operation) {
        return () -> {
            assertTrue(start.await(5, TimeUnit.SECONDS));
            try (var security = mockStatic(SecurityUtils.class)) {
                security.when(SecurityUtils::getUsername).thenReturn("concurrent");
                try {
                    if (cancel)
                        tx.execute(
                                s ->
                                        service.action(
                                                1,
                                                new FilmCommands.CopyAction(
                                                        "CANCEL", 0, "取消", operation)));
                    else receive(operation);
                    return true;
                } catch (BusinessException e) {
                    assertEquals(409, e.getCode());
                    return false;
                }
            }
        };
    }

    @Test
    void sameReceiptReplayCommitsOnce() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var one = executor.submit(call(start, false, "same"));
            var two = executor.submit(call(start, false, "same"));
            start.countDown();
            assertTrue(one.get(8, TimeUnit.SECONDS));
            assertTrue(two.get(8, TimeUnit.SECONDS));
            assertEquals(
                    1,
                    db.queryForObject(
                            "SELECT COUNT(*) FROM engineering_resource_maintenance WHERE"
                                + " resource_type='FILM_COPY'",
                            Integer.class));
            assertEquals(
                    1,
                    db.queryForObject(
                            "SELECT lock_version FROM film_copy WHERE copy_id=1", Integer.class));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void differentReceiptRequestsCannotReceiveSamePieceTwice() throws Exception {
        race(false);
    }

    @Test
    void cancellationAndReceiptCannotBothCommit() throws Exception {
        race(true);
    }

    @Test
    void concurrentMetadataEditsUseTheSameCopyRevision() throws Exception {
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("prepare");
            receive("prepare-metadata");
        }
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var futures = new ArrayList<Future<Boolean>>();
            for (String location : List.of("柜B", "柜C")) futures.add(executor.submit(() -> {
                assertTrue(start.await(5, TimeUnit.SECONDS));
                try (var security = mockStatic(SecurityUtils.class)) {
                    security.when(SecurityUtils::getUsername).thenReturn("concurrent-editor");
                    try {
                        tx.execute(s -> service.updateMetadata(1,
                                new FilmCommands.CopyMetadata(location, null, null, null, 1, "移位", "edit-" + location)));
                        return true;
                    } catch (BusinessException e) { assertEquals(409, e.getCode()); return false; }
                }
            }));
            start.countDown();
            int successes = 0;
            for (var future : futures) if (future.get(8, TimeUnit.SECONDS)) successes++;
            assertEquals(1, successes);
            assertEquals(2, db.queryForObject("SELECT lock_version FROM film_copy WHERE copy_id=1", Integer.class));
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance WHERE resource_type='FILM_COPY' AND action_type='UPDATE_INFO'", Integer.class));
            assertEquals("AVAILABLE", db.queryForObject("SELECT status FROM film_copy WHERE copy_id=1", String.class));
        } finally { executor.shutdownNow(); }
    }

    private void race(boolean cancel) throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var one = executor.submit(call(start, false, "receive"));
            var two = executor.submit(call(start, cancel, "other"));
            start.countDown();
            int successes =
                    (one.get(8, TimeUnit.SECONDS) ? 1 : 0) + (two.get(8, TimeUnit.SECONDS) ? 1 : 0);
            assertEquals(1, successes);
            assertEquals(
                    1,
                    db.queryForObject(
                            "SELECT lock_version FROM film_copy WHERE copy_id=1", Integer.class));
            assertEquals(
                    1,
                    db.queryForObject(
                            "SELECT COUNT(*) FROM engineering_resource_maintenance WHERE"
                                + " resource_type='FILM_COPY'",
                            Integer.class));
        } finally {
            executor.shutdownNow();
        }
    }

    StyleDeletionRepository issueStyles;
    FilmStyleImpactRepository issueFilms;

    void setupIssue() {
        db.update("DELETE FROM film_copy_style");
        db.update("DELETE FROM film_copy");
        db.update("DELETE FROM biz_request");
        db.execute("CREATE TABLE film(film_id BIGINT PRIMARY KEY,film_no VARCHAR(64),name VARCHAR(100),design_file_id BIGINT,design_source_json VARCHAR(1000),parent_film_id BIGINT,status VARCHAR(24),lock_version INT DEFAULT 0,create_by VARCHAR(64),create_time DATETIME(3),update_by VARCHAR(64),update_time DATETIME(3))");
        db.execute("CREATE TABLE style(style_id BIGINT PRIMARY KEY,style_no VARCHAR(64),name VARCHAR(100),color_no VARCHAR(100),ink_no VARCHAR(100),ink_material_id BIGINT,print_side VARCHAR(20), print_options JSON NULL,finish VARCHAR(100),mesh INT,status VARCHAR(24),product_id BIGINT,lock_version INT DEFAULT 0,update_by VARCHAR(64),update_time DATETIME(3))");
        db.execute("CREATE TABLE film_style_rel(film_id BIGINT REFERENCES film(film_id),style_id BIGINT REFERENCES style(style_id),create_by VARCHAR(64),create_time DATETIME(3),PRIMARY KEY(film_id,style_id))");
        db.update("INSERT INTO film(film_id,film_no,name,design_file_id,status) VALUES(1,'FL1','测试档案',101,'ACTIVE')");
        db.update("INSERT INTO style(style_id,style_no,name,color_no,status) VALUES(11,'ST11','原样式','RED','ACTIVE'),(12,'ST12','替代样式','BLUE','ACTIVE')");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(1,11)");
        var query = spy(new FilmQuery(db));
        doReturn(List.of(1L)).when(query).selfAndDescendants(1);
        issueStyles = spy(new StyleDeletionRepository(db));
        // H2不支持MySQL FOR SHARE，仅在此适配为更强的FOR UPDATE锁；MySQL临时表测试执行原共享锁SQL。
        doAnswer(call -> h2LockedStatuses(call.getArgument(0))).when(issueStyles).lockStatuses(anyCollection());
        issueFilms = spy(new FilmStyleImpactRepository(db));
        var numbers = mock(RedisSequenceService.class);
        var serial = new AtomicInteger();
        when(numbers.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenAnswer(call -> call.getArgument(1) + String.valueOf(serial.incrementAndGet()));
        service = new FilmCopyLifecycleService(query, issueFilms, issueStyles,
                new FilmCopyLifecycleRepository(db), new FilmCopyLifecycleQuery(db),
                new FilmRequestRepository(db),
                new MaintenanceAuditRepository(db), numbers, mock(FilmVersionService.class),
                mock(ISysAttachmentService.class), mock(EngineeringStorageLocationQuery.class));
    }

    Map<Long, String> h2LockedStatuses(Collection<Long> ids) {
        var sorted = new TreeSet<>(ids);
        var result = new LinkedHashMap<Long, String>();
        if (!sorted.isEmpty()) for (var row : db.queryForList("SELECT style_id,status FROM style WHERE style_id IN ("
                + FilmQuery.marks(sorted.size()) + ") ORDER BY style_id FOR UPDATE", sorted.toArray()))
            result.put(((Number) row.get("style_id")).longValue(), row.get("status").toString());
        return result;
    }

    Map<String, Object> issue(String operation) {
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("issue-concurrent");
            return tx.execute(s -> service.issue(1, new FilmCommands.Issue(BigDecimal.ONE, "张", null, null, operation)));
        }
    }

    @Test
    void disableFinishingDuringTheStyleLockWaitBlocksTheNewIssue() throws Exception {
        waitForWriter(false);
    }

    @Test
    void rebindFinishingDuringTheStyleLockWaitRequiresFreshPlanning() throws Exception {
        waitForWriter(true);
    }

    void waitForWriter(boolean rebind) throws Exception {
        setupIssue();
        var executor = Executors.newFixedThreadPool(2);
        var stylesHeld = new CountDownLatch(1);
        var issueWaiting = new CountDownLatch(1);
        var finishWriter = new CountDownLatch(1);
        doAnswer(call -> { issueWaiting.countDown(); return h2LockedStatuses(call.getArgument(0)); })
                .when(issueStyles).lockStatuses(anyCollection());
        try {
            var writer = executor.submit(() -> tx.execute(s -> {
                var root = new StyleDeletionRepository(db);
                var style = root.lock(11, rebind ? List.of(12L) : List.of());
                stylesHeld.countDown();
                try { assertTrue(finishWriter.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { throw new RuntimeException(e); }
                new FilmStyleImpactRepository(db).lock(List.of(1L));
                root.disable(style, "disable-concurrent");
                if (rebind) new FilmStyleImpactRepository(db).rebind(1, 11, 12, "disable-concurrent");
                return true;
            }));
            assertTrue(stylesHeld.await(5, TimeUnit.SECONDS));
            var request = executor.submit(() -> assertThrows(BusinessException.class, () -> issue("blocked-by-writer")));
            assertTrue(issueWaiting.await(5, TimeUnit.SECONDS));
            finishWriter.countDown();
            assertTrue(writer.get(8, TimeUnit.SECONDS));
            var error = request.get(8, TimeUnit.SECONDS);
            assertEquals(rebind ? 409 : 422, error.getCode());
            if (!rebind) assertTrue(error.getMessage().contains("ST11"));
            for (String table : List.of("biz_request", "film_copy", "film_copy_style", "engineering_resource_maintenance"))
                assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class));
            if (rebind) {
                var retry = issue("fresh-after-rebind");
                long copy = ((Number) ((List<?>) retry.get("copyIds")).getFirst()).longValue();
                assertEquals(List.of(12L), new FilmCopyLifecycleQuery(db).styleIds(copy));
            }
        } finally { finishWriter.countDown(); executor.shutdownNow(); }
    }

    @Test
    void issueFinishesBeforeWaitingDisableWithoutAReverseLockCycle() throws Exception {
        setupIssue();
        var executor = Executors.newFixedThreadPool(2);
        var filmsHeld = new CountDownLatch(1);
        var finishIssue = new CountDownLatch(1);
        var disableStarted = new CountDownLatch(1);
        doAnswer(call -> {
            call.callRealMethod();
            filmsHeld.countDown();
            assertTrue(finishIssue.await(5, TimeUnit.SECONDS));
            return null;
        }).when(issueFilms).lock(anyCollection());
        try {
            var request = executor.submit(() -> issue("issue-wins"));
            assertTrue(filmsHeld.await(5, TimeUnit.SECONDS));
            var disable = executor.submit(() -> tx.execute(s -> {
                disableStarted.countDown();
                var root = new StyleDeletionRepository(db);
                var style = root.lock(11, List.of());
                new FilmStyleImpactRepository(db).lock(List.of(1L));
                root.disable(style, "later-disable");
                return true;
            }));
            assertTrue(disableStarted.await(5, TimeUnit.SECONDS));
            finishIssue.countDown();
            var issued = request.get(8, TimeUnit.SECONDS);
            assertTrue(disable.get(8, TimeUnit.SECONDS));
            assertEquals("DISABLED", db.queryForObject("SELECT status FROM style WHERE style_id=11", String.class));
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM biz_request", Integer.class));
            long copy = ((Number) ((List<?>) issued.get("copyIds")).getFirst()).longValue();
            var frozen = DisableImpactSupport.parse(new FilmCopyLifecycleQuery(db).copy(copy).get("contentSnapshot"));
            assertEquals("ST11", frozen.path("styles").get(0).path("styleNo").asText());
        } finally { finishIssue.countDown(); executor.shutdownNow(); }
    }

    @Test
    void twoSimultaneousIssueReplaysCreateOnlyOneRequestAndOnePiece() throws Exception {
        setupIssue();
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        Callable<Map<String, Object>> operation = () -> { assertTrue(start.await(5, TimeUnit.SECONDS)); return issue("same-issue"); };
        try {
            var one = executor.submit(operation);
            var two = executor.submit(operation);
            start.countDown();
            assertEquals(((Number) one.get(8, TimeUnit.SECONDS).get("requestId")).longValue(),
                    ((Number) two.get(8, TimeUnit.SECONDS).get("requestId")).longValue());
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM biz_request", Integer.class));
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM film_copy", Integer.class));
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM engineering_resource_maintenance WHERE resource_type='FILM_COPY'", Integer.class));
        } finally { start.countDown(); executor.shutdownNow(); }
    }
}
