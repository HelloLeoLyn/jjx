package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.framework.common.RedisSequenceService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InkBatchServiceTest {
    final ObjectMapper json=new ObjectMapper();
    final InkBatchRepository repository=mock(InkBatchRepository.class);
    final InkBatchQuery query=mock(InkBatchQuery.class);
    final RedisSequenceService sequences=mock(RedisSequenceService.class);
    final InkLedgerService ledger=mock(InkLedgerService.class);
    final InkRawStockService rawStock=mock(InkRawStockService.class);
    final InkBatchService service=new InkBatchService(repository,query,json,sequences,ledger,rawStock);
    InkBatchCommands.Save input(BigDecimal remaining,InkBatchStatus status,List<InkBatchCommands.Material> materials) {
        return new InkBatchCommands.Save("T01"," c001 ","#112233","","A",null,null,null,null,null,"溶剂说明","调墨员",LocalDate.of(2026,12,2),remaining,status,1,"纠正",materials);
    }
    InkBatchCommands.Save save(String purpose,BigDecimal planned,List<InkBatchCommands.Material> materials) {
        return new InkBatchCommands.Save("T01"," c001 ","#112233","","A",null,null,null,null,null,"溶剂说明","调墨员",LocalDate.of(2026,12,2),BigDecimal.ONE,null,1,"纠正",materials,purpose,planned);
    }
    List<InkBatchCommands.Material> recipe() {return List.of(new InkBatchCommands.Material(null,"黑墨",new BigDecimal("1")),new InkBatchCommands.Material(null,"白墨",new BigDecimal("2")));}
    @Test void createDerivesStatusAndRemainingFromRecipeTotal() {
        // 007：保存命令里的剩余量不再生效，新建调配以配方总重作为 IN 入库量。
        var result=service.normalize(input(new BigDecimal("99"),InkBatchStatus.AVAILABLE,recipe()));
        assertEquals("C001",result.path("colorNo").asText());assertEquals("AVAILABLE",result.path("status").asText());
        assertEquals(0,result.path("remainingGrams").decimalValue().compareTo(new BigDecimal("3")));
        assertEquals(new BigDecimal("100.0000"),result.path("materials").get(0).path("percentage").decimalValue().add(result.path("materials").get(1).path("percentage").decimalValue()));
        assertEquals(new BigDecimal("3"),result.path("totalGrams").decimalValue());
    }
    @Test void createCannotBeVoidAndInvalidWeightOrMissingMaterialIsRejected() {
        assertThrows(BusinessException.class,()->service.normalize(input(BigDecimal.ONE,InkBatchStatus.VOID,recipe())));
        assertThrows(BusinessException.class,()->service.normalize(input(BigDecimal.ONE,null,List.of(new InkBatchCommands.Material(null,"原料",BigDecimal.ZERO)))));
        when(query.materialNames(Set.of(99L))).thenReturn(Map.of());
        assertThrows(BusinessException.class,()->service.normalize(input(BigDecimal.ONE,null,List.of(new InkBatchCommands.Material(99L,"伪造物料",BigDecimal.ONE)))));
    }
    @Test void productMachineModelFillsBlankMachineTypeInsteadOfProductName() {
        when(query.productName(7L)).thenReturn("产品七");
        when(query.machineModel(7L)).thenReturn("M-700");
        var blank=new InkBatchCommands.Save("T01","C1","","","",7L,null,null,null,null,"","调墨员",LocalDate.of(2026,12,2),BigDecimal.ONE,null,1,"纠正",recipe());
        assertEquals("M-700",service.normalize(blank).path("machineType").asText());
        var manual=new InkBatchCommands.Save("T01","C1","","","手填机种",7L,null,null,null,null,"","调墨员",LocalDate.of(2026,12,2),BigDecimal.ONE,null,1,"纠正",recipe());
        assertEquals("手填机种",service.normalize(manual).path("machineType").asText());
    }
    @Test void updateRejectsMarkingExhaustedWhileStockRemains() throws Exception {
        var content=json.createObjectNode();
        content.put("tankNo","T01");content.put("batchNo","INK-2612-0001");content.put("colorNo","C1");
        content.put("status","AVAILABLE");content.put("totalGrams",new BigDecimal("3"));content.put("remainingGrams",new BigDecimal("3"));
        when(repository.lock(5L)).thenReturn(new InkBatchRepository.Batch(5L,4,InkBatchStatus.AVAILABLE,content));
        var save=new InkBatchCommands.Save("T01","C1","#112233","","A",null,null,null,null,null,"溶剂","调墨员",LocalDate.of(2026,12,2),BigDecimal.ZERO,InkBatchStatus.EXHAUSTED,4,"盘点",recipe());
        var error=assertThrows(BusinessException.class,()->service.update(5L,save));
        assertTrue(error.getMessage().contains("盘点"));
        verifyNoInteractions(ledger);
    }
    @Test void blankOilLocationIsRejectedAndLegacyLocationIsNotPersisted() {
        var blank=new InkBatchCommands.Save("  ","C1","","","",null,null,null,null,null,"","调墨员",LocalDate.of(2026,12,2),BigDecimal.ONE,null,1,"纠正",recipe());
        var error=assertThrows(BusinessException.class,()->service.normalize(blank));
        assertTrue(error.getMessage().contains("油墨位置"));
        assertFalse(service.normalize(input(BigDecimal.ONE,null,recipe())).has("location"));
    }
    @Test void batchNoComesFromBusinessNumberSequenceAfterExistingFloor() {
        when(query.nextBatchSequenceFloor(anyString())).thenReturn(8L);
        when(sequences.generateBusinessNumberByType(anyString(),anyString(),anyString(),anyInt(),anyLong())).thenReturn("INK-2612-0008");
        assertEquals("INK-2612-0008",service.nextBatchNo());
        verify(sequences).generateBusinessNumberByType("INK_BATCH","INK-","yyMM'-'",4,8L);
    }
    @Test void specSaveIgnoresNewSelectionAndDoesNotInheritLegacyTanks() throws Exception {
        var old=json.readTree("{\"inkBatches\":[{\"batchId\":1,\"tankNo\":\"历史罐\"}]}");
        for (String raw : List.of("{}", "{\"inkBatches\":null}", "{\"inkBatches\":[{\"batchId\":2}]}", "{\"inkBatches\":\"坏值\"}")) {
            var next=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(raw);
            next.put("printRemarks", "保留印刷要求");
            service.reconcileSpec(old,next);
            assertFalse(next.has("inkBatches"));
            assertEquals("保留印刷要求",next.path("printRemarks").asText());
        }
        assertEquals("历史罐",old.path("inkBatches").get(0).path("tankNo").asText());
        verifyNoInteractions(repository,query);
    }
    @Test void inkGuardOnlyWarnsForUnknownAndKnownGapEvenWhenLegacyIsUnverified() {
        var legacy=mock(com.jjx.production.printing.kit.PrintKitService.class);
        var guard=new com.jjx.production.printing.kit.PrintKitGuard(legacy);
        var inks=mock(InkKitService.class);ReflectionTestUtils.setField(guard,"inks",inks);
        when(inks.checkOrder(1)).thenReturn(new InkKitService.Result(false,"查询失败",List.of(),List.of()));
        assertDoesNotThrow(()->guard.requireReadyForStart(1));
        assertTrue(guard.warningsForStart(1).stream().anyMatch(message->message.contains("油墨需求未核验")));
        when(inks.checkOrder(1)).thenReturn(new InkKitService.Result(true,null,List.of(),List.of(Map.of("resourceCode","C1"))));
        assertDoesNotThrow(()->guard.requireReadyForStart(1));
        assertTrue(guard.warningsForStart(1).stream().anyMatch(message->message.contains("油墨不齐")));
        when(inks.checkOrder(1)).thenReturn(new InkKitService.Result(true,null,List.of(),List.of()));
        when(legacy.orderKit(1)).thenReturn(Map.of("verified",false));
        assertDoesNotThrow(()->guard.requireReadyForStart(1));
        assertTrue(guard.warningsForStart(1).isEmpty());
    }

    /** dev-20261213-023：用途与计划量只进 content_json，不新增列、不迁移；老数据缺省为空。 */
    @Test void purposeAndPlannedGramsAreNormalizedIntoContentJsonOnly() {
        var result=service.normalize(save(" 试调 ",new BigDecimal("12.5"),recipe()));
        assertEquals("试调",result.path("purpose").asText());
        assertEquals(new BigDecimal("12.500"),result.path("plannedGrams").decimalValue());
        assertEquals(3,result.path("plannedGrams").decimalValue().scale());
    }
    @Test void legacyCallersKeepPurposeEmptyAndPlannedGramsAbsent() {
        var result=service.normalize(input(BigDecimal.ONE,null,recipe()));
        assertEquals("",result.path("purpose").asText());
        assertFalse(result.has("plannedGrams"));
    }
    @Test void purposeAndPlannedGramsLimitsAreValidated() {
        var longPurpose=assertThrows(BusinessException.class,()->service.normalize(save("x".repeat(31),null,recipe())));
        assertTrue(longPurpose.getMessage().contains("用途"));
        var negative=assertThrows(BusinessException.class,()->service.normalize(save("备货",new BigDecimal("-1"),recipe())));
        assertTrue(negative.getMessage().contains("计划调墨量"));
        var tooPrecise=assertThrows(BusinessException.class,()->service.normalize(save("备货",new BigDecimal("1.2345"),recipe())));
        assertTrue(tooPrecise.getMessage().contains("计划调墨量"));
        // 0 与非负整数/三位小数均可
        assertEquals(new BigDecimal("0.000"),service.normalize(save("备货",BigDecimal.ZERO,recipe())).path("plannedGrams").decimalValue());
        assertEquals(new BigDecimal("1.234"),service.normalize(save("备货",new BigDecimal("1.234"),recipe())).path("plannedGrams").decimalValue());
    }
    @Test void saveCommandBindsPurposeAndPlannedGramsFromJson() throws Exception {
        var binder=json.copy().registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        var save=binder.readValue("{\"tankNo\":\"T1\",\"colorNo\":\"C1\",\"worker\":\"调墨员\",\"mixedDate\":\"2026-12-02\",\"materials\":[{\"name\":\"黑墨\",\"weight\":1}],\"purpose\":\"TRIAL\",\"plannedGrams\":12.5}",InkBatchCommands.Save.class);
        assertEquals("TRIAL",save.purpose());
        assertEquals(0,save.plannedGrams().compareTo(new BigDecimal("12.5")));
        assertNull(save.sourceType());
    }
    /** dev-20261216-008：已扣料后按原料行与克数拒绝改配方，同样的行/数量则允许改非配方信息。 */
    @Test void deductedBatchRejectsChangedMaterialRowsOrAmountsButAllowsUnchangedRows() throws Exception {
        var content=json.createObjectNode();
        content.put("tankNo","T01");content.put("batchNo","INK-2612-0001");content.put("colorNo","C1");
        content.put("status","AVAILABLE");content.put("totalGrams",new BigDecimal("3"));content.put("remainingGrams",new BigDecimal("3"));
        var rows=content.putArray("materials");
        rows.addObject().put("materialId",11L).put("name","红墨").put("weight",BigDecimal.ONE);
        rows.addObject().put("materialId",12L).put("name","白墨").put("weight",new BigDecimal("2"));
        when(repository.lock(5L)).thenReturn(new InkBatchRepository.Batch(5L,4,InkBatchStatus.AVAILABLE,content));
        when(repository.requireLocation(any(),anyBoolean())).thenReturn(new InkLocationRepository.Place(1L,3L,"T01","T01","0",null));
        when(rawStock.hasDeducted(5L)).thenReturn(true);
        var changed=new InkBatchCommands.Save("T01","C1","#112233","","A",null,null,null,null,null,"溶剂","调墨员",LocalDate.of(2026,12,2),BigDecimal.ZERO,InkBatchStatus.AVAILABLE,4,"调整配方",List.of(new InkBatchCommands.Material(11L,"红墨",new BigDecimal("3")),new InkBatchCommands.Material(12L,"白墨",new BigDecimal("2"))));
        var error=assertThrows(BusinessException.class,()->service.update(5L,changed));
        assertTrue(error.getMessage().contains("已扣减原料库存"));
        verify(repository,never()).update(any(),any(),anyString());
        verifyNoInteractions(ledger);
        var unchanged=new InkBatchCommands.Save("T01","C1","#112233","","A",null,null,null,null,null,"溶剂","调墨员",LocalDate.of(2026,12,2),BigDecimal.ZERO,InkBatchStatus.AVAILABLE,4,"只改色样说明",List.of(new InkBatchCommands.Material(11L,"红墨",BigDecimal.ONE),new InkBatchCommands.Material(12L,"白墨",new BigDecimal("2"))));
        try(var security=mockStatic(com.jjx.system.utils.SecurityUtils.class)) {
            security.when(com.jjx.system.utils.SecurityUtils::getUsername).thenReturn("tester");
            service.update(5L,unchanged);
        }
        verify(repository).update(any(),any(),anyString());
        verifyNoInteractions(ledger);
    }

    @Test void updateClearsPurposeAndPlannedGramsWhenOmitted() throws Exception {
        var content=json.createObjectNode();
        content.put("tankNo","T01");content.put("batchNo","INK-2612-0001");content.put("colorNo","C1");
        content.put("status","AVAILABLE");content.put("totalGrams",new BigDecimal("3"));content.put("remainingGrams",new BigDecimal("3"));
        content.put("purpose","备货");content.put("plannedGrams",new BigDecimal("5.000"));
        when(repository.lock(5L)).thenReturn(new InkBatchRepository.Batch(5L,4,InkBatchStatus.AVAILABLE,content));
        when(repository.requireLocation(any(), anyBoolean())).thenReturn(new InkLocationRepository.Place(1L,3L,"T01","T01","0",null));
        var withoutPurpose=new InkBatchCommands.Save("T01","C1","#112233","","A",null,null,null,null,null,"溶剂","调墨员",LocalDate.of(2026,12,2),BigDecimal.ZERO,null,4,"调整",recipe());
        try(var security=mockStatic(com.jjx.system.utils.SecurityUtils.class)) {
            security.when(com.jjx.system.utils.SecurityUtils::getUsername).thenReturn("tester");
            service.update(5L,withoutPurpose);
        }
        var captor=org.mockito.ArgumentCaptor.forClass(com.fasterxml.jackson.databind.node.ObjectNode.class);
        verify(repository).update(any(),captor.capture(),anyString());
        assertEquals("",captor.getValue().path("purpose").asText());
        assertFalse(captor.getValue().has("plannedGrams"));
    }
}
