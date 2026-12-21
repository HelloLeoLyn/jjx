package com.jjx.production.service;

import com.jjx.common.exception.BusinessException;
import com.jjx.production.domain.dto.ProductionStartSkipDTO;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.domain.entity.ProductionStartSkip;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.production.mapper.ProductionStartSkipMapper;
import com.jjx.production.printing.kit.PrintKitGuard;
import com.jjx.production.service.impl.ProductionOrderStartTransactionService;
import com.jjx.system.utils.SecurityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProductionStartSkipServiceTest {
    final ProductionStartSkipMapper mapper = mock(ProductionStartSkipMapper.class);
    final ProductionOrderMapper orders = mock(ProductionOrderMapper.class);
    final ObjectProvider<PrintKitGuard> guardProvider = mock(ObjectProvider.class);
    final PrintKitGuard guard = mock(PrintKitGuard.class);
    final ProductionOrderStartTransactionService start = mock(ProductionOrderStartTransactionService.class);
    final ProductionStartSkipService service = new ProductionStartSkipService(mapper, orders, guardProvider, start);
    MockedStatic<SecurityUtils> security;

    ProductionOrder order() {
        ProductionOrder order = new ProductionOrder();
        order.setOrderId(1L);
        order.setOrderStatus(ProductionOrderStatusEnum.PLANNED.getValue());
        return order;
    }

    ProductionStartSkip skip(int status) {
        ProductionStartSkip row = new ProductionStartSkip();
        row.setSkipId(9L);
        row.setOrderId(1L);
        row.setCheckCode("SCREEN");
        row.setStatus(status);
        return row;
    }

    @BeforeEach
    void setup() {
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getUserId).thenReturn(7L);
        security.when(SecurityUtils::getUsername).thenReturn("申请人");
        when(guardProvider.getIfAvailable()).thenReturn(guard);
        when(guard.failedForStart(1L)).thenReturn(List.of(
                new PrintKitGuard.StartSkipCheck("SCREEN", "网版", "网版未通过：缺网版覆盖的样式 1 项")));
    }

    @AfterEach
    void close() { security.close(); }

    @Test
    void applyRequiresCheckboxReasonAndBlocksDuplicatePendingOrApproved() {
        when(orders.selectForUpdate(1L)).thenReturn(order());
        when(mapper.activeForUpdate(1L)).thenReturn(List.of());
        when(mapper.insert(any(ProductionStartSkip.class))).thenAnswer(call -> {
            ProductionStartSkip row = call.getArgument(0);
            row.setSkipId(9L);
            return 1;
        });
        when(mapper.selectById(9L)).thenReturn(skip(0));
        assertDoesNotThrow(() -> service.apply(1L, new ProductionStartSkipDTO.Apply("SCREEN", "网版缺，先开机")));
        ArgumentCaptor<ProductionStartSkip> captor = ArgumentCaptor.forClass(ProductionStartSkip.class);
        verify(mapper).insert(captor.capture());
        assertEquals("SCREEN", captor.getValue().getCheckCode());
        assertEquals(0, captor.getValue().getStatus());
        assertThrows(BusinessException.class, () -> service.apply(1L, new ProductionStartSkipDTO.Apply("SCREEN", " ")));
        assertThrows(BusinessException.class, () -> service.apply(1L, new ProductionStartSkipDTO.Apply("INK", "油墨")));

        when(mapper.activeForUpdate(1L)).thenReturn(List.of(skip(0)));
        assertThrows(BusinessException.class, () -> service.apply(1L, new ProductionStartSkipDTO.Apply("SCREEN", "重复")));
        when(mapper.activeForUpdate(1L)).thenReturn(List.of(skip(1)));
        assertThrows(BusinessException.class, () -> service.apply(1L, new ProductionStartSkipDTO.Apply("SCREEN", "重复")));
    }

    @Test
    void approveStartsOrderOnlyWhenAllFailedChecksAreApproved() {
        when(mapper.selectById(9L)).thenReturn(skip(0));
        when(orders.selectForUpdate(1L)).thenReturn(order());
        when(mapper.selectForUpdate(9L)).thenReturn(skip(0));
        when(mapper.activeForUpdate(1L)).thenReturn(List.of(skip(1)));
        when(mapper.updateById(any(ProductionStartSkip.class))).thenReturn(1);
        when(start.startOrderInCurrentTransaction(eq(1L), any())).thenReturn(true);
        assertTrue(service.approve(9L, new ProductionStartSkipDTO.Review("同意")));
        verify(start).startOrderInCurrentTransaction(eq(1L), any());

        when(mapper.selectForUpdate(9L)).thenReturn(skip(0));
        when(guard.failedForStart(1L)).thenReturn(List.of(
                new PrintKitGuard.StartSkipCheck("SCREEN", "网版", "x"),
                new PrintKitGuard.StartSkipCheck("DIE", "刀模", "y")));

        assertFalse(service.approve(9L, new ProductionStartSkipDTO.Review("同意")));
    }

    @Test
    void startFailurePropagatesForTransactionRollbackAndRejectRequiresReason() {
        when(mapper.selectById(9L)).thenReturn(skip(0));
        when(orders.selectForUpdate(1L)).thenReturn(order());
        when(mapper.selectForUpdate(9L)).thenReturn(skip(0));
        when(mapper.activeForUpdate(1L)).thenReturn(List.of(skip(1)));
        when(mapper.updateById(any(ProductionStartSkip.class))).thenReturn(1);
        when(start.startOrderInCurrentTransaction(eq(1L), any()))
                .thenThrow(new BusinessException("销售订单完成客户回签后才能开工"));
        assertThrows(BusinessException.class, () -> service.approve(9L, new ProductionStartSkipDTO.Review("同意")));

        when(mapper.selectForUpdate(9L)).thenReturn(skip(0));
        assertThrows(BusinessException.class, () -> service.reject(9L, new ProductionStartSkipDTO.Review(" ")));
        assertDoesNotThrow(() -> service.reject(9L, new ProductionStartSkipDTO.Review("资料不齐")));
    }
}
