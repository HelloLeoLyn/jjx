package com.jjx.sales.confirmation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/** 客户回签读模型：每条记录精确指向一版冻结确认书。 */
@Repository
@RequiredArgsConstructor
public class CustomerReceiptQuery {
    private final JdbcTemplate jdbc;

    public boolean existsForOrder(long orderId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sales_order_customer_receipt WHERE order_id=?", Long.class, orderId) > 0;
    }

    public boolean protectsAttachment(long attachmentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sales_order_customer_receipt WHERE attachment_id=?", Long.class,
                attachmentId) > 0;
    }

    public List<Map<String, Object>> list(long orderId) {
        return jdbc.queryForList("SELECT id,order_id AS orderId,document_id AS documentId,document_version_no AS versionNo,"
                + "confirm_method AS confirmMethod,confirmed_by AS confirmedBy,confirmed_at AS confirmedAt,"
                + "remark,attachment_id AS attachmentId,attachment_sha256 AS attachmentSha256,"
                + "create_by AS createBy,create_time AS createTime FROM sales_order_customer_receipt"
                + " WHERE order_id=? ORDER BY id DESC", orderId);
    }
}
