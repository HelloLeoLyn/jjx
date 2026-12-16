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
            Long impositionId,
            Object snapshot,
            String location,
            Long locationId,
            Integer slotNo,
            String size,
            String material,
            BigDecimal thickness,
            Object receivedTime) {
        Map<String, Object> state() {
            var row = new LinkedHashMap<String, Object>();
            row.put("copyId", id);
            row.put("copyNo", no);
            // 拼版片 film_id 为空（迁移 466）；0 表示无档案，来源以 impositionId 解释。
            row.put("filmId", filmId == 0 ? null : filmId);
            row.put("requestId", requestId);
            row.put("parentCopyId", parentId);
            row.put("status", status.name());
            row.put("revision", revision);
            row.put("designFileId", designId);
            row.put("filmVersionId", filmVersionId);
            row.put("impositionId", impositionId);
            row.put("contentSnapshot", snapshot);
            row.put("location", location);
            row.put("locationId", locationId);
            row.put("slotNo", slotNo);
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
                            + " copy_id,copy_no,film_id,request_id,parent_copy_id,status,location,location_id,slot_no,size,material,thickness_mm,lock_version,design_file_id,film_version_id,imposition_id,content_snapshot,received_time"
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
                                        (Long) rs.getObject("imposition_id"),
                                        rs.getObject("content_snapshot"),
                                        rs.getString("location"),
                                        (Long) rs.getObject("location_id"),
                                        (Integer) rs.getObject("slot_no"),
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
        return insert(no, filmId, null, requestId, parentId, designId, null, snapshot, status, filmVersionId, user);
    }

    /**
     * 实物拆片子片（dev-20261209-002）：film_id / imposition_id 继承母片来源身份（可空），
     * 不建子档案、不写 film_style_rel；子片图与 design_source_json 由拆片服务随后挂接。
     */
    long createSplitCopy(
            String no,
            Long filmId,
            Long impositionId,
            long parentCopyId,
            Object snapshot,
            FilmLifecycleEnums.CopyStatus status,
            Long filmVersionId,
            String user) {
        return insert(no, filmId, impositionId, null, parentCopyId, null, null, snapshot, status,
                filmVersionId, user);
    }

    /** 子片图挂接：只改子片自己的 design_file_id / design_source_json / 快照，不动母片或档案。 */
    void bindSplitDesign(long copyId, long designFileId, String designSource, Object snapshot, String user) {
        jdbc.update(
                "UPDATE film_copy SET design_file_id=?,design_source_json=?,content_snapshot=?,"
                        + "update_by=?,update_time=NOW(3) WHERE copy_id=?",
                designFileId, designSource, MaintenanceAuditRepository.json(snapshot), user, copyId);
    }

    /** 子片换图：乐观锁更新实物片的图与来源，旧附件记录保留。 */
    void bindCopyDesign(Copy before, long designFileId, String designSource, Object snapshot, String user) {
        if (jdbc.update(
                        "UPDATE film_copy SET design_file_id=?,design_source_json=?,content_snapshot=?,"
                                + "lock_version=lock_version+1,update_by=?,update_time=NOW(3)"
                                + " WHERE copy_id=? AND lock_version=?",
                        designFileId, designSource, MaintenanceAuditRepository.json(snapshot), user,
                        before.id(), before.revision())
                != 1) throw new BusinessException(409, "菲林片已变化，请刷新");
    }

    /**
     * 出片申请建片（dev-20261208-165 / dev-20261209-013）：film_id 可空（多产品），
     * 归属 biz_request 申请单；来源由逐行版本快照表达，状态从「待出片」开始。
     */
    long createIssueCopy(
            String no,
            Long filmId,
            Long requestId,
            Long designId,
            String designSource,
            Object snapshot,
            FilmLifecycleEnums.CopyStatus status,
            Long filmVersionId,
            String user) {
        return insert(no, filmId, null, requestId, null, designId, designSource, snapshot, status, filmVersionId, user);
    }

    /** 出片后挂接本次底片图与来源；同一附件可被同批多张片引用。 */
    void bindIssueDesign(long copyId, long designFileId, String designSource, Object snapshot, String user) {
        jdbc.update(
                "UPDATE film_copy SET design_file_id=?,design_source_json=?,content_snapshot=?,"
                        + "lock_version=lock_version+1,update_by=?,update_time=NOW(3) WHERE copy_id=?",
                designFileId, designSource, MaintenanceAuditRepository.json(snapshot), user, copyId);
    }

    /**
     * 拼版出片建片（任务码 dev-20261208-160）：film_id 为空，来源由 imposition_id + 各 film_version 快照表达；
     * 覆盖色版仍写入 film_copy_style，供晒版按实际子集取用。
     */
    long createImpositionCopy(
            String no,
            long impositionId,
            Long designId,
            Object snapshot,
            FilmLifecycleEnums.CopyStatus status,
            String user) {
        return insert(no, null, impositionId, null, null, designId, null, snapshot, status, null, user);
    }

    private long insert(
            String no,
            Long filmId,
            Long impositionId,
            Long requestId,
            Long parentId,
            Long designId,
            String designSource,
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
                                        + " film_copy(copy_no,film_id,imposition_id,request_id,parent_copy_id,design_file_id,design_source_json,film_version_id,content_snapshot,status,create_by,create_time)"
                                        + " VALUES(?,?,?,?,?,?,?,?,?,?,?,NOW(3))",
                                    Statement.RETURN_GENERATED_KEYS);
                    ps.setString(1, no);
                    ps.setObject(2, filmId);
                    ps.setObject(3, impositionId);
                    ps.setObject(4, requestId);
                    ps.setObject(5, parentId);
                    ps.setObject(6, designId);
                    ps.setString(7, designSource);
                    ps.setObject(8, filmVersionId);
                    ps.setString(
                            9, snapshot == null ? null : MaintenanceAuditRepository.json(snapshot));
                    ps.setString(10, status.name());
                    ps.setString(11, user);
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
        receive(before, input.location(), input.size(), input.material(), input.thicknessMm(),
                snapshot, FilmLifecycleEnums.CopyStatus.REQUESTED, user);
    }

    /**
     * 单张回片登记（dev-20261209-013 / dev-20261216-031）：从待回片 ISSUED 收口到 AVAILABLE；
     * 位置写标准库位 location_id + slot_no，旧 location 文本保留历史、不再写入。
     */
    void receive(Copy before, FilmCommands.CopyReceipt input, Object snapshot, String user) {
        int count =
                jdbc.update(
                        "UPDATE film_copy SET"
                            + " status=?,location_id=?,slot_no=?,size=?,material=?,thickness_mm=?,content_snapshot=?,received_time=NOW(3),lock_version=lock_version+1,update_by=?,update_time=NOW(3)"
                            + " WHERE copy_id=? AND status=? AND lock_version=?",
                        FilmLifecycleEnums.CopyStatus.AVAILABLE.name(),
                        input.locationId(),
                        input.slotNo(),
                        input.size(),
                        input.material(),
                        input.thicknessMm(),
                        MaintenanceAuditRepository.json(snapshot),
                        user,
                        before.id(),
                        FilmLifecycleEnums.CopyStatus.ISSUED.name(),
                        before.revision());
        if (count != 1) throw new BusinessException(409, "菲林片状态已变化，请刷新");
    }

    private void receive(Copy before, String location, String size, String material,
                         BigDecimal thickness, Object snapshot,
                         FilmLifecycleEnums.CopyStatus from, String user) {
        int count =
                jdbc.update(
                        "UPDATE film_copy SET"
                            + " status=?,location=?,size=?,material=?,thickness_mm=?,content_snapshot=?,received_time=NOW(3),lock_version=lock_version+1,update_by=?,update_time=NOW(3)"
                            + " WHERE copy_id=? AND status=? AND lock_version=?",
                        FilmLifecycleEnums.CopyStatus.AVAILABLE.name(),
                        location,
                        size,
                        material,
                        thickness,
                        MaintenanceAuditRepository.json(snapshot),
                        user,
                        before.id(),
                        from.name(),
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
