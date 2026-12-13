package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 用墨登记：幂等、超量拒绝、扣减失败即整体失败（不落库）；009 需求回填同事务。 */
class InkUsageServiceTest {
    InkUsageRepository repository;
    InkUsageQuery query;
    InkLedgerService ledger;
    InkDemandService demands;
    InkUsageService service;
    MockedStatic<SecurityUtils> security;

    @BeforeEach void setup() {
        repository = mock(InkUsageRepository.class);
        query = mock(InkUsageQuery.class);
        ledger = mock(InkLedgerService.class);
        demands = mock(InkDemandService.class);
        service = new InkUsageService(repository, query, ledger, demands);
        // Mockito 对 Map 返回值默认给空 Map，这里显式表示"该请求号未登记过"。
        when(query.byRequest(anyString())).thenReturn(null);
        when(demands.usageRecorded(anyLong(), anyLong(), anyString(), any())).thenReturn(Map.of("backfilledGrams", BigDecimal.ZERO));
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("tester");
    }

    @AfterEach void close() { security.close(); }

    private InkUsageCommands.Record input(String requestId, String grams) {
        return new InkUsageCommands.Record(requestId, 9L, 3L, new BigDecimal(grams), "开机");
    }

    private void arrangeAvailable(String remaining) {
        when(query.order(9L)).thenReturn(Map.of("orderId", 9L, "orderNo", "MO-1"));
        when(query.batch(3L)).thenReturn(Map.of("batchId", 3L, "tankNo", "T1", "colorNo", "C1",
                "status", "AVAILABLE", "remainingGrams", new BigDecimal(remaining)));
    }

    @Test void overDeductIsRejectedBeforeWriting() {
        arrangeAvailable("10");
        assertThrows(BusinessException.class, () -> service.record(input("r1", "11")));
        verify(repository, never()).insert(anyString(), anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any());
        verify(ledger, never()).writeOutbound(anyLong(), anyLong(), any(), anyString(), any(), any(), anyString());
    }

    @Test void duplicateRequestReturnsExistingWithoutDeducting() {
        when(query.byRequest("r2")).thenReturn(Map.of("usageId", 5L, "grams", new BigDecimal("2")));
        assertEquals(5L, ((Number) service.record(input("r2", "2")).get("usageId")).longValue());
        verify(ledger, never()).writeOutbound(anyLong(), anyLong(), any(), anyString(), any(), any(), anyString());
        verify(repository, never()).insert(anyString(), anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any());
        verify(demands, never()).usageRecorded(anyLong(), anyLong(), anyString(), any());
    }

    @Test void outboundLedgerFailurePropagatesSoUsageAndStockRollBackTogether() {
        arrangeAvailable("10");
        when(repository.insert(anyString(), anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any())).thenReturn(7L);
        doThrow(new BusinessException("账本写入失败"))
                .when(ledger).writeOutbound(anyLong(), anyLong(), any(), anyString(), any(), any(), anyString());
        assertThrows(BusinessException.class, () -> service.record(input("r3", "2")));
        verify(demands, never()).usageRecorded(anyLong(), anyLong(), anyString(), any());
    }

    @Test void validUsageWritesOutboundLedgerWithOriginalRequestIdAndBackfillsDemand() {
        arrangeAvailable("10");
        when(repository.insert(anyString(), anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any())).thenReturn(7L);
        when(query.byId(7L)).thenReturn(Map.of("usageId", 7L, "grams", new BigDecimal("2")));
        when(demands.usageRecorded(9L, 3L, "r4", new BigDecimal("2"))).thenReturn(Map.of("backfilledGrams", new BigDecimal("2")));
        var result = service.record(input("r4", "2"));
        assertEquals(7L, ((Number) result.get("usageId")).longValue());
        verify(ledger).writeOutbound(3L, 9L, "MO-1", "r4", new BigDecimal("2"), "开机", "tester");
        assertEquals(0, new BigDecimal("2").compareTo((BigDecimal) ((Map<?, ?>) result.get("demandBackfill")).get("backfilledGrams")));
    }

    @Test void closedDemandRejectionRollsBackUsageAndLedger() {
        arrangeAvailable("10");
        when(repository.insert(anyString(), anyLong(), anyLong(), any(), any(), any(), any(), any(), any(), any())).thenReturn(7L);
        when(demands.usageRecorded(anyLong(), anyLong(), anyString(), any()))
                .thenThrow(new BusinessException("需求已关闭，不能领用"));
        assertThrows(BusinessException.class, () -> service.record(input("r5", "2")));
        verify(ledger).writeOutbound(3L, 9L, "MO-1", "r5", new BigDecimal("2"), "开机", "tester");
    }
}
