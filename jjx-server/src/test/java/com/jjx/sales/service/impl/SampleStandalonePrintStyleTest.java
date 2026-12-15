package com.jjx.sales.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.engineering.printing.film.FilmEngineeringService;
import com.jjx.engineering.printing.film.FilmStyleBindingService;
import com.jjx.engineering.printing.screen.ScreenService;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.domain.entity.SalesSampleProcess;
import com.jjx.sales.dto.save.SampleProcessItemStatusDTO;
import com.jjx.sales.dto.save.SampleProcessPlanDTO;
import com.jjx.sales.enums.SampleOrderStatusEnum;
import com.jjx.sales.enums.SampleProcessStatusEnum;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.mapper.SalesSampleBomMapper;
import com.jjx.sales.mapper.SalesSampleProcessMapper;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SampleStandalonePrintStyleTest {
    @Mock OrderMapper orders;
    @Mock SalesSampleProcessMapper processes;
    @Mock SalesSampleBomMapper materials;
    @Mock ScreenService screens;
    @Mock FilmEngineeringService bindings;
    @Mock FilmStyleBindingService styleBindings;
    @Spy ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    @InjectMocks SampleOrderServiceImpl service;

    final String styleSnapshot = "{\"model\":\"STYLE\",\"styles\":[{\"styleId\":20,\"styleNo\":\"ST20\",\"name\":\"正面\",\"inkColor\":\"BLUE\"}]}";

    @BeforeEach
    void injectSharedRules() {
        ReflectionTestUtils.setField(service, "screenService", screens);
        ReflectionTestUtils.setField(service, "filmBindings", bindings);
        ReflectionTestUtils.setField(service, "filmStyleBindings", styleBindings);
    }

    SalesOrder order() {
        var row = new SalesOrder();
        row.setOrderId(10L);
        row.setDeleted(0);
        row.setSampleRound(1);
        row.setSampleStatus(SampleOrderStatusEnum.ENGINEERING.getValue());
        return row;
    }

    SalesSampleProcess process(SampleProcessStatusEnum status) {
        var row = new SalesSampleProcess();
        row.setProcessId(100L);
        row.setOrderId(10L);
        row.setRoundNo(1);
        row.setMajorCategory("PRINT");
        row.setProcessName("正面印刷");
        row.setFilmStyleJson(styleSnapshot);
        row.setPrintRequirements("{\"meshMin\":100,\"styles\":[{\"styleId\":20,\"styleNo\":\"ST20\",\"inkColor\":\"BLUE\"}]}");
        row.setStatus(status.getValue());
        return row;
    }

    @Test
    void savesStandaloneStyleWithServerCapturedSnapshot() throws Exception {
        var snapshot = (ObjectNode) json.readTree(styleSnapshot);
        when(styleBindings.isStandalone(anyString())).thenReturn(true);
        when(styleBindings.capture(anyString(), nullable(String.class))).thenReturn(snapshot);
        when(bindings.requirements(any(), nullable(String.class))).thenReturn(
                "{\"meshMin\":100,\"styles\":[{\"styleId\":20,\"styleNo\":\"ST20\",\"inkColor\":\"BLUE\"}]}");
        when(orders.selectByIdForUpdate(10L)).thenReturn(order());
        when(processes.lockSampleProfile(10L)).thenReturn(order());
        when(processes.selectList(any())).thenReturn(List.of());
        var requirements = json.createObjectNode();
        when(screens.validateRequirements(anyString())).thenReturn(requirements);
        when(processes.insert(any(SalesSampleProcess.class))).thenReturn(1);
        when(processes.selectByOrderAndRound(10L, 1)).thenReturn(List.of());
        when(materials.selectByOrderId(10L)).thenReturn(List.of());

        var item = new SampleProcessPlanDTO.Item();
        item.setProcessName("正面印刷");
        item.setMajorCategory("PRINT");
        item.setFilmStyleJson("{\"model\":\"STYLE\",\"styles\":[{\"styleId\":20}]}");
        item.setPrintRequirements("{\"meshMin\":100,\"styles\":[{\"styleId\":20,\"inkColor\":\"BLUE\"}]}");
        var dto = new SampleProcessPlanDTO();
        dto.setItems(List.of(item));

        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("operator");
            service.saveProcessPlan(10L, dto);
        }

        var captor = ArgumentCaptor.forClass(SalesSampleProcess.class);
        verify(processes).insert(captor.capture());
        assertNull(captor.getValue().getFilmId());
        assertEquals(styleSnapshot, captor.getValue().getFilmStyleJson());
        assertTrue(captor.getValue().getPrintRequirements().contains("\"styleId\":20"));
        verify(styleBindings, atLeastOnce()).capture(anyString(), nullable(String.class));
    }

    @Test
    void startsStandaloneStylePrintWithActualPlateAndExecutionSnapshot() throws Exception {
        var before = process(SampleProcessStatusEnum.PENDING);
        var stored = process(SampleProcessStatusEnum.PENDING);
        when(orders.selectById(10L)).thenReturn(order());
        when(processes.selectById(100L)).thenReturn(before, stored);
        when(orders.selectByIdForUpdate(10L)).thenReturn(order());
        when(processes.lockSampleProfile(10L)).thenReturn(order());
        when(processes.selectForUpdate(100L)).thenReturn(stored);
        when(styleBindings.isStandalone(anyString())).thenReturn(true);
        var bindingSnapshot = (ObjectNode) json.readTree(styleSnapshot);
        when(styleBindings.frozen(anyString())).thenReturn(bindingSnapshot);
        when(processes.executionPlate(4L)).thenReturn(new java.util.LinkedHashMap<>(Map.of("plateNo", "P4", "frameNo", "FR4")));
        var requirements = json.createObjectNode();
        requirements.put("meshMin", 100);
        when(screens.validateRequirements(nullable(String.class))).thenReturn(requirements);

        var dto = new SampleProcessItemStatusDTO();
        dto.setActualPlateId(4L);
        dto.setStatus(SampleProcessStatusEnum.IN_PROGRESS.getValue());

        SalesSampleProcess result;
        try (var security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getUsername).thenReturn("operator");
            result = service.updateProcessItemStatus(10L, 100L, dto);
        }

        assertEquals(4L, result.getActualPlateId());
        var snapshot = json.readTree(result.getExecutionSnapshot());
        assertEquals("STYLE", snapshot.path("filmStyleJson").path("model").asText());
        assertEquals("ST20", snapshot.path("filmStyleJson").path("styles").get(0).path("styleNo").asText());
        assertEquals("P4", snapshot.path("plateNo").asText());
        assertEquals("operator", snapshot.path("operator").asText());
        verify(screens, atLeastOnce()).requireUsableFilmPlate(eq(4L), eq(styleSnapshot), anyString());
        verify(screens, atLeastOnce()).requireAvailableForUse(4L, null, 100L);
        verify(processes).updateById(stored);
    }
}
