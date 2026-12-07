package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.util.*;

/** 申请单聚合：单表锁定、创建与进度写回。 */
@Repository
@RequiredArgsConstructor
public class FilmRequestRepository {
    private final JdbcTemplate jdbc;

    public record Request(long id, long filmId, int quantity, String status) {}

    Request lock(long id) {
        var rows =
                jdbc.query(
                        "SELECT request_id,biz_id,quantity,status FROM biz_request WHERE"
                            + " request_id=? AND biz_type=? FOR UPDATE",
                        (rs, n) ->
                                new Request(
                                        rs.getLong(1),
                                        rs.getLong(2),
                                        rs.getBigDecimal(3).intValueExact(),
                                        rs.getString(4)),
                        id,
                        FilmService.BIZ_TYPE);
        if (rows.isEmpty()) throw new BusinessException(404, "出片申请不存在");
        return rows.getFirst();
    }

    long create(long filmId, String no, FilmCommands.Issue input, String user) {
        return create(filmId,no,input.quantity(),input.dueDate(),input.remark(),user);
    }

    /** 出片申请只保存数量/交期/说明；版本身份落实体片与快照，不写第二真源。 */
    long create(long filmId, String no, java.math.BigDecimal quantity, java.time.LocalDate dueDate,
                String remark, String user) {
        var key = new GeneratedKeyHolder();
        jdbc.update(
                connection -> {
                    var ps =
                            connection.prepareStatement(
                                    "INSERT INTO"
                                        + " biz_request(request_no,biz_type,biz_id,quantity,unit,due_date,status,remark,create_by,create_time)"
                                        + " VALUES(?,?,?,?,'张',?,?,?, ?,NOW(3))",
                                    Statement.RETURN_GENERATED_KEYS);
                    ps.setString(1, no);
                    ps.setString(2, FilmService.BIZ_TYPE);
                    ps.setLong(3, filmId);
                    ps.setBigDecimal(4, quantity);
                    ps.setObject(5, dueDate);
                    ps.setString(6, FilmLifecycleEnums.RequestStatus.PENDING.name());
                    ps.setString(7, remark);
                    ps.setString(8, user);
                    return ps;
                },
                key);
        if (key.getKey() == null) throw new BusinessException("申请单未返回编号");
        return key.getKey().longValue();
    }

    void progress(long id, FilmLifecycleEnums.RequestStatus status, String user) {
        jdbc.update(
                "UPDATE biz_request SET"
                    + " status=?,lock_version=lock_version+1,update_by=?,update_time=NOW(3) WHERE"
                    + " request_id=?",
                status.name(),
                user,
                id);
    }
}
