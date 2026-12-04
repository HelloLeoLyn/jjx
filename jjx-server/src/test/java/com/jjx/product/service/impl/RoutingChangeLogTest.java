package com.jjx.product.service.impl;

import com.jjx.engineering.domain.entity.EngineeringRouting;
import com.jjx.engineering.domain.entity.EngineeringRoutingItem;
import com.jjx.engineering.printing.film.FilmEngineeringQuery;
import com.jjx.product.domain.dto.EngineeringRoutingDTO;
import com.jjx.product.domain.dto.EngineeringRoutingItemDTO;
import com.jjx.product.mapper.EngineeringRoutingItemMapper;
import com.jjx.system.service.LogSaveService;
import com.jjx.system.service.OperLogChangeRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 工艺路线变更流水的展示序号与样式身份（任务码 dev-20261203-023）。 */
class RoutingChangeLogTest {
    EngineeringRoutingServiceImpl service;
    EngineeringRoutingItemMapper mapper;
    FilmEngineeringQuery filmQuery;

    @BeforeEach
    void setUp() {
        mapper = mock(EngineeringRoutingItemMapper.class);
        filmQuery = mock(FilmEngineeringQuery.class);
        OperLogChangeRecorder recorder = new OperLogChangeRecorder(mock(LogSaveService.class));
        service = new EngineeringRoutingServiceImpl(null, null, mapper, null, null, recorder);
        ReflectionTestUtils.setField(service, "filmQuery", filmQuery);
        when(filmQuery.plateLabels(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            Map<Long, Map<String, Object>> labels = new HashMap<>();
            for (Long id : ids) labels.put(id, Map.of("plateNo", "PL" + id));
            return labels;
        });
    }

    private EngineeringRoutingItem item(long id, String name, String major, int order, int workflowSeq) {
        EngineeringRoutingItem item = new EngineeringRoutingItem();
        item.setItemId(id);
        item.setRoutingId(7L);
        item.setProcessName(name);
        item.setMajorCategory(major);
        item.setProcessCategory("PANEL");
        item.setProcessOrder(order);
        item.setWorkflowSeq(workflowSeq);
        return item;
    }

    private EngineeringRoutingItem printItem(long id, String name, int order, String styleNo, String styleName,
                                             String filmNo, long plateId) {
        EngineeringRoutingItem item = item(id, name, "PRINT", order, 1);
        item.setFilmId(10L);
        item.setDefaultPlateId(plateId);
        item.setFilmStyleJson("{\"model\":\"FILM\",\"filmId\":10,\"filmNo\":\"" + filmNo
                + "\",\"styles\":[{\"styleId\":2,\"styleNo\":\"" + styleNo + "\",\"name\":\"" + styleName + "\"}]}");
        return item;
    }

    private EngineeringRoutingItemDTO dto(Long id, String name, String major) {
        EngineeringRoutingItemDTO dto = new EngineeringRoutingItemDTO();
        dto.setItemId(id);
        dto.setProcessName(name);
        dto.setMajorCategory(major);
        dto.setProcessCategory("PANEL");
        dto.setCustomLaborHours(BigDecimal.ZERO);
        dto.setCustomMachineHours(BigDecimal.ZERO);
        return dto;
    }

    private EngineeringRoutingItemDTO printDto(Long id, String name, String styleNo, String styleName,
                                               String filmNo, long plateId) {
        EngineeringRoutingItemDTO dto = dto(id, name, "PRINT");
        dto.setFilmId(10L);
        dto.setDefaultPlateId(plateId);
        dto.setFilmStyleJson("{\"model\":\"FILM\",\"filmId\":10,\"filmNo\":\"" + filmNo
                + "\",\"styles\":[{\"styleId\":2,\"styleNo\":\"" + styleNo + "\",\"name\":\"" + styleName + "\"}]}");
        return dto;
    }

    private EngineeringRouting oldRouting() {
        EngineeringRouting routing = new EngineeringRouting();
        routing.setRoutingId(7L);
        routing.setRoutingCode("RT7");
        routing.setRoutingName("路线7");
        return routing;
    }

    private EngineeringRoutingDTO routeDto(List<EngineeringRoutingItemDTO> items) {
        EngineeringRoutingDTO dto = new EngineeringRoutingDTO();
        dto.setRoutingId(7L);
        dto.setRoutingCode("RT7");
        dto.setRoutingName("路线7");
        dto.setItems(items);
        return dto;
    }

    @SuppressWarnings("unchecked")
    private List<String> diff(EngineeringRouting oldRouting, EngineeringRoutingDTO dto) {
        List<String> changes = new ArrayList<>();
        ReflectionTestUtils.invokeMethod(service, "buildRoutingDiff", changes, oldRouting, dto);
        return changes;
    }

    @Test
    void printRowsUseOwnStructureSequenceAndCarryStyleIdentity() {
        when(mapper.selectByRoutingId(7L)).thenReturn(List.of(
                item(1L, "面板冲孔", "ASSEMBLY", 1, 1),
                item(2L, "面板冲形", "ASSEMBLY", 2, 1),
                printItem(3L, "反印黑色", 3, "ST-2612-0002", "反印黑色", "PF-2612-001", 40L)));

        List<String> changes = diff(oldRouting(), routeDto(List.of(
                dto(1L, "面板冲孔", "ASSEMBLY"),
                dto(2L, "面板冲形", "ASSEMBLY"),
                printDto(null, "反印小保护膜", "ST-2612-0001", "反印小保护膜", "PF-2612-001", 40L),
                printDto(null, "反印大保护膜", "ST-2612-0005", "反印大保护膜", "PF-2612-001", 40L))));

        assertTrue(changes.stream().anyMatch(text -> text.contains("面板印刷第1道")
                && text.contains("ST-2612-0001") && text.contains("PF-2612-001")), String.join("；", changes));
        assertTrue(changes.stream().anyMatch(text -> text.contains("面板印刷第2道")
                && text.contains("ST-2612-0005")), String.join("；", changes));
        assertTrue(changes.stream().noneMatch(text -> text.contains("人工0")), String.join("；", changes));
        assertTrue(changes.stream().noneMatch(text -> text.contains("面板印刷第3道")
                || text.contains("面板印刷第4道")), String.join("；", changes));
        assertTrue(changes.stream().anyMatch(text -> text.startsWith("移除工序:反印黑色（面板印刷第1道")
                && text.contains("ST-2612-0002")), String.join("；", changes));
    }

    @Test
    void reorderingPrintRowsLogsDisplayOrderOnly() {
        when(mapper.selectByRoutingId(7L)).thenReturn(List.of(
                printItem(3L, "反印小保护膜", 3, "ST-2612-0001", "反印小保护膜", "PF-2612-001", 40L),
                printItem(4L, "反印大保护膜", 4, "ST-2612-0005", "反印大保护膜", "PF-2612-001", 40L)));

        List<String> changes = diff(oldRouting(), routeDto(List.of(
                printDto(4L, "反印大保护膜", "ST-2612-0005", "反印大保护膜", "PF-2612-001", 40L),
                printDto(3L, "反印小保护膜", "ST-2612-0001", "反印小保护膜", "PF-2612-001", 40L))));

        String joined = String.join("；", changes);
        assertTrue(joined.contains("展示顺序:2→1"), joined);
        assertFalse(joined.contains(" 顺序:"), joined);
        assertFalse(joined.contains("分组顺序"), joined);
    }

    @Test
    void bindingChangeUsesReadableStyleFilmAndPlateNames() {
        when(mapper.selectByRoutingId(7L)).thenReturn(List.of(
                printItem(5L, "反印黑色", 1, "ST-2612-0002", "反印黑色", "PF-2612-001", 40L)));

        List<String> changes = diff(oldRouting(), routeDto(List.of(
                printDto(5L, "反印覆黑", "ST-2612-0003", "反印覆黑", "PF-2612-002", 41L))));

        String joined = String.join("；", changes);
        assertTrue(joined.contains("样式:ST-2612-0002 反印黑色→ST-2612-0003 反印覆黑"), joined);
        assertTrue(joined.contains("菲林档案:PF-2612-001→PF-2612-002"), joined);
        assertTrue(joined.contains("建议网版:PL40→PL41"), joined);
        assertFalse(joined.contains("\"styles\""), joined);
    }
}
