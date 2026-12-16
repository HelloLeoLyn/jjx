package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import java.sql.DriverManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 真实MySQL连接内临时表，不修改正式业务表/库存；连接关闭自动销毁。 */
@EnabledIfEnvironmentVariable(named="JJX_INK_MYSQL_TEST",matches="1")
class InkBatchMysqlTest {
    SingleConnectionDataSource source;
    JdbcTemplate jdbc;
    InkBatchService service;
    InkLedgerService ledger;
    InkBatchQuery query;
    RedisSequenceService sequences;
    ObjectMapper json=new ObjectMapper();
    org.mockito.MockedStatic<SecurityUtils> security;
    @BeforeEach void setup() throws Exception {
        source=new SingleConnectionDataSource(DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/jjx_erp_db?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8",System.getenv().getOrDefault("DB_USER","root"),System.getenv().getOrDefault("DB_PASS","123456")),true);
        jdbc=new JdbcTemplate(source);
        // dev-20261213-005：调墨仅接受启用的已建档色号；夹具隔离正式字典。
        jdbc.execute("CREATE TEMPORARY TABLE sys_dict_item(dict_code VARCHAR(50),item_value VARCHAR(100),is_active INT,deleted INT,tenant_id BIGINT)");
        jdbc.update("INSERT INTO sys_dict_item VALUES('engineering_color','C1',1,0,1)");
        jdbc.execute("CREATE TEMPORARY TABLE ink_batch(batch_id BIGINT AUTO_INCREMENT PRIMARY KEY,tank_no VARCHAR(64),location_id BIGINT,slot_no INT,batch_no VARCHAR(32) UNIQUE,color_no VARCHAR(100),product_id BIGINT,source_type VARCHAR(24),source_id BIGINT,source_no VARCHAR(64),source_process VARCHAR(200),status VARCHAR(24),remaining_grams DECIMAL(15,3),revision INT,content_json JSON,create_by VARCHAR(64),update_by VARCHAR(64),create_time DATETIME(3),update_time DATETIME(3),KEY idx_ink_batch_tank(tank_no)) COLLATE utf8mb4_unicode_ci");
        jdbc.execute("CREATE TEMPORARY TABLE ink_batch_material(id BIGINT AUTO_INCREMENT PRIMARY KEY,batch_id BIGINT,line_no INT,material_id BIGINT,material_name VARCHAR(200),weight_grams DECIMAL(15,3),UNIQUE(batch_id,line_no))");
        // dev-20261213-007：账本临时表（与迁移503同构，去掉自引用FK以便临时表创建）。
        jdbc.execute("CREATE TEMPORARY TABLE ink_ledger(ledger_id BIGINT AUTO_INCREMENT PRIMARY KEY,batch_id BIGINT NOT NULL,color_no VARCHAR(100),direction TINYINT,transaction_type VARCHAR(16),grams DECIMAL(15,3),order_id BIGINT,source_type VARCHAR(32),source_id BIGINT,source_no VARCHAR(64),operator_id BIGINT,operator_name VARCHAR(64),occurred_at DATETIME(3),request_id VARCHAR(64),reverse_of BIGINT,remark VARCHAR(300),create_time DATETIME(3),UNIQUE KEY uk_ink_ledger_request(request_id),KEY idx_ink_ledger_color(color_no,direction),KEY idx_ink_ledger_batch(batch_id),KEY idx_ink_ledger_order(order_id)) COLLATE utf8mb4_unicode_ci");
        InkLocationFixtures.setup(jdbc);
        jdbc.execute("ALTER TABLE ink_batch DROP INDEX uk_ink_active_location,ADD COLUMN active_slot_no INT GENERATED ALWAYS AS (CASE WHEN status='AVAILABLE' THEN COALESCE(slot_no,0) ELSE NULL END) STORED,ADD UNIQUE KEY uk_ink_active_location_slot(active_location_code,active_slot_no)");
        sequences=mock(RedisSequenceService.class);
        var nextNumber=new java.util.concurrent.atomic.AtomicInteger();
        when(sequences.generateBusinessNumberByType(anyString(),anyString(),anyString(),anyInt(),anyLong()))
            .thenAnswer(call->String.format("INK-2612-%04d",nextNumber.incrementAndGet()));
        query=new InkBatchQuery(jdbc,json);
        ledger=new InkLedgerService(new InkLedgerRepository(jdbc),new InkBatchRepository(jdbc,json));
        // 008：本类聚焦油墨账本语义；自动扣原料的联动由 InkRawDeductionMysqlTest 覆盖。
        service=new InkBatchService(new InkBatchRepository(jdbc,json),query,json,sequences,ledger,mock(InkRawStockService.class));
        ReflectionTestUtils.setField(service,"demandRepository",mock(InkDemandRepository.class));
        security=mockStatic(SecurityUtils.class);security.when(SecurityUtils::getUsername).thenReturn("ink-test");
        security.when(()->SecurityUtils.hasPermission("ink:view")).thenReturn(true);
    }
    @AfterEach void close() {if(security!=null)security.close();if(source!=null)source.destroy();}
    InkBatchCommands.Save input(String tank,InkBatchStatus status,BigDecimal remaining,int revision) {
        return new InkBatchCommands.Save(tank,"C1","#000000","","A",null,null,null,null,null,"溶剂","测试员",LocalDate.of(2026,12,2),remaining,status,revision,"盘点纠正",List.of(new InkBatchCommands.Material(null,"原料一",BigDecimal.ONE),new InkBatchCommands.Material(null,"原料二",new BigDecimal("2"))));
    }
    InkBatchCommands.Save slotInput(String tank,Integer slotNo) {
        return new InkBatchCommands.Save(tank,"C1","#000000","","A",null,null,null,null,null,"溶剂","测试员",LocalDate.of(2026,12,2),BigDecimal.ONE,InkBatchStatus.AVAILABLE,0,"",List.of(new InkBatchCommands.Material(null,"原料一",BigDecimal.ONE)),null,null,null,slotNo);
    }
    @Test void printRecordsKeepProductOrderAndCompleteMaterials() {
        jdbc.execute("CREATE TEMPORARY TABLE product(product_id BIGINT PRIMARY KEY,product_name VARCHAR(100),machine_model VARCHAR(100))");
        jdbc.update("INSERT INTO product(product_id,product_name) VALUES(3,'产品三'),(4,'产品四')");
        String content="{\"machineType\":\"M3\",\"colorSample\":\"#abc123\",\"worker\":\"张三\",\"mixedDate\":\"2026-12-05\",\"solvent\":\"油\"}";
        jdbc.update("INSERT INTO ink_batch(batch_id,tank_no,color_no,product_id,status,remaining_grams,revision,content_json) VALUES(1,'T1','C1',3,'AVAILABLE',10,1,?)",content);
        jdbc.update("INSERT INTO ink_batch(batch_id,tank_no,color_no,product_id,status,remaining_grams,revision,content_json) VALUES(2,'T2','C2',3,'AVAILABLE',10,1,?)",content);
        jdbc.update("INSERT INTO ink_batch(batch_id,tank_no,color_no,product_id,status,remaining_grams,revision,content_json) VALUES(3,'T3','C3',4,'AVAILABLE',10,1,?)",content);
        jdbc.update("INSERT INTO ink_batch_material(batch_id,line_no,material_name,weight_grams) VALUES(1,1,'原料一',1),(1,2,'原料二',2),(2,1,'原料三',3)");
        var rows=query.printRecords(3);
        assertEquals(List.of(1L,2L),rows.stream().map(row->row.path("batchId").asLong()).toList());
        assertEquals(2,rows.getFirst().path("materials").size());
        assertEquals(0,rows.getFirst().path("totalGrams").decimalValue().compareTo(new BigDecimal("3")));
        assertEquals("产品三",rows.getFirst().path("productName").asText());
        assertEquals(1,rows.get(1).path("materials").size());
        assertTrue(query.printRecords(5).isEmpty());
    }
    @Test void createWritesInboundAndVoidWritesOffToZeroWithoutTouchingHistory() throws Exception {
        var first=service.create(input("T1",InkBatchStatus.AVAILABLE,BigDecimal.TEN,0));long id=first.path("batchId").asLong();
        assertEquals(2,first.path("materials").size());assertEquals("INK-2612-0001",first.path("batchNo").asText());assertFalse(first.has("location"));assertEquals(1,query.available(Set.of("C1")).get("C1"));
        // 入库量=配方总重3g，命令里传的剩余量10不再生效。
        assertEquals(0,first.path("remainingGrams").decimalValue().compareTo(new BigDecimal("3")));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='IN'",Integer.class,id));
        assertThrows(BusinessException.class,()->service.create(input("T1",InkBatchStatus.AVAILABLE,BigDecimal.TEN,0)));
        // 有结存时不能直接标用完，必须盘点核减或作废。
        assertThrows(BusinessException.class,()->service.update(id,input("T1",InkBatchStatus.EXHAUSTED,BigDecimal.ZERO,first.path("revision").asInt())));
        var voided=service.update(id,input("T1",InkBatchStatus.VOID,BigDecimal.TEN,first.path("revision").asInt()));
        assertEquals("INK-2612-0001",voided.path("batchNo").asText());assertFalse(voided.has("location"));
        assertEquals("VOID",voided.path("status").asText());assertEquals(0,voided.path("remainingGrams").decimalValue().signum());
        assertEquals(2,voided.path("history").size());assertTrue(query.available(Set.of("C1")).isEmpty());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='WRITE_OFF'",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT COALESCE(SUM(direction*grams),0) FROM ink_ledger WHERE batch_id=?",BigDecimal.class,id).signum());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch_material WHERE batch_id=?",Integer.class,id));
        assertFalse(json.readTree(jdbc.queryForObject("SELECT content_json FROM ink_batch WHERE batch_id=?",String.class,id)).has("materials"));
    }
    @Test void blankOilLocationIsRejectedAndBatchNoCannotChangeOnUpdate() {
        var first=service.create(input("T9",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0));long id=first.path("batchId").asLong();
        assertThrows(BusinessException.class,()->service.create(input("   ",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0)));
        var updated=service.update(id,input("T9",InkBatchStatus.VOID,BigDecimal.ONE,first.path("revision").asInt()));
        assertEquals(first.path("batchNo").asText(),updated.path("batchNo").asText());
        assertEquals(first.path("batchNo").asText(),jdbc.queryForObject("SELECT batch_no FROM ink_batch WHERE batch_id=?",String.class,id));
    }
    @Test void recentLocationsListsLatestPositions() {
        service.create(input("T1",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0));
        service.create(input("T2",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0));
        assertEquals(List.of("T2","T1"),query.recentLocations(10));
    }
    @Test void specSaveNeverBindsTanksAndAlternativeStillSatisfiesColorDemand() throws Exception {
        var first=service.create(input("T1",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0));long id=first.path("batchId").asLong();
        var selected=json.createObjectNode();selected.putArray("inkBatches").addObject().put("batchId",id);
        var historical=selected.deepCopy();
        service.reconcileSpec(json.createObjectNode(),selected);assertFalse(selected.has("inkBatches"));
        service.update(id,input("T1",InkBatchStatus.VOID,BigDecimal.ONE,first.path("revision").asInt()));
        var preserved=json.createObjectNode();
        service.reconcileSpec(historical,preserved);assertFalse(preserved.has("inkBatches"));
        assertEquals(id,historical.path("inkBatches").get(0).path("batchId").asLong());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch",Integer.class));
        service.create(input("T2",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0));
        assertEquals(1,query.available(Set.of("C1")).get("C1"));
        var kit=new InkKitService(query,json);var snapshot="{\"printingItems\":[{\"requirements\":{\"styles\":[{\"inkColor\":\"C1\"}]}}]}";
        assertTrue(kit.checkSnapshot(snapshot).gaps().isEmpty());
        assertTrue(kit.checkSnapshot(snapshot).gaps().isEmpty()); // 不预占，第二张工单仍可看见同一可用罐。
    }

    @Test void realShortageLedgerClosesAndReopensInkWithoutClosingUnverifiedLegacy() {
        String ledgerDdl=String.valueOf(jdbc.queryForMap("SHOW CREATE TABLE print_kit_shortage").get("Create Table"));
        jdbc.execute(ledgerDdl.replaceFirst("CREATE TABLE","CREATE TEMPORARY TABLE"));
        Map<String,Object> gap=new LinkedHashMap<>(Map.of("routingItemId",11L,"processName","印刷","resourceType","INK","resourceKey","INK:C1","resourceCode","C1","resourceName","色号C1","available",0,"gap",1,"unit","色"));
        String longName="完整工序归属".repeat(30);
        gap.put("processRefs",List.of(Map.of("routingItemId",11L,"processName",longName+11),Map.of("routingItemId",12L,"processName",longName+12)));
        var current=new java.util.concurrent.atomic.AtomicReference<Map<String,Object>>(Map.of("verified",false,"inkVerified",true,"productId",2L,"gaps",List.of(gap)));
        var kit=new com.jjx.production.printing.kit.PrintKitService(jdbc,json,null,null,null) {
            @Override public Map<String,Object> orderKit(long orderId) {return current.get();}
        };
        jdbc.update("INSERT INTO print_kit_shortage(scope,order_id,product_id,routing_item_id,resource_type,resource_key) VALUES('ORDER',1,2,12,'SCREEN_PLATE','P1')");
        kit.recheck(1);kit.recheck(1);
        var rows=kit.shortages(1L,null);
        var inkRow=rows.stream().filter(row->"INK".equals(row.get("resourceType"))).findFirst().orElseThrow();
        var refs=json.valueToTree(inkRow.get("processRefs"));assertEquals(2,refs.size());assertEquals(longName+12,refs.get(1).path("processName").asText());
        var legacy=rows.stream().filter(row->"SCREEN_PLATE".equals(row.get("resourceType"))).findFirst().orElseThrow();
        assertEquals(12,json.valueToTree(legacy.get("processRefs")).get(0).path("routingItemId").asInt());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM print_kit_shortage WHERE resource_type='INK' AND status=0",Integer.class));
        gap.put("processRefs",List.of(Map.of("routingItemId",11L,"processName",longName+11),Map.of("routingItemId",12L,"processName",longName+"修改"),Map.of("routingItemId",13L,"processName",longName+13)));
        kit.recheck(1);
        var changed=kit.shortages(1L,0).stream().filter(row->"INK".equals(row.get("resourceType"))).findFirst().orElseThrow();
        assertEquals(3,json.valueToTree(changed.get("processRefs")).size());assertEquals(longName+"修改",json.valueToTree(changed.get("processRefs")).get(1).path("processName").asText());
        current.set(Map.of("verified",false,"inkVerified",true,"productId",2L,"gaps",List.of()));kit.recheck(1);
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM print_kit_shortage WHERE resource_type='INK' AND status=0",Integer.class));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM print_kit_shortage WHERE resource_type='SCREEN_PLATE' AND status=0",Integer.class));
        current.set(Map.of("verified",false,"inkVerified",true,"productId",2L,"gaps",List.of(gap)));kit.recheck(1);
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM print_kit_shortage WHERE resource_type='INK' AND status=0",Integer.class));
        var reopened=kit.shortages(1L,0).stream().filter(row->"INK".equals(row.get("resourceType"))).findFirst().orElseThrow();
        assertEquals(3,json.valueToTree(reopened.get("processRefs")).size());
        current.set(Map.of("verified",false,"inkVerified",false,"productId",2L,"gaps",List.of()));
        assertThrows(BusinessException.class,()->kit.recheck(1));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM print_kit_shortage WHERE resource_type='INK' AND status=0",Integer.class));
    }
    @Test void masterAndRecipeWritesRollbackTogetherOnRealMysqlTransaction() {
        var transaction=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
        assertThrows(IllegalStateException.class,()->transaction.execute(status->{
            service.create(input("ROLLBACK",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0));
            assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch_material",Integer.class));
            throw new IllegalStateException("模拟后续保存失败");
        }));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch",Integer.class));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch_material",Integer.class));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger",Integer.class));
    }

    @Test void productCurrentRouteReadsActualPrintRowsAndFrozenPlateColorsWithoutCrossTableJoins() {
        jdbc.execute("CREATE TEMPORARY TABLE product(product_id BIGINT PRIMARY KEY,current_route_id BIGINT)");
        jdbc.execute("CREATE TEMPORARY TABLE engineering_routing(routing_id BIGINT PRIMARY KEY)");
        jdbc.execute("CREATE TEMPORARY TABLE engineering_routing_item(detail_id BIGINT PRIMARY KEY,routing_id BIGINT,process_name VARCHAR(200),major_category VARCHAR(20),print_requirements JSON,film_style_json JSON,default_plate_id BIGINT,workflow_seq INT,process_order INT)");
        jdbc.execute("CREATE TEMPORARY TABLE engineering_screen_plate(plate_id BIGINT PRIMARY KEY,sources_json JSON)");
        jdbc.update("INSERT INTO product VALUES(2,7)");jdbc.update("INSERT INTO engineering_routing VALUES(7)");
        jdbc.update("INSERT INTO engineering_screen_plate VALUES(9,?)","[{\"versionId\":3,\"styles\":[{\"styleNo\":\"S1\",\"inkColor\":\"C1\"}]}]");
        jdbc.update("INSERT INTO engineering_routing_item VALUES(11,7,'印刷','PRINT',?,NULL,9,1,1)","{\"styles\":[{\"versionId\":3,\"styleNo\":\"S1\"}]}");
        var kit=new InkKitService(query,json);assertEquals(1,kit.checkProduct(2).gaps().size());
        service.create(input("T1",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0));assertTrue(kit.checkProduct(2).gaps().isEmpty());
        jdbc.update("UPDATE engineering_routing_item SET print_requirements=? WHERE detail_id=11","{\"styles\":[{\"inkColor\":\"OTHER\"}]}");
        assertEquals("OTHER",kit.checkProduct(2).gaps().getFirst().get("resourceCode"));
        jdbc.update("UPDATE product SET current_route_id=NULL WHERE product_id=2");assertFalse(kit.checkProduct(2).verified());
    }

    /** 同位置换墨：旧批次作废后可再建新批次，但同一时刻只能有一个可用批次（dev-20261209-029）。 */
    @Test void sameTankAllowsNewBatchOnlyAfterPreviousIsNoLongerAvailable() {
        var first=service.create(input("T1",InkBatchStatus.AVAILABLE,BigDecimal.TEN,0));long firstId=first.path("batchId").asLong();
        var duplicate=assertThrows(BusinessException.class,()->service.create(input("T1",InkBatchStatus.AVAILABLE,BigDecimal.TEN,0)));
        assertTrue(duplicate.getMessage().contains("可用批次"));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch WHERE tank_no='T1'",Integer.class));
        var voided=service.update(firstId,input("T1",InkBatchStatus.VOID,BigDecimal.TEN,first.path("revision").asInt()));
        assertEquals("VOID",voided.path("status").asText());
        assertEquals(0,voided.path("remainingGrams").decimalValue().signum());
        var second=service.create(input("T1",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0));
        assertTrue(second.path("batchId").asLong()>firstId);
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch WHERE tank_no='T1'",Integer.class));
    }

    /** 作废同样释放位置；历史批次可继续留存；编辑自身可用批次不受排他检查影响；改配方总重走红冲+新入库。 */
    @Test void voidedBatchFreesTankAndRecipeCorrectionWritesReversePlusInbound() {
        var first=service.create(input("T2",InkBatchStatus.AVAILABLE,BigDecimal.TEN,0));long firstId=first.path("batchId").asLong();
        service.update(firstId,input("T2",InkBatchStatus.VOID,BigDecimal.TEN,first.path("revision").asInt()));
        var second=service.create(input("T2",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0));long secondId=second.path("batchId").asLong();
        var corrected=service.update(secondId,new InkBatchCommands.Save("T2","C1","#000000","","A",null,null,null,null,null,"溶剂","测试员",LocalDate.of(2026,12,2),new BigDecimal("5"),InkBatchStatus.AVAILABLE,second.path("revision").asInt(),"调整配方",List.of(new InkBatchCommands.Material(null,"原料一",new BigDecimal("3")),new InkBatchCommands.Material(null,"原料二",new BigDecimal("2")))));
        assertEquals("AVAILABLE",corrected.path("status").asText());
        assertEquals(0,corrected.path("remainingGrams").decimalValue().compareTo(new BigDecimal("5")));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch WHERE tank_no='T2'",Integer.class));
        // 旧入库被红冲、新入库 5g，账本结存仍等于派生剩余量。
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='REVERSE'",Integer.class,secondId));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='IN'",Integer.class,secondId));
        assertEquals(0,jdbc.queryForObject("SELECT COALESCE(SUM(direction*grams),0) FROM ink_ledger WHERE batch_id=?",BigDecimal.class,secondId).compareTo(new BigDecimal("5")));
    }

    /** dev-20261213-023：用途/计划量只进 content_json；作废保留原配方、仍写 WRITE_OFF 并清零。 */
    @Test void purposeAndPlannedGramsLiveInContentJsonAndVoidKeepsRecipe() throws Exception {
        var recipe=List.of(new InkBatchCommands.Material(null,"原料一",BigDecimal.ONE),new InkBatchCommands.Material(null,"原料二",new BigDecimal("2")));
        var save=new InkBatchCommands.Save("T3","C1","#000000","","A",null,null,null,null,null,"溶剂","测试员",
            LocalDate.of(2026,12,2),BigDecimal.ONE,InkBatchStatus.AVAILABLE,0,"",recipe,"试调",new BigDecimal("4.5"));
        var created=service.create(save);long id=created.path("batchId").asLong();
        assertEquals("试调",created.path("purpose").asText());
        assertEquals(0,created.path("plannedGrams").decimalValue().compareTo(new BigDecimal("4.500")));
        var stored=json.readTree(jdbc.queryForObject("SELECT content_json FROM ink_batch WHERE batch_id=?",String.class,id));
        assertEquals("试调",stored.path("purpose").asText());
        assertEquals(0,stored.path("plannedGrams").decimalValue().compareTo(new BigDecimal("4.5")));
        assertFalse(stored.has("materials"));
        // 作废：完整 Save（含原配方与 revision）+ status=VOID + 原因，仍由账本写 WRITE_OFF。
        var voidSave=new InkBatchCommands.Save("T3","C1","#000000","","A",null,null,null,null,null,"溶剂","测试员",
            LocalDate.of(2026,12,2),BigDecimal.ONE,InkBatchStatus.VOID,created.path("revision").asInt(),"颜色调配错了",recipe,"试调",new BigDecimal("4.5"));
        var voided=service.update(id,voidSave);
        assertEquals("VOID",voided.path("status").asText());
        assertEquals(0,voided.path("remainingGrams").decimalValue().signum());
        assertEquals(0,voided.path("totalGrams").decimalValue().compareTo(new BigDecimal("3")));
        assertEquals("试调",voided.path("purpose").asText());
        assertEquals(2,voided.path("materials").size());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM ink_ledger WHERE batch_id=? AND transaction_type='WRITE_OFF'",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT COALESCE(SUM(direction*grams),0) FROM ink_ledger WHERE batch_id=?",BigDecimal.class,id).signum());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch_material WHERE batch_id=?",Integer.class,id));
        var afterVoid=json.readTree(jdbc.queryForObject("SELECT content_json FROM ink_batch WHERE batch_id=?",String.class,id));
        assertEquals("试调",afterVoid.path("purpose").asText());
        assertEquals(0,afterVoid.path("plannedGrams").decimalValue().compareTo(new BigDecimal("4.5")));
    }

    /** dev-20261216-003：同位置序号 1、2 可各建一个可用批次；同序号第二个被拒。 */
    @Test void sameLocationDifferentSlotsAllowedWhileSameSlotIsRejected() {
        var first=service.create(slotInput("T1",1));
        var second=service.create(slotInput("T1",2));
        assertEquals(1,first.path("slotNo").asInt());
        assertEquals(2,second.path("slotNo").asInt());
        assertEquals(1L,first.path("locationId").asLong());
        var duplicate=assertThrows(BusinessException.class,()->service.create(slotInput("T1",1)));
        assertTrue(duplicate.getMessage().contains("可用批次"));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch WHERE tank_no='T1'",Integer.class));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(DISTINCT slot_no) FROM ink_batch WHERE tank_no='T1' AND status='AVAILABLE'",Integer.class));
    }

    /** dev-20261216-003：整格（空序号）与按序号占用互斥。 */
    @Test void wholeCellOccupiesLocationExclusivelyWithSlottedBatches() {
        service.create(input("T1",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0));
        var bySlot=assertThrows(BusinessException.class,()->service.create(slotInput("T1",1)));
        assertTrue(bySlot.getMessage().contains("整格"));
        assertThrows(BusinessException.class,()->service.create(input("T1",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0)));
        service.create(slotInput("T2",1));
        var whole=assertThrows(BusinessException.class,()->service.create(input("T2",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0)));
        assertTrue(whole.getMessage().contains("可用批次"));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch",Integer.class));
    }

    @Test void slotNoMustBeBetweenOneAndNinetyNine() {
        assertThrows(BusinessException.class,()->service.create(slotInput("T1",0)));
        assertThrows(BusinessException.class,()->service.create(slotInput("T1",100)));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch",Integer.class));
    }

    /** dev-20261215-027：location_id 权威、tank_no 双写兼容旧读。 */
    @Test void createAndVoidDualWriteLocationIdAndTankNo() {
        var created=service.create(input("T1",InkBatchStatus.AVAILABLE,BigDecimal.ONE,0));long id=created.path("batchId").asLong();
        assertEquals(1L,created.path("locationId").asLong());assertEquals("T1",created.path("tankNo").asText());
        assertEquals(1L,jdbc.queryForObject("SELECT location_id FROM ink_batch WHERE batch_id=?",Long.class,id));
        assertEquals("T1",jdbc.queryForObject("SELECT tank_no FROM ink_batch WHERE batch_id=?",String.class,id));
        var voided=service.update(id,input("T1",InkBatchStatus.VOID,BigDecimal.ONE,created.path("revision").asInt()));
        assertEquals(1L,voided.path("locationId").asLong());
        assertEquals(1L,jdbc.queryForObject("SELECT location_id FROM ink_batch WHERE batch_id=?",Long.class,id));
        assertEquals("T1",jdbc.queryForObject("SELECT tank_no FROM ink_batch WHERE batch_id=?",String.class,id));
    }
}
