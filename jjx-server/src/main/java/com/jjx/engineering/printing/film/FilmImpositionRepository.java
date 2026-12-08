package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Statement;
import java.util.*;

/** 菲林拼版写模型：拼版主档 + 行；已出片快照与拼版行解耦，编辑行不改历史片。 */
@Repository
@RequiredArgsConstructor
public class FilmImpositionRepository {
    private final JdbcTemplate jdbc;

    public record Imposition(long id, String no, String name, String status, int revision, String remark,
                             Long designFileId, String designFingerprint) {
        Map<String, Object> state() {
            var row = new LinkedHashMap<String, Object>();
            row.put("impositionId", id);
            row.put("impositionNo", no);
            row.put("name", name);
            row.put("status", status);
            row.put("revision", revision);
            row.put("remark", remark);
            row.put("designFileId", designFileId);
            row.put("designFingerprint", designFingerprint);
            return row;
        }
    }

    /** 拼版行写模型：版本号与位置在保存时确定，出片时按行冻结。 */
    public record Line(long styleId, long filmVersionId, int versionNo,
                       BigDecimal x, BigDecimal y, int rotation, int sortNo) {}

    long create(String no, String name, String remark, String user) {
        var key = new GeneratedKeyHolder();
        jdbc.update(
                connection -> {
                    var ps = connection.prepareStatement(
                            "INSERT INTO film_imposition(imposition_no,name,remark,status,create_by,create_time)"
                                    + " VALUES(?,?,?,'ACTIVE',?,NOW(3))",
                            Statement.RETURN_GENERATED_KEYS);
                    ps.setString(1, no);
                    ps.setString(2, name);
                    ps.setString(3, remark);
                    ps.setString(4, user);
                    return ps;
                },
                key);
        if (key.getKey() == null) throw new BusinessException("拼版未返回编号");
        return key.getKey().longValue();
    }

    Imposition lock(long id) {
        var rows = jdbc.query(
                "SELECT imposition_id,imposition_no,name,status,lock_version,remark,"
                        + "design_file_id,design_fingerprint"
                        + " FROM film_imposition WHERE imposition_id=? FOR UPDATE",
                (rs, n) -> new Imposition(rs.getLong("imposition_id"), rs.getString("imposition_no"),
                        rs.getString("name"), rs.getString("status"), rs.getInt("lock_version"),
                        rs.getString("remark"), (Long) rs.getObject("design_file_id"),
                        rs.getString("design_fingerprint")),
                id);
        if (rows.isEmpty()) throw new BusinessException(404, "拼版不存在");
        return rows.getFirst();
    }

    void updateHeader(Imposition before, String name, String remark, String user) {
        if (jdbc.update(
                        "UPDATE film_imposition SET name=?,remark=?,lock_version=lock_version+1,"
                                + "update_by=?,update_time=NOW(3) WHERE imposition_id=? AND lock_version=?",
                        name, remark, user, before.id(), before.revision())
                != 1) throw new BusinessException(409, "拼版已变化，请刷新");
    }

    /** 行整体替换：先删后插，行ID变化不影响已出片快照（快照自带行身份）。 */
    void replaceLines(long impositionId, List<Line> lines, String user) {
        jdbc.update("DELETE FROM film_imposition_line WHERE imposition_id=?", impositionId);
        for (var line : lines)
            jdbc.update(
                    "INSERT INTO film_imposition_line(imposition_id,style_id,film_version_id,version_no,"
                            + "x,y,rotation,sort_no,create_by,create_time)"
                            + " VALUES(?,?,?,?,?,?,?,?,?,NOW(3))",
                    impositionId, line.styleId(), line.filmVersionId(), line.versionNo(),
                    line.x(), line.y(), line.rotation(), line.sortNo(), user);
    }

    /** 绑定拼版图：附件ID和绑定当刻的版式指纹一起落库；换图只改这两列，旧附件记录保留。 */
    void bindDesign(Imposition before, long designFileId, String fingerprint, String user) {
        if (jdbc.update(
                        "UPDATE film_imposition SET design_file_id=?,design_fingerprint=?,"
                                + "lock_version=lock_version+1,update_by=?,update_time=NOW(3)"
                                + " WHERE imposition_id=? AND lock_version=?",
                        designFileId, fingerprint, user, before.id(), before.revision())
                != 1) throw new BusinessException(409, "拼版已变化，请刷新");
    }

    void changeStatus(Imposition before, String target, String user) {
        if (jdbc.update(
                        "UPDATE film_imposition SET status=?,lock_version=lock_version+1,"
                                + "update_by=?,update_time=NOW(3) WHERE imposition_id=? AND lock_version=?",
                        target, user, before.id(), before.revision())
                != 1) throw new BusinessException(409, "拼版已变化，请刷新");
    }
}
