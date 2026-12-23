package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.printing.PrintingNumberService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 色版新增统一从产品机种号取号；空机种必须提示补齐，不退回产品编码。 */
class FilmStyleNumberServiceTest {
    @Test
    void nextReadsMachineModelFromProduct() {
        var products = mock(FilmLedgerQuery.class);
        var numbers = mock(PrintingNumberService.class);
        var service = new FilmStyleNumberService(products, numbers);
        when(products.productMachineModel(4L)).thenReturn("GF-003");
        when(numbers.nextStyle("GF-003")).thenReturn("GF-003-006");

        assertEquals("GF-003-006", service.next(4L));
    }

    @Test
    void missingMachineModelFailsInsteadOfGuessingProductCode() {
        var products = mock(FilmLedgerQuery.class);
        var numbers = mock(PrintingNumberService.class);
        var service = new FilmStyleNumberService(products, numbers);
        when(products.productMachineModel(4L)).thenReturn(" ");

        BusinessException error = assertThrows(BusinessException.class, () -> service.next(4L));
        assertEquals(422, error.getCode());
        verify(numbers, never()).nextStyle(org.mockito.ArgumentMatchers.anyString());
    }
}
