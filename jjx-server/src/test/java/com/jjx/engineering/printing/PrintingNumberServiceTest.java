package com.jjx.engineering.printing;

import com.jjx.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 机种色版号持久序列：同机种递进、超过三位自然扩展、空机种拒绝。 */
class PrintingNumberServiceTest {
    @Test
    void nextStyleUsesMachineModelSequenceAndThreeDigits() {
        var repository = mock(PrintingNumberRepository.class);
        var service = new PrintingNumberService(repository);
        when(repository.nextValue("PRINT_STYLE:GF-001")).thenReturn(3L);

        assertEquals("GF-001-003", service.nextStyle("GF-001"));
        verify(repository).nextValue("PRINT_STYLE:GF-001");
    }

    @Test
    void nextStyleDoesNotTruncateAfter999() {
        var repository = mock(PrintingNumberRepository.class);
        var service = new PrintingNumberService(repository);
        when(repository.nextValue("PRINT_STYLE:GF-001")).thenReturn(1000L);

        assertEquals("GF-001-1000", service.nextStyle("GF-001"));
    }

    @Test
    void nextStyleRejectsBlankMachineModel() {
        var repository = mock(PrintingNumberRepository.class);
        var service = new PrintingNumberService(repository);

        assertThrows(BusinessException.class, () -> service.nextStyle("  "));
        verify(repository, org.mockito.Mockito.never()).nextValue(org.mockito.ArgumentMatchers.anyString());
    }
}
