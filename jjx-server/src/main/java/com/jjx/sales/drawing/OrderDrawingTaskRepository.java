package com.jjx.sales.drawing;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.List;

/** 出图任务写模型：锁订单明细 → 变更任务状态；任务行只由本聚合写入。 */
@Repository
@RequiredArgsConstructor
public class OrderDrawingTaskRepository {
    private final JdbcTemplate jdbc;

    /** 与确认子流程同一把明细锁：同单同明细的生成/完成/撤回串行。 */
    public void lockOrderItem(long orderId, long itemId) {
        if (jdbc.queryForList("SELECT order_id FROM sales_order WHERE order_id=? AND deleted=0 FOR UPDATE", orderId).isEmpty())
            throw new BusinessException("订单不存在");
        if (jdbc.queryForList("SELECT id FROM sales_order_product WHERE order_id=? AND id=? FOR UPDATE", orderId, itemId).isEmpty())
            throw new BusinessException("订单明细归属不符");
    }

    public OrderDrawingTask.Task lock(long taskId) {
        List<OrderDrawingTask.Task> rows = jdbc.query("SELECT " + COLUMNS + " FROM sales_order_drawing_task WHERE task_id=? FOR UPDATE",
                OrderDrawingTaskRepository::map, taskId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public long insert(OrderDrawingTask.Task task) {
        var keys = new GeneratedKeyHolder();
        try {
            jdbc.update(c -> {
                var stmt = c.prepareStatement("INSERT INTO sales_order_drawing_task"
                        + "(order_id,order_item_id,customer_id,product_id,spec_version_id,confirmation_record_id,"
                        + "basis_hash,customer_version,change_description,history_record_id,expect_date,status,"
                        + "reopen_from_task_id,create_by,create_time) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP(3))",
                        java.sql.Statement.RETURN_GENERATED_KEYS);
                stmt.setLong(1, task.orderId());
                stmt.setLong(2, task.orderItemId());
                stmt.setLong(3, task.customerId());
                stmt.setLong(4, task.productId());
                stmt.setLong(5, task.specVersionId());
                stmt.setLong(6, task.confirmationRecordId());
                stmt.setString(7, task.basisHash());
                stmt.setString(8, task.customerVersion());
                stmt.setString(9, task.changeDescription());
                if (task.historyRecordId() == null) stmt.setNull(10, Types.BIGINT);
                else stmt.setLong(10, task.historyRecordId());
                if (task.expectDate() == null) stmt.setNull(11, Types.DATE);
                else stmt.setObject(11, task.expectDate());
                stmt.setString(12, task.status().name());
                if (task.reopenFromTaskId() == null) stmt.setNull(13, Types.BIGINT);
                else stmt.setLong(13, task.reopenFromTaskId());
                stmt.setString(14, task.createBy());
                return stmt;
            }, keys);
        } catch (DuplicateKeyException e) {
            // 唯一键 uk_drawing_task_active 挡住并发重复发起；程序预检仍是主要判据。
            throw new BusinessException("该明细已有未完成的出图任务");
        }
        return keys.getKey().longValue();
    }

    /** 只有待出图任务可以完成；确认图已由调用方在同一个事务里写入确认事实。 */
    public void complete(long taskId, long attachmentId, String operator) {
        int rows = jdbc.update("UPDATE sales_order_drawing_task SET status=?,attachment_id=?,complete_by=?,"
                        + "complete_time=NOW(),update_by=?,update_time=NOW() WHERE task_id=? AND status=?",
                OrderDrawingTask.Status.DONE.name(), attachmentId, operator, operator,
                taskId, OrderDrawingTask.Status.PENDING.name());
        if (rows != 1) throw new BusinessException("出图任务状态已变化，请刷新后重试");
    }

    /** 撤回/失效都只从待出图流转，保留原行不覆盖，原因写入 close_reason。 */
    public void close(long taskId, OrderDrawingTask.Status target, String reason, String operator) {
        int rows = jdbc.update("UPDATE sales_order_drawing_task SET status=?,close_reason=?,update_by=?,update_time=NOW() "
                        + "WHERE task_id=? AND status=?",
                target.name(), reason, operator, taskId, OrderDrawingTask.Status.PENDING.name());
        if (rows != 1) throw new BusinessException("出图任务状态已变化，请刷新后重试");
    }

    /** 确认结论/工程基准变化时批量失效该明细未完成任务；没有未完成任务时静默跳过。 */
    public int closeOpenForItem(long itemId, OrderDrawingTask.Status target, String reason, String operator) {
        return jdbc.update("UPDATE sales_order_drawing_task SET status=?,close_reason=?,update_by=?,update_time=NOW() "
                        + "WHERE order_item_id=? AND status=?",
                target.name(), reason, operator, itemId, OrderDrawingTask.Status.PENDING.name());
    }

    public int closeOpenForOrder(long orderId, OrderDrawingTask.Status target, String reason, String operator) {
        return jdbc.update("UPDATE sales_order_drawing_task SET status=?,close_reason=?,update_by=?,update_time=NOW() "
                        + "WHERE order_id=? AND status=?",
                target.name(), reason, operator, orderId, OrderDrawingTask.Status.PENDING.name());
    }

    public void markUrged(long taskId, String operator) {
        jdbc.update("UPDATE sales_order_drawing_task SET urge_count=urge_count+1,last_urge_time=NOW(),"
                + "update_by=?,update_time=NOW() WHERE task_id=? AND status=?", operator, taskId,
                OrderDrawingTask.Status.PENDING.name());
    }

    static final String COLUMNS = "task_id,order_id,order_item_id,customer_id,product_id,spec_version_id,"
            + "confirmation_record_id,basis_hash,customer_version,change_description,history_record_id,"
            + "expect_date,status,attachment_id,urge_count,last_urge_time,close_reason,reopen_from_task_id,"
            + "complete_by,complete_time,create_by,create_time";

    static OrderDrawingTask.Task map(ResultSet rs, int rowNum) throws SQLException {
        LocalDate expectDate = rs.getObject("expect_date") == null ? null : rs.getDate("expect_date").toLocalDate();
        Long attachment = rs.getObject("attachment_id") == null ? null : rs.getLong("attachment_id");
        Long history = rs.getObject("history_record_id") == null ? null : rs.getLong("history_record_id");
        Long reopen = rs.getObject("reopen_from_task_id") == null ? null : rs.getLong("reopen_from_task_id");
        return new OrderDrawingTask.Task(rs.getLong("task_id"), rs.getLong("order_id"), rs.getLong("order_item_id"),
                rs.getLong("customer_id"), rs.getLong("product_id"), rs.getLong("spec_version_id"),
                rs.getLong("confirmation_record_id"), rs.getString("basis_hash"), rs.getString("customer_version"),
                rs.getString("change_description"), history, expectDate, OrderDrawingTask.Status.valueOf(rs.getString("status")),
                attachment, rs.getInt("urge_count"),
                rs.getObject("last_urge_time") == null ? null : rs.getTimestamp("last_urge_time").toLocalDateTime(),
                rs.getString("close_reason"), reopen, rs.getString("complete_by"),
                rs.getObject("complete_time") == null ? null : rs.getTimestamp("complete_time").toLocalDateTime(),
                rs.getString("create_by"), rs.getTimestamp("create_time").toLocalDateTime());
    }
}
