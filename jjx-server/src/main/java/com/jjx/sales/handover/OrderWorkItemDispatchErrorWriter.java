package com.jjx.sales.handover;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 派发失败原因独立事务写入：不随 REQUIRES_NEW 派发事务回滚而丢失。 */
@Component
@RequiredArgsConstructor
public class OrderWorkItemDispatchErrorWriter {
    private final JdbcTemplate jdbc;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void record(long orderId, String message) {
        String text = message == null || message.isBlank() ? "工程任务派发失败" : message;
        if (text.length() > 480) text = text.substring(0, 480);
        jdbc.update("UPDATE sales_order SET work_item_dispatch_error=? WHERE order_id=?", text, orderId);
    }
}
