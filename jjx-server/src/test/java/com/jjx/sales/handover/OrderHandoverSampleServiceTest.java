package com.jjx.sales.handover;

import com.jjx.sales.domain.vo.SalesOrderSampleOptionsVO;
import com.jjx.sales.service.ISampleOrderService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 审核后打样生成：成功标记已生成；失败只写失败原因，不回滚审核。 */
class OrderHandoverSampleServiceTest {
    @Test
    void successMarksNeedSampleCreated() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("need_sample=?"), eq(1L), eq(1)))
                .thenReturn(List.of(Map.of("itemId", 11L)));
        ISampleOrderService samples = mock(ISampleOrderService.class);
        when(samples.getSalesOrderSampleOptions(1L)).thenReturn(options(11L));
        OrderHandoverSampleCreateTx tx = mock(OrderHandoverSampleCreateTx.class);
        var service = new OrderHandoverSampleService(jdbc, samples, tx);

        service.createPending(1L);

        verify(tx).create(eq(1L), argThat(dto -> dto.getItems().size() == 1
                && dto.getItems().getFirst().getItemId() == 11L));
        verify(jdbc).update("UPDATE sales_order_product SET need_sample=2 WHERE id=?", 11L);
        verify(jdbc).update("UPDATE sales_order SET sample_create_error=NULL WHERE order_id=?", 1L);
    }

    @Test
    void failureWritesRetryRecordAndDoesNotThrow() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("need_sample=?"), eq(1L), eq(1)))
                .thenReturn(List.of(Map.of("itemId", 11L)));
        ISampleOrderService samples = mock(ISampleOrderService.class);
        when(samples.getSalesOrderSampleOptions(1L)).thenReturn(options(11L));
        OrderHandoverSampleCreateTx tx = mock(OrderHandoverSampleCreateTx.class);
        doThrow(new IllegalStateException("样品单已存在")).when(tx).create(anyLong(), any());
        var service = new OrderHandoverSampleService(jdbc, samples, tx);

        assertDoesNotThrow(() -> service.createPending(1L));

        verify(jdbc).update("UPDATE sales_order_product SET need_sample=-1 WHERE id=?", 11L);
        verify(jdbc).update(eq("UPDATE sales_order SET sample_create_error=? WHERE order_id=?"),
                eq("样品单已存在"), eq(1L));
    }

    private SalesOrderSampleOptionsVO options(long itemId) {
        var options = new SalesOrderSampleOptionsVO();
        options.setOrderId(1L);
        options.setSourceVersion("v1");
        var item = new SalesOrderSampleOptionsVO.Item();
        item.setItemId(itemId);
        item.setProductId(100L);
        item.setProductCode("P100");
        options.setItems(List.of(item));
        return options;
    }
}
