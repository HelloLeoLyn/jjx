package com.jjx.sales.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.artwork.ArtworkService;
import com.jjx.engineering.printing.film.FilmEngineeringService;
import com.jjx.engineering.printing.screen.ScreenService;
import com.jjx.sales.domain.entity.*;
import com.jjx.sales.dto.save.*;
import com.jjx.sales.enums.*;
import com.jjx.sales.mapper.*;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SampleFilmBindingTest {
    @Mock OrderMapper orders;
    @Mock SalesSampleProcessMapper processes;
    @Mock SalesSampleBomMapper materials;
    @Mock ArtworkService artwork;
    @Mock ScreenService screens;
    @Mock FilmEngineeringService bindings;
    @Spy ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    @InjectMocks SampleOrderServiceImpl service;
    final String frozen="{\"model\":\"FILM\",\"filmId\":10,\"filmNo\":\"FL10\",\"styles\":[{\"styleId\":20,\"styleNo\":\"ST20\",\"name\":\"原正面\",\"inkColor\":\"RED\"}]}";
    @BeforeEach void setup() {
        ReflectionTestUtils.setField(service,"artworkService",artwork);
        ReflectionTestUtils.setField(service,"screenService",screens);
        ReflectionTestUtils.setField(service,"filmBindings",bindings);
    }
    SalesOrder order() {
        var row=new SalesOrder();row.setOrderId(10L);row.setDeleted(0);row.setSampleRound(1);
        row.setSampleStatus(SampleOrderStatusEnum.ENGINEERING.getValue());return row;
    }
    SalesSampleProcess process() {
        var row=new SalesSampleProcess();row.setProcessId(100L);row.setOrderId(10L);row.setRoundNo(1);
        row.setMajorCategory("PRINT");row.setProcessName("正面");row.setFilmId(10L);row.setFilmStyleJson(frozen);
        row.setStatus(SampleProcessStatusEnum.PENDING.getValue());return row;
    }
    void lockedOrder() {
        when(orders.selectByIdForUpdate(10L)).thenReturn(order());when(processes.lockSampleProfile(10L)).thenReturn(order());
    }
    SampleProcessItemStatusDTO start() {
        var dto=new SampleProcessItemStatusDTO();dto.setActualPlateId(4L);dto.setStatus(SampleProcessStatusEnum.IN_PROGRESS.getValue());return dto;
    }
    @Test void newSampleStartsFromFrozenBindingAndStoresActualPlateWithoutLegacyLookups() throws Exception {
        var before=process();var stored=process();lockedOrder();
        when(orders.selectById(10L)).thenReturn(order());when(processes.selectById(100L)).thenReturn(before,stored);
        when(processes.selectForUpdate(100L)).thenReturn(stored);
        var snapshot=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(frozen);
        when(bindings.frozen(10L,frozen)).thenReturn(snapshot);
        when(processes.executionPlate(4L)).thenReturn(Map.of("plateNo","P4","frameNo","FR4"));
        var requirements=json.createObjectNode();when(screens.validateRequirements(null)).thenReturn(requirements);
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("operator");
            var result=service.updateProcessItemStatus(10L,100L,start());
            var captured=json.readTree(result.getExecutionSnapshot());
            assertEquals(10,captured.path("filmId").asLong());assertEquals("原正面",captured.path("filmStyleJson").path("styles").get(0).path("name").asText());
            assertEquals("P4",captured.path("plateNo").asText());assertEquals("operator",captured.path("operator").asText());
            assertEquals(4L,result.getActualPlateId());assertNull(result.getArtworkVersionId());assertNotNull(result.getStartTime());
        }
        verifyNoInteractions(artwork);verify(processes,never()).lockArtworkVersion(anyLong());
        verify(bindings,never()).capture(anyLong(),any(),any());verify(processes).updateById(stored);
    }
    @Test void concurrentPlanChangeRejectsExecutionBeforeWritingItsActualPlate() throws Exception {
        var before=process();var stored=process();stored.setFilmId(11L);lockedOrder();
        when(orders.selectById(10L)).thenReturn(order());when(processes.selectById(100L)).thenReturn(before);
        when(processes.selectForUpdate(100L)).thenReturn(stored);
        var snapshot=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(frozen);
        when(bindings.frozen(10L,frozen)).thenReturn(snapshot);
        var requirements=json.createObjectNode();when(screens.validateRequirements(null)).thenReturn(requirements);
        when(processes.executionPlate(4L)).thenReturn(Map.of("plateNo","P4"));
        try(var security=mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("operator");
            var error=assertThrows(BusinessException.class,()->service.updateProcessItemStatus(10L,100L,start()));
            assertTrue(error.getMessage().contains("计划已变化"));
        }
        assertNull(stored.getActualPlateId());verify(processes,never()).updateById(any(SalesSampleProcess.class));
    }
    @Test void executedPlanCannotChangeItsFilmOrFrozenStyles() throws Exception {
        var old=process();old.setActualPlateId(4L);old.setStatus(SampleProcessStatusEnum.IN_PROGRESS.getValue());lockedOrder();
        when(processes.selectList(any())).thenReturn(List.of(old));
        var changed=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(frozen);changed.put("filmId",11);
        when(bindings.capture(eq(11L),any(),nullable(String.class))).thenReturn(changed);
        when(bindings.requirements(any(),nullable(String.class))).thenReturn("{}");
        var row=new SampleProcessPlanDTO.Item();row.setProcessId(100L);row.setProcessName("正面");row.setMajorCategory("PRINT");row.setFilmId(11L);row.setFilmStyleJson(changed.toString());
        var dto=new SampleProcessPlanDTO();dto.setItems(List.of(row));
        var error=assertThrows(BusinessException.class,()->service.saveProcessPlan(10L,dto));
        assertTrue(error.getMessage().contains("不可改写"));
        verify(processes,never()).updateById(any(SalesSampleProcess.class));verify(processes,never()).deleteById(anyLong());verifyNoInteractions(artwork);
    }
}
