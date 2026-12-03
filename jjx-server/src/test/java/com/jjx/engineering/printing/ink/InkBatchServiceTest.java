package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InkBatchServiceTest {
    final ObjectMapper json=new ObjectMapper();
    final InkBatchRepository repository=mock(InkBatchRepository.class);
    final InkBatchQuery query=mock(InkBatchQuery.class);
    final InkBatchService service=new InkBatchService(repository,query,json);
    InkBatchCommands.Save input(BigDecimal remaining,InkBatchStatus status,List<InkBatchCommands.Material> materials) {
        return new InkBatchCommands.Save("T01"," c001 ","#112233","","A","油墨柜A-1",null,null,null,null,null,"溶剂说明","调墨员",LocalDate.of(2026,12,2),remaining,status,1,"纠正",materials);
    }
    List<InkBatchCommands.Material> recipe() {return List.of(new InkBatchCommands.Material(null,"黑墨",new BigDecimal("1")),new InkBatchCommands.Material(null,"白墨",new BigDecimal("2")));}
    @Test void recipeHasOneCalculationAndZeroRemainingIsExhausted() {
        var result=service.normalize(input(BigDecimal.ZERO,InkBatchStatus.AVAILABLE,recipe()));
        assertEquals("C001",result.path("colorNo").asText());assertEquals("EXHAUSTED",result.path("status").asText());
        assertEquals(new BigDecimal("100.0000"),result.path("materials").get(0).path("percentage").decimalValue().add(result.path("materials").get(1).path("percentage").decimalValue()));
        assertEquals(new BigDecimal("3"),result.path("totalGrams").decimalValue());
    }
    @Test void invalidWeightRemainingAndMissingMaterialAreRejected() {
        assertThrows(BusinessException.class,()->service.normalize(input(new BigDecimal("-1"),null,recipe())));
        assertThrows(BusinessException.class,()->service.normalize(input(new BigDecimal("1000000000000"),null,recipe())));
        assertThrows(BusinessException.class,()->service.normalize(input(BigDecimal.ONE,InkBatchStatus.EXHAUSTED,recipe())));
        assertThrows(BusinessException.class,()->service.normalize(input(BigDecimal.ONE,null,List.of(new InkBatchCommands.Material(null,"原料",BigDecimal.ZERO)))));
        when(query.materialNames(Set.of(99L))).thenReturn(Map.of());
        assertThrows(BusinessException.class,()->service.normalize(input(BigDecimal.ONE,null,List.of(new InkBatchCommands.Material(99L,"伪造物料",BigDecimal.ONE)))));
    }
    @Test void historicalSnapshotIsKeptAndClientTamperingIgnoredWithoutLiveLookup() throws Exception {
        var old=json.readTree("{\"inkBatches\":[{\"batchId\":1,\"tankNo\":\"历史罐\",\"materials\":[{\"name\":\"历史原料\"}]}]}");
        var next=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree("{\"inkBatches\":[{\"batchId\":1,\"tankNo\":\"篡改\"}]}");
        service.reconcileSpec(old,next);assertEquals(old,next);verifyNoInteractions(repository);
        var omitted=json.createObjectNode();service.reconcileSpec(old,omitted);assertEquals(old,omitted);
    }
    @Test void freshSelectionIsServerSnapshotAndUnavailableOrDuplicateIsRejected() throws Exception {
        try(var security=mockStatic(com.jjx.system.utils.SecurityUtils.class)) {
        security.when(()->com.jjx.system.utils.SecurityUtils.hasPermission("engineering:film:view")).thenReturn(true);
        var content=service.normalize(input(BigDecimal.ONE,InkBatchStatus.AVAILABLE,recipe()));
        when(repository.lock(1)).thenReturn(new InkBatchRepository.Batch(1,2,InkBatchStatus.AVAILABLE,content));
        var next=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree("{\"inkBatches\":[{\"batchId\":1,\"tankNo\":\"伪造\"}]}");
        service.reconcileSpec(json.createObjectNode(),next);assertEquals("T01",next.path("inkBatches").get(0).path("tankNo").asText());
        when(repository.lock(1)).thenReturn(new InkBatchRepository.Batch(1,2,InkBatchStatus.VOID,content));
        assertThrows(BusinessException.class,()->service.reconcileSpec(json.createObjectNode(),next));
        next.set("inkBatches",json.readTree("[{\"batchId\":1},{\"batchId\":1}]"));
        assertThrows(BusinessException.class,()->service.reconcileSpec(json.createObjectNode(),next));
        }
    }
    @Test void inkGuardBlocksUnknownAndKnownGapEvenWhenLegacyIsUnverified() {
        var legacy=mock(com.jjx.production.printing.kit.PrintKitService.class);
        var guard=new com.jjx.production.printing.kit.PrintKitGuard(legacy);
        var inks=mock(InkKitService.class);ReflectionTestUtils.setField(guard,"inks",inks);
        when(inks.checkOrder(1)).thenReturn(new InkKitService.Result(false,"查询失败",List.of(),List.of()));
        assertThrows(BusinessException.class,()->guard.requireReadyForStart(1));verifyNoInteractions(legacy);
        when(inks.checkOrder(1)).thenReturn(new InkKitService.Result(true,null,List.of(),List.of(Map.of("resourceCode","C1"))));
        assertThrows(BusinessException.class,()->guard.requireReadyForStart(1));
        when(inks.checkOrder(1)).thenReturn(new InkKitService.Result(true,null,List.of(),List.of()));
        when(legacy.orderKit(1)).thenReturn(Map.of("verified",false));
        assertDoesNotThrow(()->guard.requireReadyForStart(1));
    }
}
