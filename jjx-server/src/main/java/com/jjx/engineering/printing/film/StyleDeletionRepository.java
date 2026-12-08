package com.jjx.engineering.printing.film;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 样式聚合删除写模型：按主键锁定/删除，引用由既有读模型逐表核查，无 JOIN。 */
@Repository
@RequiredArgsConstructor
public class StyleDeletionRepository implements DisableImpactCoordinator.Root {
    private final JdbcTemplate jdbc;

    java.util.Map<Long,String> lockStatuses(java.util.Collection<Long> styleIds){
        var result=new java.util.LinkedHashMap<Long,String>();if(styleIds.isEmpty())return result;
        var ids=new java.util.TreeSet<>(styleIds);
        for(var row:jdbc.queryForList("SELECT style_id,status FROM style WHERE style_id IN ("+FilmQuery.marks(ids.size())+") ORDER BY style_id FOR SHARE",ids.toArray()))result.put(((Number)row.get("style_id")).longValue(),java.util.Objects.toString(row.get("status"),""));
        return result;
    }

    @Override public DisableImpactCoordinator.Source load(long id) {
        var rows=jdbc.query("SELECT style_id,style_no,status,lock_version,product_id FROM style WHERE style_id=?",
            (rs,n)->new DisableImpactCoordinator.Source("STYLE",rs.getLong("style_id"),rs.getString("style_no"),rs.getInt("lock_version"),rs.getString("status"),(Long)rs.getObject("product_id")),id);
        if(rows.isEmpty())throw new BusinessException(404,"样式不存在");
        return rows.getFirst();
    }
    @Override public DisableImpactCoordinator.Source lock(long id,java.util.Collection<Long> targets) {
        var ids=new java.util.TreeSet<Long>(targets);ids.add(id);
        jdbc.queryForList("SELECT style_id FROM style WHERE style_id IN ("+FilmQuery.marks(ids.size())+") ORDER BY style_id FOR UPDATE",ids.toArray());
        return load(id);
    }
    @Override public void disable(DisableImpactCoordinator.Source source,String user) {
        int updated=jdbc.update("UPDATE style SET status='DISABLED',lock_version=lock_version+1,update_by=?,update_time=NOW(3) WHERE style_id=? AND lock_version=? AND status<>?",user,source.id(),source.revision(),FilmEngineeringQuery.STYLE_VOID);
        if(updated!=1)throw new BusinessException(409,"样式已变化或已作废，请刷新后重试");
    }
    void activateLocked(Style source,String reason,String user) {
        int updated=jdbc.update("UPDATE style SET status='ACTIVE',lock_version=lock_version+1,update_by=?,update_time=NOW(3) WHERE style_id=? AND status<>?",user,source.id(),FilmEngineeringQuery.STYLE_VOID);
        if(updated!=1)throw new BusinessException(409,"色版行已作废或不存在，不可启用");
        jdbc.update("""
            INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,before_status,after_status,operator,description,batch_request_id,result_snapshot)
            VALUES('STYLE',?,'ACTIVATE',?,'ACTIVE',?,?,?,?)
            """,source.id(),source.status(),user,reason,java.util.UUID.randomUUID().toString(),MaintenanceAuditRepository.json(java.util.Map.of("before",source,"afterStatus","ACTIVE","afterRevision",source.revision()+1)));
    }

    /** 作废写模型：终态更新 + 维护履历，记录谁、何时、原因；不做删除、不碰版本与指针。 */
    void voidLocked(Style source, String reason, String user) {
        int updated = jdbc.update("UPDATE style SET status=?,lock_version=lock_version+1,update_by=?,update_time=NOW(3) WHERE style_id=? AND lock_version=? AND status<>?",
                FilmEngineeringQuery.STYLE_VOID, user, source.id(), source.revision(), FilmEngineeringQuery.STYLE_VOID);
        if (updated != 1) throw new BusinessException(409, "色版行已变化，请刷新后重试");
        var detail = new java.util.LinkedHashMap<String, Object>();
        detail.put("styleNo", source.styleNo());
        detail.put("beforeStatus", source.status());
        detail.put("afterStatus", FilmEngineeringQuery.STYLE_VOID);
        detail.put("reason", reason);
        jdbc.update("""
            INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,before_status,after_status,
                operator,description,batch_request_id,result_snapshot)
            VALUES('STYLE',?,'VOID',?,?,?,?,?,?)
            """, source.id(), source.status(), FilmEngineeringQuery.STYLE_VOID, user, reason,
                java.util.UUID.randomUUID().toString(), MaintenanceAuditRepository.json(detail));
    }

    public record Style(long id, String styleNo, String status, int revision) {}

    Style lock(long styleId) {
        var rows = jdbc.query("""
            SELECT style_id, style_no, status, lock_version FROM style WHERE style_id=? FOR UPDATE
            """, (rs, index) -> new Style(rs.getLong("style_id"), rs.getString("style_no"),
                rs.getString("status"), rs.getInt("lock_version")), styleId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    int delete(Style style) {
        return jdbc.update("DELETE FROM style WHERE style_id=? AND status=? AND lock_version=?",
                style.id(), FilmService.STYLE_DRAFT, style.revision());
    }

    void recordDeletion(Style style, String user) {
        jdbc.update("""
            INSERT INTO engineering_resource_maintenance(resource_type,resource_id,action_type,
                operator,description,result_snapshot,operate_time)
            VALUES('STYLE',?,'deleteStyle',?,?,JSON_OBJECT('styleNo',?,'status',?,'revision',?),NOW(3))
            """, style.id(), user, "删除未启用且无引用的草稿样式", style.styleNo(), style.status(), style.revision());
    }
}
