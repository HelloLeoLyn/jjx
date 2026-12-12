package com.jjx.sales.confirmation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.jjx.common.exception.BusinessException;

/** 订单确认写聚合：锁订单→明细，确认记录只增不改，id为乐观版本。 */
@Repository
@RequiredArgsConstructor
public class OrderConfirmationRepository {
    private final JdbcTemplate jdbc;
    public void lock(long order,long item) {
        if(jdbc.queryForList("SELECT order_id FROM sales_order WHERE order_id=? AND deleted=0 FOR UPDATE",order).isEmpty())
            throw new BusinessException("订单不存在");
        if(jdbc.queryForList("SELECT id FROM sales_order_product WHERE order_id=? AND id=? FOR UPDATE",order,item).isEmpty())
            throw new BusinessException("订单明细归属不符");
    }
    public void lockAttachment(long id) {
        jdbc.queryForList("SELECT id FROM sys_attachment WHERE id=? FOR UPDATE",id);
    }
    public long append(OrderConfirmation.Record record,String raw) {
        var keys=new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(c->{
            var stmt=c.prepareStatement("INSERT INTO sales_order_confirmation(order_id,order_item_id,customer_id,product_id,stage,record_json,create_by,create_time) VALUES(?,?,?,?,?,?,?,CURRENT_TIMESTAMP(3))",java.sql.Statement.RETURN_GENERATED_KEYS);
            stmt.setLong(1,record.basis().orderId());stmt.setLong(2,record.basis().itemId());
            stmt.setLong(3,record.basis().customerId());stmt.setLong(4,record.basis().productId());
            stmt.setString(5,record.stage().name());stmt.setString(6,raw);stmt.setString(7,record.operator());return stmt;
        },keys);
        return keys.getKey().longValue();
    }
}
