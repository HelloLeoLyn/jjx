package com.jjx.sales.drawing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.core.page.PageResult;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 出图任务读模型：主查询固定 3 表（任务 + 订单 + 明细）取展示字段，
 * 作业规范版本号与历史基准标签用批量 IN 组装，不跨聚合继续 JOIN。
 */
@Repository
@RequiredArgsConstructor
public class OrderDrawingTaskQuery {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    private static final String FROM = " FROM sales_order_drawing_task t"
            + " JOIN sales_order o ON o.order_id=t.order_id"
            + " JOIN sales_order_product i ON i.id=t.order_item_id ";

    public PageResult<OrderDrawingTask.View> page(String status, String keyword, Long orderId, long pageNum, long pageSize) {
        String where = " WHERE 1=1";
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            where += " AND t.status=?";
            args.add(status.trim());
        }
        if (orderId != null && orderId > 0) {
            where += " AND t.order_id=?";
            args.add(orderId);
        }
        if (keyword != null && !keyword.isBlank()) {
            where += " AND (o.order_no LIKE ? OR i.product_code LIKE ? OR i.product_name LIKE ?)";
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(pageSize);
        pageArgs.add((pageNum - 1) * pageSize);
        List<OrderDrawingTask.View> rows = jdbc.query("SELECT t.task_id,t.order_id,t.order_item_id,t.product_id,"
                        + "t.spec_version_id,t.confirmation_record_id,t.customer_version,t.change_description,"
                        + "t.history_record_id,t.expect_date,t.status,t.attachment_id,t.urge_count,t.last_urge_time,"
                        + "t.close_reason,t.reopen_from_task_id,t.complete_by,t.complete_time,t.create_by,t.create_time,"
                        + "o.order_no,i.product_code,i.product_name" + FROM + where + " ORDER BY t.task_id DESC LIMIT ? OFFSET ?",
                viewMapper, pageArgs.toArray());
        PageResult<OrderDrawingTask.View> result = new PageResult<>(enrich(rows), total == null ? 0 : total);
        result.setPageNum((int) pageNum);
        result.setPageSize((int) pageSize);
        result.setTotalPages((int) Math.max(1, (result.getTotal() + pageSize - 1) / pageSize));
        return result;
    }

    public OrderDrawingTask.View find(long taskId) {
        List<OrderDrawingTask.View> rows = jdbc.query("SELECT t.task_id,t.order_id,t.order_item_id,t.product_id,"
                        + "t.spec_version_id,t.confirmation_record_id,t.customer_version,t.change_description,"
                        + "t.history_record_id,t.expect_date,t.status,t.attachment_id,t.urge_count,t.last_urge_time,"
                        + "t.close_reason,t.reopen_from_task_id,t.complete_by,t.complete_time,t.create_by,t.create_time,"
                        + "o.order_no,i.product_code,i.product_name" + FROM + "WHERE t.task_id=?",
                viewMapper, taskId);
        return rows.isEmpty() ? null : enrich(rows).getFirst();
    }

    /** 未完成任务判定（唯一键之外的程序预检）；只读单表。 */
    public OrderDrawingTask.Task openForItem(long itemId) {
        List<OrderDrawingTask.Task> rows = jdbc.query("SELECT " + OrderDrawingTaskRepository.COLUMNS
                        + " FROM sales_order_drawing_task WHERE order_item_id=? AND status=? ORDER BY task_id DESC LIMIT 1",
                OrderDrawingTaskRepository::map, itemId, OrderDrawingTask.Status.PENDING.name());
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Integer orderStatus(long orderId) {
        List<Integer> rows = jdbc.queryForList("SELECT order_status FROM sales_order WHERE order_id=? AND deleted=0",
                Integer.class, orderId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 期望时间取明细约定交期，未填时回退订单交期；两表同属订单聚合。 */
    public java.time.LocalDate expectDate(long orderId, long itemId) {
        List<java.sql.Date> rows = jdbc.queryForList("SELECT COALESCE(i.estimated_delivery_date,o.delivery_date)"
                        + " FROM sales_order_product i JOIN sales_order o ON o.order_id=i.order_id"
                        + " WHERE i.id=? AND i.order_id=?", java.sql.Date.class, itemId, orderId);
        return rows.isEmpty() || rows.getFirst() == null ? null : rows.getFirst().toLocalDate();
    }

    private List<OrderDrawingTask.View> enrich(List<OrderDrawingTask.View> rows) {
        if (rows.isEmpty()) return rows;
        Map<Long, String> versions = batch("SELECT id,version_no v FROM product_work_spec_version WHERE id IN (%s)",
                rows.stream().map(OrderDrawingTask.View::specVersionId).distinct().toList());
        Map<Long, String> histories = historyLabels(rows.stream().map(OrderDrawingTask.View::historyRecordId)
                .filter(Objects::nonNull).distinct().toList());
        List<OrderDrawingTask.View> result = new ArrayList<>(rows.size());
        for (var row : rows) {
            result.add(new OrderDrawingTask.View(row.id(), row.orderId(), row.orderItemId(), row.orderNo(),
                    row.productId(), row.productCode(), row.productName(), row.specVersionId(),
                    versions.get(row.specVersionId()), row.confirmationRecordId(), row.customerVersion(),
                    row.changeDescription(), row.historyRecordId(),
                    row.historyRecordId() == null ? null : histories.get(row.historyRecordId()),
                    row.expectDate(), row.status(), row.attachmentId(), row.urgeCount(), row.lastUrgeTime(),
                    row.closeReason(), row.reopenFromTaskId(), row.completeBy(), row.completeTime(),
                    row.createBy(), row.createTime()));
        }
        return result;
    }

    private Map<Long, String> batch(String sql, List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, String> map = new HashMap<>();
        jdbc.query(String.format(sql, String.join(",", Collections.nCopies(ids.size(), "?"))), rs -> {
            map.put(rs.getLong("id"), rs.getString("v"));
        }, ids.toArray());
        return map;
    }

    /** 历史参考展示为「客户版本 / 操作时间」，只读确认事实快照，不重算。 */
    private Map<Long, String> historyLabels(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, String> map = new HashMap<>();
        jdbc.query("SELECT id,record_json FROM sales_order_confirmation WHERE id IN ("
                + String.join(",", Collections.nCopies(ids.size(), "?")) + ")", rs -> {
            String label;
            try {
                JsonNode node = json.readTree(rs.getString("record_json"));
                String version = node.path("basis").path("customerVersion").asText("");
                String time = node.path("operatedAt").asText("");
                label = (version.isBlank() ? "无客户版本" : version)
                        + (time.isBlank() ? "" : " / " + time.replace('T', ' ').substring(0, Math.min(16, time.replace('T', ' ').length())));
            } catch (Exception e) {
                label = "历史记录 #" + rs.getLong("id");
            }
            map.put(rs.getLong("id"), label);
        }, ids.toArray());
        return map;
    }

    private static final RowMapper<OrderDrawingTask.View> viewMapper = (rs, rowNum) -> new OrderDrawingTask.View(
            rs.getLong("task_id"), rs.getLong("order_id"), rs.getLong("order_item_id"), rs.getString("order_no"),
            rs.getLong("product_id"), rs.getString("product_code"), rs.getString("product_name"),
            rs.getLong("spec_version_id"), null, rs.getLong("confirmation_record_id"),
            rs.getString("customer_version"), rs.getString("change_description"),
            rs.getObject("history_record_id") == null ? null : rs.getLong("history_record_id"), null,
            rs.getObject("expect_date") == null ? null : rs.getDate("expect_date").toLocalDate(),
            OrderDrawingTask.Status.valueOf(rs.getString("status")),
            rs.getObject("attachment_id") == null ? null : rs.getLong("attachment_id"), rs.getInt("urge_count"),
            rs.getObject("last_urge_time") == null ? null : rs.getTimestamp("last_urge_time").toLocalDateTime(),
            rs.getString("close_reason"),
            rs.getObject("reopen_from_task_id") == null ? null : rs.getLong("reopen_from_task_id"),
            rs.getString("complete_by"),
            rs.getObject("complete_time") == null ? null : rs.getTimestamp("complete_time").toLocalDateTime(),
            rs.getString("create_by"), rs.getTimestamp("create_time").toLocalDateTime());
}
