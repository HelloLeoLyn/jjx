package com.jjx.sales.handover;

import com.jjx.common.constant.LogActions;
import com.jjx.sales.domain.dto.SalesOrderBatchSampleDTO;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.enums.SampleOrderStatusEnum;
import com.jjx.sales.service.ISampleOrderService;
import com.jjx.system.domain.entity.SysOperLog;
import com.jjx.system.service.LogSaveService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 交接后自动建样品单要留下带来源订单链路号的创建流水。 */
class OrderHandoverSampleCreateTxTest {
    @Test
    void autoCreatedSampleWritesTraceLinkedLog() {
        ISampleOrderService samples = mock(ISampleOrderService.class);
        LogSaveService logs = mock(LogSaveService.class);
        SalesOrder sample = new SalesOrder();
        sample.setOrderId(53L);
        sample.setOrderNo("SP261218001");
        sample.setTraceId("trace-1");
        sample.setSampleStatus(SampleOrderStatusEnum.CREATED.getValue());
        when(samples.createBatchFromSalesOrder(eq(1L), any(SalesOrderBatchSampleDTO.class)))
                .thenReturn(List.of(sample));
        var tx = new OrderHandoverSampleCreateTx(samples, logs);

        tx.create(1L, new SalesOrderBatchSampleDTO());

        ArgumentCaptor<SysOperLog> captor = ArgumentCaptor.forClass(SysOperLog.class);
        verify(logs).saveOperLog(captor.capture());
        SysOperLog log = captor.getValue();
        assertEquals("sample", log.getBizType());
        assertEquals("53", log.getBizId());
        assertEquals("trace-1", log.getTraceId());
        assertEquals(LogActions.SAMPLE_CREATE_AUTO, log.getAction());
        assertEquals(SampleOrderStatusEnum.CREATED.getLabel(), log.getBizStatus());
        assertEquals(1, log.getStatus());
        assertTrue(log.getOperParam().contains("SP261218001"));
        assertTrue(log.getOperParam().contains("来源销售订单ID 1"));
    }
}
