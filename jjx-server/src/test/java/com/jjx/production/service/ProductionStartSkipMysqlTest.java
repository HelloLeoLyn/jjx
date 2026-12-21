package com.jjx.production.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.event.EventPublisher;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.product.service.WorkSpecBindingService;
import com.jjx.production.domain.dto.*;
import com.jjx.production.domain.entity.*;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.production.mapper.*;
import com.jjx.production.printing.kit.PrintKitGuard;
import com.jjx.production.query.ProductionStartRecordStore;
import com.jjx.production.service.ProductionStartInkGate;
import com.jjx.production.service.impl.ProductionOrderStartTransactionService;
import com.jjx.sales.confirmation.CustomerReceiptQuery;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.MockedStatic;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 真实 MySQL + MyBatis + Spring 事务代理；仅在随机临时 schema 执行迁移和工单，结束删除。 */
@EnabledIfEnvironmentVariable(named="JJX_TEST_MYSQL", matches="1")
class ProductionStartSkipMysqlTest {
    JdbcTemplate admin, db;
    String schema;
    ProductionStartSkipMapper skips;
    ProductionOrderStartTransactionService start;
    ProductionStartSkipService service;
    WorkSpecBindingService specs;
    PrintKitGuard guard;
    EventPublisher events;
    CustomerReceiptQuery receipts;
    OrderMapper sales;
    MockedStatic<SecurityUtils> security;
    DataSourceTransactionManager transactions;

    @SuppressWarnings("unchecked")
    <T> T proxy(T target) {
        var factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(transactions, new AnnotationTransactionAttributeSource()));
        return (T) factory.getProxy();
    }
    @BeforeEach @SuppressWarnings("unchecked") void setup() throws Exception {
        String url=System.getenv().getOrDefault("JJX_TEST_MYSQL_URL", "jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai");
        String user=System.getenv().getOrDefault("DB_USER","root"), password=System.getenv().getOrDefault("DB_PASS","123456");
        var source=new DriverManagerDataSource(url,user,password);
        admin=new JdbcTemplate(source);
        String original; try(var connection=source.getConnection()){original=connection.getCatalog();}
        schema="jjx_test_skip_"+UUID.randomUUID().toString().replace("-", "");
        admin.execute("CREATE DATABASE `"+schema+"` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        var isolated=new DriverManagerDataSource(url.replace("/"+original+"?","/"+schema+"?"),user,password);
        db=new JdbcTemplate(isolated);
        for(String table:List.of("production_order", "production_trace_log", "sales_order", "sys_menu"))
            db.execute("CREATE TABLE `"+table+"` LIKE `"+original+"`.`"+table+"`");
        var repo=java.nio.file.Path.of("").toAbsolutePath();
        while(repo!=null && !java.nio.file.Files.isDirectory(repo.resolve("jjx-docs")))repo=repo.getParent();
        assertNotNull(repo,"测试必须在 JJX 仓库内执行");
        var migration=new ResourceDatabasePopulator(new FileSystemResource(repo.resolve("jjx-docs/sql/migrations/546_production_start_skip.sql")));
        migration.execute(isolated); migration.execute(isolated);
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM sys_menu WHERE perms LIKE 'production:order:start:skip:%'",Integer.class));
        var config=new MybatisConfiguration(); config.setMapUnderscoreToCamelCase(true);
        for(var type:List.of(ProductionOrderMapper.class,ProductionStartSkipMapper.class,ProductionTraceLogMapper.class))config.addMapper(type);
        var factory=new MybatisSqlSessionFactoryBean(); factory.setDataSource(isolated); factory.setConfiguration(config);
        var session=new SqlSessionTemplate(factory.getObject());
        skips=session.getMapper(ProductionStartSkipMapper.class);
        guard=mock(PrintKitGuard.class); specs=mock(WorkSpecBindingService.class); events=mock(EventPublisher.class);
        var provider=mock(ObjectProvider.class); when(provider.getIfAvailable()).thenReturn(guard);
        receipts=mock(CustomerReceiptQuery.class); sales=mock(OrderMapper.class);
        transactions=new DataSourceTransactionManager(isolated);
        start=proxy(new ProductionOrderStartTransactionService(session.getMapper(ProductionOrderMapper.class), specs,
            sales,receipts,provider,events,new ProductionStartRecordStore(session.getMapper(ProductionTraceLogMapper.class),new ObjectMapper()),
            mock(ProductWorkSpecVersionMapper.class),skips,
            mock(com.jjx.production.service.ProductionBomResolver.class),
            mock(com.jjx.product.mapper.EngineeringBomItemMapper.class),
            mock(com.jjx.inventory.mapper.InventoryOutboundOrderMapper.class),
            mock(ProductionStartInkGate.class)));
        service=proxy(new ProductionStartSkipService(skips,session.getMapper(ProductionOrderMapper.class),provider,start));
        security=mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUserId).thenReturn(7L);security.when(SecurityUtils::getUsername).thenReturn("tester");security.when(SecurityUtils::getDisplayName).thenReturn("测试人员");
        db.update("INSERT INTO production_order(order_id,order_no,order_type,product_id,product_code,product_name,planned_quantity,plan_start_date,plan_end_date,priority,order_status,work_spec_version_id) VALUES(1,'WO-TEST','ORDER',3,'P1','测试产品',100,CURDATE(),CURDATE(),2,?,5)",ProductionOrderStatusEnum.PLANNED.getValue());
        failures("SCREEN");
    }
    @AfterEach void cleanup(){
        if(security!=null)security.close();
        if(schema!=null){assertTrue(schema.matches("jjx_test_skip_[0-9a-f]{32}"));admin.execute("DROP DATABASE `"+schema+"`");}
    }
    void failures(String... codes){when(guard.failedForStart(1L)).thenReturn(Arrays.stream(codes).map(c->new PrintKitGuard.StartSkipCheck(c,c,"缺少资源")).toList());}
    ProductionStartSkip apply(String code){return service.apply(1L,new ProductionStartSkipDTO.Apply(code,"资料未就绪，申请先行"));}
    int status(){return db.queryForObject("SELECT order_status FROM production_order WHERE order_id=1",Integer.class);}
    int skipStatus(long id){return skips.selectById(id).getStatus();}

    @Test void allSubmittedItemsMustBeApprovedEvenIfOneResourceRecovers() {
        failures("SCREEN","DIE");var screen=apply("SCREEN");var die=apply("DIE");
        assertThrows(BusinessException.class,()->apply("SCREEN"));
        failures("SCREEN"); // 刀模恢复，仍不能绕过已提交的审核。
        assertFalse(service.approve(screen.getSkipId(),new ProductionStartSkipDTO.Review("同意")));
        assertEquals(ProductionOrderStatusEnum.PLANNED.getValue(),status());
        assertThrows(BusinessException.class,()->start.startOrder(1L));
        assertTrue(start.preview(1L).isBlocked());
        assertTrue(service.approve(die.getSkipId(),new ProductionStartSkipDTO.Review("同意")));
        assertEquals(ProductionOrderStatusEnum.IN_PROGRESS.getValue(),status());
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM production_start_skip WHERE consumed_time IS NOT NULL",Integer.class));
        assertEquals("tester",skips.selectById(screen.getSkipId()).getApproverName());
        assertNotNull(skips.selectById(die.getSkipId()).getApproveTime());
        verify(events,times(1)).fire(eq("production.started"),anyMap());
        assertFalse(start.startOrder(1L));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM production_trace_log WHERE operation='start'",Integer.class));
        // 模拟后续新一轮开工：旧审核不能再授权。
        db.update("UPDATE production_order SET order_status=? WHERE order_id=1",ProductionOrderStatusEnum.PLANNED.getValue());
        assertThrows(BusinessException.class,()->start.startOrder(1L));
    }
    @Test void specFailureRollsBackApprovalStartAndUseMarkerThenRetrySucceeds() {
        var row=apply("SCREEN");
        doThrow(new BusinessException("规范未发布")).when(specs).requirePublished(3L,5L);
        var error=assertThrows(BusinessException.class,()->service.approve(row.getSkipId(),new ProductionStartSkipDTO.Review("同意")));
        assertEquals("规范未发布",error.getMessage());assertEquals(0,skipStatus(row.getSkipId()));
        assertEquals(ProductionOrderStatusEnum.PLANNED.getValue(),status());assertNull(skips.selectById(row.getSkipId()).getApproveTime());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM production_trace_log",Integer.class));verifyNoInteractions(events);
        reset(specs);
        assertTrue(service.approve(row.getSkipId(),new ProductionStartSkipDTO.Review("重试")));
        assertNotNull(skips.selectById(row.getSkipId()).getConsumedTime());
    }
    @Test void receiptOrChangedOrderRejectsApprovalWithoutPersistingReview() {
        var row=apply("SCREEN");db.update("UPDATE production_order SET sales_order_id=9 WHERE order_id=1");
        var sale=new SalesOrder();sale.setOrderStatus(SalesOrderStatusEnum.CONFIRMED.getValue());when(sales.selectByIdForUpdate(9L)).thenReturn(sale);
        assertTrue(assertThrows(BusinessException.class,()->service.approve(row.getSkipId(),null)).getMessage().contains("回签"));
        assertEquals(0,skipStatus(row.getSkipId()));
        db.update("UPDATE production_order SET order_status=? WHERE order_id=1",ProductionOrderStatusEnum.CANCELLED.getValue());
        assertThrows(BusinessException.class,()->service.approve(row.getSkipId(),null));assertEquals(0,skipStatus(row.getSkipId()));
    }
    @Test void traceFailureRollsBackOrderSalesLinkAndApproval() {
        var row=apply("SCREEN");
        db.update("INSERT INTO sales_order(order_id,order_no,customer_id,customer_name,order_date,order_status) VALUES(9,'SO-TEST',1,'测试客户',CURDATE(),?)",SalesOrderStatusEnum.CONFIRMED.getValue());
        db.update("UPDATE production_order SET sales_order_id=9 WHERE order_id=1");
        var sale=new SalesOrder();sale.setOrderStatus(SalesOrderStatusEnum.CONFIRMED.getValue());when(sales.selectByIdForUpdate(9L)).thenReturn(sale);when(receipts.existsForOrder(9L)).thenReturn(true);
        when(sales.updateStatusWithCheck(eq(9L),anyInt(),anyInt())).thenAnswer(call->db.update("UPDATE sales_order SET order_status=? WHERE order_id=9 AND order_status=?",(Integer)call.getArgument(1),(Integer)call.getArgument(2)));
        db.execute("CREATE TRIGGER reject_test_trace BEFORE INSERT ON production_trace_log FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='test trace failure'");
        assertThrows(RuntimeException.class,()->service.approve(row.getSkipId(),null));
        assertEquals(0,skipStatus(row.getSkipId()));assertEquals(ProductionOrderStatusEnum.PLANNED.getValue(),status());
        assertEquals(SalesOrderStatusEnum.CONFIRMED.getValue(),db.queryForObject("SELECT order_status FROM sales_order WHERE order_id=9",Integer.class));
        assertNull(skips.selectById(row.getSkipId()).getConsumedTime());verifyNoInteractions(events);
        db.execute("DROP TRIGGER reject_test_trace");assertTrue(service.approve(row.getSkipId(),null));
        assertEquals(SalesOrderStatusEnum.IN_PRODUCTION.getValue(),db.queryForObject("SELECT order_status FROM sales_order WHERE order_id=9",Integer.class));
    }
    @Test void rejectedHistoryRemainsAndReplacementHasNewId() {
        var row=apply("SCREEN");service.reject(row.getSkipId(),new ProductionStartSkipDTO.Review("请完善"));
        assertThrows(BusinessException.class,()->start.startOrder(1L));
        var next=apply("SCREEN");assertNotEquals(row.getSkipId(),next.getSkipId());
        assertTrue(service.approve(next.getSkipId(),null));assertEquals(2,skipStatus(row.getSkipId()));
        assertEquals("请完善",skips.selectById(row.getSkipId()).getApproveRemark());assertEquals(2,service.list(1L).size());
    }
    @Test void concurrentApplicationsSerializeAndOnlyOnePendingRowExists() throws Exception {
        var pool=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        try {
            Callable<Boolean> call=()->{ready.countDown();assertTrue(go.await(5,TimeUnit.SECONDS));try(var threadSecurity=mockStatic(SecurityUtils.class)){threadSecurity.when(SecurityUtils::getUserId).thenReturn(8L);threadSecurity.when(SecurityUtils::getUsername).thenReturn("concurrent");apply("SCREEN");return true;}catch(BusinessException ex){assertTrue(ex.getMessage().contains("待审核"));return false;}};
            var a=pool.submit(call);var b=pool.submit(call);assertTrue(ready.await(5,TimeUnit.SECONDS));go.countDown();
            assertNotEquals(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM production_start_skip",Integer.class));
        } finally {go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(5,TimeUnit.SECONDS));}
    }
    @Test void concurrentReviewsReadOtherCommittedApprovalAndStartExactlyOnce() throws Exception {
        failures("SCREEN","DIE");var screen=apply("SCREEN");var die=apply("DIE");
        var pool=Executors.newFixedThreadPool(2);var ready=new CountDownLatch(2);var go=new CountDownLatch(1);
        try {
            java.util.function.Function<Long,Callable<Boolean>> review=id->()->{
                ready.countDown();assertTrue(go.await(5,TimeUnit.SECONDS));
                try(var threadSecurity=mockStatic(SecurityUtils.class)){
                    threadSecurity.when(SecurityUtils::getUserId).thenReturn(8L);
                    threadSecurity.when(SecurityUtils::getUsername).thenReturn("reviewer");
                    return service.approve(id,new ProductionStartSkipDTO.Review("同意"));
                }
            };
            var a=pool.submit(review.apply(screen.getSkipId()));var b=pool.submit(review.apply(die.getSkipId()));
            assertTrue(ready.await(5,TimeUnit.SECONDS));go.countDown();
            assertNotEquals(a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS));
            assertEquals(ProductionOrderStatusEnum.IN_PROGRESS.getValue(),status());
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM production_trace_log WHERE operation='start'",Integer.class));
            assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM production_start_skip WHERE status=1 AND consumed_time IS NOT NULL",Integer.class));
            verify(events,times(1)).fire(eq("production.started"),anyMap());
        } finally {go.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(5,TimeUnit.SECONDS));}
    }
    @Test void ordinaryStartPreservesNotesAndIgnoresInkWarning() {
        failures();when(guard.warningsForStart(1L)).thenReturn(List.of("油墨不足，仅提醒"));
        assertTrue(start.startOrder(1L,new ProductionStartDTO("正常开工",null,List.of(7L))));
        assertTrue(db.queryForObject("SELECT detail FROM production_trace_log",String.class).contains("正常开工"));
        assertFalse(start.startOrder(1L));assertEquals(0,service.list(1L).size());
    }
}
