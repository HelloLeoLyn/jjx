package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Statement;
import java.util.*;

/** 菲林片聚合写模型：固定身份、当前状态及冻结内容；不删除片记录。 */
@Repository
@RequiredArgsConstructor
public class FilmCopyLifecycleRepository {
    private final JdbcTemplate jdbc;

    public record Copy(
            long id,
            String no,
            long filmId,
            Long requestId,
            Long parentId,
            FilmLifecycleEnums.CopyStatus status,
            int revision,
            Long designId,
            Long filmVersionId,
            Object snapshot,
            String location,
            String size,
            String material,
            BigDecimal thickness,
            Object receivedTime) {
        Map<String, Object> state() {
            var row = new LinkedHashMap<String, Object>();
            row.put("copyId", id);
            row.put("copyNo", no);
            row.put("filmId", filmId);
            row.put("requestId", requestId);
            row.put("parentCopyId", parentId);
            row.put("status", status.name());
            row.put("revision", revision);
            row.put("designFileId", designId);
            row.put("filmVersionId", filmVersionId);
            row.put("contentSnapshot", snapshot);
            row.put("location", location);
            row.put("size", size);
            row.put("material", material);
            row.put("thicknessMm", thickness);
            row.put("receivedTime", receivedTime);
            return row;
        }
    }

    Copy lock(long id) {
        var rows =
                jdbc.query(
                        "SELECT"
                            + " copy_id,copy_no,film_id,request_id,parent_copy_id,status,location,size,material,thickness_mm,lock_version,design_file_id,film_version_id,content_snapshot,received_time"
                            + " FROM film_copy WHERE copy_id=? FOR UPDATE",
                        (rs, n) ->
                                new Copy(
                                        rs.getLong("copy_id"),
                                        rs.getString("copy_no"),
                                        rs.getLong("film_id"),
                                        (Long) rs.getObject("request_id"),
                                        (Long) rs.getObject("parent_copy_id"),
                                        FilmLifecycleEnums.CopyStatus.valueOf(
                                                rs.getString("status")),
                                        rs.getInt("lock_version"),
                                        (Long) rs.getObject("design_file_id"),
                                        (Long) rs.getObject("film_version_id"),
                                        rs.getObject("content_snapshot"),
                                        rs.getString("location"),
                                        rs.getString("size"),
                                        rs.getString("material"),
                                        rs.getBigDecimal("thickness_mm"),
                                        rs.getObject("received_time")),
                        id);
        if (rows.isEmpty()) throw new BusinessException(404, "菲林片不存在");
        return rows.getFirst();
    }

    long create(
            String no,
            long filmId,
            Long requestId,
            Long parentId,
            Long designId,
            Object snapshot,
            FilmLifecycleEnums.CopyStatus status,
            Long filmVersionId,
            String user) {
        var key = new GeneratedKeyHolder();
        jdbc.update(
                connection -> {
                    var ps =
                            connection.prepareStatement(
                                    "INSERT INTO"
                                        + " film_copy(copy_no,film_id,request_id,parent_copy_id,design_file_id,film_version_id,content_snapshot,status,create_by,create_time)"
                                        + " VALUES(?,?,?,?,?,?,?,?,?,NOW(3))",
                                    Statement.RETURN_GENERATED_KEYS);
                    ps.setString(1, no);
                    ps.setLong(2, filmId);
                    ps.setObject(3, requestId);
                    ps.setObject(4, parentId);
                    ps.setObject(5, designId);
                    ps.setObject(6, filmVersionId);
                    ps.setString(
                            7, snapshot == null ? null : MaintenanceAuditRepository.json(snapshot));
                    ps.setString(8, status.name());
                    ps.setString(9, user);
                    return ps;
                },
                key);
        if (key.getKey() == null) throw new BusinessException("菲林片未返回编号");
        return key.getKey().longValue();
    }

    void cover(long id, Collection<Long> styles, String user) {
        for (long style : styles)
            jdbc.update(
                    "INSERT INTO film_copy_style(copy_id,style_id,create_by,create_time)"
                        + " VALUES(?,?,?,NOW(3))",
                    id,
                    style,
                    user);
    }

    void receive(Copy before, FilmCommands.CopyInput input, Object snapshot, String user) {
        int count =
                jdbc.update(
                        "UPDATE film_copy SET"
                            + " status=?,location=?,size=?,material=?,thickness_mm=?,content_snapshot=?,received_time=NOW(3),lock_version=lock_version+1,update_by=?,update_time=NOW(3)"
                            + " WHERE copy_id=? AND status=? AND lock_version=?",
                        FilmLifecycleEnums.CopyStatus.AVAILABLE.name(),
                        input.location(),
                        input.size(),
                        input.material(),
                        input.thicknessMm(),
                        MaintenanceAuditRepository.json(snapshot),
                        user,
                        before.id(),
                        FilmLifecycleEnums.CopyStatus.REQUESTED.name(),
                        before.revision());
        if (count != 1) throw new BusinessException(409, "菲林片状态已变化，请刷新");
    }

    void updateMetadata(Copy before, FilmCommands.CopyMetadata input, String user) {
        if (jdbc.update(
                "UPDATE film_copy SET location=?,size=?,material=?,thickness_mm=?,"
                        + "lock_version=lock_version+1,update_by=?,update_time=NOW(3)"
                        + " WHERE copy_id=? AND lock_version=?",
                input.location(), input.size(), input.material(), input.thicknessMm(),
                user, before.id(), before.revision()) != 1)
            throw new BusinessException(409, "菲林片资料已变化，请刷新");
    }

    void transition(Copy before, FilmLifecycleEnums.CopyStatus target, String user) {
        if (jdbc.update(
                        "UPDATE film_copy SET"
                            + " status=?,lock_version=lock_version+1,update_by=?,update_time=NOW(3)"
                            + " WHERE copy_id=? AND lock_version=?",
                        target.name(),
                        user,
                        before.id(),
                        before.revision())
                != 1) throw new BusinessException(409, "菲林片已变化，请刷新");
    }

    void removeCoverage(long id, Collection<Long> styles) {
        for (long style : styles)
            if (jdbc.update("DELETE FROM film_copy_style WHERE copy_id=? AND style_id=?", id, style)
                    != 1) throw new BusinessException(409, "母片样式覆盖已变化，请刷新");
    }
}
