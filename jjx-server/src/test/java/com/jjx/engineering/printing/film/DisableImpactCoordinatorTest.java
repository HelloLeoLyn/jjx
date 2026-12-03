package com.jjx.engineering.printing.film;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;

import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.*;

/** 独立H2事务库验证并发幂等及新增对象提供者；不是生产库运行态验收。 */
@Timeout(15)
class DisableImpactCoordinatorTest {
    JdbcTemplate db;
    TransactionTemplate tx;
    DisableImpactCoordinator coordinator;
    DisableImpactCoordinator.Root root;

    @BeforeEach
    void setup() {
        var ds =
                new DriverManagerDataSource(
                        "jdbc:h2:mem:impact_"
                                + UUID.randomUUID()
                                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000",
                        "sa",
                        "");
        db = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        db.execute("CREATE TABLE document(id BIGINT PRIMARY KEY,status VARCHAR(24),revision INT)");
        db.update("INSERT INTO document VALUES(1,'ACTIVE',0),(2,'ACTIVE',0)");
        db.execute(
                "CREATE TABLE engineering_resource_maintenance(id BIGINT AUTO_INCREMENT PRIMARY"
                    + " KEY,resource_type VARCHAR(32),resource_id BIGINT,action_type"
                    + " VARCHAR(32),before_status VARCHAR(24),after_status VARCHAR(24),description"
                    + " VARCHAR(500),operator VARCHAR(64),request_id VARCHAR(64)"
                    + " UNIQUE,request_hash CHAR(64),batch_request_id VARCHAR(64),result_snapshot"
                    + " VARCHAR(10000))");
        root =
                new DisableImpactCoordinator.Root() {
                    public DisableImpactCoordinator.Source load(long id) {
                        var row = db.queryForMap("SELECT * FROM document WHERE id=?", id);
                        return new DisableImpactCoordinator.Source(
                                "DOCUMENT",
                                id,
                                "DOC" + id,
                                ((Number) row.get("revision")).intValue(),
                                (String) row.get("status"),
                                null);
                    }

                    public DisableImpactCoordinator.Source lock(long id, Collection<Long> targets) {
                        db.queryForList("SELECT id FROM document WHERE id=? FOR UPDATE", id);
                        return load(id);
                    }

                    public void disable(DisableImpactCoordinator.Source source, String user) {
                        db.update(
                                "UPDATE document SET status='DISABLED',revision=revision+1 WHERE"
                                    + " id=?",
                                source.id());
                    }
                };
        coordinator = new DisableImpactCoordinator(new MaintenanceAuditRepository(db));
    }

    @AfterEach
    void cleanup() {
        db.execute("DROP ALL OBJECTS");
        db.execute("SHUTDOWN");
    }

    DisableImpactCoordinator.Apply input(String key, String reason) {
        return new DisableImpactCoordinator.Apply(key, 0, reason, List.of());
    }

    Map<String, Object> run(
            long id, DisableImpactCoordinator.Apply input, List<DisableImpactProvider> providers) {
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("concurrent-test");
            return tx.execute(s -> coordinator.apply(root, id, input, providers));
        }
    }

    @Test
    void simultaneousIdenticalRequestsCommitOnceAndReturnSameReceipt() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try {
            Callable<Map<String, Object>> call =
                    () -> {
                        ready.countDown();
                        assertTrue(start.await(5, TimeUnit.SECONDS));
                        return run(1, input("same", "原因"), List.of());
                    };
            var first = executor.submit(call);
            var second = executor.submit(call);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            var one = first.get(8, TimeUnit.SECONDS);
            var two = second.get(8, TimeUnit.SECONDS);
            assertEquals(
                    DisableImpactSupport.parse(MaintenanceAuditRepository.json(one)),
                    DisableImpactSupport.parse(MaintenanceAuditRepository.json(two)));
            assertEquals(
                    1,
                    db.queryForObject(
                            "SELECT COUNT(*) FROM engineering_resource_maintenance",
                            Integer.class));
            assertEquals(
                    1,
                    db.queryForObject("SELECT revision FROM document WHERE id=1", Integer.class));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void reusedRequestAcrossDifferentRootsConflictsAndLosingWriteRollsBack() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var results = new ArrayList<Future<Boolean>>();
            for (long id : List.of(1L, 2L)) {
                final long current = id;
                results.add(
                        executor.submit(
                                () -> {
                                    assertTrue(start.await(5, TimeUnit.SECONDS));
                                    try {
                                        run(current, input("collision", "原因"), List.of());
                                        return true;
                                    } catch (BusinessException e) {
                                        assertEquals(409, e.getCode());
                                        return false;
                                    }
                                }));
            }
            start.countDown();
            int successes = 0;
            for (var result : results) if (result.get(8, TimeUnit.SECONDS)) successes++;
            assertEquals(1, successes);
            assertEquals(
                    1,
                    db.queryForObject(
                            "SELECT COUNT(*) FROM document WHERE status='DISABLED'",
                            Integer.class));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void additionalProviderNeedsNoCoordinatorBranchAndAuditsBeforeAfter() {
        var provider =
                new DisableImpactProvider() {
                    public String type() {
                        return "OTHER";
                    }

                    public String label() {
                        return "其它对象";
                    }

                    public List<Map<String, Object>> preview(
                            DisableImpactCoordinator.Source source) {
                        return List.of(
                                Map.of(
                                        "id",
                                        66L,
                                        "no",
                                        "X66",
                                        "editable",
                                        true,
                                        "allowedActions",
                                        List.of("KEEP"),
                                        "recommended",
                                        "KEEP"));
                    }
                };
        var result = run(1, input("extension", "原因"), List.of(provider));
        assertEquals("DOCUMENT", result.get("resourceType"));
        assertEquals(1, ((List<?>) result.get("items")).size());
        assertEquals(
                2,
                db.queryForObject(
                        "SELECT COUNT(*) FROM engineering_resource_maintenance WHERE"
                            + " batch_request_id='extension'",
                        Integer.class));
        assertTrue(
                db.queryForObject(
                                "SELECT result_snapshot FROM engineering_resource_maintenance WHERE"
                                    + " resource_type='OTHER'",
                                String.class)
                        .contains("before"));
    }
}
