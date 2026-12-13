package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.nio.file.*;
import java.util.*;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import static com.jjx.engineering.printing.ink.InkDemandCommands.*;
import static com.jjx.engineering.printing.ink.InkDemandRepository.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 503/505均不执行，只在真实MySQL当前连接创建临时表，连接结束销毁。 */
@EnabledIfEnvironmentVariable(named="JJX_INK_MYSQL_TEST",matches="1")
class InkDemandMysqlTest {
    InkBatchMysqlTest f;InkDemandService service;InkDemandQuery query;InkLedgerRepository ledger;TransactionTemplate tx;InkDemandLifecycle listener;
    @BeforeEach void setup() throws Exception {
        f=new InkBatchMysqlTest();f.setup();ledger=new InkLedgerRepository(f.jdbc);
        tx=new TransactionTemplate(new DataSourceTransactionManager(f.source));tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        Path root=Path.of(System.getProperty("user.dir")).toAbsolutePath();while(!Files.isDirectory(root.resolve("jjx-docs")))root=root.getParent();
        String migration=Files.readString(root.resolve("jjx-docs/sql/migrations/505_ink_demand.sql"));
        var blocks=Pattern.compile("CREATE TABLE IF NOT EXISTS ink_demand[^;]+;",Pattern.DOTALL).matcher(migration);int count=0;
        while(blocks.find()){String ddl=blocks.group().replace("CREATE TABLE IF NOT EXISTS","CREATE TEMPORARY TABLE").replaceAll("(?m)^\\s*CONSTRAINT fk_[^\\n]*\\n","");f.jdbc.execute(ddl);count++;}assertEquals(4,count);
        f.jdbc.execute("CREATE TEMPORARY TABLE production_order(order_id BIGINT PRIMARY KEY,order_no VARCHAR(64),order_type VARCHAR(24),order_status INT,work_spec_version_id BIGINT)");
        f.jdbc.update("INSERT INTO production_order VALUES(11,'WO11','WORK_ORDER',0,7),(12,'WO12','WORK_ORDER',0,8)");
        f.jdbc.execute("CREATE TEMPORARY TABLE product_work_spec_item(spec_version_id BIGINT,resource_type VARCHAR(32),snapshot_json JSON)");
        f.jdbc.update("INSERT INTO product_work_spec_item VALUES(7,'DOCSET_JSON',?)","{\"printingItems\":[{\"requirements\":{\"styles\":[{\"inkColor\":\"c1\"}]}}]}");
        f.jdbc.update("INSERT INTO product_work_spec_item VALUES(8,'DOCSET_JSON',?)","{\"printingItems\":[{\"requirements\":{\"styles\":[{\"inkColor\":\"C2\"}]}}]}");
        f.jdbc.update("INSERT INTO sys_dict_item VALUES('engineering_color','C2',1,0,1)");
        query=new InkDemandQuery(f.jdbc,new InkLedgerQuery(f.jdbc),new InkKitService(f.query,f.json));
        service=new InkDemandService(new InkDemandRepository(f.jdbc),query,new InkLedgerQuery(f.jdbc),ledger,f.jdbc,f.json);listener=new InkDemandLifecycle(service);
        f.ledger.setDemandEvents(event->{if(event instanceof InkDemandEvents.InboundPosted inbound)listener.inbound(inbound);});
    }
    @AfterEach void close(){if(f!=null)f.close();}
    <T>T run(Supplier<T> work){return tx.execute(s->work.get());}
    void action(Runnable work){run(()->{work.run();return null;});}
    String key(){return UUID.randomUUID().toString();}
    Map<String,Object> demand(Nature nature,Source source,BigDecimal grams){return run(()->service.create(new Create(source,source==Source.PRODUCTION_ORDER?11L:null,"SAMPLE-1",nature,key(),"",List.of(new Line("C1",grams)))));}
    long id(Map<String,Object> demand){return number(demand,"demandId");}
    long line(Map<String,Object> demand){return number(InkDemandQuery.lines(demand).getFirst(),"lineId");}
    long batch(String position){return run(()->f.service.create(f.input(position,InkBatchStatus.AVAILABLE,BigDecimal.ZERO,0)).path("batchId").asLong());}
    void reserve(long line,long batch,String grams){action(()->service.reserve(line,new Reserve(batch,new BigDecimal(grams),key())));}
    long out(long batch,String grams){String key=key();action(()->f.ledger.writeOutbound(batch,11,"WO11",key,new BigDecimal(grams),"领用","ink-test"));return ledger.findByRequest(key).ledgerId();}
    void allocate(long line,long batch,long flow,String grams){action(()->service.allocate(line,new Allocate(batch,flow,new BigDecimal(grams),key())));}
    @Test void frozenOrderColorsAreAuthoritativeAndUnregisteredOrCancelledOrdersAreRejected() {
        assertEquals(Set.of("C1"),query.orderColors(11));var d=demand(Nature.CONSUME,Source.PRODUCTION_ORDER,BigDecimal.TEN);
        assertEquals("WO11",d.get("sourceNo"));assertEquals("C1",InkDemandQuery.lines(d).getFirst().get("colorNo"));
        assertThrows(BusinessException.class,()->run(()->service.create(new Create(Source.PRODUCTION_ORDER,11L,"fake",Nature.CONSUME,key(),"",List.of(new Line("C2",BigDecimal.ONE))))));
        assertThrows(BusinessException.class,()->run(()->service.create(new Create(Source.MANUAL,null,"",Nature.CONSUME,key(),"",List.of(new Line("ARBITRARY",BigDecimal.ONE))))));
        f.jdbc.update("UPDATE production_order SET order_status=? WHERE order_id=11",com.jjx.production.enums.ProductionOrderStatusEnum.CANCELLED.getValue());
        assertThrows(BusinessException.class,()->demand(Nature.CONSUME,Source.PRODUCTION_ORDER,BigDecimal.ONE));
    }
    @Test void gapsUse007LedgerNumbersAndExcludeReplenishmentCompletely() {
        batch("T1");demand(Nature.CONSUME,Source.MANUAL,BigDecimal.TEN);demand(Nature.REPLENISH,Source.MANUAL,new BigDecimal("100"));
        var gap=query.gaps().getFirst();assertEquals(0,new BigDecimal("10").compareTo(decimal(gap,"needGrams")));assertEquals(0,new BigDecimal("3").compareTo(decimal(gap,"availableGrams")));assertEquals(0,new BigDecimal("7").compareTo(decimal(gap,"gapGrams")));
        f.jdbc.update("UPDATE ink_batch SET remaining_grams=999"); // 反例：派生缓存脏值不能影响可用量。
        assertEquals(0,new BigDecimal("3").compareTo(decimal(query.gaps().getFirst(),"availableGrams")));
    }
    @Test void reservationsAreSharedVisibleDoNotDeductAndCannotExceedBalance() {
        long batch=batch("T1");var a=demand(Nature.CONSUME,Source.MANUAL,BigDecimal.TEN);var b=demand(Nature.CONSUME,Source.ENGINEERING_SAMPLE,BigDecimal.TEN);
        reserve(line(a),batch,"1");reserve(line(b),batch,"1");assertEquals(2,query.reservations().size());
        var can=query.batches(line(b)).getFirst();assertEquals(0,new BigDecimal("2").compareTo(decimal(can,"reservedGrams")));assertEquals(2,((List<?>)can.get("reservations")).size());
        assertThrows(BusinessException.class,()->reserve(line(a),batch,"1.001"));
        assertEquals(1,f.jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger",Integer.class));assertEquals(0,new BigDecimal("3").compareTo(ledger.balance(batch)));
    }
    @Test void realPartialIssuesAndManyDemandsShareBatchWithoutDoublePosting() {
        long batch=batch("T1");var a=demand(Nature.CONSUME,Source.PRODUCTION_ORDER,new BigDecimal("2"));var b=demand(Nature.CONSUME,Source.MANUAL,BigDecimal.ONE);
        reserve(line(a),batch,"2");long first=out(batch,"1");allocate(line(a),batch,first,"1");
        assertEquals(Status.PARTIAL.name(),query.detail(id(a)).get("status"));
        long second=out(batch,"1");allocate(line(a),batch,second,"1");assertEquals(Status.FULFILLED.name(),query.detail(id(a)).get("status"));
        long third=out(batch,"1");allocate(line(b),batch,third,"1");assertEquals(Status.FULFILLED.name(),query.detail(id(b)).get("status"));
        assertEquals(4,f.jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger",Integer.class));assertTrue(query.reservations().isEmpty());
        assertThrows(BusinessException.class,()->allocate(line(b),batch,first,"0.1"));
    }
    @Test void oneRealIssueCanBeSplitAcrossMultipleDemandLinesButNeverOverAllocated() {
        long batch=batch("T1");var a=demand(Nature.CONSUME,Source.MANUAL,BigDecimal.ONE);var b=demand(Nature.CONSUME,Source.MANUAL,BigDecimal.ONE);var c=demand(Nature.CONSUME,Source.MANUAL,BigDecimal.ONE);
        long flow=out(batch,"1.5");allocate(line(a),batch,flow,"1");allocate(line(b),batch,flow,"0.5");
        assertThrows(BusinessException.class,()->allocate(line(c),batch,flow,"0.1"));assertEquals(Status.PARTIAL.name(),query.detail(id(b)).get("status"));
    }
    @Test void explicitlyLinkedReplenishmentCompletesAtInboundAndCannotReserveOrConsume() {
        // 先存在批次，再明确关联待入库；模拟009等上游在同事务创建批次并关联，008不实现调配。
        f.jdbc.update("INSERT INTO ink_batch(batch_id,tank_no,batch_no,color_no,status,remaining_grams,revision,content_json) VALUES(90,'T1','INK90','C1','AVAILABLE',0,1,'{}')");
        var d=demand(Nature.REPLENISH,Source.MANUAL,new BigDecimal("2"));String request=key();
        action(()->service.allocate(line(d),new Allocate(90L,null,new BigDecimal("2"),request)));
        assertEquals(Status.OPEN.name(),query.detail(id(d)).get("status"));
        action(()->f.ledger.writeInbound(90,"C1",new BigDecimal("2"),"ink-test","备货入库"));
        var done=query.detail(id(d));assertEquals(Status.COMPLETED.name(),done.get("status"));assertFalse(InkDemandQuery.lines(done).getFirst().containsKey("fulfilledGrams"));assertTrue(query.gaps().isEmpty());
        action(()->service.allocate(line(d),new Allocate(90L,null,new BigDecimal("2"),request))); // 回放不重复分配。
        assertThrows(BusinessException.class,()->reserve(line(d),90,"1"));
        assertEquals(1,f.jdbc.queryForObject("SELECT COUNT(*) FROM ink_demand_allocation",Integer.class));
    }
    @Test void existingInboundAssociationAlsoCompletesImmediatelyAndSameColorAloneNeverCompletes() {
        var a=demand(Nature.REPLENISH,Source.MANUAL,BigDecimal.ONE);var b=demand(Nature.REPLENISH,Source.MANUAL,BigDecimal.ONE);long batch=batch("T1");
        assertEquals(Status.OPEN.name(),query.detail(id(a)).get("status"));
        action(()->service.allocate(line(a),new Allocate(batch,null,BigDecimal.ONE,key())));
        assertEquals(Status.COMPLETED.name(),query.detail(id(a)).get("status"));assertEquals(Status.OPEN.name(),query.detail(id(b)).get("status"));
    }
    @Test void closingAndOrderCancellationReleaseAllReservationsAndForbidFurtherWork() {
        long batch=batch("T1");var d=demand(Nature.CONSUME,Source.PRODUCTION_ORDER,BigDecimal.TEN);reserve(line(d),batch,"2");
        action(()->{f.jdbc.update("UPDATE production_order SET order_status=? WHERE order_id=11",com.jjx.production.enums.ProductionOrderStatusEnum.CANCELLED.getValue());listener.cancel(new InkDemandEvents.OrderCancelled(11));});
        assertEquals(Status.CLOSED.name(),query.detail(id(d)).get("status"));assertTrue(query.reservations().isEmpty());assertThrows(BusinessException.class,()->reserve(line(d),batch,"1"));
        long flow=out(batch,"1");assertThrows(BusinessException.class,()->allocate(line(d),batch,flow,"1"));
        assertEquals(0,f.jdbc.queryForObject("SELECT COUNT(*) FROM ink_demand_reservation WHERE release_reason IS NULL",Integer.class));
    }
    @Test void closedManualDemandKeepsHistoryAndReleasesWithoutLedgerChanges() {
        long batch=batch("T1");var d=demand(Nature.CONSUME,Source.MANUAL,BigDecimal.TEN);reserve(line(d),batch,"2");action(()->service.close(id(d),"取消测试"));
        assertTrue(query.reservations().isEmpty());assertEquals(Status.CLOSED.name(),query.detail(id(d)).get("status"));assertEquals(1,f.jdbc.queryForObject("SELECT COUNT(*) FROM ink_demand_reservation",Integer.class));
        assertEquals(1,f.jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger",Integer.class));
    }
    @Test void inboundAndCancelNotificationFailuresRollbackOriginalAndDemandTogether() {
        var d=demand(Nature.CONSUME,Source.PRODUCTION_ORDER,BigDecimal.TEN);long batch=batch("T1");reserve(line(d),batch,"1");
        assertThrows(IllegalStateException.class,()->action(()->{f.jdbc.update("UPDATE production_order SET order_status=999 WHERE order_id=11");listener.cancel(new InkDemandEvents.OrderCancelled(11));throw new IllegalStateException("取消后失败");}));
        assertEquals(Status.OPEN.name(),query.detail(id(d)).get("status"));assertEquals(1,query.reservations().size());assertEquals(0,f.jdbc.queryForObject("SELECT order_status FROM production_order WHERE order_id=11",Integer.class));
        f.jdbc.update("INSERT INTO ink_batch(batch_id,tank_no,batch_no,color_no,status,remaining_grams,revision,content_json) VALUES(90,'T2','INK90','C1','AVAILABLE',0,1,'{}')");
        var receipt=demand(Nature.REPLENISH,Source.MANUAL,new BigDecimal("2"));action(()->service.allocate(line(receipt),new Allocate(90L,null,new BigDecimal("2"),key())));
        ApplicationEventPublisher throwing=event->{listener.inbound((InkDemandEvents.InboundPosted)event);throw new IllegalStateException("通知后失败");};f.ledger.setDemandEvents(throwing);
        assertThrows(IllegalStateException.class,()->action(()->f.ledger.writeInbound(90,"C1",new BigDecimal("2"),"ink-test","测试")));
        assertEquals(Status.OPEN.name(),query.detail(id(receipt)).get("status"));assertNull(f.jdbc.queryForObject("SELECT ledger_id FROM ink_demand_allocation",Long.class));assertNull(ledger.findByRequest("INK-IN-90"));
    }
    @Test void requestReplayDoesNotDuplicateAndConflictingPayloadIsRejected() {
        long batch=batch("T1");String request=key();Create c=new Create(Source.MANUAL,null,"",Nature.CONSUME,request,"",List.of(new Line("c1",BigDecimal.TEN)));
        var d=run(()->service.create(c));assertEquals(id(d),id(run(()->service.create(c))));
        assertThrows(BusinessException.class,()->run(()->service.create(new Create(Source.MANUAL,null,"",Nature.REPLENISH,request,"",c.lines()))));
        String r=key();Reserve reserve=new Reserve(batch,BigDecimal.ONE,r);action(()->service.reserve(line(d),reserve));action(()->service.reserve(line(d),reserve));assertEquals(1,query.reservations().size());
        assertThrows(BusinessException.class,()->action(()->service.reserve(line(d),new Reserve(batch,BigDecimal.TEN,r))));
    }
    @Test void redReversedRealIssueCannotFulfillAndProgressReturnsToOpen() {
        long batch=batch("T1");var d=demand(Nature.CONSUME,Source.MANUAL,BigDecimal.ONE);long flow=out(batch,"1");allocate(line(d),batch,flow,"1");
        action(()->f.ledger.reverse(flow,new InkLedgerCommands.Reverse("领用有误")));
        assertEquals(Status.OPEN.name(),query.detail(id(d)).get("status"));assertThrows(BusinessException.class,()->allocate(line(d),batch,flow,"1"));
    }
    @Test void reservationReadModelUsesOnlyThreeIndexedAggregateTables() {
        long batch=batch("T1");var d=demand(Nature.CONSUME,Source.MANUAL,BigDecimal.TEN);reserve(line(d),batch,"1");
        var plan=f.jdbc.queryForList("EXPLAIN SELECT r.reservation_id,l.color_no,h.demand_no FROM ink_demand_reservation r JOIN ink_demand_line l ON l.line_id=r.line_id JOIN ink_demand h ON h.demand_id=l.demand_id WHERE r.status='ACTIVE'");
        System.out.println("008预占临时表EXPLAIN="+plan);assertEquals(3,plan.size());
    }
    @Test void oneInboundBatchCanCompleteSeveralExplicitReplenishmentDemandsWithinActualWeight() {
        long batch=batch("T1");var a=demand(Nature.REPLENISH,Source.MANUAL,BigDecimal.ONE);var b=demand(Nature.REPLENISH,Source.MANUAL,new BigDecimal("2"));var c=demand(Nature.REPLENISH,Source.MANUAL,BigDecimal.ONE);
        action(()->service.allocate(line(a),new Allocate(batch,null,BigDecimal.ONE,key())));action(()->service.allocate(line(b),new Allocate(batch,null,new BigDecimal("2"),key())));
        assertEquals(Status.COMPLETED.name(),query.detail(id(a)).get("status"));assertEquals(Status.COMPLETED.name(),query.detail(id(b)).get("status"));
        assertThrows(BusinessException.class,()->action(()->service.allocate(line(c),new Allocate(batch,null,BigDecimal.ONE,key()))));
        assertEquals(1,f.jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger",Integer.class));assertEquals(2,f.jdbc.queryForObject("SELECT COUNT(*) FROM ink_demand_allocation",Integer.class));
    }
}
