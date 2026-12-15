package com.jjx.sales.handover;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.workitem.EngineeringWorkItemAssignmentResolver;
import com.jjx.event.outbox.AsyncEventOutboxService;
import com.jjx.sales.enums.SalesOrderStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 订单交接确认（dev-20261213-003）：只列商务字段错误；工程资料只展示状态与承接建议，
 * 不阻断提交/审核。任务派发仍由 EngineeringWorkItem 在审核通过时完成。
 */
@Service
@RequiredArgsConstructor
public class OrderHandoverService {
    private final JdbcTemplate jdbc;
    private final EngineeringWorkItemAssignmentResolver assignments;
    /** 003：交接页展示审核后处理异步事件状态与失败重试。 */
    private final AsyncEventOutboxService asyncEvents;

    @Transactional(readOnly = true)
    public Map<String, Object> preview(long orderId) {
        Map<String, Object> order = order(orderId);
        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        if (order.get("customerId") == null || ((Number) order.get("customerId")).longValue() <= 0)
            errors.add("客户未选择");
        if (order.get("deliveryDate") == null) errors.add("订单交期未填写");
        if (blank(order.get("customerName"))) errors.add("客户名称为空");
        List<Map<String, Object>> items = jdbc.queryForList(
                "SELECT id AS itemId,product_id AS productId,product_code AS productCode,product_name AS productName,"
                        + "quantity,unit_price AS unitPrice,work_spec_version_id AS specVersionId,"
                        + "customer_version AS customerVersion,estimated_delivery_date AS estimatedDeliveryDate,"
                        + "need_sample AS needSample,engineer_id AS engineerId,engineer_name AS engineerName"
                        + " FROM sales_order_product WHERE order_id=? ORDER BY id", orderId);
        java.util.Set<Long> specProducts = new java.util.HashSet<>();
        int sampleCount = 0;
        int failedCount = 0;
        for (Map<String, Object> item : items) {
            Long productId = number(item.get("productId"));
            String status;
            String statusLabel;
            Long published = latestPublished(productId);
            Long bound = number(item.get("specVersionId"));
            if (published == null) {
                status = "NEED_PREP";
                statusLabel = "需制定";
            } else if (bound == null || !published(productId, bound)) {
                status = "NEED_CHANGE";
                statusLabel = "需变更";
            } else {
                status = "AVAILABLE";
                statusLabel = "已有可用";
            }
            int suggestion = "AVAILABLE".equals(status) ? 0 : 1;
            int needSample = item.get("needSample") == null ? 0 : ((Number) item.get("needSample")).intValue();
            if ("NEED_PREP".equals(status) || "NEED_CHANGE".equals(status)) specProducts.add(productId == null ? -1L : productId);
            if (needSample == 1) sampleCount++;
            if (needSample == -1) failedCount++;
            if (item.get("productId") == null || blank(item.get("productCode"))) errors.add("明细产品为空");
            if (item.get("quantity") == null || ((Number) item.get("quantity")).intValue() <= 0) errors.add("明细数量必须大于 0");
            if (item.get("unitPrice") == null) errors.add("明细单价未填写");
            var assignment = assignments.resolve(productId == null ? 0 : productId);
            Long chosenEngineerId = number(item.get("engineerId"));
            String chosenEngineerName = Objects.toString(item.get("engineerName"), "");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemId", item.get("itemId"));
            row.put("productId", productId);
            row.put("productCode", item.get("productCode"));
            row.put("productName", item.get("productName"));
            row.put("quantity", item.get("quantity"));
            row.put("unitPrice", item.get("unitPrice"));
            row.put("customerVersion", item.get("customerVersion"));
            row.put("specVersionId", bound);
            row.put("specVersionNo", bound == null ? null : versionNo(bound));
            row.put("specStatus", status);
            row.put("specStatusLabel", statusLabel);
            row.put("needSample", needSample);
            row.put("sampleSuggestion", suggestion);
            row.put("groupKey", assignment.groupKey());
            row.put("engineerId", chosenEngineerId);
            row.put("engineerName", chosenEngineerId == null ? null : chosenEngineerName);
            row.put("assigneeId", chosenEngineerId == null ? assignment.assigneeId() : chosenEngineerId);
            row.put("assigneeName", chosenEngineerId == null ? assignment.assigneeName() : chosenEngineerName);
            row.put("expectDate", item.get("estimatedDeliveryDate") != null
                    ? item.get("estimatedDeliveryDate") : order.get("deliveryDate"));
            rows.add(row);
        }
        if (items.isEmpty()) errors.add("订单没有产品明细");
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("specCount", specProducts.size());
        summary.put("sampleCount", sampleCount);
        summary.put("failedCount", failedCount);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("order", order);
        result.put("items", rows);
        result.put("errors", errors.stream().distinct().toList());
        result.put("summary", summary);
        result.put("asyncEvents", asyncEvents.listByOrder(orderId));
        return result;
    }

    /** 交接页可选工程承接人：只列启用且具工程角色的用户。 */
    public java.util.List<Map<String, Object>> engineerOptions() {
        return jdbc.queryForList(
                "SELECT DISTINCT u.user_id AS userId,u.user_name AS userName,"
                        + "COALESCE(NULLIF(u.nick_name,''),u.user_name) AS name,MIN(r.role_name) AS groupName "
                        + "FROM sys_user u JOIN sys_user_role ur ON ur.user_id=u.user_id "
                        + "JOIN sys_role r ON r.role_id=ur.role_id "
                        + "WHERE u.status='0' AND u.del_flag='0' AND r.status='0' "
                        + "AND r.role_key IN ('engineering:all','engineering:ops') "
                        + "GROUP BY u.user_id,u.user_name,u.nick_name ORDER BY name");
    }

    /** 提交/重提的新逻辑校验：只要求客户、产品、数量、单价、交期等商务字段；客户版本暂不启用。 */
    public void requireBusinessReady(long orderId) {
        var preview = preview(orderId);
        @SuppressWarnings("unchecked")
        var errors = (java.util.List<String>) preview.get("errors");
        if (errors != null && !errors.isEmpty())
            throw new BusinessException("商务字段不完整，不能提交审核：" + String.join("；", errors));
    }

    @Transactional(rollbackFor = Exception.class)
    public void save(long orderId, OrderHandoverDTO dto) {
        if (dto == null || dto.getItems() == null || dto.getItems().isEmpty())
            throw new BusinessException("订单明细不能为空");
        Map<String, Object> order = order(orderId);
        Integer status = order.get("orderStatus") == null ? null : ((Number) order.get("orderStatus")).intValue();
        if (status == null || !(status == SalesOrderStatusEnum.DRAFT.getValue()
                || status == SalesOrderStatusEnum.REJECTED.getValue()
                || status == SalesOrderStatusEnum.PENDING_REVIEW.getValue()))
            throw new BusinessException("当前订单状态不能保存交接确认");
        for (var item : dto.getItems()) {
            if (item.getItemId() == null) throw new BusinessException("明细ID不能为空");
            int need = item.getNeedSample() == null ? 0 : item.getNeedSample();
            if (need != 0 && need != 1) throw new BusinessException("打样勾选值非法");
            Long engineerId = item.getEngineerId();
            String engineerName = null;
            if (engineerId != null) {
                var users = jdbc.queryForList(
                        "SELECT u.user_id AS id,COALESCE(NULLIF(u.nick_name,''),u.user_name) AS name "
                                + "FROM sys_user u JOIN sys_user_role ur ON ur.user_id=u.user_id "
                                + "JOIN sys_role r ON r.role_id=ur.role_id "
                                + "WHERE u.user_id=? AND u.status='0' AND u.del_flag='0' AND r.status='0' "
                                + "AND r.role_key IN ('engineering:all','engineering:ops') LIMIT 1", engineerId);
                if (users.isEmpty()) throw new BusinessException("承接人没有工程权限或已停用");
                engineerName = Objects.toString(users.getFirst().get("name"), "");
            }
            int rows = jdbc.update(
                    "UPDATE sales_order_product SET need_sample=?,engineer_id=?,engineer_name=? WHERE id=? AND order_id=?",
                    need, engineerId, engineerName, item.getItemId(), orderId);
            if (rows != 1) throw new BusinessException("明细不属于该订单：" + item.getItemId());
        }
        String note = dto.getNote() == null ? null : dto.getNote().trim();
        if (note != null && note.length() > 500) throw new BusinessException("交接说明不能超过500字");
        jdbc.update("UPDATE sales_order SET handover_note=?,sample_create_error=NULL WHERE order_id=?",
                note == null || note.isBlank() ? null : note, orderId);
    }

    private Map<String, Object> order(long orderId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT o.order_id AS orderId,o.order_no AS orderNo,o.customer_id AS customerId,"
                        + "c.customer_name AS customerName,o.delivery_date AS deliveryDate,o.order_status AS orderStatus,"
                        + "o.handover_note AS handoverNote,o.sample_create_error AS sampleCreateError "
                        + "FROM sales_order o LEFT JOIN sales_customer c ON c.customer_id=o.customer_id "
                        + "WHERE o.order_id=? AND o.deleted=0", orderId);
        if (rows.isEmpty()) throw new BusinessException("订单不存在");
        return rows.getFirst();
    }

    private Long latestPublished(Long productId) {
        if (productId == null) return null;
        List<Long> ids = jdbc.queryForList("SELECT id FROM product_work_spec_version WHERE product_id=? "
                + "AND status='PUBLISHED' AND deleted=0 ORDER BY id DESC LIMIT 1", Long.class, productId);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    private boolean published(Long productId, Long versionId) {
        if (productId == null || versionId == null) return false;
        return !jdbc.queryForList("SELECT id FROM product_work_spec_version WHERE id=? AND product_id=? "
                + "AND status='PUBLISHED' AND deleted=0", versionId, productId).isEmpty();
    }

    private String versionNo(Long versionId) {
        List<String> rows = jdbc.queryForList("SELECT version_no FROM product_work_spec_version WHERE id=?",
                String.class, versionId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static Long number(Object value) {
        return value instanceof Number n ? n.longValue() : null;
    }

    private static boolean blank(Object value) { return value == null || String.valueOf(value).isBlank(); }
}
