package com.jjx.engineering.printing.film;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;
import static com.jjx.engineering.printing.film.FilmVersionModels.*;

/** 写聚合：主档行锁串行化取版本号、编辑与发布；所有 SQL 单表，无跨聚合 JOIN。 */
@Repository
@RequiredArgsConstructor
public class FilmVersionRepository {
    private final JdbcTemplate jdbc;
    public boolean productExists(long id) {
        return !jdbc.queryForList("SELECT product_id FROM product WHERE product_id=?", id).isEmpty();
    }
    public Master master(long productId, boolean lock) {
        var rows = jdbc.query("SELECT master_id,product_id,revision FROM film_master WHERE product_id=?"
                + (lock ? " FOR UPDATE" : ""), (rs, n) -> new Master(rs.getLong(1), rs.getLong(2), rs.getInt(3)), productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }
    public void createMaster(long productId, String user) {
        jdbc.update("INSERT INTO film_master(product_id,create_by,create_time) VALUES(?,?,CURRENT_TIMESTAMP(3))",
                productId, user);
    }
    public Version version(long id) {
        var rows = jdbc.query("SELECT version_id,master_id,version_no,status,content_snapshot,revision"
                + " FROM film_version WHERE version_id=?",
                (rs,n) -> new Version(rs.getLong(1),rs.getLong(2),rs.getInt(3),Status.valueOf(rs.getString(4)),
                        rs.getString(5),rs.getInt(6)),id);
        return rows.isEmpty() ? null : rows.getFirst();
    }
    public Version current(long masterId) {
        var ids = jdbc.queryForList("SELECT version_id FROM film_version WHERE master_id=? AND status=?",
                Long.class,masterId,Status.PUBLISHED.name());
        return ids.isEmpty() ? null : version(ids.getFirst());
    }
    /** 同主档最近一份草稿；一产品同时只允许一份草稿。 */
    /** 色版行当前状态；路线冻结前必须为 ACTIVE。 */
    public String styleStatus(long styleId) {
        var rows = jdbc.queryForList("SELECT status FROM style WHERE style_id=?", String.class, styleId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Version draft(long masterId) {
        var ids = jdbc.queryForList("SELECT version_id FROM film_version WHERE master_id=? AND status=? ORDER BY version_id DESC LIMIT 1",
                Long.class, masterId, Status.DRAFT.name());
        return ids.isEmpty() ? null : version(ids.getFirst());
    }
    public int deleteDraft(long versionId) {
        return jdbc.update("DELETE FROM film_version WHERE version_id=? AND status=?", versionId, Status.DRAFT.name());
    }
    public void deletePointer(long masterId,long styleId) {
        jdbc.update("DELETE FROM film_style_current WHERE master_id=? AND style_id=?", masterId, styleId);
    }
    /** 定版时把草稿行写回 style 当前主数据；已发布版本的快照不动。 */
    public void applyStyle(long styleId,String name,String colorNo,String inkNo,String printSide,
                           String finish,Integer mesh,Long imageFileId,String user) {
        jdbc.update("UPDATE style SET name=?,color_no=?,ink_no=?,print_side=?,finish=?,mesh=?,"
                        + "image_file_id=?,status=?,lock_version=lock_version+1,update_by=?,update_time=NOW(3) WHERE style_id=?",
                name,colorNo,inkNo,printSide,finish,mesh,imageFileId,FilmService.STATUS_ACTIVE,user,styleId);
    }
    public void applyPrintOptions(long styleId, String options) {
        jdbc.update("UPDATE style SET print_options=? WHERE style_id=?", options, styleId);
    }
    public void voidStyle(long styleId,String user) {
        jdbc.update("UPDATE style SET status=?,lock_version=lock_version+1,update_by=?,update_time=NOW(3) "
                + "WHERE style_id=? AND status<>?", FilmEngineeringQuery.STYLE_VOID,user,styleId,FilmEngineeringQuery.STYLE_VOID);
    }
    public void updateFilmHeader(long filmId,String name,Long designFileId,String user) {
        jdbc.update("UPDATE film SET name=?,design_file_id=?,lock_version=lock_version+1,update_by=?,update_time=NOW(3) WHERE film_id=?",
                name,designFileId,user,filmId);
    }

    public int nextNumber(long masterId) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(version_no),0)+1 FROM film_version WHERE master_id=?",Integer.class,masterId);
    }
    /** 聚合建档不允许回退到已有主档：重复时直接抛出，由调用方转 409。 */
    public void createMasterStrict(long productId,String user) {
        jdbc.update("INSERT INTO film_master(product_id,create_by,create_time) VALUES(?,?,CURRENT_TIMESTAMP(3))",
                productId,user);
    }
    public long insert(long masterId,int no,String snapshot,String user) {
        var key = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection -> {
            var stmt = connection.prepareStatement("INSERT INTO film_version(master_id,version_no,status,"
                    + "content_snapshot,create_by,create_time) VALUES(?,?,?,?,?,CURRENT_TIMESTAMP(3))",
                    java.sql.Statement.RETURN_GENERATED_KEYS);
            stmt.setLong(1,masterId); stmt.setInt(2,no); stmt.setString(3,Status.DRAFT.name());
            stmt.setString(4,snapshot); stmt.setString(5,user); return stmt;
        },key);
        return key.getKey().longValue();
    }
    public void touched(Master master,String user) {
        jdbc.update("UPDATE film_master SET revision=revision+1,update_by=?,update_time=CURRENT_TIMESTAMP(3) WHERE master_id=?",
                user,master.masterId());
    }
    public int updateDraft(Version version,String snapshot,String user) {
        return jdbc.update("UPDATE film_version SET content_snapshot=?,revision=revision+1,update_by=?,"
                + "update_time=CURRENT_TIMESTAMP(3) WHERE version_id=? AND revision=? AND status=?",
                snapshot,user,version.versionId(),version.revision(),Status.DRAFT.name());
    }
    public void publish(Version version,String user) {
        jdbc.update("UPDATE film_version SET status=?,revision=revision+1,update_by=?,update_time=CURRENT_TIMESTAMP(3)"
                + " WHERE master_id=? AND status=?",Status.SUPERSEDED.name(),user,version.masterId(),Status.PUBLISHED.name());
        jdbc.update("UPDATE film_version SET status=?,revision=revision+1,published_by=?,published_time=CURRENT_TIMESTAMP(3)"
                + " WHERE version_id=?",Status.PUBLISHED.name(),user,version.versionId());
    }
    /** 当前行级指针快照；增补色版行时未变的行按它保持原版本。 */
    public Map<Long,Long> stylePointers(long masterId) {
        Map<Long,Long> result=new LinkedHashMap<>();
        var rows=jdbc.queryForList("SELECT style_id,version_id FROM film_style_current WHERE master_id=?",masterId);
        for(var row:rows) result.put(((Number)row.get("style_id")).longValue(),((Number)row.get("version_id")).longValue());
        return result;
    }
    /** 发布事务内写行级指针：版本未变不刷新 changed_at/changed_by，换版才记最近一次换版。 */
    public void pointStyles(long masterId,Map<Long,Long> styleVersions,String user) {
        String sql="INSERT INTO film_style_current(style_id,master_id,version_id,changed_at,changed_by)"
                + " VALUES(?,?,?,CURRENT_TIMESTAMP(3),?) AS incoming"
                + " ON DUPLICATE KEY UPDATE"
                + " changed_at=IF(film_style_current.version_id<>incoming.version_id,incoming.changed_at,film_style_current.changed_at),"
                + " changed_by=IF(film_style_current.version_id<>incoming.version_id,incoming.changed_by,film_style_current.changed_by),"
                + " version_id=incoming.version_id,master_id=incoming.master_id";
        for(var entry:styleVersions.entrySet())
            jdbc.update(sql,entry.getKey(),masterId,entry.getValue(),user);
    }
}
