package com.jjx.sales.confirmation;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;

/** 确认书版本只追加；锁订单行串行分配版本号。 */
@Repository
@RequiredArgsConstructor
public class OrderConfirmationDocumentRepository {
    private final JdbcTemplate jdbc;

    public void lockOrder(long orderId) {
        if (jdbc.queryForList("SELECT order_id FROM sales_order WHERE order_id=? AND deleted=0 FOR UPDATE", orderId).isEmpty())
            throw new BusinessException("订单不存在");
    }

    public int nextVersion(long orderId) {
        Integer last = jdbc.queryForObject("SELECT MAX(version_no) FROM sales_order_confirmation_document WHERE order_id=?",
                Integer.class, orderId);
        return last == null ? 1 : last + 1;
    }

    public long append(long orderId, int versionNo, String snapshot, String sha256, String operator) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("INSERT INTO sales_order_confirmation_document"
                    + "(order_id,version_no,snapshot_json,sha256,create_by,create_time)"
                    + " VALUES(?,?,?,?,?,CURRENT_TIMESTAMP(3))", Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, orderId);
            statement.setInt(2, versionNo);
            statement.setString(3, snapshot);
            statement.setString(4, sha256);
            statement.setString(5, operator);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }
}
