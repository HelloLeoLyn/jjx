package com.jjx.inventory;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryTransferOrder;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.mapper.*;
import com.jjx.inventory.service.impl.InventoryTransferServiceImpl;
import com.jjx.inventory.service.impl.InventoryTransferStockService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 状态边界；扣账/来源/回补使用 InventoryTransferMysqlTest 的真实事务证据。 */
@ExtendWith(MockitoExtension.class)
class InventoryTransferInvariantTest {
    @Mock InventoryTransferOrderMapper transferOrderMapper;
    @Mock InventoryTransferStockService transferStocks;
    @InjectMocks InventoryTransferServiceImpl service;

    private InventoryTransferOrder order(InventoryOrderStatusEnum status) {
        var order=new InventoryTransferOrder();order.setTransferId(1L);order.setOrderStatus(status.getValue());
        order.setApproveStatus(InventoryOrderStatusEnum.APPROVED.getValue());
        when(transferStocks.lockOrder(1L)).thenReturn(order);return order;
    }
    @Test void alreadyTransferredOutCannotBeTransferredOutAgain() {
        order(InventoryOrderStatusEnum.OUT_CONFIRM);
        assertFalse(service.confirmOut(1L,9L,"test"));
        verify(transferStocks,never()).out(any(),any(),any(),any());
    }
    @Test void cannotReceiveBeforeOut() {
        order(InventoryOrderStatusEnum.APPROVED);
        assertFalse(service.confirmIn(1L,9L,"test"));
        verify(transferStocks,never()).in(any(),any(),any(),any(),anyBoolean());
    }
    @Test void completedClosedAndCancelledCannotCancel() {
        for(var status:new InventoryOrderStatusEnum[]{InventoryOrderStatusEnum.COMPLETED,InventoryOrderStatusEnum.CLOSED,InventoryOrderStatusEnum.CANCELLED}) {
            order(status);assertFalse(service.cancel(1L,"重复或已完成"));
        }
        verify(transferStocks,never()).in(any(),any(),any(),any(),anyBoolean());
        verifyNoInteractions(transferOrderMapper);
    }
    @Test void approvalAndDirectStatusCannotReopenPostedOrder() {
        order(InventoryOrderStatusEnum.COMPLETED);
        assertFalse(service.submitApprove(1L));assertFalse(service.approve(1L,9L,"test","重复"));
        assertFalse(service.reject(1L,9L,"test","重复"));
        assertThrows(BusinessException.class,()->service.updateStatus(1L,InventoryOrderStatusEnum.DRAFT.getValue()));
        verifyNoInteractions(transferOrderMapper);
    }
}
