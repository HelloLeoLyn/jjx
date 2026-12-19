package com.jjx.engineering.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 刀模聚合内写入。项目只按ID批量查单表，无跨聚合JOIN。调用方先锁刀模父行。 */
@Repository @RequiredArgsConstructor
public class EngineeringDieSetRepository {
    private final JdbcTemplate jdbc;
    public Map<String,Object> definition(long id, boolean lock) {
        var rows=jdbc.queryForList("SELECT management_mode,set_label,members_json,quantity FROM engineering_die WHERE die_id=? AND del_flag='0'"+(lock?" FOR UPDATE":""),id);
        return rows.isEmpty()?null:rows.getFirst();
    }
    public Map<Long,Map<String,Object>> projects(Collection<Long> ids) {
        Map<Long,Map<String,Object>> found=new HashMap<>(); if(ids.isEmpty()) return found;
        for(var row:jdbc.queryForList("SELECT process_id,process_name,is_enabled FROM engineering_standard_process WHERE process_id IN ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")",ids.toArray()))
            found.put(((Number)row.get("process_id")).longValue(),row);
        return found;
    }
    public void save(long id,String mode,String label,Integer quantity,String members,String actor) {
        jdbc.update("UPDATE engineering_die SET management_mode=?,set_label=?,quantity=?,members_json=?,update_by=? WHERE die_id=? AND del_flag='0'",mode,label,quantity,members,actor,id);
    }
    public void copy(long source,long target) {
        var row=definition(source,false); if(row==null)return;
        jdbc.update("UPDATE engineering_die SET management_mode=?,set_label=?,quantity=?,members_json=? WHERE die_id=?",row.get("management_mode"),row.get("set_label"),row.get("quantity"),row.get("members_json"),target);
    }
    public void snapshotUsage(long usageId,String mode,String label) {
        jdbc.update("UPDATE engineering_die_usage SET management_mode=?,set_label=? WHERE usage_id=?",mode,label,usageId);
    }
    public Map<String,Object> priorReturn(long usageId,String requestId) {
        var rows=jdbc.queryForList("SELECT quantity,remark FROM engineering_die_return WHERE usage_id=? AND request_id=? FOR UPDATE",usageId,requestId);
        return rows.isEmpty()?null:rows.getFirst();
    }
    public int returned(long usageId) {
        // MySQL RR下初次定位领用的普通SELECT可能已建立旧快照；锁定读确保归还校验读到最新事实。
        return jdbc.queryForList("SELECT quantity FROM engineering_die_return WHERE usage_id=? FOR UPDATE",Integer.class,usageId).stream().mapToInt(Integer::intValue).sum();
    }
    public void recordReturn(long usageId,int quantity,String requestId,String remark,String actor) {
        jdbc.update("INSERT INTO engineering_die_return(usage_id,quantity,request_id,remark,operator) VALUES(?,?,?,?,?)",usageId,quantity,requestId,remark,actor);
    }
    public String usageMode(long usageId) {
        var rows=jdbc.queryForList("SELECT management_mode FROM engineering_die_usage WHERE usage_id=?",usageId);
        return rows.isEmpty()||rows.getFirst().get("management_mode")==null?null:rows.getFirst().get("management_mode").toString();
    }
}
