package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 打样来源策略：只看真实样品单/当前轮次/印刷工序，历史旧版仅文本来源保留。 */
class InkSampleSourceTest {
    final InkSampleSourceQuery query = mock(InkSampleSourceQuery.class);
    final InkSampleSourcePolicy policy = new InkSampleSourcePolicy(query, new ObjectMapper());
    final Map<String, Object> sample = Map.of("orderNo", "SP-11", "sampleStatus", 3, "sampleRound", 1);
    final Map<String, Object> process = Map.of("processName", "丝印",
            "customProcessParams", "{\"colorNo\":\"c2\"}", "printRequirements", "{\"styles\":[{\"inkColor\":\"C3\"}]}");

    @Test
    void operableRequiresEngineeringCurrentRoundPrintProcessAndArchivedColor() {
        when(query.sampleOrder(11L)).thenReturn(sample);
        when(query.printProcess(11L, 1, 101L)).thenReturn(process);
        var context = policy.requireOperable(11L, 1, 101L);
        assertEquals("SP-11", context.sampleOrderNo());
        assertEquals(Set.of("C2", "C3"), context.colors());
        assertDoesNotThrow(() -> policy.requireColor(context, " c2 "));
        assertThrows(BusinessException.class, () -> policy.requireColor(context, "C9"));
        assertThrows(BusinessException.class, () -> policy.requireOperable(11L, 2, 101L));
        assertThrows(BusinessException.class, () -> policy.requireOperable(11L, 1, 999L));
        when(query.sampleOrder(11L)).thenReturn(Map.of("orderNo", "SP-11", "sampleStatus", 4, "sampleRound", 1));
        assertThrows(BusinessException.class, () -> policy.requireOperable(11L, 1, 101L));
    }

    @Test
    void legacyTextSampleSourceStaysCompatibleButLinkedSourceMustBeComplete() {
        Map<String, Object> legacy = new java.util.HashMap<>();
        legacy.put("source_type", "ENGINEERING_SAMPLE");
        legacy.put("source_id", null);
        assertNull(policy.requireOperableSource(legacy));
        assertNull(policy.requireOperableSource(Map.of("source_type", "PRODUCTION_ORDER", "source_id", 11L)));
        Map<String, Object> linked = Map.of("source_type", "ENGINEERING_SAMPLE", "source_id", 11L,
                "source_round_no", 1, "source_process_id", 101L);
        when(query.sampleOrder(11L)).thenReturn(sample);
        when(query.printProcess(11L, 1, 101L)).thenReturn(process);
        assertNotNull(policy.requireOperableSource(linked));
        Map<String, Object> missingProcess = Map.of("source_type", "ENGINEERING_SAMPLE", "source_id", 11L,
                "source_round_no", 1);
        assertThrows(BusinessException.class, () -> policy.requireOperableSource(missingProcess));
    }

    @Test
    void allocationOnlyLinksTheOriginalSampleRoundProcessLineBatchAndColor() {
        Map<String, Object> head = Map.of("source_type", "ENGINEERING_SAMPLE", "source_id", 11L,
                "source_round_no", 1, "source_process_id", 101L);
        Map<String, Object> line = Map.of("line_id", 88L, "color_no", "C2");
        Map<String, Object> usage = Map.of("usageKind", "USE", "sourceType", "ENGINEERING_SAMPLE",
                "sourceId", 11L, "sourceRoundNo", 1, "sourceProcessId", 101L, "demandLineId", 88L,
                "batchId", 3L, "colorNo", "C2");
        when(query.usageByRequest("req-1")).thenReturn(usage);
        assertDoesNotThrow(() -> policy.requireUsageMatches(head, line, 3L, "req-1"));
        assertThrows(BusinessException.class, () -> policy.requireUsageMatches(head, line, 4L, "req-1"));
        assertThrows(BusinessException.class, () -> policy.requireUsageMatches(head, Map.of("line_id", 89L, "color_no", "C2"), 3L, "req-1"));
        assertThrows(BusinessException.class, () -> policy.requireUsageMatches(head, line, 3L, "missing"));
        when(query.usageByRequest("ret")).thenReturn(Map.of("usageKind", "RETURN"));
        assertThrows(BusinessException.class, () -> policy.requireUsageMatches(head, line, 3L, "ret"));
    }
}
