package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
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
        // 505 已执行并归档到 applied/；优先读待办目录，回退归档目录。
        Path migrationFile=root.resolve("jjx-docs/sql/migrations/505_ink_demand.sql");
        if(!Files.exists(migrationFile))migrationFile=root.resolve("jjx-docs/sql/migrations/applied/505_ink_demand.sql");
        String migration=Files.readString(migrationFile);
        var blocks=Pattern.compile("CREATE TABLE IF NOT EXISTS ink_demand[^;]+;",Pattern.DOTALL).matcher(migration);int count=0;
        // 530 放宽分配状态 CHECK：本测试只建临时表，按新约束允许 RELEASED。
        while(blocks.find()){String ddl=blocks.group().replace("CREATE TABLE IF NOT EXISTS","CREATE TEMPORARY TABLE").replace("'PLANNED','POSTED'","'PLANNED','POSTED','RELEASED'").replaceAll("(?m)^\\s*CONSTRAINT fk_[^\\n]*\\n","");f.jdbc.execute(ddl);count++;}assertEquals(4,count);
        // 003：打样需求保存轮次/工序；账本支持退回关联原流水。
        f.jdbc.execute("ALTER TABLE ink_demand ADD COLUMN source_round_no INT,ADD COLUMN source_process_id BIGINT");
        f.jdbc.execute("ALTER TABLE ink_ledger ADD COLUMN return_of BIGINT");
        f.jdbc.execute("CREATE TEMPORARY TABLE production_order(order_id BIGINT PRIMARY KEY,order_no VARCHAR(64),order_type VARCHAR(24),order_status INT,work_spec_version_id BIGINT)");
        f.jdbc.update("INSERT INTO production_order VALUES(11,'WO11','WORK_ORDER',0,7),(12,'WO12','WORK_ORDER',0,8)");
        f.jdbc.execute("CREATE TEMPORARY TABLE product_work_spec_item(spec_version_id BIGINT,resource_type VARCHAR(32),snapshot_json JSON)");
        f.jdbc.update("INSERT INTO product_work_spec_item VALUES(7,'DOCSET_JSON',?)","{\"printingItems\":[{\"requirements\":{\"styles\":[{\"inkColor\":\"c1\"}]}}]}");
        f.jdbc.update("INSERT INTO product_work_spec_item VALUES(8,'DOCSET_JSON',?)","{\"printingItems\":[{\"requirements\":{\"styles\":[{\"inkColor\":\"C2\"}]}}]}");
        f.jdbc.update("INSERT INTO sys_dict_item VALUES('engineering_color','C2',1,0,1)");
        query=new InkDemandQuery(f.jdbc,new InkLedgerQuery(f.jdbc),new InkKitService(f.query,f.json));
        var seq=new java.util.concurrent.atomic.AtomicLong();
        RedisSequenceService sequences=mock(RedisSequenceService.class);
        when(sequences.generateBusinessNumberByType(anyString(),anyString(),anyString(),anyInt(),anyLong()))
                .thenAnswer(call->"INK-DEMAND-"+LocalDate.now().format(DateTimeFormatter.ofPattern("yyMM"))+"-"+String.format("%04d",seq.incrementAndGet()));
        service=new InkDemandService(new InkDemandRepository(f.jdbc),query,new InkLedgerQuery(f.jdbc),ledger,f.service,sequences,f.jdbc,f.json);listener=new InkDemandLifecycle(service);
        ReflectionTestUtils.setField(f.service,"demandRepository",new InkDemandRepository(f.jdbc));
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

    // ===== 009 合并调墨/领用回填夹具 =====
    InkBatchCommands.Save mixInput(String tank,String color,String grams){
        BigDecimal weight=new BigDecimal(grams);
        return new InkBatchCommands.Save(tank,color,"#000000","","",null,null,null,null,null,"溶剂","测试员",LocalDate.of(2026,12,2),weight,
                InkBatchStatus.AVAILABLE,0,"合并调墨",List.of(new InkBatchCommands.Material(null,"原料一",weight)));
    }
    Map<String,Object> mix(String tank,String grams,List<Long> lines){return run(()->service.mixCreate(new MixCreate(mixInput(tank,"C1",grams),new Mix(key(),lines))));}
    Map<String,Object> mix(String tank,String grams,List<Long> lines,String requestKey){return run(()->service.mixCreate(new MixCreate(mixInput(tank,"C1",grams),new Mix(requestKey,lines))));}
    /** 第二条同色号需求：直接落库，绕过工单冻结色号校验（订单12冻结色号是C2）。 */
    long orderDemand(long orderId,String color,String grams){
        String request=key();
        f.jdbc.update("INSERT INTO ink_demand(demand_no,source_type,source_id,source_no,nature,status,request_id,command_hash,create_by,update_by,create_time,update_time) VALUES(?,?,?,?,?,?,?,?,?,?,NOW(3),NOW(3))",
                "ID-T"+request.substring(0,8).toUpperCase(Locale.ROOT),Source.PRODUCTION_ORDER.name(),orderId,"WO"+orderId,Nature.CONSUME.name(),Status.OPEN.name(),request,request,"ink-test","ink-test");
        long demandId=f.jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        f.jdbc.update("INSERT INTO ink_demand_line(demand_id,color_no,demand_grams) VALUES(?,?,?)",demandId,color,new BigDecimal(grams));
        return demandId;
    }
    long lineOf(long demandId){return f.jdbc.queryForObject("SELECT line_id FROM ink_demand_line WHERE demand_id=?",Long.class,demandId);}
    String statusOf(long demandId){return Objects.toString(query.detail(demandId).get("status"),"");}
    int count(String sql,Object... args){Integer value=f.jdbc.queryForObject(sql,Integer.class,args);return value==null?0:value;}
    Map<String,Object> openLine(long lineId){return query.openLines("C1").stream().filter(r->number(r,"lineId")==lineId).findFirst().orElse(null);}
    void cancelBatch(long batchId,String reason){run(()->f.service.cancel(batchId,new InkBatchCommands.Cancel(reason)));}
    void voidBatch(long batchId,String tank,BigDecimal grams){
        int revision=f.query.detail(batchId).path("revision").asInt();
        run(()->f.service.update(batchId,new InkBatchCommands.Save(tank,"C1","#000000","","",null,null,null,null,null,"溶剂","测试员",LocalDate.of(2026,12,2),grams,InkBatchStatus.VOID,revision,"报废测试",List.of(new InkBatchCommands.Material(null,"原料一",grams)))));
    }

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

    // ===== 009：合并调墨 + 领用回填 =====
    @Test void mergedMixWritesOneInboundPlansBothDemandsAndBackfillsOnUsage() {
        var a=demand(Nature.CONSUME,Source.PRODUCTION_ORDER,new BigDecimal("2"));long lineA=line(a);
        long demandB=orderDemand(12,"C1","1");long lineB=lineOf(demandB);
        var plan=run(()->service.mixPlan(new MixPlan(List.of(lineA,lineB))));
        assertEquals("C1",plan.get("colorNo"));assertEquals(0,new BigDecimal("3").compareTo(decimal(plan,"suggestedGrams")));
        var mixed=mix("T2","3",List.of(lineA,lineB));
        long batch=((Number)mixed.get("batchId")).longValue();
        assertEquals(1,count("SELECT COUNT(*) FROM ink_batch"));assertEquals(1,count("SELECT COUNT(*) FROM ink_ledger WHERE transaction_type='IN' AND batch_id=?",batch));
        assertEquals(2,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE batch_id=? AND status='PLANNED'",batch));
        // 实调3g：按需求行顺序 A=2g、B=1g，两行都由这一罐覆盖。
        assertEquals(0,new BigDecimal("2").compareTo(f.jdbc.queryForObject("SELECT grams FROM ink_demand_allocation WHERE line_id=?",BigDecimal.class,lineA)));
        assertEquals(0,BigDecimal.ONE.compareTo(f.jdbc.queryForObject("SELECT grams FROM ink_demand_allocation WHERE line_id=?",BigDecimal.class,lineB)));
        assertEquals(Status.OPEN.name(),statusOf(id(a)));
        // 领用A 2g：批次规划分配转 POSTED 并挂 ledger_id，不重复写OUT。
        String usageA=key();action(()->f.ledger.writeOutbound(batch,11,"WO11",usageA,new BigDecimal("2"),"领用","ink-test"));
        var backA=run(()->service.usageRecorded(11,batch,usageA,new BigDecimal("2")));
        assertEquals(0,new BigDecimal("2").compareTo(decimal(backA,"backfilledGrams")));
        assertEquals(Status.FULFILLED.name(),statusOf(id(a)));assertEquals(Status.OPEN.name(),statusOf(demandB)); // B 尚未领用，只有计划不算部分满足。
        assertEquals(1,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE line_id=? AND status='POSTED' AND ledger_id IS NOT NULL",lineA));
        // 重复回填同一流水：不再产生分配。
        assertEquals(0,decimal(run(()->service.usageRecorded(11,batch,usageA,new BigDecimal("2"))),"backfilledGrams").signum());
        assertEquals(2,count("SELECT COUNT(*) FROM ink_demand_allocation"));
        // 领用B 1g：剩余计划转 POSTED，需求满足。
        String usageB=key();action(()->f.ledger.writeOutbound(batch,12,"WO12",usageB,BigDecimal.ONE,"领用","ink-test"));
        run(()->service.usageRecorded(12,batch,usageB,BigDecimal.ONE));
        assertEquals(Status.FULFILLED.name(),statusOf(demandB));
        assertEquals(3,count("SELECT COUNT(*) FROM ink_ledger"));assertEquals(0,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE status='PLANNED'"));
        assertEquals(2,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE status='POSTED'"));
    }

    @Test void partialMixIssuesPartlyThenTopUpFulfillsAndReleasesUnusedReservation() {
        var d=demand(Nature.CONSUME,Source.PRODUCTION_ORDER,new BigDecimal("2"));long line=line(d);
        long held=batch("T1");reserve(line,held,"2");
        long first=((Number)mix("T2","1",List.of(line)).get("batchId")).longValue();
        String usage1=key();action(()->f.ledger.writeOutbound(first,11,"WO11",usage1,BigDecimal.ONE,"领用","ink-test"));
        run(()->service.usageRecorded(11,first,usage1,BigDecimal.ONE));
        assertEquals(Status.PARTIAL.name(),statusOf(id(d)));
        // 领用来自另一批次，held 上的预占先保留，等需求满足时释放。
        assertEquals(0,f.jdbc.queryForObject("SELECT used_grams FROM ink_demand_reservation WHERE line_id=?",BigDecimal.class,line).signum());
        // 补调剩余 1g（新合并键），领用后满足并释放未用完的 2g 预占。
        long second=((Number)mix("T3","1",List.of(line)).get("batchId")).longValue();
        String usage2=key();action(()->f.ledger.writeOutbound(second,11,"WO11",usage2,BigDecimal.ONE,"领用","ink-test"));
        run(()->service.usageRecorded(11,second,usage2,BigDecimal.ONE));
        assertEquals(Status.FULFILLED.name(),statusOf(id(d)));
        assertEquals("RELEASED",f.jdbc.queryForObject("SELECT status FROM ink_demand_reservation WHERE line_id=?",String.class,line));
        assertEquals(0,f.jdbc.queryForObject("SELECT used_grams FROM ink_demand_reservation WHERE line_id=?",BigDecimal.class,line).signum());
        assertTrue(query.reservations().isEmpty());
    }

    @Test void usageFromReservedBatchConsumesReservationToUsed() {
        var d=demand(Nature.CONSUME,Source.PRODUCTION_ORDER,new BigDecimal("2"));long line=line(d);
        long held=batch("T1");reserve(line,held,"2");
        String usage1=key();action(()->f.ledger.writeOutbound(held,11,"WO11",usage1,BigDecimal.ONE,"领用","ink-test"));
        run(()->service.usageRecorded(11,held,usage1,BigDecimal.ONE));
        assertEquals(Status.PARTIAL.name(),statusOf(id(d)));
        assertEquals(0,BigDecimal.ONE.compareTo(f.jdbc.queryForObject("SELECT used_grams FROM ink_demand_reservation WHERE line_id=?",BigDecimal.class,line)));
        assertEquals("ACTIVE",f.jdbc.queryForObject("SELECT status FROM ink_demand_reservation WHERE line_id=?",String.class,line));
        String usage2=key();action(()->f.ledger.writeOutbound(held,11,"WO11",usage2,BigDecimal.ONE,"领用","ink-test"));
        run(()->service.usageRecorded(11,held,usage2,BigDecimal.ONE));
        assertEquals(Status.FULFILLED.name(),statusOf(id(d)));
        assertEquals("USED",f.jdbc.queryForObject("SELECT status FROM ink_demand_reservation WHERE line_id=?",String.class,line));
        assertEquals(0,new BigDecimal("2").compareTo(f.jdbc.queryForObject("SELECT used_grams FROM ink_demand_reservation WHERE line_id=?",BigDecimal.class,line)));
    }

    @Test void duplicateMixReplayReturnsSameBatchAndClosedDemandRejectsUsageInSameTransaction() {
        var d=demand(Nature.CONSUME,Source.PRODUCTION_ORDER,new BigDecimal("2"));long line=line(d);
        String mixKey=key();
        var first=mix("T2","2",List.of(line),mixKey);
        var replay=mix("T3","2",List.of(line),mixKey); // 同一请求标识重放：不得生成第二张调配单。
        assertEquals(((Number)first.get("batchId")).longValue(),((Number)replay.get("batchId")).longValue());
        assertTrue((Boolean)replay.get("replayed"));
        assertThrows(BusinessException.class,()->mix("T3","2",List.of(line,999L),mixKey)); // 同键不同内容必须拒绝
        assertEquals(1,count("SELECT COUNT(*) FROM ink_batch"));assertEquals(1,count("SELECT COUNT(*) FROM ink_ledger WHERE transaction_type='IN'"));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_demand_allocation"));
        long batch=((Number)first.get("batchId")).longValue();
        action(()->service.close(id(d),"客户取消"));
        String usage=key();
        // 关闭后拒绝领用：用墨/OUT 与需求回填在同一事务内整体回滚。
        assertThrows(BusinessException.class,()->action(()->{f.ledger.writeOutbound(batch,11,"WO11",usage,BigDecimal.ONE,"领用","ink-test");service.usageRecorded(11,batch,usage,BigDecimal.ONE);}));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_ledger"));
        assertEquals(0,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE status='POSTED'"));
    }

    @Test void mixRejectsCrossColorReplenishmentAndNeedsClosedOrSpentLinesExcluded() {
        var a=demand(Nature.CONSUME,Source.MANUAL,BigDecimal.TEN);var b=run(()->service.create(new Create(Source.MANUAL,null,"",Nature.CONSUME,key(),"",List.of(new Line("C2",BigDecimal.TEN)))));
        assertThrows(BusinessException.class,()->run(()->service.mixPlan(new MixPlan(List.of(line(a),line(b))))));
        var replenish=demand(Nature.REPLENISH,Source.MANUAL,BigDecimal.ONE);
        assertThrows(BusinessException.class,()->run(()->service.mixPlan(new MixPlan(List.of(line(replenish))))));
        // 合并批次色号必须与被合并需求一致。
        assertThrows(BusinessException.class,()->run(()->service.mixCreate(new MixCreate(mixInput("T9","C2","5"),new Mix(key(),List.of(line(a)))))));
        // 已关闭需求行不可再参与合并；未关闭的消耗行在拣选池可见剩余量。
        action(()->service.close(id(b),"取消"));
        assertEquals(1,query.openLines("C1").size());
        assertThrows(BusinessException.class,()->run(()->service.mixPlan(new MixPlan(List.of(line(b))))));
    }
    // ===== dev-20261216-023：已调配待领用 / 可调配余量 / 撤销报废释放 =====
    @Test void mixedLineCountsPlannedAndCannotBeMixedAgain() {
        var d=demand(Nature.CONSUME,Source.MANUAL,new BigDecimal("10"));long line=line(d);
        var before=openLine(line);
        assertNotNull(before);
        assertEquals(0,decimal(before,"plannedGrams").signum());
        assertEquals(0,new BigDecimal("10").compareTo(decimal(before,"mixableGrams")));
        var mixed=mix("T2","10",List.of(line));
        long batch=((Number)mixed.get("batchId")).longValue();
        assertEquals(1,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE line_id=? AND batch_id=? AND status='PLANNED'",line,batch));
        var after=openLine(line);
        assertNotNull(after);
        assertEquals(0,new BigDecimal("10").compareTo(decimal(after,"plannedGrams")));
        assertEquals(0,decimal(after,"mixableGrams").signum());
        assertEquals(0,new BigDecimal("10").compareTo(decimal(after,"remainingGrams")));
        var error=assertThrows(BusinessException.class,()->mix("T3","2",List.of(line)));
        assertTrue(error.getMessage().contains("已调配待领用"),error.getMessage());
        assertThrows(BusinessException.class,()->run(()->service.mixPlan(new MixPlan(List.of(line)))));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_batch"));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_demand_allocation"));
    }

    @Test void partialMixLeavesMixableForTopUpThenBlocksAtFull() {
        var d=demand(Nature.CONSUME,Source.MANUAL,new BigDecimal("10"));long line=line(d);
        mix("T2","4",List.of(line));
        var partial=openLine(line);
        assertNotNull(partial);
        assertEquals(0,new BigDecimal("4").compareTo(decimal(partial,"plannedGrams")));
        assertEquals(0,new BigDecimal("6").compareTo(decimal(partial,"mixableGrams")));
        mix("T3","6",List.of(line));
        var full=openLine(line);
        assertNotNull(full);
        assertEquals(0,new BigDecimal("10").compareTo(decimal(full,"plannedGrams")));
        assertEquals(0,decimal(full,"mixableGrams").signum());
        assertThrows(BusinessException.class,()->mix("T4","1",List.of(line)));
        assertEquals(2,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE line_id=? AND status='PLANNED'",line));
    }

    @Test void plannedFromVoidOrCancelledBatchIsNotCountedAsMixable() {
        var d=demand(Nature.CONSUME,Source.MANUAL,new BigDecimal("10"));long line=line(d);
        long batch=((Number)mix("T2","10",List.of(line)).get("batchId")).longValue();
        f.jdbc.update("UPDATE ink_batch SET status='VOID' WHERE batch_id=?",batch);
        var voided=openLine(line);
        assertNotNull(voided);
        assertEquals(0,decimal(voided,"plannedGrams").signum());
        assertEquals(0,new BigDecimal("10").compareTo(decimal(voided,"mixableGrams")));
        f.jdbc.update("UPDATE ink_batch SET status='CANCELLED' WHERE batch_id=?",batch);
        var cancelled=openLine(line);
        assertNotNull(cancelled);
        assertEquals(0,decimal(cancelled,"plannedGrams").signum());
        assertEquals(0,new BigDecimal("10").compareTo(decimal(cancelled,"mixableGrams")));
    }

    @Test void cancellingBatchReleasesPlannedAllocationAndAllowsRemix() {
        var d=demand(Nature.CONSUME,Source.MANUAL,new BigDecimal("10"));long line=line(d);
        long batch=((Number)mix("T2","10",List.of(line)).get("batchId")).longValue();
        cancelBatch(batch,"撤销调配");
        assertEquals("RELEASED",f.jdbc.queryForObject("SELECT status FROM ink_demand_allocation WHERE line_id=? AND batch_id=?",String.class,line,batch));
        var after=openLine(line);
        assertNotNull(after);
        assertEquals(0,decimal(after,"plannedGrams").signum());
        assertEquals(0,new BigDecimal("10").compareTo(decimal(after,"mixableGrams")));
        cancelBatch(batch,"再次撤销"); // 重复撤销幂等
        assertEquals("RELEASED",f.jdbc.queryForObject("SELECT status FROM ink_demand_allocation WHERE line_id=? AND batch_id=?",String.class,line,batch));
        var remixed=mix("T3","10",List.of(line));
        long next=((Number)remixed.get("batchId")).longValue();
        assertTrue(next!=batch);
        assertEquals("PLANNED",f.jdbc.queryForObject("SELECT status FROM ink_demand_allocation WHERE line_id=? AND batch_id=?",String.class,line,next));
        assertEquals(2,count("SELECT COUNT(*) FROM ink_batch"));
    }

    @Test void usageBackfillReducesPlannedAndIncreasesPostedInOpenLines() {
        var d=demand(Nature.CONSUME,Source.PRODUCTION_ORDER,new BigDecimal("10"));long line=line(d);
        long batch=((Number)mix("T2","10",List.of(line)).get("batchId")).longValue();
        String usage=key();
        action(()->f.ledger.writeOutbound(batch,11,"WO11",usage,new BigDecimal("4"),"领用","ink-test"));
        run(()->service.usageRecorded(11,batch,usage,new BigDecimal("4")));
        var after=openLine(line);
        assertNotNull(after);
        assertEquals(0,new BigDecimal("4").compareTo(decimal(after,"postedGrams")));
        assertEquals(0,new BigDecimal("6").compareTo(decimal(after,"plannedGrams")));
        assertEquals(0,decimal(after,"mixableGrams").signum());
        assertEquals(0,new BigDecimal("6").compareTo(decimal(after,"remainingGrams")));
    }

    @Test void voidingBatchReleasesOnlyPlannedAndKeepsPostedAllocation() {
        var d=demand(Nature.CONSUME,Source.PRODUCTION_ORDER,new BigDecimal("10"));long line=line(d);
        long batch=((Number)mix("T2","10",List.of(line)).get("batchId")).longValue();
        String usage=key();
        action(()->f.ledger.writeOutbound(batch,11,"WO11",usage,new BigDecimal("4"),"领用","ink-test"));
        run(()->service.usageRecorded(11,batch,usage,new BigDecimal("4")));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE line_id=? AND batch_id=? AND status='POSTED'",line,batch));
        assertEquals(0,new BigDecimal("6").compareTo(f.jdbc.queryForObject("SELECT COALESCE(SUM(grams),0) FROM ink_demand_allocation WHERE line_id=? AND batch_id=? AND status='PLANNED'",BigDecimal.class,line,batch)));
        var before=openLine(line);
        assertNotNull(before);
        assertEquals(0,new BigDecimal("4").compareTo(decimal(before,"postedGrams")));
        assertEquals(0,new BigDecimal("6").compareTo(decimal(before,"plannedGrams")));
        assertEquals(0,decimal(before,"mixableGrams").signum());
        voidBatch(batch,"T2",new BigDecimal("10"));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE line_id=? AND batch_id=? AND status='POSTED'",line,batch));
        assertEquals(0,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE line_id=? AND batch_id=? AND status='PLANNED'",line,batch));
        assertEquals(1,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE line_id=? AND batch_id=? AND status='RELEASED'",line,batch));
        var after=openLine(line);
        assertNotNull(after);
        assertEquals(0,new BigDecimal("4").compareTo(decimal(after,"postedGrams")));
        assertEquals(0,decimal(after,"plannedGrams").signum());
        assertEquals(0,new BigDecimal("6").compareTo(decimal(after,"mixableGrams")));
        voidBatch(batch,"T2",new BigDecimal("10")); // 重复报废幂等
        assertEquals(1,count("SELECT COUNT(*) FROM ink_demand_allocation WHERE line_id=? AND batch_id=? AND status='RELEASED'",line,batch));
        var remixed=mix("T3","6",List.of(line));
        long next=((Number)remixed.get("batchId")).longValue();
        assertEquals("PLANNED",f.jdbc.queryForObject("SELECT status FROM ink_demand_allocation WHERE line_id=? AND batch_id=?",String.class,line,next));
    }

}
