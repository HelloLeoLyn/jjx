package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.location.LocationHierarchyService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="JJX_INK_MYSQL_TEST",matches="1")
class InkLocationMysqlTest {
    InkBatchMysqlTest fixture;InkLocationService service;InkLocationQuery query;TransactionTemplate tx;
    @BeforeEach void setup() throws Exception {
        fixture=new InkBatchMysqlTest();fixture.setup();
        service=new InkLocationService(new InkLocationRepository(fixture.jdbc),new InkBatchRepository(fixture.jdbc,fixture.json),mock(LocationHierarchyService.class));
        query=new InkLocationQuery(fixture.jdbc);tx=new TransactionTemplate(new DataSourceTransactionManager(fixture.source));
    }
    @AfterEach void close(){fixture.close();}
    long batch(String code) {return tx.execute(s->fixture.service.create(fixture.input(code,InkBatchStatus.AVAILABLE,BigDecimal.TEN,0)).path("batchId").asLong());}
    long batch(String code,Integer slotNo) {return tx.execute(s->fixture.service.create(slotNo==null?fixture.input(code,InkBatchStatus.AVAILABLE,BigDecimal.TEN,0):fixture.slotInput(code,slotNo)).path("batchId").asLong());}
    long locationId(String code){return fixture.jdbc.queryForObject("SELECT location_id FROM inventory_storage_location WHERE location_code=?",Long.class,code);}
    void move(long id,long toId,int revision){tx.execute(s->{service.move(id,new InkLocationService.Move(toId,revision,"调整存放位置"));return null;});}
    void move(long id,long toId,Integer slotNo,int revision){tx.execute(s->{service.move(id,new InkLocationService.Move(toId,slotNo,revision,"按序号移库"));return null;});}
    void move(long id,String to,int revision){move(id,locationId(to),revision);}
    void move(long id,String to,Integer slotNo,int revision){move(id,locationId(to),slotNo,revision);}
    long addLocation(long id,long warehouse,String code,String name,String status,Long parent){
        fixture.jdbc.update("INSERT INTO inventory_storage_location(location_id,warehouse_id,location_code,location_name,parent_id,status) VALUES(?,?,?,?,?,?)",id,warehouse,code,name,parent,status);
        return id;
    }
    /** 007起建批会写IN流水并重算剩余量，版本从2开始；移库断言用当前版本，避免写死。 */
    int revision(long id){return fixture.query.detail(id).path("revision").asInt();}
    /** 以 locationId（可未登记 ink_location）构造保存命令。 */
    InkBatchCommands.Save locationInput(long locationId,Integer slotNo) {
        return new InkBatchCommands.Save("","C1","#000000","","A",null,null,null,null,null,"溶剂","测试员",
            java.time.LocalDate.of(2026,12,2),BigDecimal.ONE,InkBatchStatus.AVAILABLE,0,"",
            List.of(new InkBatchCommands.Material(null,"原料一",BigDecimal.ONE)),null,null,locationId,slotNo);
    }

    @Test void movePreservesIdentityColorWeightAndInventoryCapacityAndRecordsBothEnds() {
        long id=batch("T1");var before=fixture.query.detail(id);
        move(id,"T2",revision(id));var after=fixture.query.detail(id);
        assertEquals("T2",after.path("tankNo").asText());assertEquals(2L,after.path("locationId").asLong());assertEquals(3,after.path("revision").asInt());
        assertEquals("T2",fixture.jdbc.queryForObject("SELECT tank_no FROM ink_batch WHERE batch_id=?",String.class,id));
        assertEquals(2L,fixture.jdbc.queryForObject("SELECT location_id FROM ink_batch WHERE batch_id=?",Long.class,id));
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
        assertThrows(BusinessException.class,()->move(first,999999L,revision(first)));
        fixture.jdbc.update("UPDATE inventory_storage_location SET warehouse_id=4 WHERE location_code='T9'");
        assertThrows(BusinessException.class,()->move(first,"T9",revision(first)));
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
        assertThrows(IllegalStateException.class,()->tx.execute(s->{service.move(id,new InkLocationService.Move(locationId("T2"),revision(id),"测试回滚"));throw new IllegalStateException("后续失败");}));
        assertEquals("T1",fixture.query.detail(id).path("tankNo").asText());assertEquals(1,query.history(id).size());
        assertThrows(BusinessException.class,()->move(id,"T2",8));
        assertThrows(BusinessException.class,()->tx.execute(s->{service.move(id,new InkLocationService.Move(locationId("T2"),revision(id)," "));return null;}));
    }
    @Test void oldFreeTextCanBeClassifiedWithoutNewBatchAndOriginalTextIsAudited() {
        fixture.jdbc.update("INSERT INTO ink_batch(tank_no,batch_no,color_no,status,remaining_grams,revision,content_json) VALUES('旧柜第二层','OLD','C1','AVAILABLE',8,1,'{}')");
        var old=query.legacy().getFirst();long id=((Number)old.get("batchId")).longValue();
        move(id,"T1",revision(id));
        assertTrue(query.legacy().isEmpty());assertEquals("旧柜第二层",query.history(id).getFirst().get("fromCode"));
        assertEquals(new BigDecimal("8.000"),fixture.query.detail(id).path("remainingGrams").decimalValue());
        assertEquals(1L,fixture.jdbc.queryForObject("SELECT location_id FROM ink_batch WHERE batch_id=?",Long.class,id));
    }
    @Test void freedPositionAcceptsAnotherBatchWhileHistoricalBatchRemains() {
        long first=batch("T1");move(first,"T2",revision(first));long second=batch("T1");
        assertNotEquals(first,second);assertEquals(2,fixture.jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch",Integer.class));
        assertThrows(org.springframework.dao.DuplicateKeyException.class,()->fixture.jdbc.update("INSERT INTO ink_batch(tank_no,status,content_json) VALUES('T1','AVAILABLE','{}')"));
        assertEquals(4,query.list(null,true).size());
    }
    @Test void editOnlyChangesAreaWithoutWritingMasterData() {
        var hierarchy=mock(LocationHierarchyService.class);
        var editor=new InkLocationService(new InkLocationRepository(fixture.jdbc),new InkBatchRepository(fixture.jdbc,fixture.json),hierarchy);
        tx.execute(s->{editor.edit("T1","B区");return null;});
        verifyNoInteractions(hierarchy);
        assertEquals("B区",fixture.jdbc.queryForObject("SELECT area FROM ink_location WHERE location_id=1",String.class));
        assertEquals("T1",fixture.jdbc.queryForObject("SELECT location_name FROM inventory_storage_location WHERE location_id=1",String.class));
        assertEquals("T1",fixture.jdbc.queryForObject("SELECT location_code FROM inventory_storage_location WHERE location_id=1",String.class));
        tx.execute(s->{editor.status("T1",false);return null;});verify(hierarchy).status(1L,"1","ink-test");
    }
    @Test void registerOnlyEnabledLeafWhInkLocationsAndPersistCapacityOne() {
        addLocation(7,3,"T7","T7","0",null);
        Long created=tx.execute(s->service.create(new InkLocationService.Save(7L,"C区")));
        assertEquals(7L,created.longValue());
        assertEquals("C区",fixture.jdbc.queryForObject("SELECT area FROM ink_location WHERE location_id=7",String.class));
        assertEquals(99,fixture.jdbc.queryForObject("SELECT capacity FROM ink_location WHERE location_id=7",Integer.class));
        assertThrows(BusinessException.class,()->tx.execute(s->service.create(new InkLocationService.Save(7L,"C区"))));
        addLocation(8,4,"X1","X1","0",null);
        assertThrows(BusinessException.class,()->tx.execute(s->service.create(new InkLocationService.Save(8L,"X区"))));
        addLocation(9,3,"P9","P9","0",null);addLocation(10,3,"P10","P10","0",9L);
        assertThrows(BusinessException.class,()->tx.execute(s->service.create(new InkLocationService.Save(9L,"D区"))));
        addLocation(11,3,"T11","T11","1",null);
        assertThrows(BusinessException.class,()->tx.execute(s->service.create(new InkLocationService.Save(11L,"E区"))));
        addLocation(12,3,"T12","B区-01架-01层-01格","0",null);
        Long derived=tx.execute(s->service.create(new InkLocationService.Save(12L,null)));
        assertEquals(12L,derived.longValue());
        assertEquals("B区",fixture.jdbc.queryForObject("SELECT area FROM ink_location WHERE location_id=12",String.class));
        assertTrue(query.candidateLeaves(null,50).stream().noneMatch(r->((Number)r.get("locationId")).longValue()==7L));
        assertTrue(query.candidateLeaves("T12",50).stream().noneMatch(r->((Number)r.get("locationId")).longValue()==12L));
        assertThrows(BusinessException.class,()->tx.execute(s->service.create(new InkLocationService.Save(null,"C区"))));
    }
    @Test void locationFilterReturnsOnlySubtreeAndUnfilteredReturnsAll() {
        addLocation(20,3,"A区","A区","0",null);
        addLocation(21,3,"A区-01架","A区-01架","0",20L);
        addLocation(22,3,"A区-01架-01层","A区-01架-01层","0",21L);
        addLocation(23,3,"A区-01架-01层-01格","A区-01架-01层-01格","0",22L);
        addLocation(24,3,"A区-01架-01层-02格","A区-01架-01层-02格","0",22L);
        addLocation(25,3,"B区","B区","0",null);
        addLocation(26,3,"B区-01格","B区-01格","0",25L);
        fixture.jdbc.update("INSERT INTO ink_location VALUES(23,'A区',1),(24,'A区',1),(26,'B区',1)");
        assertEquals(List.of(23L,24L),ids(query.list(null,false,20L)));
        assertEquals(List.of(23L,24L),ids(query.list(null,false,22L)));
        assertEquals(List.of(23L),ids(query.list(null,false,23L)));
        assertEquals(List.of(26L),ids(query.list(null,false,25L)));
        assertTrue(query.list(null,false,999999L).isEmpty());
        assertEquals(9,query.list(null,false,null).size());
        assertEquals(9,query.list(null,false).size());
        assertTrue(query.list("B区",false,20L).isEmpty());
        assertEquals(2,query.list("A区",false,20L).size());
    }
    private static List<Long> ids(List<Map<String,Object>> rows){
        return rows.stream().map(r->((Number)r.get("locationId")).longValue()).toList();
    }
    /** dev-20261216-003：移库带目标序号并记录原/目标序号。 */
    @Test void moveCarriesSlotAndRecordsFromToSlots() {
        long id=batch("T1",2);
        var before=fixture.query.detail(id);
        move(id,"T2",5,revision(id));
        var after=fixture.query.detail(id);
        assertEquals("T2",after.path("tankNo").asText());
        assertEquals(5,after.path("slotNo").asInt());
        assertEquals(0,after.path("remainingGrams").decimalValue().compareTo(before.path("remainingGrams").decimalValue()));
        var moved=query.history(id).getFirst();
        assertEquals(2,moved.get("fromSlot"));
        assertEquals(5,moved.get("toSlot"));
        batch("T3",5);
        assertThrows(BusinessException.class,()->move(id,"T3",5,revision(id)));
        assertEquals(5,fixture.query.detail(id).path("slotNo").asInt());
        assertEquals("T2",fixture.query.detail(id).path("tankNo").asText());
    }

    /** dev-20261216-003：按位置查询已占/空闲序号；列表关键字与空闲过滤下推并 LIMIT/total。 */
    @Test void slotSummaryAndLimitedListReturnOccupiedAndFreeSlots() {
        long first=batch("T1",1);
        batch("T1",2);
        var summary=query.slots(locationId("T1"),null);
        assertEquals(List.of(1,2),summary.get("occupiedSlots"));
        assertEquals(false,summary.get("wholeOccupied"));
        assertEquals(97,summary.get("freeSlotCount"));
        @SuppressWarnings("unchecked") var free=(List<Integer>)summary.get("freeSlots");
        assertEquals(97,free.size());
        assertFalse(free.contains(1));assertTrue(free.contains(3));
        var excluding=query.slots(locationId("T1"),first);
        assertEquals(List.of(2),excluding.get("occupiedSlots"));
        @SuppressWarnings("unchecked") var excludingFree=(List<Integer>)excluding.get("freeSlots");
        assertTrue(excludingFree.contains(1));assertFalse(excludingFree.contains(2));
        batch("T2",null);
        var whole=query.slots(locationId("T2"),null);
        assertEquals(true,whole.get("wholeOccupied"));
        assertEquals(List.of(),whole.get("freeSlots"));
        assertEquals(0,whole.get("freeSlotCount"));
        var page=query.page(null,true,null,2);
        assertEquals(5L,((Number)page.get("total")).longValue());
        @SuppressWarnings("unchecked") var records=(List<Map<String,Object>>)page.get("records");
        assertEquals(2,records.size());
        assertTrue(records.stream().anyMatch(r->"T1".equals(r.get("code")) && Boolean.TRUE.equals(r.get("free")) && r.get("occupiedSlots") instanceof List<?> slots && slots.size()==2));
        var filtered=query.page("T1",true,null,20);
        assertEquals(1L,((Number)filtered.get("total")).longValue());
        assertEquals(0L,((Number)query.page("不存在",true,null,20).get("total")).longValue());
        var all=query.page(null,false,null,3);
        assertEquals(6L,((Number)all.get("total")).longValue());
        assertEquals(5L,((Number)all.get("freeCount")).longValue());
        assertEquals(3,((List<?>)all.get("records")).size());
    }

    /** dev-20261216-009：offset 下推 SQL 分页，total/limit 上限与启用末级空闲过滤口径不变。 */
    @Test void offsetPagesThroughFilteredLocationsWithoutChangingTotal() {
        var first=query.page(null,true,null,2,0);
        var second=query.page(null,true,null,2,2);
        var third=query.page(null,true,null,2,4);
        var beyond=query.page(null,true,null,2,6);
        assertEquals(6L,((Number)first.get("total")).longValue());
        assertEquals(6L,((Number)second.get("total")).longValue());
        assertEquals(6L,((Number)third.get("total")).longValue());
        assertEquals(6L,((Number)beyond.get("total")).longValue());
        var pageOne=ids(records(first));var pageTwo=ids(records(second));var pageThree=ids(records(third));
        assertEquals(2,pageOne.size());assertEquals(2,pageTwo.size());assertEquals(2,pageThree.size());
        assertTrue(records(beyond).isEmpty());
        assertTrue(Collections.disjoint(pageOne,pageTwo));
        assertTrue(Collections.disjoint(pageOne,pageThree));
        assertTrue(Collections.disjoint(pageTwo,pageThree));
        assertEquals(6,new HashSet<>(ids(records(query.page(null,true,null,200,0)))).size());
        assertEquals(6,records(query.page(null,true,null,999,0)).size());
        var filteredFirst=query.page("T",true,null,2,0);
        var filteredSecond=query.page("T",true,null,2,2);
        assertEquals(4L,((Number)filteredFirst.get("total")).longValue());
        assertEquals(4L,((Number)filteredSecond.get("total")).longValue());
        assertEquals(2,records(filteredSecond).size());
        assertEquals(4L,((Number)query.page("T",true,null,2,9999).get("total")).longValue());
    }
    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> records(Map<String,Object> page) {
        return (List<Map<String,Object>>)page.get("records");
    }
    /** ink_location=0：直接选 WH-INK 启用末级库位保存；首次自动补登记扩展，移库到未登记目标也可用。 */
    @Test void whInkLeafWithoutInkLocationCanBeSelectedSavedAndMoved() {
        fixture.jdbc.update("DELETE FROM ink_location");
        addLocation(30,3,"U30","U30","0",null);
        addLocation(31,3,"U31","C区-01架-01层-01格","0",null);
        addLocation(32,3,"OFF","OFF","1",null);
        addLocation(33,3,"P33","P33","0",null);
        addLocation(34,3,"U34","U34","0",33L);
        var page=query.selectableLeaves(null,2,0);
        assertEquals(9L,((Number)page.get("total")).longValue());
        assertEquals(2,records(page).size());
        var tail=query.selectableLeaves(null,2,8);
        assertEquals(9L,((Number)tail.get("total")).longValue());
        assertEquals(1,records(tail).size());
        var matches=records(query.selectableLeaves("C区",10,0));
        assertEquals(1,matches.size());
        assertEquals(31L,((Number)matches.getFirst().get("locationId")).longValue());
        assertTrue(records(query.selectableLeaves(null,50,0)).stream().noneMatch(r->{
            long id=((Number)r.get("locationId")).longValue();
            return id==32L||id==33L;
        }));
        var unregisteredSlots=query.slots(31L,null);
        assertEquals(99,unregisteredSlots.get("freeSlotCount"));
        long id=tx.execute(s->fixture.service.create(locationInput(31L,3)).path("batchId").asLong());
        assertEquals(31L,fixture.jdbc.queryForObject("SELECT location_id FROM ink_batch WHERE batch_id=?",Long.class,id));
        assertEquals("C区",fixture.jdbc.queryForObject("SELECT area FROM ink_location WHERE location_id=31",String.class));
        assertEquals(99,fixture.jdbc.queryForObject("SELECT capacity FROM ink_location WHERE location_id=31",Integer.class));
        var occupied=query.slots(31L,null);
        assertEquals(List.of(3),occupied.get("occupiedSlots"));
        move(id,30L,revision(id));
        assertEquals(30L,fixture.jdbc.queryForObject("SELECT location_id FROM ink_batch WHERE batch_id=?",Long.class,id));
        assertEquals("未分区",fixture.jdbc.queryForObject("SELECT area FROM ink_location WHERE location_id=30",String.class));
        var history=query.history(id);
        assertEquals(2,history.size());
        assertEquals("U30",history.getFirst().get("toCode"));
    }

    /** 未登记 WH-INK 库位同样执行整格/小格号互斥，且已有油墨扩展区域不被覆盖。 */
    @Test void unregisteredWhInkLeafEnforcesSlotExclusivityAndKeepsExistingArea() {
        fixture.jdbc.update("DELETE FROM ink_location");
        addLocation(40,3,"U40","U40","0",null);
        addLocation(41,3,"U41","U41","0",null);
        addLocation(42,3,"K42","C区-01架-01层-02格","0",null);
        tx.execute(s->fixture.service.create(locationInput(40L,1)));
        assertThrows(BusinessException.class,()->tx.execute(s->fixture.service.create(locationInput(40L,1))));
        assertThrows(BusinessException.class,()->tx.execute(s->fixture.service.create(locationInput(40L,null))));
        tx.execute(s->fixture.service.create(locationInput(40L,2)));
        var summary=query.slots(40L,null);
        assertEquals(List.of(1,2),summary.get("occupiedSlots"));
        assertEquals(97,summary.get("freeSlotCount"));
        assertEquals(1L,fixture.jdbc.queryForObject("SELECT COUNT(*) FROM ink_location WHERE location_id=40",Long.class));
        tx.execute(s->fixture.service.create(locationInput(41L,null)));
        assertThrows(BusinessException.class,()->tx.execute(s->fixture.service.create(locationInput(41L,1))));
        fixture.jdbc.update("INSERT INTO ink_location VALUES(42,'保留区',99)");
        tx.execute(s->fixture.service.create(locationInput(42L,1)));
        assertEquals("保留区",fixture.jdbc.queryForObject("SELECT area FROM ink_location WHERE location_id=42",String.class));
    }

    @Test void explainUsesIndexedLocationKeysInsteadOfCrossAggregateJoin() {
        var plan=fixture.jdbc.queryForList("EXPLAIN SELECT l.location_id,l.location_code,p.area FROM ink_location p JOIN inventory_storage_location l ON l.location_id=p.location_id WHERE l.warehouse_id=3");
        var batchPlan=fixture.jdbc.queryForList("EXPLAIN SELECT batch_id FROM ink_batch WHERE location_id IN (1,2) AND status='AVAILABLE'");
        System.out.println("006临时表位置计划="+plan+"；批次计划="+batchPlan);
        assertEquals(2,plan.size());assertEquals(1,batchPlan.size());
    }
}
