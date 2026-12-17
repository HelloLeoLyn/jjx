package com.jjx.sales.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.screen.ScreenService;
import com.jjx.sales.domain.entity.*;
import com.jjx.sales.dto.save.*;
import com.jjx.sales.enums.*;
import com.jjx.sales.mapper.*;
import com.jjx.sales.service.impl.SampleOrderServiceImpl;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@ExtendWith(MockitoExtension.class)
class SamplePrintingExecutionTest {
    @Mock OrderMapper orderMapper;
    @Mock SalesSampleProcessMapper sampleProcessMapper;
    @Mock SalesSampleBomMapper sampleBomMapper;
    @Mock ScreenService screenService;
    @Spy ObjectMapper objectMapper=new ObjectMapper().findAndRegisterModules();
    @InjectMocks SampleOrderServiceImpl service;
    @BeforeEach void injectSharedRules() {
        ReflectionTestUtils.setField(service,"screenService",screenService);
    }

    SalesOrder order() {
        var row=new SalesOrder();row.setOrderId(10L);row.setDeleted(0);row.setSampleRound(1);row.setSampleStatus(SampleOrderStatusEnum.ENGINEERING.getValue());return row;
    }
    SalesSampleProcess process(SampleProcessStatusEnum status) {
        var row=new SalesSampleProcess();row.setProcessId(100L);row.setOrderId(10L);row.setRoundNo(1);
        row.setMajorCategory("PRINT");row.setProcessName("丝印");row.setArtworkVersionId(200L);row.setStatus(status.getValue());return row;
    }
    void selected(SalesSampleProcess row) {
        when(orderMapper.selectById(10L)).thenReturn(order());
        when(sampleProcessMapper.selectById(100L)).thenReturn(row);
    }

    @Test void firstExecutionCapturesActualPlateAndServerSnapshot() throws Exception {
        var row=process(SampleProcessStatusEnum.PENDING);selected(row);
        var dto=new SampleProcessItemStatusDTO();dto.setStatus(SampleProcessStatusEnum.IN_PROGRESS.getValue());dto.setActualPlateId(4L);
        var error=assertThrows(BusinessException.class,()->service.updateProcessItemStatus(10L,100L,dto));
        assertTrue(error.getMessage().contains("菲林档案"));verify(sampleProcessMapper,never()).updateById(any(SalesSampleProcess.class));
    }

    @Test void completedReplayKeepsHistoricalSnapshotAndCannotChangePlate() {
        var row=process(SampleProcessStatusEnum.COMPLETED);row.setActualPlateId(4L);row.setExecutionSnapshot("{\"plateNo\":\"original\"}");selected(row);
        when(orderMapper.selectByIdForUpdate(10L)).thenReturn(order());when(sampleProcessMapper.selectForUpdate(100L)).thenReturn(row);
        when(sampleProcessMapper.lockSampleProfile(10L)).thenReturn(order());
        var dto=new SampleProcessItemStatusDTO();dto.setStatus(SampleProcessStatusEnum.COMPLETED.getValue());dto.setActualPlateId(4L);
        assertEquals("{\"plateNo\":\"original\"}",service.updateProcessItemStatus(10L,100L,dto).getExecutionSnapshot());
        dto.setActualPlateId(5L);assertThrows(BusinessException.class,()->service.updateProcessItemStatus(10L,100L,dto));
        verifyNoInteractions(screenService);verify(sampleProcessMapper,never()).updateById(any(SalesSampleProcess.class));
    }

    @Test void executedPrintCannotBeRelabelledAsAssemblyByPlanSave() {
        var old=process(SampleProcessStatusEnum.IN_PROGRESS);old.setActualPlateId(4L);
        when(orderMapper.selectByIdForUpdate(10L)).thenReturn(order());
        when(sampleProcessMapper.lockSampleProfile(10L)).thenReturn(order());
        when(sampleProcessMapper.selectList(any())).thenReturn(List.of(old));
        var item=new SampleProcessPlanDTO.Item();item.setProcessId(100L);item.setProcessName("改成组装");item.setMajorCategory("ASSEMBLY");item.setArtworkVersionId(200L);
        var dto=new SampleProcessPlanDTO();dto.setItems(List.of(item));
        assertThrows(BusinessException.class,()->service.saveProcessPlan(10L,dto));
        verify(sampleProcessMapper,never()).updateById(any(SalesSampleProcess.class));verify(sampleProcessMapper,never()).deleteById(anyLong());
    }

    SalesSampleProcess assembly(SampleProcessStatusEnum status) {
        var row = process(status); row.setMajorCategory("ASSEMBLY"); row.setArtworkVersionId(null); return row;
    }
    void locked(SalesSampleProcess row) {
        selected(row);
        when(orderMapper.selectByIdForUpdate(10L)).thenReturn(order());
        when(sampleProcessMapper.lockSampleProfile(10L)).thenReturn(order());
        when(sampleProcessMapper.selectForUpdate(100L)).thenReturn(row);
    }

    @Test void assemblyHistoryRoundCannotBeAdvancedOrRewriteMaterials() {
        var row = assembly(SampleProcessStatusEnum.IN_PROGRESS); row.setRoundNo(0); locked(row);
        var dto = new SampleProcessItemStatusDTO(); dto.setStatus(SampleProcessStatusEnum.COMPLETED.getValue());
        dto.setMaterials("[{\"name\":\"偷改历史\"}]");
        assertThrows(BusinessException.class, () -> service.updateProcessItemStatus(10L, 100L, dto));
        assertNull(row.getMaterials()); verify(sampleProcessMapper, never()).updateById(any(SalesSampleProcess.class));
    }

    @Test void assemblyCompletedReplayIsIdempotentAndCannotReopenOrSupplementAgain() {
        var row = assembly(SampleProcessStatusEnum.COMPLETED); row.setProcessNote("原说明"); row.setMaterials("[]"); locked(row);
        var dto = new SampleProcessItemStatusDTO(); dto.setStatus(SampleProcessStatusEnum.COMPLETED.getValue());
        assertSame(row, service.updateProcessItemStatus(10L, 100L, dto));
        dto.setProcessNote("覆盖说明"); assertThrows(BusinessException.class, () -> service.updateProcessItemStatus(10L, 100L, dto));
        dto.setProcessNote(null); dto.setMaterials("[{\"name\":\"覆盖材料\"}]");
        assertThrows(BusinessException.class, () -> service.updateProcessItemStatus(10L, 100L, dto));
        dto.setMaterials(null); dto.setStatus(SampleProcessStatusEnum.IN_PROGRESS.getValue());
        assertThrows(BusinessException.class, () -> service.updateProcessItemStatus(10L, 100L, dto));
        verify(sampleProcessMapper, never()).updateById(any(SalesSampleProcess.class));
    }

    @Test void assemblyExecutionPreservesTheExistingFinishSupplementCapability() {
        var row = assembly(SampleProcessStatusEnum.IN_PROGRESS); row.setStartTime(java.time.LocalDateTime.now().minusMinutes(4)); locked(row);
        var dto = new SampleProcessItemStatusDTO(); dto.setStatus(SampleProcessStatusEnum.COMPLETED.getValue());
        dto.setProcessNote("完成时记录"); dto.setDurationMinutes(3); dto.setMaterials("[{\"name\":\"实用材料\",\"qty\":1}]");
        try (var security = mockStatic(SecurityUtils.class)) { service.updateProcessItemStatus(10L, 100L, dto); }
        assertEquals("完成时记录", row.getProcessNote()); assertEquals(3, row.getDurationMinutes());
        assertEquals(dto.getMaterials(), row.getMaterials()); assertNotNull(row.getEndTime());
        assertEquals(SampleProcessStatusEnum.COMPLETED.getValue(), row.getStatus());
    }

    @Test void completedPrintReplayRejectsChangedRequirementsOutsideTheExecutionContract() {
        var row = process(SampleProcessStatusEnum.COMPLETED); row.setActualPlateId(4L); row.setExecutionSnapshot("{}"); locked(row);
        var dto = new SampleProcessItemStatusDTO(); dto.setStatus(SampleProcessStatusEnum.COMPLETED.getValue()); dto.setProcessNote("覆盖说明");
        assertThrows(BusinessException.class, () -> service.updateProcessItemStatus(10L, 100L, dto));
        assertEquals("{}", row.getExecutionSnapshot()); verify(sampleProcessMapper, never()).updateById(any(SalesSampleProcess.class));
    }

    @Test void executionRejectsForeignOrderInvalidStatusAndAssemblyRollback() {
        var row = assembly(SampleProcessStatusEnum.IN_PROGRESS);
        when(sampleProcessMapper.selectById(100L)).thenReturn(row);
        var dto = new SampleProcessItemStatusDTO(); dto.setStatus(SampleProcessStatusEnum.COMPLETED.getValue());
        assertThrows(BusinessException.class, () -> service.updateProcessItemStatus(99L, 100L, dto));
        locked(row); dto.setStatus(999);
        assertThrows(BusinessException.class, () -> service.updateProcessItemStatus(10L, 100L, dto));
        dto.setStatus(SampleProcessStatusEnum.PENDING.getValue());
        assertThrows(BusinessException.class, () -> service.updateProcessItemStatus(10L, 100L, dto));
        verify(sampleProcessMapper, never()).updateById(any(SalesSampleProcess.class));
    }
}
