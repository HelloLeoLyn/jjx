package com.jjx.engineering.printing.ink;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static com.jjx.engineering.printing.ink.InkDemandCommands.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class InkDemandOrderEntryTest {
    @Test void twoConcurrentEntryRequestsSerializeOnRealOrderAndCreateExactlyOneDemand() throws Exception {
        var source=new JdbcDataSource();source.setURL("jdbc:h2:mem:order_demand_"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000");
        var jdbc=new JdbcTemplate(source);jdbc.execute("CREATE TABLE production_order(order_id BIGINT PRIMARY KEY,order_no VARCHAR(30),order_type VARCHAR(30),order_status INT,work_spec_version_id BIGINT)");
        jdbc.execute("CREATE TABLE ink_demand(demand_id BIGINT PRIMARY KEY,source_id BIGINT)");jdbc.update("INSERT INTO production_order VALUES(11,'WO11','WORK_ORDER',3,8)");
        var repository=new InkDemandRepository(jdbc);var query=mock(InkDemandQuery.class);
        when(query.orderDemands(11)).thenAnswer(call->jdbc.queryForList("SELECT demand_id AS demandId FROM ink_demand WHERE source_id=11"));
        var service=spy(new InkDemandService(repository,query,mock(InkLedgerQuery.class),mock(InkLedgerRepository.class),mock(InkBatchService.class),mock(RedisSequenceService.class),jdbc,new ObjectMapper()));
        AtomicInteger created=new AtomicInteger();doAnswer(call->{created.incrementAndGet();jdbc.update("INSERT INTO ink_demand VALUES(1,11)");return Map.of("demandId",1L);}).when(service).create(any(Create.class));
        var input=new Create(Source.PRODUCTION_ORDER,11L,"",Nature.CONSUME,"request","",List.of(new Line("C1",java.math.BigDecimal.TEN)));
        var tx=new TransactionTemplate(new DataSourceTransactionManager(source));var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            Callable<Map<String,Object>> action=()->{start.await();return tx.execute(status->service.createForOrder(11,input));};
            var a=pool.submit(action);var b=pool.submit(action);start.countDown();var first=a.get(10,TimeUnit.SECONDS);var second=b.get(10,TimeUnit.SECONDS);
            assertNotEquals(first.get("reused"),second.get("reused"));assertEquals(1,created.get());assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM ink_demand",Integer.class));
        } finally {pool.shutdown();}
    }
    @Test void plansCannotBeUsedAsDemandSources() {
        var repository=mock(InkDemandRepository.class);when(repository.order(11)).thenReturn(Map.of("order_type","PLAN"));
        var service=new InkDemandService(repository,mock(InkDemandQuery.class),mock(InkLedgerQuery.class),mock(InkLedgerRepository.class),mock(InkBatchService.class),mock(RedisSequenceService.class),mock(JdbcTemplate.class),new ObjectMapper());
        var input=new Create(Source.PRODUCTION_ORDER,11L,"",Nature.CONSUME,"request","",List.of());
        assertThrows(BusinessException.class,()->service.createForOrder(11,input));verify(repository,never()).create(any(),anyString(),anyString(),anyString(),any());
    }
}
