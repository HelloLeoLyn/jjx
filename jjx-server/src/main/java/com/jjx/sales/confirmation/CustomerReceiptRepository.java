package com.jjx.sales.confirmation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.time.LocalDateTime;

/** 客户回签只追加；订单状态由订单聚合的 OrderMapper 负责。 */
@Repository
@RequiredArgsConstructor
public class CustomerReceiptRepository {
    private final JdbcTemplate jdbc;

    public void lockAttachment(long id) {
        jdbc.queryForList("SELECT id FROM sys_attachment WHERE id=? FOR UPDATE", id);
    }

    public long append(long orderId, long documentId, int documentVersionNo, String method, String confirmedBy,
                       LocalDateTime confirmedAt, String remark, long attachmentId, String attachmentSha256,
                       String operator, String confirmedSpecVersions) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("INSERT INTO sales_order_customer_receipt"
                    + "(order_id,document_id,document_version_no,confirm_method,confirmed_by,confirmed_at,remark,"
                    + "attachment_id,attachment_sha256,confirmed_spec_versions,create_by,create_time) "
                    + "VALUES(?,?,?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP(3))",
                    Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, orderId);
            statement.setLong(2, documentId);
            statement.setInt(3, documentVersionNo);
            statement.setString(4, method);
            statement.setString(5, confirmedBy);
            statement.setObject(6, confirmedAt);
            statement.setString(7, remark);
            statement.setLong(8, attachmentId);
            statement.setString(9, attachmentSha256);
            statement.setString(10, confirmedSpecVersions);
            statement.setString(11, operator);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }
}
