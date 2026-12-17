package com.jjx.sales.confirmation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 确认书读模型：订单、明细、规范及版本各走单表查询。 */
@Repository
@RequiredArgsConstructor
public class OrderConfirmationDocumentQuery {
    private final JdbcTemplate jdbc;

    public Map<String, Object> order(long orderId) {
        var rows = jdbc.queryForList("SELECT order_id AS orderId,order_no AS orderNo,customer_id AS customerId,"
                + "customer_name AS customerName,contact_person AS contactPerson,contact_phone AS contactPhone,"
                + "order_date AS orderDate,delivery_date AS deliveryDate,delivery_address AS deliveryAddress,"
                + "currency,exchange_rate AS exchangeRate,payment_terms AS paymentTerms,sales_manager_name AS salesManagerName,"
                + "total_quantity AS totalQuantity,total_amount AS totalAmount,tax_amount AS taxAmount,"
                + "shipping_fee AS shippingFee,discount_amount AS discountAmount,final_amount AS finalAmount,"
                + "remark,order_status AS orderStatus FROM sales_order WHERE order_id=? AND deleted=0", orderId);
        return rows.isEmpty() ? null : normalize(rows.getFirst());
    }

    public List<Map<String, Object>> items(long orderId) {
        return jdbc.queryForList("SELECT id AS itemId,product_id AS productId,product_code AS productCode,"
                + "product_name AS productName,specification,customer_material_no AS customerMaterialNo,"
                + "customer_version AS customerVersion,change_description AS changeDescription,"
                + "work_spec_version_id AS specVersionId,quantity,unit,unit_price AS unitPrice,amount,"
                + "line_remark AS lineRemark FROM sales_order_product WHERE order_id=? ORDER BY id", orderId)
                .stream().map(OrderConfirmationDocumentQuery::normalize).toList();
    }

    public String specVersion(long id) {
        var rows = jdbc.queryForList("SELECT version_no FROM product_work_spec_version WHERE id=?", String.class, id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public List<Map<String, Object>> versions(long orderId) {
        return jdbc.queryForList("SELECT id,order_id AS orderId,version_no AS versionNo,sha256,create_by AS createBy,"
                + "create_time AS createTime,sent_time AS sentTime,sent_by AS sentBy FROM sales_order_confirmation_document"
                + " WHERE order_id=? ORDER BY version_no DESC,id DESC", orderId)
                .stream().map(OrderConfirmationDocumentQuery::normalize).toList();
    }

    /** 最新已发送版本：发送时间非空的最大版本号；未发送返回 null。含快照原文用于幂等比对。 */
    public Map<String, Object> latestSent(long orderId) {
        var rows = jdbc.queryForList("SELECT id,order_id AS orderId,version_no AS versionNo,snapshot_json AS snapshotJson,"
                + "sha256,create_by AS createBy,create_time AS createTime,sent_time AS sentTime,sent_by AS sentBy"
                + " FROM sales_order_confirmation_document WHERE order_id=? AND sent_time IS NOT NULL"
                + " ORDER BY version_no DESC,id DESC LIMIT 1", orderId);
        return rows.isEmpty() ? null : normalize(rows.getFirst());
    }

    /** 发送/重发审计记录（复用 sys_oper_log，不新增表）；只读展示用。 */
    public List<Map<String, Object>> sendLogs(long orderId, String module) {
        return jdbc.queryForList("SELECT id,action,username,real_name AS realName,create_time AS createTime,detail"
                + " FROM sys_oper_log WHERE module=? AND biz_type='order' AND biz_id=? ORDER BY id DESC",
                module, String.valueOf(orderId)).stream().map(OrderConfirmationDocumentQuery::normalize).toList();
    }

    public Map<String, Object> version(long orderId, long documentId) {
        var rows = jdbc.queryForList("SELECT id,order_id AS orderId,version_no AS versionNo,snapshot_json AS snapshotJson,"
                + "sha256,create_by AS createBy,create_time AS createTime,sent_time AS sentTime,sent_by AS sentBy"
                + " FROM sales_order_confirmation_document WHERE order_id=? AND id=?", orderId, documentId);
        return rows.isEmpty() ? null : normalize(rows.getFirst());
    }

    private static Map<String, Object> normalize(Map<String, Object> raw) {
        var result = new LinkedHashMap<String, Object>();
        raw.forEach((key, value) -> result.put(key,
                value instanceof java.sql.Date || value instanceof java.sql.Timestamp ? value.toString() : value));
        return result;
    }
}