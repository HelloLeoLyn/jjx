package com.jjx.engineering.printing.film;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;

import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.*;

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
                "CREATE TABLE biz_request(request_id BIGINT PRIMARY KEY,request_no"
                    + " VARCHAR(64),biz_type VARCHAR(40),biz_id BIGINT,quantity"
                    + " DECIMAL(18,4),status VARCHAR(24),lock_version INT DEFAULT 0,update_by"
                    + " VARCHAR(64),update_time DATETIME(3))");
        db.execute(
                "CREATE TABLE film_copy(copy_id BIGINT PRIMARY KEY,copy_no VARCHAR(64),film_id"
                    + " BIGINT,request_id BIGINT,parent_copy_id BIGINT,design_file_id BIGINT,status"
                    + " VARCHAR(24),location VARCHAR(200),size VARCHAR(100),material"
                    + " VARCHAR(200),thickness_mm DECIMAL(10,3),lock_version INT DEFAULT"
                    + " 0,content_snapshot VARCHAR(10000),received_time DATETIME(3),create_time"
                    + " DATETIME(3),update_by VARCHAR(64),update_time DATETIME(3))");
        db.execute(
                "CREATE TABLE film_copy_style(copy_id BIGINT,style_id BIGINT,PRIMARY"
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
        db.update("INSERT INTO film_copy_style VALUES(1,11)");
        service =
                new FilmCopyLifecycleService(
                        mock(FilmQuery.class),
                        mock(FilmStyleImpactRepository.class),
                        new FilmCopyLifecycleRepository(db),
                        new FilmCopyLifecycleQuery(db),
                        new FilmRequestRepository(db),
                        new FilmSplitRepository(db),
                        new MaintenanceAuditRepository(db),
                        mock(RedisSequenceService.class));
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
}
