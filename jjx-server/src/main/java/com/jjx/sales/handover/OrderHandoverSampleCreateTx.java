package com.jjx.sales.handover;

import com.jjx.sales.domain.dto.SalesOrderBatchSampleDTO;
import com.jjx.sales.service.ISampleOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 单次打样创建事务：独立事务，失败只回滚样品单，不影响审核或失败记录。 */
@Component
@RequiredArgsConstructor
public class OrderHandoverSampleCreateTx {
    private final ISampleOrderService sampleOrders;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void create(long orderId, SalesOrderBatchSampleDTO dto) {
        sampleOrders.createBatchFromSalesOrder(orderId, dto);
    }
}
