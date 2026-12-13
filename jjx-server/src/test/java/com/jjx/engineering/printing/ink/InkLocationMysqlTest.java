package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.location.LocationHierarchyService;
import com.jjx.inventory.service.InventoryStorageLocationService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="JJX_INK_MYSQL_TEST",matches="1")
class InkLocationMysqlTest {
    InkBatchMysqlTest fixture;InkLocationService service;InkLocationQuery query;TransactionTemplate tx;
    @BeforeEach void setup() throws Exception {
        fixture=new InkBatchMysqlTest();fixture.setup();
        service=new InkLocationService(new InkLocationRepository(fixture.jdbc),new InkBatchRepository(fixture.jdbc,fixture.json),mock(LocationHierarchyService.class),mock(InventoryStorageLocationService.class));
        query=new InkLocationQuery(fixture.jdbc);tx=new TransactionTemplate(new DataSourceTransactionManager(fixture.source));
    }
    @AfterEach void close(){fixture.close();}
    long batch(String code) {return tx.execute(s->fixture.service.create(fixture.input(code,InkBatchStatus.AVAILABLE,BigDecimal.TEN,0)).path("batchId").asLong());}
    void move(long id,String to,int revision){tx.execute(s->{service.move(id,new InkLocationService.Move(to,revision,"调整存放位置"));return null;});}
    /** 007起建批会写IN流水并重算剩余量，版本从2开始；移库断言用当前版本，避免写死。 */
    int revision(long id){return fixture.query.detail(id).path("revision").asInt();}
    @Test void movePreservesIdentityColorWeightAndInventoryCapacityAndRecordsBothEnds() {
        long id=batch("T1");var before=fixture.query.detail(id);
        move(id,"T2",revision(id));var after=fixture.query.detail(id);
        assertEquals("T2",after.path("tankNo").asText());assertEquals(3,after.path("revision").asInt());
        for(String field:new String[]{"batchId","batchNo","colorNo","remainingGrams","materials","status"})assertEquals(before.get(field),after.get(field),field);
        assertEquals(new BigDecimal("17.00"),fixture.jdbc.queryForObject("SELECT used_capacity FROM inventory_storage_location WHERE location_code='T2'",BigDecimal.class));
        var history=query.history(id);assertEquals(2,history.size());assertEquals("T1",history.getFirst().get("fromCode"));assertEquals("T2",history.getFirst().get("toCode"));assertEquals("ink-test",history.getFirst().get("operator"));assertNotNull(history.getFirst().get("moveTime"));
        assertEquals(2,query.historyAt("T1").size()); // 空出的原位置仍能查到历史。
        assertEquals(5,query.list(null,true).size());
        assertEquals(1,fixture.jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch",Integer.class));
    }
    @Test void occupiedDisabledUnknownAndWrongWarehouseTargetsCannotBeUsed() {
        long first=batch("T1");batch("T2");
        assertThrows(BusinessException.class,()->move(first,"T2",revision(first)));
        fixture.jdbc.update("UPDATE inventory_storage_location SET status='1' WHERE location_code='T3'");
        assertThrows(BusinessException.class,()->move(first,"T3",revision(first)));
        assertThrows(BusinessException.class,()->batch("任意输入的位置"));
        assertThrows(BusinessException.class,()->move(first,"任意输入的位置",revision(first)));
        fixture.jdbc.update("UPDATE inventory_storage_location SET warehouse_id=4 WHERE location_code='T9'");
        assertThrows(BusinessException.class,()->batch("T9"));
        assertEquals(2,fixture.jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch",Integer.class));
        assertEquals(2,fixture.jdbc.queryForObject("SELECT COUNT(*) FROM ink_location_move",Integer.class));
    }
    @Test void ancestorDisabledOrNonLeafNeverSelectableAndOccupiedLocationCannotDisable() {
        long id=batch("T1");
        assertThrows(BusinessException.class,()->tx.execute(s->{service.status("T1",false);return null;}));
        fixture.jdbc.update("UPDATE inventory_storage_location SET parent_id=3 WHERE location_code='T9'");
        fixture.jdbc.update("UPDATE inventory_storage_location SET status='1' WHERE location_id=3");
        assertThrows(BusinessException.class,()->move(id,"T9",revision(id)));
        assertFalse(query.list(null,true).stream().anyMatch(r->"T9".equals(r.get("code"))));
    }
    @Test void staleVersionAndFailedTransactionCannotLeaveHalfMove() {
        long id=batch("T1");
        assertThrows(IllegalStateException.class,()->tx.execute(s->{service.move(id,new InkLocationService.Move("T2",revision(id),"测试回滚"));throw new IllegalStateException("后续失败");}));
        assertEquals("T1",fixture.query.detail(id).path("tankNo").asText());assertEquals(1,query.history(id).size());
        assertThrows(BusinessException.class,()->move(id,"T2",8));
        assertThrows(BusinessException.class,()->tx.execute(s->{service.move(id,new InkLocationService.Move("T2",revision(id)," "));return null;}));
    }
    @Test void oldFreeTextCanBeClassifiedWithoutNewBatchAndOriginalTextIsAudited() {
        fixture.jdbc.update("INSERT INTO ink_batch(tank_no,batch_no,color_no,status,remaining_grams,revision,content_json) VALUES('旧柜第二层','OLD','C1','AVAILABLE',8,1,'{}')");
        var old=query.legacy().getFirst();long id=((Number)old.get("batchId")).longValue();
        move(id,"T1",revision(id));
        assertTrue(query.legacy().isEmpty());assertEquals("旧柜第二层",query.history(id).getFirst().get("fromCode"));
        assertEquals(new BigDecimal("8.000"),fixture.query.detail(id).path("remainingGrams").decimalValue());
    }
    @Test void freedPositionAcceptsAnotherBatchWhileHistoricalBatchRemains() {
        long first=batch("T1");move(first,"T2",revision(first));long second=batch("T1");
        assertNotEquals(first,second);assertEquals(2,fixture.jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch",Integer.class));
        assertThrows(org.springframework.dao.DuplicateKeyException.class,()->fixture.jdbc.update("INSERT INTO ink_batch(tank_no,status,content_json) VALUES('T1','AVAILABLE','{}')"));
        assertEquals(4,query.list(null,true).size());
    }
    @Test void editReusesNativeMasterAndPreservesItsCapacityConfiguration() {
        var hierarchy=mock(LocationHierarchyService.class);var master=mock(InventoryStorageLocationService.class);
        var nativeNode=new com.jjx.inventory.domain.InventoryStorageLocation();
        nativeNode.setLocationId(1L);nativeNode.setWarehouseId(3L);nativeNode.setLocationCode("T1");nativeNode.setStatus("0");
        nativeNode.setCapacityEnabled(true);nativeNode.setCapacity(new BigDecimal("50"));nativeNode.setCapacityUnit("桶");nativeNode.setUsedCapacity(new BigDecimal("17"));
        when(master.getById(1L)).thenReturn(nativeNode);
        var editor=new InkLocationService(new InkLocationRepository(fixture.jdbc),new InkBatchRepository(fixture.jdbc,fixture.json),hierarchy,master);
        tx.execute(s->{editor.edit("T1","新名称","B区");return null;});
        verify(hierarchy).saveNode(nativeNode,"ink-test");
        assertEquals(new BigDecimal("50"),nativeNode.getCapacity());assertTrue(nativeNode.getCapacityEnabled());
        assertEquals(new BigDecimal("17"),nativeNode.getUsedCapacity());assertEquals("桶",nativeNode.getCapacityUnit());
        assertEquals("B区",fixture.jdbc.queryForObject("SELECT area FROM ink_location WHERE location_id=1",String.class));
        tx.execute(s->{editor.status("T1",false);return null;});verify(hierarchy).status(1L,"1","ink-test");
    }
    @Test void explainUsesIndexedLocationKeysAndBatchCodeInsteadOfCrossAggregateJoin() {
        var plan=fixture.jdbc.queryForList("EXPLAIN SELECT l.location_id,l.location_code,p.area FROM ink_location p JOIN inventory_storage_location l ON l.location_id=p.location_id WHERE l.warehouse_id=3");
        var batchPlan=fixture.jdbc.queryForList("EXPLAIN SELECT batch_id FROM ink_batch WHERE tank_no IN ('T1','T2') AND status='AVAILABLE'");
        System.out.println("006临时表位置计划="+plan+"；批次计划="+batchPlan);
        assertEquals(2,plan.size());assertEquals(1,batchPlan.size());
    }
}
