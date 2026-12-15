package com.jjx.engineering.workitem;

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

/** 工程工作项写模型：任务行只增不改状态（关闭/完成保留原行），需求行独立留痕。 */
@Repository
@RequiredArgsConstructor
public class EngineeringWorkItemRepository {
    private final JdbcTemplate jdbc;

    /** 与确认子流程同一把明细锁：同单同明细的派发/完成/改判串行。 */
    public void lockOrderItem(long orderId, long itemId) {
        if (jdbc.queryForList("SELECT order_id FROM sales_order WHERE order_id=? AND deleted=0 FOR UPDATE", orderId).isEmpty())
            throw new BusinessException("订单不存在");
        if (jdbc.queryForList("SELECT id FROM sales_order_product WHERE order_id=? AND id=? FOR UPDATE", orderId, itemId).isEmpty())
            throw new BusinessException("订单明细归属不符");
    }

    public EngineeringWorkItem.Task lock(long id) {
        List<EngineeringWorkItem.Task> rows = jdbc.query(
                "SELECT " + COLUMNS + " FROM engineering_work_item WHERE id=? FOR UPDATE",
                EngineeringWorkItemRepository::map, id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public long insert(EngineeringWorkItem.Task task) {
        var keys = new GeneratedKeyHolder();
        try {
            jdbc.update(c -> {
                var stmt = c.prepareStatement("INSERT INTO engineering_work_item"
                        + "(item_type,status,product_id,order_id,order_item_id,group_key,assignee_id,assignee_name,"
                        + "assigned_by,assigned_time,priority,expect_date,spec_version_id,confirmation_record_id,"
                        + "basis_hash,customer_version,change_description,history_record_id,attachment_id,"
                        + "urge_count,last_urge_time,close_reason,reopen_from_id,complete_by,complete_time,"
                        + "create_by,create_time,legacy_task_id) "
                        + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP(3),?)",
                        java.sql.Statement.RETURN_GENERATED_KEYS);
                int i = 1;
                stmt.setString(i++, task.type().name());
                stmt.setString(i++, task.status().name());
                stmt.setLong(i++, task.productId());
                setLong(stmt, i++, task.orderId());
                setLong(stmt, i++, task.orderItemId());
                stmt.setString(i++, task.groupKey());
                setLong(stmt, i++, task.assigneeId());
                stmt.setString(i++, task.assigneeName());
                stmt.setString(i++, task.assignedBy());
                setTime(stmt, i++, task.assignedTime());
                stmt.setString(i++, task.priority());
                setDate(stmt, i++, task.expectDate());
                setLong(stmt, i++, task.specVersionId());
                setLong(stmt, i++, task.confirmationRecordId());
                stmt.setString(i++, task.basisHash());
                stmt.setString(i++, task.customerVersion());
                stmt.setString(i++, task.changeDescription());
                setLong(stmt, i++, task.historyRecordId());
                setLong(stmt, i++, task.attachmentId());
                stmt.setInt(i++, task.urgeCount());
                setTime(stmt, i++, task.lastUrgeTime());
                stmt.setString(i++, task.closeReason());
                setLong(stmt, i++, task.reopenFromId());
                stmt.setString(i++, task.completeBy());
                setTime(stmt, i++, task.completeTime());
                stmt.setString(i++, task.createBy());
                setLong(stmt, i, task.legacyTaskId());
                return stmt;
            }, keys);
        } catch (DuplicateKeyException e) {
            // 唯一键 uk_work_item_active：同产品未完成规范准备/同明细未完成出图只能一条。
            throw new BusinessException(task.type() == EngineeringWorkItem.Type.SPEC_PREP
                    ? "该产品已有待处理的规范准备任务" : "该明细已有待处理的工程任务");
        }
        return keys.getKey().longValue();
    }

    public long insertDemand(EngineeringWorkItem.Demand demand) {
        var keys = new GeneratedKeyHolder();
        try {
            jdbc.update(c -> {
                var stmt = c.prepareStatement("INSERT INTO engineering_work_item_demand"
                        + "(work_item_id,order_id,order_item_id,confirmation_record_id,spec_version_id,basis_hash,"
                        + "customer_version,change_description,expect_date,status,reassess_result,close_reason,"
                        + "create_by,create_time) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP(3))",
                        java.sql.Statement.RETURN_GENERATED_KEYS);
                int i = 1;
                stmt.setLong(i++, demand.workItemId());
                stmt.setLong(i++, demand.orderId());
                stmt.setLong(i++, demand.orderItemId());
                setLong(stmt, i++, demand.confirmationRecordId());
                setLong(stmt, i++, demand.specVersionId());
                stmt.setString(i++, demand.basisHash());
                stmt.setString(i++, demand.customerVersion());
                stmt.setString(i++, demand.changeDescription());
                setDate(stmt, i++, demand.expectDate());
                stmt.setString(i++, demand.status().name());
                stmt.setString(i++, demand.reassessResult());
                stmt.setString(i++, demand.closeReason());
                stmt.setString(i++, demand.createBy());
                return stmt;
            }, keys);
        } catch (DuplicateKeyException e) {
            throw new BusinessException("该订单明细已关联此工程任务");
        }
        return keys.getKey().longValue();
    }

    public void updateDemandFacts(long demandId, Long confirmationRecordId, Long specVersionId, String basisHash,
                                  String customerVersion, String changeDescription, LocalDate expectDate) {
        jdbc.update("UPDATE engineering_work_item_demand SET confirmation_record_id=?,spec_version_id=?,basis_hash=?,"
                        + "customer_version=?,change_description=?,expect_date=?,update_time=NOW() WHERE id=?",
                confirmationRecordId, specVersionId, basisHash, customerVersion, changeDescription, expectDate, demandId);
    }

    public void closeDemand(long demandId, String reassessResult, String reason, String operator) {
        jdbc.update("UPDATE engineering_work_item_demand SET status=?,reassess_result=?,close_reason=?,"
                        + "update_by=?,update_time=NOW() WHERE id=? AND status=?",
                EngineeringWorkItem.DemandStatus.CLOSED.name(), reassessResult, reason, operator, demandId,
                EngineeringWorkItem.DemandStatus.PENDING.name());
    }

    public void closeDemandForItem(long itemId, String reason, String operator) {
        jdbc.update("UPDATE engineering_work_item_demand d JOIN engineering_work_item w ON w.id=d.work_item_id "
                        + "SET d.status=?,d.close_reason=?,d.update_by=?,d.update_time=NOW() "
                        + "WHERE d.order_item_id=? AND d.status=? AND w.status=?",
                EngineeringWorkItem.DemandStatus.CLOSED.name(), reason, operator, itemId,
                EngineeringWorkItem.DemandStatus.PENDING.name(), EngineeringWorkItem.Status.PENDING.name());
    }

    public void complete(long id, Long attachmentId, String operator) {
        int rows = jdbc.update("UPDATE engineering_work_item SET status=?,attachment_id=?,complete_by=?,"
                        + "complete_time=NOW(),update_by=?,update_time=NOW() WHERE id=? AND status=?",
                EngineeringWorkItem.Status.DONE.name(), attachmentId, operator, operator, id,
                EngineeringWorkItem.Status.PENDING.name());
        if (rows != 1) throw new BusinessException("工程任务状态已变化，请刷新后重试");
    }

    public void close(long id, EngineeringWorkItem.Status target, String reason, String operator) {
        int rows = jdbc.update("UPDATE engineering_work_item SET status=?,close_reason=?,update_by=?,update_time=NOW() "
                        + "WHERE id=? AND status=?",
                target.name(), reason, operator, id, EngineeringWorkItem.Status.PENDING.name());
        if (rows != 1) throw new BusinessException("工程任务状态已变化，请刷新后重试");
    }

    public int closeOpenForItem(long itemId, String reason, String operator) {
        return jdbc.update("UPDATE engineering_work_item SET status=?,close_reason=?,update_by=?,update_time=NOW() "
                        + "WHERE order_item_id=? AND status=?",
                EngineeringWorkItem.Status.INVALID.name(), reason, operator, itemId,
                EngineeringWorkItem.Status.PENDING.name());
    }

    public int closeOpenForOrder(long orderId, String reason, String operator) {
        return jdbc.update("UPDATE engineering_work_item SET status=?,close_reason=?,update_by=?,update_time=NOW() "
                        + "WHERE order_id=? AND status=? AND item_type='DRAWING'",
                EngineeringWorkItem.Status.INVALID.name(), reason, operator, orderId,
                EngineeringWorkItem.Status.PENDING.name());
    }

    /** 规范准备任务的所有需求都关闭后，任务自动完成；仍有其他订单需求时保留。 */
    public int closeSpecPrepIfEmpty(long workItemId, String reason, String operator) {
        return jdbc.update("UPDATE engineering_work_item w SET w.status=?,w.close_reason=?,w.update_by=?,w.update_time=NOW() "
                        + "WHERE w.id=? AND w.item_type='SPEC_PREP' AND w.status=? AND NOT EXISTS ("
                        + "SELECT 1 FROM engineering_work_item_demand d WHERE d.work_item_id=w.id AND d.status=?)",
                EngineeringWorkItem.Status.DONE.name(), reason, operator, workItemId,
                EngineeringWorkItem.Status.PENDING.name(), EngineeringWorkItem.DemandStatus.PENDING.name());
    }

    /** 复评暂不满足条件时只记重试痕迹，不关闭 demand。 */
    public void noteDemandRetry(long demandId, String message) {
        jdbc.update("UPDATE engineering_work_item_demand d JOIN engineering_work_item w ON w.id=d.work_item_id "
                        + "SET d.reassess_result='WAITING',d.update_time=NOW(),w.last_error=?,w.last_retry_time=NOW() "
                        + "WHERE d.id=?", message, demandId);
    }

    public void markUrged(long id, String operator) {
        jdbc.update("UPDATE engineering_work_item SET urge_count=urge_count+1,last_urge_time=NOW(),"
                + "update_by=?,update_time=NOW() WHERE id=? AND status=?", operator, id,
                EngineeringWorkItem.Status.PENDING.name());
    }

    public void reassign(long id, Long assigneeId, String assigneeName, String operator) {
        int rows = jdbc.update("UPDATE engineering_work_item SET assignee_id=?,assignee_name=?,assigned_by=?,"
                        + "assigned_time=NOW(),update_by=?,update_time=NOW() WHERE id=? AND status=?",
                assigneeId, assigneeName, operator, operator, id, EngineeringWorkItem.Status.PENDING.name());
        if (rows != 1) throw new BusinessException("只有待处理任务可以改派");
    }

    public void recordRetry(long id, String error) {
        jdbc.update("UPDATE engineering_work_item SET retry_count=retry_count+1,last_error=?,last_retry_time=NOW(),"
                + "update_time=NOW() WHERE id=?", error, id);
    }

    public static final String COLUMNS = "id,item_type,status,product_id,order_id,order_item_id,group_key,"
            + "assignee_id,assignee_name,assigned_by,assigned_time,priority,expect_date,spec_version_id,"
            + "confirmation_record_id,basis_hash,customer_version,change_description,history_record_id,"
            + "attachment_id,urge_count,last_urge_time,retry_count,last_error,last_retry_time,close_reason,"
            + "reopen_from_id,complete_by,complete_time,create_by,create_time,legacy_task_id";

    static EngineeringWorkItem.Task map(ResultSet rs, int rowNum) throws SQLException {
        return new EngineeringWorkItem.Task(rs.getLong("id"),
                EngineeringWorkItem.Type.valueOf(rs.getString("item_type")),
                EngineeringWorkItem.Status.valueOf(rs.getString("status")),
                rs.getLong("product_id"), nullableLong(rs, "order_id"), nullableLong(rs, "order_item_id"),
                rs.getString("group_key"), nullableLong(rs, "assignee_id"), rs.getString("assignee_name"),
                rs.getString("assigned_by"), nullableTime(rs, "assigned_time"), rs.getString("priority"),
                nullableDate(rs, "expect_date"), nullableLong(rs, "spec_version_id"),
                nullableLong(rs, "confirmation_record_id"), rs.getString("basis_hash"),
                rs.getString("customer_version"), rs.getString("change_description"),
                nullableLong(rs, "history_record_id"), nullableLong(rs, "attachment_id"),
                rs.getInt("urge_count"), nullableTime(rs, "last_urge_time"), rs.getInt("retry_count"),
                rs.getString("last_error"), nullableTime(rs, "last_retry_time"), rs.getString("close_reason"),
                nullableLong(rs, "reopen_from_id"), rs.getString("complete_by"),
                nullableTime(rs, "complete_time"), rs.getString("create_by"),
                rs.getTimestamp("create_time").toLocalDateTime(), nullableLong(rs, "legacy_task_id"));
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column) == null ? null : rs.getLong(column);
    }

    private static java.time.LocalDateTime nullableTime(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column) == null ? null : rs.getTimestamp(column).toLocalDateTime();
    }

    private static LocalDate nullableDate(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column) == null ? null : rs.getDate(column).toLocalDate();
    }

    private static void setLong(java.sql.PreparedStatement stmt, int index, Long value) throws SQLException {
        if (value == null) stmt.setNull(index, Types.BIGINT);
        else stmt.setLong(index, value);
    }

    private static void setDate(java.sql.PreparedStatement stmt, int index, LocalDate value) throws SQLException {
        if (value == null) stmt.setNull(index, Types.DATE);
        else stmt.setObject(index, value);
    }

    private static void setTime(java.sql.PreparedStatement stmt, int index, java.time.LocalDateTime value) throws SQLException {
        if (value == null) stmt.setNull(index, Types.TIMESTAMP);
        else stmt.setObject(index, value);
    }
}
