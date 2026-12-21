package com.jjx.sales.confirmation;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import static com.jjx.sales.confirmation.OrderConfirmation.*;
import com.jjx.sales.confirmation.OrderConfirmation.Record;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 独立H2真实事务验证领域规则；不启动服务、不写正式业务库。 */
class OrderConfirmationServiceTest {
    boolean mysql="1".equals(System.getenv("JJX_ORDER_CONFIRMATION_MYSQL"));
    SingleConnectionDataSource mysqlSource;
    JdbcTemplate db;TransactionTemplate tx;OrderConfirmationService service;
    ObjectMapper json=new ObjectMapper();
    org.mockito.MockedStatic<SecurityUtils> security;
    org.mockito.MockedStatic<StpUtil> permissions;
    @BeforeEach void setup() {
        var ds=new DriverManagerDataSource("jdbc:h2:mem:confirm_"+UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_UPPER=FALSE;DB_CLOSE_DELAY=-1","sa","");
        javax.sql.DataSource source=ds;
        if(mysql) {
            mysqlSource=new SingleConnectionDataSource("jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true",
                    System.getenv().getOrDefault("DB_USER","root"),System.getenv().getOrDefault("DB_PASS","123456"),true);
            source=mysqlSource;
        }
        db=new JdbcTemplate(source);tx=new TransactionTemplate(new DataSourceTransactionManager(source));
        create("CREATE TABLE sales_order(order_id BIGINT PRIMARY KEY,customer_id BIGINT,deleted INT DEFAULT 0,order_status INT,amount DECIMAL(12,2))");
        create("CREATE TABLE sales_order_product(id BIGINT PRIMARY KEY,order_id BIGINT,product_id BIGINT,product_code VARCHAR(50),product_name VARCHAR(50),work_spec_version_id BIGINT,specification VARCHAR(200),customer_material_no VARCHAR(200),customer_version VARCHAR(100),change_description VARCHAR(1000),quantity INT,unit_price DECIMAL(12,2))");
        create("CREATE TABLE product_work_spec_version(id BIGINT PRIMARY KEY,product_id BIGINT,version_no VARCHAR(20),status VARCHAR(30),deleted INT DEFAULT 0,published_at TIMESTAMP NULL)");
        create("CREATE TABLE product_work_spec_item(id BIGINT PRIMARY KEY,spec_version_id BIGINT,resource_type VARCHAR(30),source_id BIGINT,snapshot_json LONGTEXT,content_hash VARCHAR(64),sort_order INT DEFAULT 0)");
        create("CREATE TABLE sys_attachment(id BIGINT PRIMARY KEY,sha256 VARCHAR(64),biz_type VARCHAR(50),biz_id BIGINT,upload_state VARCHAR(20),file_type VARCHAR(50),deleted INT DEFAULT 0,version VARCHAR(50))");
        create("CREATE TABLE sales_order_confirmation(id BIGINT AUTO_INCREMENT PRIMARY KEY,order_id BIGINT,order_item_id BIGINT,customer_id BIGINT,product_id BIGINT,stage VARCHAR(32),record_json LONGTEXT,create_by VARCHAR(64),create_time TIMESTAMP,update_by VARCHAR(64),update_time TIMESTAMP)");
        create("CREATE TABLE sales_order_customer_receipt(id BIGINT AUTO_INCREMENT PRIMARY KEY,order_id BIGINT,confirmed_spec_versions LONGTEXT)");
        create("CREATE TABLE engineering_work_item(id BIGINT AUTO_INCREMENT PRIMARY KEY,item_type VARCHAR(16),status VARCHAR(16),product_id BIGINT,order_id BIGINT,order_item_id BIGINT,group_key VARCHAR(64),assignee_id BIGINT,assignee_name VARCHAR(64),assigned_by VARCHAR(64),assigned_time TIMESTAMP NULL,priority VARCHAR(16),expect_date DATE,spec_version_id BIGINT,confirmation_record_id BIGINT,basis_hash VARCHAR(64),customer_version VARCHAR(100),change_description VARCHAR(1000),history_record_id BIGINT,attachment_id BIGINT,urge_count INT DEFAULT 0,last_urge_time TIMESTAMP NULL,retry_count INT DEFAULT 0,last_error VARCHAR(500),last_retry_time TIMESTAMP NULL,close_reason VARCHAR(500),reopen_from_id BIGINT,complete_by VARCHAR(64),complete_time TIMESTAMP NULL,create_by VARCHAR(64),create_time TIMESTAMP,update_by VARCHAR(64),update_time TIMESTAMP,legacy_task_id BIGINT)");
        create("CREATE TABLE engineering_work_item_demand(id BIGINT AUTO_INCREMENT PRIMARY KEY,work_item_id BIGINT,order_id BIGINT,order_item_id BIGINT,confirmation_record_id BIGINT,spec_version_id BIGINT,basis_hash VARCHAR(64),customer_version VARCHAR(100),change_description VARCHAR(1000),expect_date DATE,status VARCHAR(16),reassess_result VARCHAR(32),close_reason VARCHAR(500),create_by VARCHAR(64),create_time TIMESTAMP,update_by VARCHAR(64),update_time TIMESTAMP,UNIQUE(work_item_id,order_item_id))");
        if(mysql) db.execute("ALTER TABLE sales_order_confirmation ADD image_attachment_id BIGINT GENERATED ALWAYS AS (CAST(NULLIF(JSON_UNQUOTE(JSON_EXTRACT(record_json,'$.image.attachmentId')),'null') AS UNSIGNED)) STORED");
        db.update("INSERT INTO sales_order(order_id,customer_id,order_status) VALUES(1,10,3),(2,10,3),(3,99,3)");
        db.update("INSERT INTO sales_order_product(id,order_id,product_id,work_spec_version_id,specification,customer_material_no,customer_version) VALUES(11,1,100,7,'10*20','C100','A'),(12,1,100,7,'10*20','C100','A'),(21,2,100,7,'10*20','C100','A'),(31,3,100,7,'10*20','C100','A')");
        db.update("INSERT INTO product_work_spec_version(id,product_id,version_no,status,published_at) VALUES(7,100,'V1.0','PUBLISHED','2026-12-01 10:00:00')");
        db.update("INSERT INTO product_work_spec_item(id,spec_version_id,resource_type,snapshot_json) VALUES(1,7,'DOCSET_JSON',?)","{\"product\":{\"specJson\":\"{\\\"width\\\":10}\"},\"spec\":{\"engineeringRequirements\":\"red\"},\"routing\":{\"rows\":[1,2]}}");
        db.update("INSERT INTO sys_attachment(id,sha256,biz_type,biz_id,upload_state,file_type,version) VALUES(50,?,'order_confirmation_item',11,'BOUND','image/png','V1')","a".repeat(64));
        var query=new OrderConfirmationQuery(db);
        service=new OrderConfirmationService(query,new OrderConfirmationRepository(db),
                new OrderConfirmationImageService(query,json),new ConfirmationFingerprint(json),json,workItems());
        security=mockStatic(SecurityUtils.class);security.when(SecurityUtils::getUsername).thenReturn("tester");
        permissions=mockStatic(StpUtil.class);
    }
    com.jjx.engineering.workitem.EngineeringWorkItemDispatcher workItems() {
        var resolver = mock(com.jjx.engineering.workitem.EngineeringWorkItemAssignmentResolver.class);
        when(resolver.resolve(org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(new com.jjx.engineering.workitem.EngineeringWorkItemAssignmentResolver.Assignment("ENGINEERING", null, null));
        return new com.jjx.engineering.workitem.EngineeringWorkItemDispatcher(
                new com.jjx.engineering.workitem.EngineeringWorkItemRepository(db),
                new com.jjx.engineering.workitem.EngineeringWorkItemQuery(db), resolver);
    }
    void create(String sql) { db.execute(mysql?sql.replace("CREATE TABLE ","CREATE TEMPORARY TABLE "):sql); }
    @AfterEach void close() {
        if(security!=null) security.close();if(permissions!=null) permissions.close();
        if(mysqlSource!=null) mysqlSource.destroy();
        else { db.execute("DROP ALL OBJECTS");db.execute("SHUTDOWN"); }
    }
    Assessment assess(long order,long item) { return tx.execute(s->service.assess(order,item,new Declaration("A",""))); }
    Record decide(long order,long item,Conclusion conclusion,Long history,long expected,String reason) {
        return tx.execute(s->service.decide(order,item,new Decision(conclusion,"A","",history,reason,expected)));
    }
    Record confirmedHistory() {
        Record decision=decide(1,11,Conclusion.NEW_DRAWING,null,0,"");
        Record image=tx.execute(s->service.confirmOrderImage(1,11,decision.id(),50));
        return tx.execute(s->service.customerConfirmed(1,11,image.id(),"客户邮件确认V1"));
    }
    @Test void firstProductRequiresConfirmationAndMissingDeclarationIsNotManualReview() {
        assertEquals(Suggestion.FIRST_CONFIRMATION,assess(1,11).suggestion());
        // dev-20261214-005：客户版本暂不启用，申报为空不再判未决。
        assertEquals(Suggestion.FIRST_CONFIRMATION,service.assess(1,11,null).suggestion());
        // dev-20261216-020：未绑定已发布版本但产品有规范时仍按当前规范判断，不阻断正式结论。
        db.update("UPDATE sales_order_product SET work_spec_version_id=NULL WHERE id=11");
        assertEquals(Suggestion.FIRST_CONFIRMATION,assess(1,11).suggestion());
        assertNotNull(decide(1,11,Conclusion.NEW_DRAWING,null,0,""));
    }
    private String sourceSnapshot(String sha) {
        return "[{\"itemId\":11,\"productId\":100,\"versionId\":20,\"versionNo\":\"V2.0\",\"versionStatus\":\"DRAFT\","
                + "\"confirmationImages\":[{\"attachmentId\":60,\"fileName\":\"cfm.png\",\"documentType\":\"ENG_CFM\","
                + "\"sha256\":\"" + sha + "\",\"version\":\"V2\"}]}]";
    }

    private void seedDraftSourceImage(String sha) {
        db.update("INSERT INTO product_work_spec_version(id,product_id,version_no,status,published_at) VALUES(20,100,'V2.0','DRAFT',NULL)");
        db.update("INSERT INTO sys_attachment(id,sha256,biz_type,biz_id,upload_state,file_type,deleted,version) "
                + "VALUES(60,?,'work_spec',100,'BOUND','image/png',0,'V2')", sha);
        db.update("INSERT INTO product_work_spec_item(id,spec_version_id,resource_type,snapshot_json) "
                        + "VALUES(2,20,'SPEC_JSON',?)",
                "{\"engineeringRequirements\":\"red\",\"draftAttachments\":[{\"attachmentId\":60,"
                        + "\"documentType\":\"ENG_CFM\",\"displayName\":\"cfm.png\","
                        + "\"sha256\":\"" + sha + "\",\"sortOrder\":0}]}");
        db.update("INSERT INTO sales_order_customer_receipt(order_id,confirmed_spec_versions) VALUES(1,?)",
                sourceSnapshot(sha));
    }

    @Test void sourceEngCfmImageIsOrderConfirmationImageAndNullImageHistoryIsReusable() {
        String sha = "d".repeat(64);
        seedDraftSourceImage(sha);
        Assessment assessment = assess(1, 11);
        assertEquals(Suggestion.FIRST_CONFIRMATION, assessment.suggestion());
        assertEquals(20L, assessment.basis().specVersionId());
        Record record = decide(1, 11, Conclusion.NEW_DRAWING, null, 0, "");
        Line line = service.summary(1).lines().stream().filter(l -> l.itemId() == 11).findFirst().orElseThrow();
        assertEquals(Flow.READY, line.flow());
        Record confirmed = tx.execute(s -> service.customerConfirmed(1, 11, record.id(), "客户确认"));
        assertEquals(Stage.CUSTOMER_CONFIRMED, confirmed.stage());
        assertTrue(confirmed.image() == null || confirmed.image().isNull());
        Assessment reusable = assess(2, 21);
        assertEquals(Suggestion.REUSABLE, reusable.suggestion());
        assertTrue(reusable.historyIds().contains(confirmed.id()));
        var history = (List<?>) service.history(2, 21, 1, 20).get("records");
        assertFalse(history.isEmpty());
        var firstHistory = (Map<?, ?>) history.getFirst();
        assertTrue((Boolean) firstHistory.get("imageValid"));
        assertEquals("V2.0", firstHistory.get("specVersionNo"));
        assertEquals("DRAFT", firstHistory.get("specVersionStatus"));
        Record reused = decide(2, 21, Conclusion.REUSE_HISTORY, confirmed.id(), 0, "");
        assertEquals(Stage.IMAGE_READY, reused.stage());
        assertTrue(reused.image() == null || reused.image().isNull());
        assertEquals(Flow.READY, service.summary(2).flow());
    }

    @Test void changedSourceEngCfmBlocksHistoryReuse() {
        String sha = "d".repeat(64);
        seedDraftSourceImage(sha);
        Record record = decide(1, 11, Conclusion.NEW_DRAWING, null, 0, "");
        Record confirmed = tx.execute(s -> service.customerConfirmed(1, 11, record.id(), "客户确认"));
        db.update("UPDATE sys_attachment SET sha256=? WHERE id=60", "b".repeat(64));
        Assessment assessment = assess(2, 21);
        assertTrue(assessment.historyIds().isEmpty());
        assertEquals(Suggestion.ENGINEERING_CHANGED, assessment.suggestion());
        assertThrows(BusinessException.class,
                () -> decide(2, 21, Conclusion.REUSE_HISTORY, confirmed.id(), 0, ""));
    }

    @Test void changedSignedSnapshotBlocksSourceHistoryReuse() {
        String sha = "d".repeat(64);
        seedDraftSourceImage(sha);
        Record record = decide(1, 11, Conclusion.NEW_DRAWING, null, 0, "");
        Record confirmed = tx.execute(s -> service.customerConfirmed(1, 11, record.id(), "客户确认"));
        db.update("UPDATE sales_order_customer_receipt SET confirmed_spec_versions=? WHERE order_id=1",
                sourceSnapshot("f".repeat(64)));
        Assessment assessment = assess(2, 21);
        assertTrue(assessment.historyIds().isEmpty());
        assertEquals(Suggestion.ENGINEERING_CHANGED, assessment.suggestion());
        assertThrows(BusinessException.class,
                () -> decide(2, 21, Conclusion.REUSE_HISTORY, confirmed.id(), 0, ""));
    }

    @Test void differentSourceVersionBlocksSourceHistoryReuse() {
        String sha = "d".repeat(64);
        seedDraftSourceImage(sha);
        Record record = decide(1, 11, Conclusion.NEW_DRAWING, null, 0, "");
        Record confirmed = tx.execute(s -> service.customerConfirmed(1, 11, record.id(), "客户确认"));
        db.update("INSERT INTO product_work_spec_version(id,product_id,version_no,status,published_at) "
                + "VALUES(21,100,'V2.1','DRAFT',NULL)");
        db.update("INSERT INTO product_work_spec_item(id,spec_version_id,resource_type,snapshot_json) "
                        + "VALUES(3,21,'SPEC_JSON',?)",
                "{\"engineeringRequirements\":\"red\",\"draftAttachments\":[{\"attachmentId\":60,"
                        + "\"documentType\":\"ENG_CFM\",\"displayName\":\"cfm.png\","
                        + "\"sha256\":\"" + sha + "\",\"sortOrder\":0}]}");
        Assessment assessment = assess(2, 21);
        assertTrue(assessment.historyIds().isEmpty());
        assertEquals(Suggestion.ENGINEERING_CHANGED, assessment.suggestion());
        assertThrows(BusinessException.class,
                () -> decide(2, 21, Conclusion.REUSE_HISTORY, confirmed.id(), 0, ""));
    }

    @Test void unchangedCustomerConfirmedImageIsReusable() {
        Record history=confirmedHistory();
        assertEquals(List.of(history.id()),assess(2,21).historyIds());
        Record reused=decide(2,21,Conclusion.REUSE_HISTORY,history.id(),0,"");
        assertEquals(Stage.IMAGE_READY,reused.stage());
        assertEquals(Flow.READY,service.summary(2).flow());
        assertEquals(3,db.queryForObject("SELECT COUNT(*) FROM sales_order_confirmation WHERE order_id=1",Integer.class));
    }
    @Test void explicitlySelectedOlderHistoryIsValidatedBeyondAutomaticSuggestionWindow() {
        Record history=confirmedHistory();
        var query=spy(new OrderConfirmationQuery(db));
        doReturn(List.of()).when(query).history(10,100);
        service=new OrderConfirmationService(query,new OrderConfirmationRepository(db),
                new OrderConfirmationImageService(query,json),new ConfirmationFingerprint(json),json,workItems());
        Record reused=decide(2,21,Conclusion.REUSE_HISTORY,history.id(),0,"");
        assertEquals(Stage.IMAGE_READY,reused.stage());
    }
    @Test void businessFieldsAndCustomerVersionDoNotTriggerButEngineeringDoes() {
        confirmedHistory();String before=assess(2,21).basis().fingerprint();
        db.update("UPDATE sales_order_product SET quantity=1000,unit_price=99 WHERE id=21");
        db.update("UPDATE sales_order SET amount=99000 WHERE order_id=2");
        assertEquals(before,assess(2,21).basis().fingerprint());
        assertEquals(Suggestion.REUSABLE,assess(2,21).suggestion());
        // dev-20261214-005：客户版本不再参与判定，工程内容不变时仍可沿用。
        assertEquals(Suggestion.REUSABLE,service.assess(2,21,new Declaration("B","")).suggestion());
        db.update("UPDATE sales_order_product SET specification='10*21' WHERE id=21");
        assertEquals(Suggestion.ENGINEERING_CHANGED,assess(2,21).suggestion());
    }
    @Test void changedEngineeringDocumentTriggersAndJsonKeyOrderDoesNot() {
        confirmedHistory();String before=assess(2,21).basis().fingerprint();
        db.update("UPDATE product_work_spec_item SET snapshot_json=? WHERE id=1","{\"routing\":{\"rows\":[1,2]},\"spec\":{\"engineeringRequirements\":\"red\"},\"product\":{\"specJson\":\"{\\\"width\\\":10}\"}}");
        assertEquals(before,assess(2,21).basis().fingerprint());
        db.update("UPDATE product_work_spec_item SET snapshot_json=? WHERE id=1","{\"product\":{\"specJson\":\"{\\\"width\\\":11}\"}}");
        assertNotEquals(before,assess(2,21).basis().fingerprint());
        assertEquals(Suggestion.ENGINEERING_CHANGED,assess(2,21).suggestion());
    }
    @Test void engineeringTreeCommercialAndAuditMetadataAreExcludedButSequenceMatters() {
        String before=assess(2,21).basis().fingerprint();
        db.update("UPDATE product_work_spec_item SET snapshot_json=? WHERE id=1","{\"product\":{\"specJson\":\"{\\\"width\\\":10}\"},\"spec\":{\"engineeringRequirements\":\"red\"},\"routing\":{\"rows\":[1,2],\"unitPrice\":99,\"updateTime\":\"new\"}}");
        assertEquals(before,assess(2,21).basis().fingerprint());
        db.update("UPDATE product_work_spec_item SET snapshot_json=? WHERE id=1","{\"product\":{\"specJson\":\"{\\\"width\\\":10}\"},\"spec\":{\"engineeringRequirements\":\"red\"},\"routing\":{\"rows\":[2,1]}}");
        assertNotEquals(before,assess(2,21).basis().fingerprint());
    }
    @Test void decisionPermissionAndOptimisticRecordVersionAreCheckedOnServer() {
        permissions.when(()->StpUtil.checkPermission("sales:order:approve")).thenThrow(new BusinessException("无审核权限"));
        assertThrows(BusinessException.class,()->decide(2,21,Conclusion.NEW_DRAWING,null,0,""));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM sales_order_confirmation",Integer.class));
    }
    @Test void historicalQueryIsPagedAndKeepsOriginalTimestamp() {
        Record history=confirmedHistory();
        var page=service.history(2,21,1,1);
        var rows=(List<?>)page.get("records");assertEquals(1,rows.size());
        var decoded=(Record)((Map<?,?>)rows.getFirst()).get("record");
        assertEquals(history.id(),decoded.id());
        assertEquals(Stage.CUSTOMER_CONFIRMED,decoded.stage());
        assertEquals("客户邮件确认V1",decoded.reason());
        assertEquals(history.operatedAt(),decoded.operatedAt());
        assertFalse((Boolean)page.get("hasMore"));
        assertTrue(((List<?>)service.history(3,31,1,20).get("records")).isEmpty());
    }
    @Test @org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable(named="JJX_ORDER_CONFIRMATION_MYSQL",matches="1")
    void concurrentDecisionsSerializeAndOnlyOneExpectedVersionWins() throws Exception {
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        var start=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<Boolean> action=()->{
            try(var auth=mockStatic(StpUtil.class);var identity=mockStatic(SecurityUtils.class)) {
                identity.when(SecurityUtils::getUsername).thenReturn("concurrent-reviewer");
                start.await();
                try { decide(2,21,Conclusion.NEW_DRAWING,null,0,"");return true; }
                catch(BusinessException e) { return false; }
            }
        };
        try {
            var a=pool.submit(action);var b=pool.submit(action);start.countDown();
            assertNotEquals(a.get(10,java.util.concurrent.TimeUnit.SECONDS),b.get(10,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sales_order_confirmation",Integer.class));
        } finally { pool.shutdown(); }
    }
    @Test void invalidatedHistoryImageCannotBeReused() {
        Record history=confirmedHistory();db.update("UPDATE sys_attachment SET deleted=1 WHERE id=50");
        assertEquals(Suggestion.ENGINEERING_CHANGED,assess(2,21).suggestion());
        assertThrows(BusinessException.class,()->decide(2,21,Conclusion.REUSE_HISTORY,history.id(),0,""));
    }
    @Test void changedHashAndVersionInvalidateImage() {
        Record history=confirmedHistory();db.update("UPDATE sys_attachment SET version='V2' WHERE id=50");
        assertTrue(assess(2,21).historyIds().isEmpty());
        db.update("UPDATE sys_attachment SET version='V1',sha256=? WHERE id=50","b".repeat(64));
        assertTrue(assess(2,21).historyIds().isEmpty());
        assertThrows(BusinessException.class,()->decide(2,21,Conclusion.REUSE_HISTORY,history.id(),0,""));
    }
    @Test void sameProductDifferentLinesDoNotShareDecisionsOrImages() {
        Record first=decide(1,11,Conclusion.NEW_DRAWING,null,0,"");
        Record second=decide(1,12,Conclusion.NEW_DRAWING,null,0,"");
        assertThrows(BusinessException.class,()->tx.execute(s->service.confirmOrderImage(1,12,second.id(),50)));
        tx.execute(s->service.confirmOrderImage(1,11,first.id(),50));
        assertEquals(Flow.WAITING_DRAWING,service.summary(1).flow());
        assertThrows(BusinessException.class,()->tx.execute(s->service.requireReady(1)));
    }
    @Test void customerAndOrderOwnershipCannotBeBypassed() {
        confirmedHistory();assertTrue(assess(3,31).historyIds().isEmpty());
        assertThrows(BusinessException.class,()->decide(2,11,Conclusion.NEW_DRAWING,null,0,""));
        assertThrows(BusinessException.class,()->assess(2,11));
    }
    @Test void standardDrawingCannotBecomeOrderDrawingOrHistoryBaseline() {
        Record record=decide(1,11,Conclusion.NEW_DRAWING,null,0,"");
        db.update("UPDATE sys_attachment SET biz_type='work_spec',biz_id=100 WHERE id=50");
        assertThrows(BusinessException.class,()->tx.execute(s->service.confirmOrderImage(1,11,record.id(),50)));
        assertTrue(assess(2,21).historyIds().isEmpty());
    }
    @Test void waiverNeedsReasonAndSeparatePermissionApproval() {
        assertThrows(BusinessException.class,()->decide(2,21,Conclusion.NO_CONFIRMATION,null,0,""));
        Record record=decide(2,21,Conclusion.NO_CONFIRMATION,null,0,"客户书面免确认");
        assertEquals(Flow.WAITING_APPROVAL,service.summary(2).flow());
        permissions.when(()->StpUtil.checkPermission("sales:order:confirmation:waive")).thenThrow(new BusinessException("无特批权限"));
        assertThrows(BusinessException.class,()->service.approveWaiver(2,21,record.id(),"同意"));
        permissions.when(()->StpUtil.checkPermission("sales:order:confirmation:waive")).thenAnswer(i->null);
        assertThrows(BusinessException.class,()->service.approveWaiver(2,21,record.id(),""));
        Record approved=tx.execute(s->service.approveWaiver(2,21,record.id(),"批准客户免确认依据"));
        assertEquals("tester",approved.approver());assertEquals(Flow.READY,service.summary(2).flow());
        assertEquals(3,db.queryForObject("SELECT order_status FROM sales_order WHERE order_id=2",Integer.class));
    }
    @Test void staleSubmissionAndChangedBasisDoNotOverwriteHistory() {
        Record record=decide(2,21,Conclusion.NEW_DRAWING,null,0,"");
        assertThrows(BusinessException.class,()->decide(2,21,Conclusion.NEW_DRAWING,null,0,""));
        db.update("UPDATE sales_order_product SET specification='changed' WHERE id=21");
        assertEquals(Flow.UNDECIDED,service.summary(2).flow());
        assertThrows(BusinessException.class,()->tx.execute(s->service.customerConfirmed(2,21,record.id(),"邮件")));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM sales_order_confirmation",Integer.class));
    }
    @Test void submissionGateIgnoresCustomerVersionAndPublishedVersionBinding() {
        // dev-20261214-005：客户版本为空不再阻断提交。
        db.update("UPDATE sales_order_product SET customer_version=NULL WHERE order_id=1");
        assertTrue(service.submitCheck(1).canSubmit());
        service.requireSubmittable(1);
        var check=service.submitCheck(1);assertEquals(2,check.items().size());
        // dev-20261216-020：未绑定已发布版本也不再阻断；只有产品完全没有作业规范时才阻断。
        db.update("UPDATE sales_order_product SET work_spec_version_id=NULL WHERE id=12");
        assertTrue(service.submitCheck(1).canSubmit());
        service.requireSubmittable(1);
        db.update("DELETE FROM product_work_spec_version WHERE id=7");
        var blocked=service.submitCheck(1);
        assertFalse(blocked.canSubmit());assertTrue(blocked.blockers().getFirst().contains("尚未制定作业规范"));
        assertThrows(BusinessException.class,()->service.requireSubmittable(1));
    }
    @Test void auditGateAllowsWaitingDrawingButBlocksUndecidedAndUnapprovedWaiver() {
        db.update("UPDATE sales_order_product SET customer_version='A' WHERE order_id=1");
        assertThrows(BusinessException.class,()->service.requireAuditReady(1));
        Record drawing=decide(1,11,Conclusion.NEW_DRAWING,null,0,"");
        assertThrows(BusinessException.class,()->service.requireAuditReady(1));
        Record waiver=decide(1,12,Conclusion.NO_CONFIRMATION,null,0,"客户书面免确认");
        assertThrows(BusinessException.class,()->service.requireAuditReady(1));
        assertThrows(BusinessException.class,()->service.approveWaiver(1,12,waiver.id(),""));
        Record approved=tx.execute(s->service.approveWaiver(1,12,waiver.id(),"批准客户免确认依据"));
        assertEquals(Stage.IMAGE_READY,approved.stage());
        // 11 待出图不阻止商务审核；12 免确认已批准可审。
        service.requireAuditReady(1);
        assertEquals(Flow.WAITING_DRAWING,service.summary(1).flow());
        assertEquals(drawing.id(),service.summary(1).lines().getFirst().record().id());
        assertThrows(BusinessException.class,()->service.requireAuditReady(2));
    }
    @Test void duplicateItemsKeepIndependentConclusionsAcrossRejectionAndResubmission() {
        db.update("UPDATE sales_order_product SET customer_version='A' WHERE order_id=1");
        Record first=decide(1,11,Conclusion.NEW_DRAWING,null,0,"");
        Record waiver=decide(1,12,Conclusion.NO_CONFIRMATION,null,0,"免确认");
        Record second=tx.execute(s->service.approveWaiver(1,12,waiver.id(),"批准"));
        service.requireAuditReady(1);
        // 两条明细各一条结论 + 免确认批准一条事实，共 3 条；驳回重提新增一条重新确认。
        assertEquals(3,db.queryForObject("SELECT COUNT(*) FROM sales_order_confirmation WHERE order_id=1",Integer.class));
        // 驳回后重提：只改一条明细的工程规格，另一条沿用原结论；受影响明细必须重新确认。
        db.update("UPDATE sales_order_product SET specification='changed' WHERE id=12");
        assertTrue(service.submitCheck(1).canSubmit());
        assertThrows(BusinessException.class,()->service.requireAuditReady(1));
        assertTrue(service.summary(1).lines().stream().anyMatch(l->l.itemId()==11 && l.flow()==Flow.WAITING_DRAWING));
        assertTrue(service.summary(1).lines().stream().anyMatch(l->l.itemId()==12 && l.flow()==Flow.UNDECIDED));
        Record redecided=decide(1,12,Conclusion.NEW_DRAWING,null,second.id(),"");
        service.requireAuditReady(1);
        assertEquals(4,db.queryForObject("SELECT COUNT(*) FROM sales_order_confirmation WHERE order_id=1",Integer.class));
        assertEquals(first.id(),service.summary(1).lines().stream().filter(l->l.itemId()==11).findFirst().orElseThrow().record().id());
        assertEquals(redecided.id(),service.summary(1).lines().stream().filter(l->l.itemId()==12).findFirst().orElseThrow().record().id());
    }
    @Test void imageReadyWithoutCustomerConfirmationIsNotHistoricalBasis() {
        Record record=decide(1,11,Conclusion.NEW_DRAWING,null,0,"");
        tx.execute(s->service.confirmOrderImage(1,11,record.id(),50));
        assertEquals(Suggestion.FIRST_CONFIRMATION,assess(2,21).suggestion());
    }
    @Test @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="JJX_ORDER_CONFIRMATION_MYSQL",matches="1")
    void frozenImageIsProtectedByExactJsonId() {
        confirmedHistory();var query=new OrderConfirmationQuery(db);
        assertTrue(query.protectsAttachment(50));assertFalse(query.protectsAttachment(5));
    }
}
