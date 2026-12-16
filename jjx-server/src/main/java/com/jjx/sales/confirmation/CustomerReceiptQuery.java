package com.jjx.sales.confirmation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.production.enums.ProductionOrderStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 客户回签读模型：回签件、确认信息与确认时规范版本/确认图快照。 */
@Repository
@RequiredArgsConstructor
public class CustomerReceiptQuery {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public boolean existsForOrder(long orderId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sales_order_customer_receipt WHERE order_id=?", Long.class, orderId) > 0;
    }

    public boolean protectsAttachment(long attachmentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sales_order_customer_receipt WHERE attachment_id=?", Long.class,
                attachmentId) > 0;
    }

    /** 附件是否已通过引用归属到本订单（新流程回签件也可挂在订单来源下）。 */
    public boolean attachmentRefsOrder(long attachmentId, long orderId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sys_attachment_ref WHERE attachment_id=? AND source_type='sales_order' "
                + "AND source_id=? AND deleted=0 AND ref_state<>'draft'", Long.class, attachmentId, orderId) > 0;
    }

    /** 兼容旧工作台上传的确认书版本回签件：附件所属确认书版本必须属于本订单。 */
    public boolean confirmationDocumentBelongsToOrder(long documentId, long orderId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sales_order_confirmation_document WHERE id=? AND order_id=?",
                Long.class, documentId, orderId) > 0;
    }

    /** 重复提交同一回签请求时返回已有回签记录 ID，保证幂等。 */
    public Long replayReceiptId(long orderId, long documentId, long attachmentId) {
        var rows = jdbc.queryForList("SELECT id FROM sales_order_customer_receipt"
                + " WHERE order_id=? AND document_id=? AND attachment_id=? ORDER BY id DESC LIMIT 1",
                Long.class, orderId, documentId, attachmentId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 最新客户回签记录里确认时的各产品规范版本及确认图快照。 */
    public List<Map<String, Object>> confirmedSpecVersions(long orderId) {
        List<String> rows = jdbc.queryForList("SELECT CAST(confirmed_spec_versions AS CHAR) FROM sales_order_customer_receipt "
                + "WHERE order_id=? AND confirmed_spec_versions IS NOT NULL ORDER BY id DESC LIMIT 1", String.class, orderId);
        if (rows.isEmpty() || rows.get(0) == null || rows.get(0).isBlank()) return List.of();
        return parseSnapshotRows(rows.get(0));
    }

    /** 产品维度已回签快照（只读）：单表订单明细取订单、单表回签取快照，不做跨聚合 JOIN。 */
    public List<Map<String, Object>> signedRowsForProduct(long productId) {
        List<Long> orderIds = jdbc.queryForList(
                "SELECT DISTINCT order_id FROM sales_order_product WHERE product_id=? ORDER BY order_id",
                Long.class, productId);
        if (orderIds.isEmpty()) return List.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(orderIds.size(), "?"));
        List<Map<String, Object>> receipts = jdbc.queryForList(
                "SELECT id AS receiptId,order_id AS orderId,CAST(confirmed_spec_versions AS CHAR) AS snap "
                        + "FROM sales_order_customer_receipt WHERE order_id IN (" + placeholders + ") ORDER BY id",
                orderIds.toArray());
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> receipt : receipts) {
            String snap = receipt.get("snap") == null ? null : receipt.get("snap").toString();
            if (snap == null || snap.isBlank()) continue;
            for (Map<String, Object> row : parseSnapshotRows(snap)) {
                if (!Long.valueOf(productId).equals(numberOrNull(row.get("productId")))) continue;
                row.put("receiptId", receipt.get("receiptId"));
                row.put("orderId", receipt.get("orderId"));
                result.add(row);
            }
        }
        return result;
    }

    /** 订单是否已有未关闭的生产计划（有则其版本已锁定，新发布不再回溯要求）。 */
    public boolean hasActiveProductionPlan(long orderId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM production_order WHERE sales_order_id=? "
                        + "AND order_type='PLAN' AND order_status NOT IN (?,?,?,?)", Integer.class, orderId,
                ProductionOrderStatusEnum.COMPLETED.getValue(), ProductionOrderStatusEnum.CANCELLED.getValue(),
                ProductionOrderStatusEnum.CLOSED.getValue(), ProductionOrderStatusEnum.REJECTED.getValue());
        return count != null && count > 0;
    }

    private List<Map<String, Object>> parseSnapshotRows(String raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        try {
            JsonNode root = json.readTree(raw);
            if (!root.isArray()) return out;
            for (JsonNode node : root) {
                Map<String, Object> row = new LinkedHashMap<>();
                if (node.hasNonNull("itemId")) row.put("itemId", node.get("itemId").asLong());
                if (node.hasNonNull("productId")) row.put("productId", node.get("productId").asLong());
                if (node.hasNonNull("versionId")) row.put("versionId", node.get("versionId").asLong());
                if (node.hasNonNull("versionNo")) row.put("versionNo", node.get("versionNo").asText());
                if (node.hasNonNull("versionStatus")) row.put("versionStatus", node.get("versionStatus").asText());
                JsonNode images = node.get("confirmationImages");
                if (images != null && images.isArray()) {
                    List<Map<String, Object>> frozen = new ArrayList<>();
                    for (JsonNode image : images) {
                        Map<String, Object> file = new LinkedHashMap<>();
                        file.put("attachmentId", image.path("attachmentId").asLong());
                        file.put("fileName", image.path("fileName").asText(""));
                        file.put("documentType", image.path("documentType").asText(""));
                        file.put("sha256", image.path("sha256").asText(""));
                        file.put("version", image.path("version").asText(""));
                        frozen.add(file);
                    }
                    row.put("confirmationImages", frozen);
                }
                JsonNode image = node.get("image");
                if (image != null && image.isObject()) {
                    row.put("image", json.convertValue(image, Map.class));
                }
                out.add(row);
            }
            return out;
        } catch (Exception error) {
            throw new IllegalStateException("客户回签规范版本/确认图快照损坏", error);
        }
    }

    private static Long numberOrNull(Object value) {
        if (value instanceof Number n) return n.longValue();
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    public List<Map<String, Object>> list(long orderId) {
        return jdbc.queryForList("SELECT id,order_id AS orderId,document_id AS documentId,document_version_no AS versionNo,"
                + "confirm_method AS confirmMethod,confirmed_by AS confirmedBy,confirmed_at AS confirmedAt,"
                + "remark,attachment_id AS attachmentId,attachment_sha256 AS attachmentSha256,"
                + "CAST(confirmed_spec_versions AS CHAR) AS confirmedSpecVersions,"
                + "create_by AS createBy,create_time AS createTime FROM sales_order_customer_receipt"
                + " WHERE order_id=? ORDER BY id DESC", orderId);
    }
}
