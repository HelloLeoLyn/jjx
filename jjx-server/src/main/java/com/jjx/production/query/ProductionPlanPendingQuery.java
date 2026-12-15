package com.jjx.production.query;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import com.jjx.sales.domain.vo.PendingPlanOrderVO;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import com.jjx.sales.enums.SalesOrderTypeEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;

/**
 * 生产订单计划视图「待排产」读模型（dev-20261215-004）。
 *
 * <p>读模型单查询涉及 sales_order（驱动）、sales_order_customer_receipt（EXISTS，order_id 索引）、
 * production_order（NOT EXISTS，sales_order_id 索引），共 3 张表；只返回排产入口所需展示字段。
 * 已回签=存在客户回签记录且订单为已确认；无活动 PLAN=无未关闭/未取消/未完成/未驳回 PLAN。</p>
 */
@Repository
@RequiredArgsConstructor
public class ProductionPlanPendingQuery {

    private static final String FROM_WHERE = """
            FROM sales_order o
            WHERE o.order_status = ?
              AND o.order_type = ?
              AND o.deleted = 0
              AND EXISTS (SELECT 1 FROM sales_order_customer_receipt r WHERE r.order_id = o.order_id)
              AND NOT EXISTS (
                SELECT 1 FROM production_order p
                WHERE p.sales_order_id = o.order_id
                  AND p.order_type = 'PLAN'
                  AND p.order_status NOT IN (?, ?, ?, ?)
              )
            """;

    private final JdbcTemplate jdbc;

    public Page<PendingPlanOrderVO> page(int pageNum, int pageSize) {
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.min(100, Math.max(1, pageSize));
        Object[] args = queryArgs();
        Long total = jdbc.queryForObject("SELECT COUNT(*) " + FROM_WHERE, Long.class, args);
        long count = total == null ? 0 : total;
        Page<PendingPlanOrderVO> page = new Page<>(safePage, safeSize, count);
        if (count == 0) {
            page.setRecords(List.of());
            return page;
        }
        Object[] pageArgs = new Object[args.length + 2];
        System.arraycopy(args, 0, pageArgs, 0, args.length);
        pageArgs[args.length] = safeSize;
        pageArgs[args.length + 1] = (long) (safePage - 1) * safeSize;
        List<PendingPlanOrderVO> records = jdbc.query(
                "SELECT o.order_id, o.order_no, o.customer_name, o.order_status, o.delivery_date, "
                        + "o.total_quantity, o.final_amount, o.create_time, "
                        + "(SELECT MAX(r.confirmed_at) FROM sales_order_customer_receipt r WHERE r.order_id = o.order_id) AS confirmed_at "
                        + FROM_WHERE
                        + " ORDER BY o.delivery_date IS NULL, o.delivery_date ASC, o.order_id DESC LIMIT ? OFFSET ?",
                (rs, rowNum) -> {
                    PendingPlanOrderVO vo = new PendingPlanOrderVO();
                    vo.setOrderId(rs.getLong("order_id"));
                    vo.setOrderNo(rs.getString("order_no"));
                    vo.setCustomerName(rs.getString("customer_name"));
                    vo.setOrderStatus(rs.getObject("order_status") == null ? null : rs.getInt("order_status"));
                    vo.setDeliveryDate(rs.getDate("delivery_date"));
                    vo.setTotalQuantity(rs.getObject("total_quantity") == null ? null : rs.getInt("total_quantity"));
                    vo.setFinalAmount(rs.getBigDecimal("final_amount"));
                    Timestamp createTime = rs.getTimestamp("create_time");
                    vo.setCreateTime(createTime == null ? null : createTime.toLocalDateTime());
                    Timestamp confirmedAt = rs.getTimestamp("confirmed_at");
                    vo.setConfirmedAt(confirmedAt == null ? null : confirmedAt.toLocalDateTime());
                    return vo;
                },
                pageArgs);
        page.setRecords(records);
        return page;
    }

    private static Object[] queryArgs() {
        return new Object[]{
                SalesOrderStatusEnum.CONFIRMED.getValue(),
                SalesOrderTypeEnum.STANDARD.getCode(),
                ProductionOrderStatusEnum.CLOSED.getValue(),
                ProductionOrderStatusEnum.CANCELLED.getValue(),
                ProductionOrderStatusEnum.COMPLETED.getValue(),
                ProductionOrderStatusEnum.REJECTED.getValue()
        };
    }
}
