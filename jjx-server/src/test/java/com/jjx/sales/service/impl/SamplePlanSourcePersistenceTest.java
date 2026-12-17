package com.jjx.sales.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.sales.domain.entity.*;
import com.jjx.sales.dto.save.SampleProcessPlanDTO;
import com.jjx.sales.dto.save.SampleProcessItemStatusDTO;
import com.jjx.sales.enums.*;
import com.jjx.sales.mapper.*;
import com.jjx.sales.sampleengineering.*;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SamplePlanSourcePersistenceTest {
    @Mock OrderMapper orders;
    @Mock SalesSampleOrderMapper profiles;
    @Mock SalesSampleRoundMapper rounds;
    @Mock SalesSampleProcessMapper processes;
    @Mock SalesSampleBomMapper materials;
    @Mock SamplePlanSourceQuery sources;
    @Mock SampleDieBindingService dies;
    @Mock com.jjx.product.mapper.ProductStandardProcessMapper standardProcesses;
    @Spy ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    @InjectMocks SampleOrderServiceImpl service;
    SalesSampleRound round;
    SalesOrder order;
    SalesSampleBom material;
    @BeforeEach void setup() {
        ReflectionTestUtils.setField(service, "samplePlanSourceQuery", sources);
        ReflectionTestUtils.setField(service, "sampleDieBindings", dies);
        order=new SalesOrder();order.setOrderId(10L);order.setDeleted(0);order.setSampleRound(1);order.setSampleStatus(SampleOrderStatusEnum.ENGINEERING.getValue());
        when(orders.selectByIdForUpdate(10L)).thenReturn(order);when(processes.lockSampleProfile(10L)).thenReturn(order);
        round=new SalesSampleRound();round.setRoundId(1L);round.setRoundNo(1);round.setOrderId(10L);
        lenient().when(rounds.selectByOrderId(10L)).thenAnswer(call->List.of(round));
        lenient().doAnswer(call->{ SalesSampleRound update=call.getArgument(0);round.setPlanSourceJson(update.getPlanSourceJson());return 1; }).when(rounds).updateById(any(SalesSampleRound.class));
    }
    @Test void sourceIsCanonicalAndRetainsOriginalImportTimeAcrossSaveReloadAndNewPublications() throws Exception {
        var profile=new SalesSampleOrder();profile.setProductId(20L);when(profiles.selectByOrderId(10L)).thenReturn(profile);
        var canonical=json.createObjectNode().put("type","PRODUCT").put("productId",20).put("workSpecVersionId",6).put("workSpecVersionNo","V1").put("bomId",30).put("bomVersion","B1").put("routingId",40).put("routingVersion","R1");
        when(sources.source(20,6)).thenReturn(canonical);
        var dto=new SampleProcessPlanDTO();dto.setSources(json.readTree("[{\"sourceKey\":\"import-1\",\"type\":\"PRODUCT\",\"productId\":20,\"workSpecVersionId\":6,\"bomVersion\":\"伪造\"}]"));
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester"); service.saveProcessPlan(10L,dto);
            var saved=json.readTree(round.getPlanSourceJson()).path("sources").get(0);
            assertEquals("B1",saved.path("bomVersion").asText());assertFalse(saved.path("importedAt").asText().isBlank());
            String original=round.getPlanSourceJson();
            reset(sources); dto.setSources(json.readTree(original).path("sources"));service.saveProcessPlan(10L,dto);
            assertEquals(original,round.getPlanSourceJson()); verifyNoInteractions(sources);
        }
    }
    @Test void executedRoundCannotLoseItsSourceAndHistoricalRoundCannotBeEdited() throws Exception {
        round.setPlanSourceJson("{\"sources\":[{\"sourceKey\":\"import-1\",\"type\":\"PRODUCT\"}]}");
        var process=new SalesSampleProcess();process.setStatus(SampleProcessStatusEnum.IN_PROGRESS.getValue());
        when(processes.selectByOrderAndRound(10L,1)).thenReturn(List.of(process));
        var dto=new SampleProcessPlanDTO();dto.setSources(json.createArrayNode());
        assertThrows(BusinessException.class,()->service.saveProcessPlan(10L,dto));
        dto.setRoundNo(2);assertThrows(BusinessException.class,()->service.saveProcessPlan(10L,dto));
        verify(rounds,never()).updateById(any(SalesSampleRound.class));
    }
    @Test void standaloneDieIsStoredAgainstReusedBomIdInsteadOfMutableRowPosition() throws Exception {
        material=new SalesSampleBom();material.setBomId(88L);material.setOrderId(10L);material.setRoundNo(1);material.setLayerName("");material.setMaterialName("片");material.setUnit("PCS");material.setQuantity(BigDecimal.ONE);material.setBaseQty(BigDecimal.ONE);material.setModuleQty(BigDecimal.ONE);
        when(materials.selectByOrderId(10L)).thenReturn(List.of(material));
        var profile=new SalesSampleOrder();profile.setProductId(20L);when(profiles.selectByOrderId(10L)).thenReturn(profile);
        String ref="{\"mode\":\"DIE\",\"dieId\":8,\"dieNo\":\"DM-8\"}";
        var parsed=json.readTree(ref);
        when(dies.plan(eq(ref),isNull(),eq(20L))).thenReturn(ref);when(dies.parse(ref)).thenReturn(parsed);
        var input=new SalesSampleBom();input.setMaterialName("片");input.setLayerName("");input.setUnit("PCS");input.setQuantity(BigDecimal.ONE);input.setBaseQty(BigDecimal.ONE);input.setModuleQty(BigDecimal.ONE);
        var dto=new SampleProcessPlanDTO();dto.setStandaloneMaterials(List.of(input));dto.setStandaloneDieBindings(List.of(ref));
        try(var security=mockStatic(SecurityUtils.class)) { security.when(SecurityUtils::getUsername).thenReturn("tester");service.saveProcessPlan(10L,dto); }
        assertEquals(88L,input.getBomId());assertEquals(8,json.readTree(round.getPlanSourceJson()).path("materialDies").path("88").path("dieId").asInt());
        verify(materials,never()).insert(any(SalesSampleBom.class));
    }
    @Test void processDieIsCapturedOnPlanSaveInsteadOfTrustingClientSnapshot() throws Exception {
        var profile=new SalesSampleOrder();profile.setProductId(20L);when(profiles.selectByOrderId(10L)).thenReturn(profile);
        String requested="{\"mode\":\"DIE\",\"dieId\":8}";
        String captured="{\"mode\":\"DIE\",\"dieId\":8,\"dieNo\":\"DM-8\"}";
        when(dies.plan(eq(requested),isNull(),eq(20L))).thenReturn(captured);
        var item=new SampleProcessPlanDTO.Item();item.setProcessName("冲孔");item.setDieBindingJson(requested);
        var dto=new SampleProcessPlanDTO();dto.setItems(List.of(item));
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester");
            service.saveProcessPlan(10L,dto);
        }
        var captor=ArgumentCaptor.forClass(SalesSampleProcess.class);
        verify(processes).insert(captor.capture());
        assertEquals(captured,captor.getValue().getDieBindingJson());
        assertEquals("ASSEMBLY",captor.getValue().getMajorCategory());
    }
    @Test void actualDieIsFrozenIntoExecutionSnapshotOnFirstStart() throws Exception {
        when(orders.selectById(10L)).thenReturn(order);
        var record=new SalesSampleProcess();record.setProcessId(50L);record.setOrderId(10L);record.setRoundNo(1);
        record.setProcessName("冲孔");record.setMajorCategory("ASSEMBLY");record.setStatus(SampleProcessStatusEnum.PENDING.getValue());
        record.setDieBindingJson("{\"mode\":\"DIE\",\"dieId\":8}");
        when(processes.selectById(50L)).thenReturn(record);when(processes.selectForUpdate(50L)).thenReturn(record);
        var profile=new SalesSampleOrder();profile.setProductId(20L);when(profiles.selectByOrderId(10L)).thenReturn(profile);
        String planned=record.getDieBindingJson();String actual="{\"mode\":\"DIE\",\"dieId\":9}";
        String fact="{\"actualDie\":{\"dieId\":9,\"dieNo\":\"DM-9\"}}";
        when(dies.execution(eq(planned),eq(actual),eq(20L),isNull(),eq("tester"))).thenReturn(fact);
        var dto=new SampleProcessItemStatusDTO();dto.setStatus(SampleProcessStatusEnum.IN_PROGRESS.getValue());dto.setActualDieBindingJson(actual);
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("tester");
            service.updateProcessItemStatus(10L,50L,dto);
        }
        assertEquals(SampleProcessStatusEnum.IN_PROGRESS.getValue(),record.getStatus());
        assertEquals(fact,record.getExecutionSnapshot());
        verify(processes).updateById(record);
    }
}
