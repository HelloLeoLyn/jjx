package com.jjx.event.outbox;

import com.jjx.inventory.service.InventoryAlertService;
import com.jjx.inventory.service.OrderStockReserveService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 审核后处理各副作用的独立事务入口（dev-20261215-003）：
 * 本单齐套、成品预留、全局缺料重算均由 worker/定时任务以 REQUIRES_NEW 执行。
 */
@Service
@RequiredArgsConstructor
public class AsyncPostProcessTx {
    private final InventoryAlertService inventoryAlertService;
    private final OrderStockReserveService orderStockReserveService;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void recheckOrderShortage(long orderId) {
        inventoryAlertService.checkOrderShortage(orderId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void reserveFinishedStock(long orderId) {
        orderStockReserveService.reserveForOrder(orderId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void refreshGlobalShortage() {
        inventoryAlertService.checkGlobalShortage();
    }
}
