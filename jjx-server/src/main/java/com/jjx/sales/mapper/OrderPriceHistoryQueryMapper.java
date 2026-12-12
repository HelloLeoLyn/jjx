package com.jjx.sales.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.sales.domain.entity.SalesOrderProduct;
import com.jjx.sales.domain.vo.OrderPriceHistoryVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 销售订单历史价格读模型：客户索引驱动订单，再按订单明细索引读取产品行。 */
@Mapper
public interface OrderPriceHistoryQueryMapper extends BaseMapper<SalesOrderProduct> {
    @Select("""
            SELECT o.order_id, o.order_no, o.order_date, o.currency,
                   p.product_id, p.product_code, p.product_name, p.customer_material_no,
                   p.quantity, p.unit, p.unit_price
              FROM sales_order o
              JOIN sales_order_product p ON p.order_id = o.order_id
             WHERE o.customer_id = #{customerId}
               AND o.deleted = 0
               AND o.order_status <> #{cancelledStatus}
               AND p.unit_price IS NOT NULL
             ORDER BY o.order_date DESC, p.id DESC
            """)
    Page<OrderPriceHistoryVO> selectHistoryPage(
            Page<OrderPriceHistoryVO> page,
            @Param("customerId") Long customerId,
            @Param("cancelledStatus") Integer cancelledStatus);
}
