package com.jjx.engineering.workitem;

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
 * 工程任务读模型：列表固定 3 表（任务 + 产品 + 订单），规范版本号用批量 IN 组装；
 * 需求明细另查（需求 + 订单 + 明细，3 表）。不跨聚合继续 JOIN。
 */
@Repository
@RequiredArgsConstructor
public class EngineeringWorkItemQuery {
    private final JdbcTemplate jdbc;

    private static final String FROM = " FROM engineering_work_item t"
            + " LEFT JOIN product p ON p.product_id=t.product_id"
            + " LEFT JOIN sales_order o ON o.order_id=t.order_id ";

    private static final String COLUMNS = "SELECT t.id,t.item_type,t.status,t.product_id,p.product_code,p.product_name,"
            + "t.order_id,COALESCE(o.order_no,(SELECT o2.order_no FROM engineering_work_item_demand d "
            + "JOIN sales_order o2 ON o2.order_id=d.order_id WHERE d.work_item_id=t.id ORDER BY d.id LIMIT 1)) order_no,"
            + "t.order_item_id,t.group_key,t.assignee_id,t.assignee_name,t.priority,t.expect_date,t.spec_version_id,"
            + "t.attachment_id,t.urge_count,t.last_urge_time,t.close_reason,t.reopen_from_id,t.complete_by,"
            + "t.complete_time,t.create_by,t.create_time,"
            + "CASE WHEN t.status='PENDING' AND t.expect_date<CURDATE() THEN 1 ELSE 0 END overdue";

    public PageResult<EngineeringWorkItem.View> page(String status, String type, String keyword, Long assigneeId,
                                                     boolean overdue, int pageNum, int pageSize) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) { where.append(" AND t.status=?"); args.add(status.trim()); }
        if (type != null && !type.isBlank()) { where.append(" AND t.item_type=?"); args.add(type.trim()); }
        if (assigneeId != null && assigneeId > 0) { where.append(" AND t.assignee_id=?"); args.add(assigneeId); }
        if (overdue) where.append(" AND t.status='PENDING' AND t.expect_date<CURDATE()");
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND (p.product_code LIKE ? OR p.product_name LIKE ? OR o.order_no LIKE ?"
                    + " OR EXISTS(SELECT 1 FROM engineering_work_item_demand d JOIN sales_order o3 ON o3.order_id=d.order_id"
                    + " WHERE d.work_item_id=t.id AND o3.order_no LIKE ?))");
            String like = "%" + keyword.trim() + "%";
            args.add(like); args.add(like); args.add(like); args.add(like);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + FROM + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(pageSize);
        pageArgs.add((pageNum - 1) * pageSize);
        List<EngineeringWorkItem.View> rows = jdbc.query(COLUMNS + FROM + where
                        + " ORDER BY overdue DESC,t.expect_date IS NULL,t.expect_date,t.id DESC LIMIT ? OFFSET ?",
                viewMapper, pageArgs.toArray());
        PageResult<EngineeringWorkItem.View> result = new PageResult<>(enrich(rows), total == null ? 0 : total);
        result.setPageNum(pageNum);
        result.setPageSize(pageSize);
        result.setTotalPages((int) Math.max(1, (result.getTotal() + pageSize - 1) / pageSize));
        return result;
    }

    public EngineeringWorkItem.View find(long id) {
        List<EngineeringWorkItem.View> rows = jdbc.query(COLUMNS + FROM + "WHERE t.id=?", viewMapper, id);
        return rows.isEmpty() ? null : enrich(rows).getFirst();
    }

    public EngineeringWorkItem.Task findTask(long id) {
        List<EngineeringWorkItem.Task> rows = jdbc.query("SELECT " + EngineeringWorkItemRepository.COLUMNS
                + " FROM engineering_work_item WHERE id=?", EngineeringWorkItemRepository::map, id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public EngineeringWorkItem.Task openForItem(long itemId) {
        List<EngineeringWorkItem.Task> rows = jdbc.query("SELECT " + EngineeringWorkItemRepository.COLUMNS
                        + " FROM engineering_work_item WHERE order_item_id=? AND item_type='DRAWING' AND status='PENDING'"
                        + " ORDER BY id DESC LIMIT 1",
                EngineeringWorkItemRepository::map, itemId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public EngineeringWorkItem.Task openSpecPrep(long productId) {
        List<EngineeringWorkItem.Task> rows = jdbc.query("SELECT " + EngineeringWorkItemRepository.COLUMNS
                        + " FROM engineering_work_item WHERE product_id=? AND item_type='SPEC_PREP' AND status='PENDING'"
                        + " ORDER BY id DESC LIMIT 1",
                EngineeringWorkItemRepository::map, productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<EngineeringWorkItem.Task> openSpecPreps(long productId) {
        return jdbc.query("SELECT " + EngineeringWorkItemRepository.COLUMNS
                        + " FROM engineering_work_item WHERE product_id=? AND item_type='SPEC_PREP' AND status='PENDING'"
                        + " ORDER BY id",
                EngineeringWorkItemRepository::map, productId);
    }

    public List<Long> productsWithOpenSpecPrep() {
        return jdbc.queryForList("SELECT DISTINCT product_id FROM engineering_work_item "
                + "WHERE item_type='SPEC_PREP' AND status='PENDING'", Long.class);
    }

    public Map<String, Object> orderItem(long orderId, long itemId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id AS itemId,order_id AS orderId,product_id AS productId,product_code AS productCode,"
                        + "product_name AS productName,work_spec_version_id AS specVersionId,"
                        + "customer_version AS customerVersion,change_description AS changeDescription,"
                        + "estimated_delivery_date AS estimatedDeliveryDate "
                        + "FROM sales_order_product WHERE id=? AND order_id=?", itemId, orderId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public boolean publishedSpec(long productId, Long versionId) {
        if (versionId == null) return false;
        return !jdbc.queryForList("SELECT id FROM product_work_spec_version WHERE id=? AND product_id=? "
                + "AND status='PUBLISHED' AND deleted=0", versionId, productId).isEmpty();
    }

    /** 交接确认选择的工程承接人；未选返回 null，由责任矩阵兜底。 */
    public Map<String,Object> itemEngineer(long itemId) {
        var rows=jdbc.queryForList("SELECT engineer_id AS engineerId,engineer_name AS engineerName FROM sales_order_product WHERE id=?",itemId);
        return rows.isEmpty()?null:rows.getFirst();
    }
    public Integer orderStatus(long orderId) {
        List<Integer> rows = jdbc.queryForList("SELECT order_status FROM sales_order WHERE order_id=? AND deleted=0",
                Integer.class, orderId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public java.time.LocalDate expectDate(long orderId, long itemId) {
        List<java.sql.Date> rows = jdbc.queryForList("SELECT COALESCE(i.estimated_delivery_date,o.delivery_date)"
                        + " FROM sales_order_product i JOIN sales_order o ON o.order_id=i.order_id"
                        + " WHERE i.id=? AND i.order_id=?", java.sql.Date.class, itemId, orderId);
        return rows.isEmpty() || rows.getFirst() == null ? null : rows.getFirst().toLocalDate();
    }

    public List<EngineeringWorkItem.Demand> demands(long workItemId) {
        return jdbc.query("SELECT id,work_item_id,order_id,order_item_id,confirmation_record_id,spec_version_id,"
                        + "basis_hash,customer_version,change_description,expect_date,status,reassess_result,"
                        + "close_reason,create_by,create_time FROM engineering_work_item_demand "
                        + "WHERE work_item_id=? ORDER BY id",
                (rs, i) -> new EngineeringWorkItem.Demand(rs.getLong("id"), rs.getLong("work_item_id"),
                        rs.getLong("order_id"), rs.getLong("order_item_id"),
                        nullable(rs, "confirmation_record_id"), nullable(rs, "spec_version_id"),
                        rs.getString("basis_hash"), rs.getString("customer_version"),
                        rs.getString("change_description"),
                        rs.getObject("expect_date") == null ? null : rs.getDate("expect_date").toLocalDate(),
                        EngineeringWorkItem.DemandStatus.valueOf(rs.getString("status")),
                        rs.getString("reassess_result"), rs.getString("close_reason"), rs.getString("create_by"),
                        rs.getTimestamp("create_time").toLocalDateTime()), workItemId);
    }

    public List<EngineeringWorkItem.Demand> demandsForOrder(long orderId) {
        return jdbc.query("SELECT id,work_item_id,order_id,order_item_id,confirmation_record_id,spec_version_id,"
                        + "basis_hash,customer_version,change_description,expect_date,status,reassess_result,"
                        + "close_reason,create_by,create_time FROM engineering_work_item_demand "
                        + "WHERE order_id=? ORDER BY id",
                (rs, i) -> new EngineeringWorkItem.Demand(rs.getLong("id"), rs.getLong("work_item_id"),
                        rs.getLong("order_id"), rs.getLong("order_item_id"),
                        nullable(rs, "confirmation_record_id"), nullable(rs, "spec_version_id"),
                        rs.getString("basis_hash"), rs.getString("customer_version"),
                        rs.getString("change_description"),
                        rs.getObject("expect_date") == null ? null : rs.getDate("expect_date").toLocalDate(),
                        EngineeringWorkItem.DemandStatus.valueOf(rs.getString("status")),
                        rs.getString("reassess_result"), rs.getString("close_reason"), rs.getString("create_by"),
                        rs.getTimestamp("create_time").toLocalDateTime()), orderId);
    }

    public EngineeringWorkItem.Demand demand(long workItemId, long itemId) {
        List<EngineeringWorkItem.Demand> rows = jdbc.query("SELECT id,work_item_id,order_id,order_item_id,"
                        + "confirmation_record_id,spec_version_id,basis_hash,customer_version,change_description,"
                        + "expect_date,status,reassess_result,close_reason,create_by,create_time "
                        + "FROM engineering_work_item_demand WHERE work_item_id=? AND order_item_id=?",
                (rs, i) -> new EngineeringWorkItem.Demand(rs.getLong("id"), rs.getLong("work_item_id"),
                        rs.getLong("order_id"), rs.getLong("order_item_id"),
                        nullable(rs, "confirmation_record_id"), nullable(rs, "spec_version_id"),
                        rs.getString("basis_hash"), rs.getString("customer_version"),
                        rs.getString("change_description"),
                        rs.getObject("expect_date") == null ? null : rs.getDate("expect_date").toLocalDate(),
                        EngineeringWorkItem.DemandStatus.valueOf(rs.getString("status")),
                        rs.getString("reassess_result"), rs.getString("close_reason"), rs.getString("create_by"),
                        rs.getTimestamp("create_time").toLocalDateTime()), workItemId, itemId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private List<EngineeringWorkItem.View> enrich(List<EngineeringWorkItem.View> rows) {
        if (rows.isEmpty()) return rows;
        Map<Long, String> versions = versionNo(rows.stream().map(EngineeringWorkItem.View::specVersionId)
                .filter(Objects::nonNull).distinct().toList());
        Map<Long, Integer> counts = demandCount(rows.stream().map(EngineeringWorkItem.View::id).toList());
        List<EngineeringWorkItem.View> result = new ArrayList<>(rows.size());
        for (var row : rows) {
            result.add(new EngineeringWorkItem.View(row.id(), row.type(), row.status(), row.productId(),
                    row.productCode(), row.productName(), row.orderId(), row.orderNo(), row.orderItemId(),
                    row.groupKey(), row.assigneeId(), row.assigneeName(), row.priority(), row.expectDate(),
                    row.specVersionId(), row.specVersionId() == null ? null : versions.get(row.specVersionId()),
                    row.attachmentId(), row.urgeCount(), row.lastUrgeTime(), row.closeReason(), row.reopenFromId(),
                    row.completeBy(), row.completeTime(), row.createBy(), row.createTime(), row.overdue(),
                    counts.getOrDefault(row.id(), 0), row.demands()));
        }
        return result;
    }

    public List<EngineeringWorkItem.DemandView> demandViews(long workItemId) {
        List<EngineeringWorkItem.Demand> rows = demands(workItemId);
        if (rows.isEmpty()) return List.of();
        Map<Long, String> versions = versionNo(rows.stream().filter(r -> r.specVersionId() != null)
                .map(EngineeringWorkItem.Demand::specVersionId).distinct().toList());
        List<EngineeringWorkItem.DemandView> result = new ArrayList<>();
        for (var row : rows) {
            Map<String, Object> order = jdbc.queryForMap(
                    "SELECT o.order_no AS orderNo,i.product_code AS productCode,i.product_name AS productName "
                            + "FROM sales_order o JOIN sales_order_product i ON i.order_id=o.order_id "
                            + "WHERE o.order_id=? AND i.id=?", row.orderId(), row.orderItemId());
            result.add(new EngineeringWorkItem.DemandView(row.id(), row.orderId(),
                    String.valueOf(order.get("orderNo")), row.orderItemId(),
                    String.valueOf(order.get("productCode")), String.valueOf(order.get("productName")),
                    row.confirmationRecordId(), row.specVersionId(),
                    row.specVersionId() == null ? null : versions.get(row.specVersionId()),
                    row.customerVersion(), row.changeDescription(), row.expectDate(), row.status(),
                    row.reassessResult(), row.closeReason(), row.createTime()));
        }
        return result;
    }

    private Map<Long, String> versionNo(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, String> map = new HashMap<>();
        jdbc.query("SELECT id,version_no v FROM product_work_spec_version WHERE id IN ("
                + String.join(",", Collections.nCopies(ids.size(), "?")) + ")", rs -> {
            map.put(rs.getLong("id"), rs.getString("v"));
        }, ids.toArray());
        return map;
    }

    private Map<Long, Integer> demandCount(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<Long, Integer> map = new HashMap<>();
        jdbc.query("SELECT work_item_id,COUNT(*) c FROM engineering_work_item_demand WHERE work_item_id IN ("
                + String.join(",", Collections.nCopies(ids.size(), "?")) + ") GROUP BY work_item_id", rs -> {
            map.put(rs.getLong("work_item_id"), rs.getInt("c"));
        }, ids.toArray());
        return map;
    }

    private static Long nullable(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        return rs.getObject(column) == null ? null : rs.getLong(column);
    }

    private static final RowMapper<EngineeringWorkItem.View> viewMapper = (rs, i) ->
            new EngineeringWorkItem.View(rs.getLong("id"),
                    EngineeringWorkItem.Type.valueOf(rs.getString("item_type")),
                    EngineeringWorkItem.Status.valueOf(rs.getString("status")), rs.getLong("product_id"),
                    rs.getString("product_code"), rs.getString("product_name"), nullable(rs, "order_id"),
                    rs.getString("order_no"), nullable(rs, "order_item_id"), rs.getString("group_key"),
                    nullable(rs, "assignee_id"), rs.getString("assignee_name"), rs.getString("priority"),
                    rs.getObject("expect_date") == null ? null : rs.getDate("expect_date").toLocalDate(),
                    nullable(rs, "spec_version_id"), null, nullable(rs, "attachment_id"), rs.getInt("urge_count"),
                    rs.getObject("last_urge_time") == null ? null : rs.getTimestamp("last_urge_time").toLocalDateTime(),
                    rs.getString("close_reason"), nullable(rs, "reopen_from_id"), rs.getString("complete_by"),
                    rs.getObject("complete_time") == null ? null : rs.getTimestamp("complete_time").toLocalDateTime(),
                    rs.getString("create_by"), rs.getTimestamp("create_time").toLocalDateTime(),
                    rs.getInt("overdue") == 1, 0, null);
}
