package com.jjx.engineering.printing.film;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** MySQL连接内临时表遮蔽正式表；实际事务验证，不改正式业务数据。树遍历用固定单叶夹具避免临时表递归限制。 */
@EnabledIfEnvironmentVariable(named = "JJX_FILM_LIFECYCLE_MYSQL_TEST", matches = "1")
class FilmCopyLifecycleTransactionTest {
    SingleConnectionDataSource ds;
    JdbcTemplate db;
    TransactionTemplate tx;
    FilmCopyLifecycleService service;
    FilmCopyLifecycleQuery query;
    FilmPlateService plates;
    org.mockito.MockedStatic<SecurityUtils> security;

    @BeforeEach
    void setup() throws Exception {
        ds =
                new SingleConnectionDataSource(
                        DriverManager.getConnection(
                                "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                                System.getenv().getOrDefault("DB_USER", "root"),
                                System.getenv().getOrDefault("DB_PASS", "123456")),
                        true);
        db = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        db.execute(
                "CREATE TEMPORARY TABLE film(film_id BIGINT AUTO_INCREMENT PRIMARY KEY,film_no"
                    + " VARCHAR(64) UNIQUE,name VARCHAR(100),design_file_id"
                    + " BIGINT,design_source_json JSON,parent_film_id BIGINT,status"
                    + " VARCHAR(24),lock_version INT DEFAULT 0,create_by VARCHAR(64),create_time"
                    + " DATETIME(3),update_by VARCHAR(64),update_time DATETIME(3)) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE style(style_id BIGINT PRIMARY KEY,style_no VARCHAR(64),name"
                    + " VARCHAR(100),color_no VARCHAR(100),ink_no VARCHAR(100),ink_material_id"
                    + " BIGINT,print_side VARCHAR(20),finish VARCHAR(100),mesh INT,status"
                    + " VARCHAR(24)) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE film_style_rel(film_id BIGINT,style_id BIGINT,create_by"
                    + " VARCHAR(64),create_time DATETIME(3),PRIMARY KEY(film_id,style_id))"
                    + " ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE biz_request(request_id BIGINT AUTO_INCREMENT PRIMARY"
                    + " KEY,request_no VARCHAR(64) UNIQUE,biz_type VARCHAR(40),biz_id"
                    + " BIGINT,quantity DECIMAL(18,4),unit VARCHAR(20),due_date DATE,status"
                    + " VARCHAR(24),remark VARCHAR(500),lock_version INT DEFAULT 0,create_by"
                    + " VARCHAR(64),create_time DATETIME(3),update_by VARCHAR(64),update_time"
                    + " DATETIME(3)) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE film_copy(copy_id BIGINT AUTO_INCREMENT PRIMARY KEY,copy_no"
                    + " VARCHAR(64) UNIQUE,film_id BIGINT,request_id BIGINT,parent_copy_id"
                    + " BIGINT,design_file_id BIGINT,design_source_json JSON,status"
                    + " VARCHAR(24),location VARCHAR(200),size VARCHAR(100),material"
                    + " VARCHAR(200),thickness_mm DECIMAL(10,3),lock_version INT DEFAULT"
                    + " 0,content_snapshot JSON,received_time DATETIME(3),create_by"
                    + " VARCHAR(64),create_time DATETIME(3),update_by VARCHAR(64),update_time"
                    + " DATETIME(3)) ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE film_copy_style(copy_id BIGINT,style_id BIGINT,create_by"
                    + " VARCHAR(64),create_time DATETIME(3),PRIMARY KEY(copy_id,style_id))"
                    + " ENGINE=InnoDB");
        db.execute(
                "CREATE TEMPORARY TABLE engineering_resource_maintenance(maintenance_id BIGINT"
                    + " AUTO_INCREMENT PRIMARY KEY,resource_type VARCHAR(20),resource_id"
                    + " BIGINT,action_type VARCHAR(20),before_status VARCHAR(24),after_status"
                    + " VARCHAR(24),description VARCHAR(500),operator VARCHAR(64),operate_time"
                    + " DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3),request_id VARCHAR(64)"
                    + " UNIQUE,request_hash CHAR(64),batch_request_id VARCHAR(64),result_snapshot"
                    + " JSON) ENGINE=InnoDB");
        db.update(
                "INSERT INTO film(film_id,film_no,name,design_file_id,status)"
                    + " VALUES(1,'FL1','面板',101,'ACTIVE'),(9,'FL9','另一档案',109,'ACTIVE')");
        db.update(
                "INSERT INTO style(style_id,style_no,name,color_no,status)"
                    + " VALUES(11,'ST11','原样式','RED','ACTIVE'),(12,'ST12','第二样式','BLUE','ACTIVE')");
        db.update("INSERT INTO film_style_rel(film_id,style_id) VALUES(1,11),(1,12),(9,11)");
        var films = spy(new FilmQuery(db));
        doReturn(List.of(1L)).when(films).selfAndDescendants(1);
        doReturn(List.of(9L)).when(films).selfAndDescendants(9);
        var sequence = mock(RedisSequenceService.class);
        var serial = new AtomicInteger();
        when(sequence.generateBusinessNumberByType(anyString(), anyString(), anyString(), anyInt()))
                .thenAnswer(call -> call.getArgument(1) + String.valueOf(serial.incrementAndGet()));
        query = new FilmCopyLifecycleQuery(db);
        service =
                new FilmCopyLifecycleService(
                        films,
                        new FilmStyleImpactRepository(db),
                        new FilmCopyLifecycleRepository(db),
                        query,
                        new FilmRequestRepository(db),
                        new FilmSplitRepository(db),
                        new MaintenanceAuditRepository(db),
                        sequence);
        plates =
                new FilmPlateService(
                        new FilmEngineeringQuery(db),
                        mock(FilmEngineeringRepository.class),
                        mock(FilmEngineeringService.class),
                        new ObjectMapper());
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("lifecycle-test");
    }

    @AfterEach
    void cleanup() {
        if (security != null) security.close();
        if (ds != null) ds.destroy();
    }

    Map<String, Object> issue(int quantity, String operation) {
        return tx.execute(
                s ->
                        service.issue(
                                1,
                                new FilmCommands.Issue(
                                        BigDecimal.valueOf(quantity),
                                        "张",
                                        null,
                                        "测试申请",
                                        operation)));
    }

    List<Long> ids(Map<String, Object> issue) {
        return ((List<?>) issue.get("copyIds"))
                .stream().map(n -> ((Number) n).longValue()).toList();
    }

    long request(Map<String, Object> issue) {
        return ((Number) issue.get("requestId")).longValue();
    }

    FilmCommands.CopyInput input(long id) {
        var row = query.copy(id);
        return new FilmCommands.CopyInput(
                (String) row.get("copyNo"),
                "柜A",
                "100x200",
                "PET",
                new BigDecimal("0.125"),
                id,
                ((Number) row.get("revision")).intValue());
    }

    Map<String, Object> receive(long request, List<Long> ids, String operation) {
        return tx.execute(
                s ->
                        service.receive(
                                1,
                                request,
                                new FilmCommands.Receive(
                                        null, ids.stream().map(this::input).toList(), operation)));
    }

    Map<String, Object> action(long id, String action, String operation) {
        return tx.execute(
                s ->
                        service.action(
                                id,
                                new FilmCommands.CopyAction(
                                        action,
                                        ((Number) query.copy(id).get("revision")).intValue(),
                                        "测试原因",
                                        operation)));
    }

    @Test
    void requestThreeCreatesThreeStableIdentitiesAndNoneAreUsable() {
        var issued = issue(3, "request-three");
        assertEquals(3, ids(issued).size());
        for (long id : ids(issued)) {
            assertEquals("REQUESTED", query.copy(id).get("status"));
            assertEquals(List.of(11L, 12L), query.styleIds(id));
            assertEquals(1, query.events(id).size());
        }
        assertTrue(plates.availableCopies(Set.of(11L, 12L)).isEmpty());
        assertEquals(3, ((List<?>) service.pending(1, request(issued)).get("copies")).size());
    }

    @Test
    void copyCountIncludesRequestedAndTerminalRecordsAndMatchesFilteredList() {
        var issued = issue(3, "count-all");
        var films = new FilmQuery(db);
        assertEquals(3, films.copyCounts(List.of(1L)).get(1L));
        assertEquals(3L, films.copyCountAll(null, null, 1L));
        receive(request(issued), List.of(ids(issued).getFirst()), "count-receive");
        action(ids(issued).getFirst(), "DESTROY", "count-destroy");
        action(ids(issued).get(1), "CANCEL", "count-cancel");
        assertEquals(3, films.copyCounts(List.of(1L)).get(1L));
        assertEquals(3L, films.copyCountAll(null, null, 1L));
        assertEquals(3, films.copies(null, null, 1L, 20, 0).size());
        assertEquals(Set.of("REQUESTED", "CANCELLED", "DESTROYED"),
                new HashSet<>(films.copies(null, null, 1L, 20, 0).stream().map(row -> row.get("status")).toList()));
    }

    @Test
    void copyListAndPaginationTotalUseExactArchiveWithOptionalExistingFilters() {
        issue(3, "filter-one");
        tx.execute(s -> service.issue(9,
                new FilmCommands.Issue(BigDecimal.ONE, "张", null, null, "filter-nine")));
        var films = new FilmQuery(db);
        assertEquals(Map.of(1L, 3, 9L, 1), films.copyCounts(List.of(1L, 9L)));
        assertEquals(4L, films.copyCountAll(null, null, null));
        assertEquals(1L, films.copyCountAll(null, null, 9L));
        var page1 = films.copies(null, null, 1L, 2, 0);
        var page2 = films.copies(null, null, 1L, 2, 2);
        assertEquals(2, page1.size());
        assertEquals(1, page2.size());
        assertNotEquals(page1.getFirst().get("copyId"), page2.getFirst().get("copyId"));
        assertTrue(page1.stream().allMatch(row -> Long.valueOf(1).equals(row.get("filmId"))));
        assertTrue(page2.stream().allMatch(row -> Long.valueOf(1).equals(row.get("filmId"))));
        assertEquals(3L, films.copyCountAll("面板", "REQUESTED", 1L));
        assertEquals(0L, films.copyCountAll("面板", "REQUESTED", 9L));
        assertTrue(films.copies("面板", "REQUESTED", 9L, 20, 0).isEmpty());
        assertEquals(0L, films.copyCountAll(null, null, 999L));
        assertTrue(films.copies(null, null, 999L, 20, 0).isEmpty());
    }

    @Test
    void partialReceiptUpdatesExistingRowsAndCancelRemainderClosesRequest() {
        var issued = issue(3, "partial");
        var ids = ids(issued);
        var original = ids.stream().map(id -> query.copy(id).get("copyNo")).toList();
        var received = receive(request(issued), ids.subList(0, 2), "receive-two");
        assertEquals("PARTIAL", received.get("status"));
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM film_copy", Integer.class));
        assertEquals(original, ids.stream().map(id -> query.copy(id).get("copyNo")).toList());
        assertEquals("REQUESTED", query.copy(ids.get(2)).get("status"));
        assertEquals(2, query.events(ids.get(0)).size());
        action(ids.get(2), "CANCEL", "cancel-third");
        assertEquals("CLOSED", query.request(request(issued)).get("status"));
        assertEquals("CANCELLED", query.copy(ids.get(2)).get("status"));
        assertEquals(Set.of(11L, 12L), plates.availableCopies(Set.of(11L, 12L)));
    }

    @Test
    void cancellingAllPreservesRowsAndMarksRequestCancelled() {
        var issued = issue(2, "all-cancel");
        for (long id : ids(issued)) action(id, "CANCEL", "cancel-" + id);
        assertEquals("CANCELLED", query.request(request(issued)).get("status"));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM film_copy", Integer.class));
    }

    @Test
    void replayIssueReceiptAndActionDoesNotRepeatMutations() {
        var first = issue(2, "same-issue");
        var again = issue(2, "same-issue");
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM film_copy", Integer.class));
        assertEquals(
                ((Number) first.get("requestId")).longValue(),
                ((Number) again.get("requestId")).longValue());
        var receiptInput =
                new FilmCommands.Receive(
                        null, List.of(input(ids(first).getFirst())), "same-receipt");
        tx.execute(s -> service.receive(1, request(first), receiptInput));
        tx.execute(s -> service.receive(1, request(first), receiptInput));
        assertEquals(2, query.events(ids(first).getFirst()).size());
        long last = ids(first).get(1);
        var cancel = new FilmCommands.CopyAction("CANCEL", 0, "原因", "same-cancel");
        tx.execute(s -> service.action(last, cancel));
        tx.execute(s -> service.action(last, cancel));
        assertEquals(2, query.events(last).size());
        assertEquals(
                409, assertThrows(BusinessException.class, () -> issue(3, "same-issue")).getCode());
    }

    @Test
    void auditFailureRollsBackEntireRequestAndAllPieces() {
        db.execute("ALTER TABLE engineering_resource_maintenance MODIFY resource_type VARCHAR(1)");
        assertThrows(
                org.springframework.dao.DataAccessException.class, () -> issue(3, "fail-issue"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM film_copy", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM biz_request", Integer.class));
    }

    @Test
    void auditFailureRollsBackReceiptAndProgress() {
        var issued = issue(2, "before-failure");
        db.execute(
                "ALTER TABLE engineering_resource_maintenance ADD CONSTRAINT reject_receive"
                    + " CHECK(action_type<>'RECEIVE')");
        assertThrows(
                org.springframework.dao.DataAccessException.class,
                () -> receive(request(issued), ids(issued), "fail-receive"));
        for (long id : ids(issued)) assertEquals("REQUESTED", query.copy(id).get("status"));
        assertEquals("PENDING", query.request(request(issued)).get("status"));
    }

    @Test
    void malformedForeignDuplicateAndStaleReceiptAreRejected() {
        var one = issue(2, "one");
        var two = issue(1, "two");
        long id = ids(one).getFirst();
        assertThrows(
                BusinessException.class, () -> receive(request(one), ids(two), "wrong-request"));
        assertThrows(
                BusinessException.class, () -> receive(request(one), List.of(id, id), "duplicate"));
        var stale = new FilmCommands.CopyInput(null, "", null, null, null, id, 99);
        assertEquals(
                409,
                assertThrows(
                                BusinessException.class,
                                () ->
                                        tx.execute(
                                                s ->
                                                        service.receive(
                                                                1,
                                                                request(one),
                                                                new FilmCommands.Receive(
                                                                        null,
                                                                        List.of(stale),
                                                                        "stale"))))
                        .getCode());
        assertThrows(
                BusinessException.class,
                () ->
                        tx.execute(
                                s ->
                                        service.receive(
                                                9,
                                                request(one),
                                                new FilmCommands.Receive(
                                                        null,
                                                        List.of(input(id)),
                                                        "foreign-film"))));
        assertEquals("REQUESTED", query.copy(id).get("status"));
    }

    @Test
    void pendingCannotBeArchivedDestroyedOrSplitAndTerminalCannotBeReceived() {
        var issued = issue(1, "pending-guards");
        long id = ids(issued).getFirst();
        for (String action : List.of("ARCHIVE", "DESTROY"))
            assertThrows(BusinessException.class, () -> action(id, action, "invalid-" + action));
        assertThrows(
                BusinessException.class,
                () ->
                        tx.execute(
                                s ->
                                        service.split(
                                                1,
                                                id,
                                                new FilmCommands.Split(
                                                        List.of(
                                                                new FilmCommands.SplitChild(
                                                                        "子片",
                                                                        201L,
                                                                        null,
                                                                        List.of(11L))),
                                                        0,
                                                        "bad-split"))));
        action(id, "CANCEL", "cancel");
        assertThrows(
                BusinessException.class,
                () -> receive(request(issued), List.of(id), "cancelled-receive"));
    }

    @Test
    void frozenContentSurvivesLaterStyleAndDesignChanges() {
        var issued = issue(1, "frozen");
        long id = ids(issued).getFirst();
        var frozen = DisableImpactSupport.parse(query.copy(id).get("contentSnapshot"));
        db.update("UPDATE style SET name='后来改名' WHERE style_id=11");
        db.update("UPDATE film SET design_file_id=999 WHERE film_id=1");
        receive(request(issued), List.of(id), "frozen-receive");
        assertEquals(frozen, DisableImpactSupport.parse(query.copy(id).get("contentSnapshot")));
        assertEquals(101, frozen.path("designFileId").asInt());
    }

    @Test
    void legacyPendingIsExplicitAndOnlyCapturesContentOnReceiptConfirmation() {
        db.update(
                "INSERT INTO biz_request(request_id,request_no,biz_type,biz_id,quantity,status)"
                    + " VALUES(70,'OLD70','PRINT_FILM',1,1,'PENDING')");
        db.update(
                "INSERT INTO film_copy(copy_id,copy_no,film_id,request_id,status)"
                    + " VALUES(80,'FC-MIG435-70-1',1,70,'REQUESTED')");
        var pending = (Map<?, ?>) ((List<?>) service.pending(1, 70).get("copies")).getFirst();
        assertEquals(true, pending.get("legacySnapshotMissing"));
        receive(70, List.of(80L), "legacy-confirm");
        assertEquals(
                "LEGACY_RECEIPT_CONFIRMATION",
                DisableImpactSupport.parse(query.copy(80).get("contentSnapshot"))
                        .path("origin")
                        .asText());
        assertEquals(1, query.events(80).size());
    }

    @Test
    void archiveDestroyKeepReceiptCountsAndAppendHistory() {
        var issued = issue(1, "physical");
        long id = ids(issued).getFirst();
        receive(request(issued), List.of(id), "arrived");
        action(id, "ARCHIVE", "archive");
        assertTrue(plates.availableCopies(Set.of(11L)).isEmpty());
        action(id, "DESTROY", "destroy");
        assertEquals("DONE", query.request(request(issued)).get("status"));
        assertEquals(
                List.of("REQUEST", "RECEIVE", "ARCHIVE", "DESTROY"),
                query.events(id).stream().map(e -> e.get("action")).toList());
        assertThrows(BusinessException.class, () -> action(id, "DESTROY", "twice"));
    }

    @Test
    void splitCreatesLinkedChildHistoryAndPreventsReusingRemovedCoverage() {
        var issued = issue(1, "split-source");
        long id = ids(issued).getFirst();
        receive(request(issued), List.of(id), "split-arrived");
        var result =
                tx.execute(
                        s ->
                                service.split(
                                        1,
                                        id,
                                        new FilmCommands.Split(
                                                List.of(
                                                        new FilmCommands.SplitChild(
                                                                "子档案", 201L, null, List.of(11L))),
                                                1,
                                                "split-one")));
        long child = ((Number) ((List<?>) result.get("childCopyIds")).getFirst()).longValue();
        assertEquals("REMAINING", query.copy(id).get("status"));
        assertEquals(List.of(12L), query.styleIds(id));
        assertEquals(id, ((Number) query.copy(child).get("parentCopyId")).longValue());
        assertEquals("SPLIT_IN", query.events(child).getFirst().get("action"));
        var timeline = service.timeline(child);
        assertEquals(id, ((Number) ((Map<?, ?>) timeline.get("parent")).get("copyId")).longValue());
        assertThrows(
                BusinessException.class,
                () ->
                        tx.execute(
                                s ->
                                        service.split(
                                                1,
                                                id,
                                                new FilmCommands.Split(
                                                        List.of(
                                                                new FilmCommands.SplitChild(
                                                                        "重复",
                                                                        202L,
                                                                        null,
                                                                        List.of(11L))),
                                                        2,
                                                        "reuse-style"))));
        tx.execute(
                s ->
                        service.split(
                                1,
                                id,
                                new FilmCommands.Split(
                                        List.of(
                                                new FilmCommands.SplitChild(
                                                        "余片", 202L, null, List.of(12L))),
                                        2,
                                        "split-rest")));
        assertEquals("EXHAUSTED", query.copy(id).get("status"));
    }

    @Test
    void quantityMustBeWholeAndCallerMustBeKnown() {
        for (var amount : List.of(new BigDecimal("1.5"), BigDecimal.ZERO, new BigDecimal("5001")))
            assertThrows(
                    BusinessException.class,
                    () ->
                            tx.execute(
                                    s ->
                                            service.issue(
                                                    1,
                                                    new FilmCommands.Issue(
                                                            amount,
                                                            "张",
                                                            null,
                                                            null,
                                                            "bad-" + amount))));
        security.when(SecurityUtils::getUsername).thenReturn(null);
        assertEquals(
                403, assertThrows(BusinessException.class, () -> issue(1, "anonymous")).getCode());
    }
}
