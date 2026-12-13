package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 账本写入规则：盘点带原因、红冲引用原流水、作废清零、领用不得透支；全部走 insert + 重算，无 update/delete。 */
class InkLedgerServiceTest {
    InkLedgerRepository ledger;
    InkBatchRepository batches;
    InkLedgerService service;
    MockedStatic<SecurityUtils> security;

    @BeforeEach void setup() {
        ledger = mock(InkLedgerRepository.class);
        batches = mock(InkBatchRepository.class);
        service = new InkLedgerService(ledger, batches);
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUsername).thenReturn("tester");
        security.when(SecurityUtils::getDisplayName).thenReturn("测试员");
        security.when(SecurityUtils::getUserId).thenReturn(3L);
    }

    @AfterEach void close() { security.close(); }

    InkLedgerRepository.BatchState batch(InkBatchStatus status, int revision) {
        return new InkLedgerRepository.BatchState(5L, "INK-2612-0005", "T1", "C1", status.name(), revision);
    }

    InkLedgerRepository.Row row(long id, int direction, InkLedgerType type, String grams) {
        return new InkLedgerRepository.Row(id, 5L, "C1", direction, type, new BigDecimal(grams), null, "REQ-" + id, null);
    }

    @Test void adjustWritesSignedDifferenceWithReasonAndRecomputes() {
        when(ledger.lock(5L)).thenReturn(batch(InkBatchStatus.AVAILABLE, 2));
        when(ledger.balance(5L)).thenReturn(new BigDecimal("3"), new BigDecimal("5"));
        service.adjust(new InkLedgerCommands.Adjust(5L, new BigDecimal("5"), 2, "盘盈实称"));
        verify(ledger).insert(argThat(w -> w.direction() == 1 && w.type() == InkLedgerType.ADJUST
                && w.grams().compareTo(new BigDecimal("2")) == 0 && "盘盈实称".equals(w.remark())
                && "INK-ADJ-5-2-5.000".equals(w.requestId())));
        verify(batches).applyDerivedRemaining(5L, new BigDecimal("5"), "tester");
    }

    @Test void adjustRejectsStaleRevisionAndZeroDifferenceWritesNothing() {
        when(ledger.lock(5L)).thenReturn(batch(InkBatchStatus.AVAILABLE, 3));
        assertThrows(BusinessException.class,
                () -> service.adjust(new InkLedgerCommands.Adjust(5L, BigDecimal.ONE, 2, "盘亏")));
        verify(ledger, never()).insert(any());
        when(ledger.balance(5L)).thenReturn(new BigDecimal("3"));
        service.adjust(new InkLedgerCommands.Adjust(5L, new BigDecimal("3"), 3, "无差异"));
        verify(ledger, never()).insert(any());
    }

    @Test void adjustRequiresReasonAndRejectsVoidBatch() {
        when(ledger.lock(5L)).thenReturn(batch(InkBatchStatus.AVAILABLE, 2));
        assertThrows(BusinessException.class,
                () -> service.adjust(new InkLedgerCommands.Adjust(5L, BigDecimal.ONE, 2, "  ")));
        when(ledger.lock(5L)).thenReturn(batch(InkBatchStatus.VOID, 2));
        assertThrows(BusinessException.class,
                () -> service.adjust(new InkLedgerCommands.Adjust(5L, BigDecimal.ONE, 2, "盘点")));
        verify(ledger, never()).insert(any());
    }

    @Test void outboundRejectsOverdrawAndNonAvailableBatch() {
        when(ledger.lock(5L)).thenReturn(batch(InkBatchStatus.EXHAUSTED, 2));
        assertThrows(BusinessException.class,
                () -> service.writeOutbound(5L, 9L, "MO-1", "REQ-1", BigDecimal.ONE, null, "tester"));
        when(ledger.lock(5L)).thenReturn(batch(InkBatchStatus.AVAILABLE, 2));
        when(ledger.balance(5L)).thenReturn(new BigDecimal("1"));
        assertThrows(BusinessException.class,
                () -> service.writeOutbound(5L, 9L, "MO-1", "REQ-2", new BigDecimal("2"), null, "tester"));
        verify(ledger, never()).insert(any());
    }

    @Test void writeOffClearsCurrentBalanceAndNoOpsAtZero() {
        when(ledger.lock(5L)).thenReturn(batch(InkBatchStatus.AVAILABLE, 2));
        when(ledger.balance(5L)).thenReturn(new BigDecimal("3"), BigDecimal.ZERO);
        service.writeOff(5L, "tester", "作废");
        verify(ledger).insert(argThat(w -> w.direction() == -1 && w.type() == InkLedgerType.WRITE_OFF
                && w.grams().compareTo(new BigDecimal("3")) == 0));
        verify(batches).applyDerivedRemaining(5L, BigDecimal.ZERO, "tester");
        reset(ledger, batches);
        when(ledger.lock(5L)).thenReturn(batch(InkBatchStatus.AVAILABLE, 2));
        when(ledger.balance(5L)).thenReturn(BigDecimal.ZERO);
        service.writeOff(5L, "tester", "作废");
        verify(ledger, never()).insert(any());
    }

    @Test void reverseRejectsWriteOffReverseAndDoubleReverse() {
        when(ledger.lock(5L)).thenReturn(batch(InkBatchStatus.AVAILABLE, 2));
        when(ledger.find(11L)).thenReturn(row(11L, -1, InkLedgerType.WRITE_OFF, "2"));
        assertThrows(BusinessException.class, () -> service.reverse(11L, new InkLedgerCommands.Reverse("红冲")));
        when(ledger.find(12L)).thenReturn(row(12L, 1, InkLedgerType.REVERSE, "2"));
        assertThrows(BusinessException.class, () -> service.reverse(12L, new InkLedgerCommands.Reverse("红冲")));
        when(ledger.find(13L)).thenReturn(row(13L, -1, InkLedgerType.OUT, "2"));
        when(ledger.reversed(13L)).thenReturn(true);
        assertThrows(BusinessException.class, () -> service.reverse(13L, new InkLedgerCommands.Reverse("红冲")));
        verify(ledger, never()).insert(any());
    }

    @Test void reverseWritesOppositeDirectionLinkedToOriginal() {
        when(ledger.lock(5L)).thenReturn(batch(InkBatchStatus.AVAILABLE, 2));
        when(ledger.find(11L)).thenReturn(row(11L, -1, InkLedgerType.OUT, "2"));
        when(ledger.balance(5L)).thenReturn(new BigDecimal("1"), new BigDecimal("3"));
        service.reverse(11L, new InkLedgerCommands.Reverse("领用录错"));
        verify(ledger).insert(argThat(w -> w.direction() == 1 && w.type() == InkLedgerType.REVERSE
                && w.reverseOf() == 11L && w.grams().compareTo(new BigDecimal("2")) == 0
                && "INK-REVERSE-11".equals(w.requestId())));
        verify(batches).applyDerivedRemaining(5L, new BigDecimal("3"), "tester");
    }

    @Test void reverseRejectedWhenItWouldMakeBalanceNegative() {
        when(ledger.lock(5L)).thenReturn(batch(InkBatchStatus.AVAILABLE, 2));
        when(ledger.find(11L)).thenReturn(row(11L, 1, InkLedgerType.IN, "3"));
        when(ledger.balance(5L)).thenReturn(BigDecimal.ONE);
        assertThrows(BusinessException.class, () -> service.reverse(11L, new InkLedgerCommands.Reverse("红冲入库")));
        verify(ledger, never()).insert(any());
    }
}
