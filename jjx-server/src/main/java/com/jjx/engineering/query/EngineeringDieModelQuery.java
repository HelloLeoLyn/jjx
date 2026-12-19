package com.jjx.engineering.query;

import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.*;

/** 读模型：跨聚合按单表批量IN组装；无跨聚合JOIN，无N+1。 */
@Component
@RequiredArgsConstructor
public class EngineeringDieModelQuery {
    private final JdbcTemplate jdbc;
    public String filter(String keyword,String status,Boolean borrowed,Boolean effective,List<Object> args) {
        return filter(keyword,status,borrowed,effective,null,args);
    }
    public String filter(String keyword,String status,Boolean borrowed,Boolean effective,String condition,List<Object> args) {
        StringBuilder sql=new StringBuilder();
        if(keyword!=null&&!keyword.isBlank()) {
            sql.append(" AND (d.die_no LIKE ? OR d.die_name LIKE ? OR d.purpose LIKE ? OR d.location LIKE ? OR d.remark LIKE ? OR d.detail LIKE ?"
                    + " OR CAST(d.slot_no AS CHAR) LIKE ?"
                    + " OR EXISTS (SELECT 1 FROM inventory_storage_location l WHERE l.location_id=d.location_id AND (l.location_name LIKE ? OR l.location_code LIKE ?))"
                    + " OR EXISTS (SELECT 1 FROM engineering_resource_product_rel m WHERE m.resource_type='DIE' AND m.resource_id=d.die_id AND m.is_active=1 AND m.machine_model LIKE ?))");
            for(int i=0;i<10;i++)args.add("%"+keyword.trim()+"%");
        }
        if(status!=null&&!status.isBlank()) {com.jjx.engineering.enums.EngineeringResourceEnums.DieStatus.valueOf(status);sql.append(" AND d.status=?");args.add(status);}
        if(Boolean.TRUE.equals(borrowed)) {sql.append(" AND EXISTS (SELECT 1 FROM engineering_die_usage WHERE die_id=d.die_id AND "+com.jjx.engineering.repository.EngineeringDieUsageRepository.UNRETURNED+")");args.add(com.jjx.engineering.enums.EngineeringResourceEnums.DieUsageStatus.BORROWED.name());}
        // 有效刀模=已关联已建档产品；只有机种号的为待关联（dev-20261205-020）。
        if(effective!=null)sql.append(effective?" AND EXISTS (SELECT 1 FROM engineering_resource_product_rel e WHERE e.resource_type='DIE' AND e.resource_id=d.die_id AND e.is_active=1 AND e.product_id IS NOT NULL)":" AND NOT EXISTS (SELECT 1 FROM engineering_resource_product_rel e WHERE e.resource_type='DIE' AND e.resource_id=d.die_id AND e.is_active=1 AND e.product_id IS NOT NULL)");
        if(condition!=null&&!condition.isBlank()) {
            if(!Set.of("MISSING","MAINTENANCE").contains(condition))throw new BusinessException("套内筛选条件无效");
            if("MAINTENANCE".equals(condition))sql.append(" AND (d.status='MAINTENANCE' OR JSON_SEARCH(d.members_json,'one','MAINTENANCE',NULL,'$[*].status') IS NOT NULL)");
            else sql.append(" AND JSON_SEARCH(d.members_json,'one','MISSING',NULL,'$[*].status') IS NOT NULL");
        }
        return sql.toString();
    }
    public int count(String extra,List<Object> args) {
        Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM engineering_die d WHERE d.del_flag='0'"+extra,Integer.class,args.toArray());return n==null?0:n;
    }
    public List<Map<String,Object>> dieRows(String extra,List<Object> args,Integer limit,Integer offset) {
        List<Object> parameters=new ArrayList<>(args);
        String sql="SELECT d.* FROM engineering_die d WHERE d.del_flag='0'"+extra+" ORDER BY d.die_no";
        if(limit!=null){sql+=" LIMIT ? OFFSET ?";parameters.add(limit);parameters.add(offset);}
        List<Map<String,Object>> rows=jdbc.queryForList(sql,parameters.toArray());attach(rows);
        if(limit!=null)attachUsage(rows);
        for(var row:rows)row.put("members",com.jjx.engineering.service.DieSetService.decode(row.remove("members_json")));
        attachLocations(rows);
        return rows;
    }
    /** 单表批量读取归还事实，不持久化累计归还的第二份真源。 */
    public List<Map<String,Object>> usages(long dieId) {
        var rows=jdbc.queryForList("SELECT usage_id,die_id,borrower,borrow_time,due_date,quantity,order_no,remark,status,return_time,returner,create_by,create_time,management_mode,set_label FROM engineering_die_usage WHERE die_id=? ORDER BY borrow_time DESC,usage_id DESC",dieId);
        if(rows.isEmpty())return rows;
        var ids=rows.stream().map(row->row.get("usage_id")).toList();
        var facts=jdbc.queryForList("SELECT return_id,usage_id,quantity,remark,operator,return_time FROM engineering_die_return WHERE usage_id IN ("+marks(ids.size())+") ORDER BY return_id",ids.toArray());
        for(var row:rows) {
            var returns=facts.stream().filter(f->Objects.equals(((Number)f.get("usage_id")).longValue(),((Number)row.get("usage_id")).longValue())).toList();
            int count=returns.stream().mapToInt(f->((Number)f.get("quantity")).intValue()).sum();
            if(row.get("return_time")!=null&&returns.isEmpty())count=((Number)row.get("quantity")).intValue(); //历史已归还记录不回填假流水
            row.put("returned_quantity",count);row.put("outstanding_quantity",((Number)row.get("quantity")).intValue()-count);row.put("returns",returns);
        }
        return rows;
    }

    private void attachUsage(List<Map<String,Object>> rows) {
        if(rows.isEmpty())return;
        List<Object> args=new ArrayList<>(rows.stream().map(r->r.get("die_id")).toList());
        String predicate=com.jjx.engineering.repository.EngineeringDieUsageRepository.UNRETURNED;
        String sql="SELECT usage_id,die_id,borrower,due_date,quantity FROM engineering_die_usage WHERE die_id IN ("+marks(args.size())+") AND "+predicate+" ORDER BY usage_id DESC";
        args.add(com.jjx.engineering.enums.EngineeringResourceEnums.DieUsageStatus.BORROWED.name());
        Map<Long,Map<String,Object>> usages=new HashMap<>();
        for(var usage:jdbc.queryForList(sql,args.toArray()))usages.putIfAbsent(((Number)usage.get("die_id")).longValue(),usage);
        Map<Long,Integer> returned=new HashMap<>();
        if(!usages.isEmpty()) {
            var usageIds=usages.values().stream().map(u->u.get("usage_id")).toList();
            for(var fact:jdbc.queryForList("SELECT usage_id,SUM(quantity) returned FROM engineering_die_return WHERE usage_id IN ("+marks(usageIds.size())+") GROUP BY usage_id",usageIds.toArray()))
                returned.put(((Number)fact.get("usage_id")).longValue(),((Number)fact.get("returned")).intValue());
        }
        for(var row:rows) {
            var usage=usages.get(((Number)row.get("die_id")).longValue());row.put("is_borrowed",usage!=null);
            row.put("borrowed_piece_count",usage==null?0:((Number)usage.get("quantity")).intValue()-returned.getOrDefault(((Number)usage.get("usage_id")).longValue(),0));
            row.put("current_borrower",usage==null?null:usage.get("borrower"));row.put("current_due_date",usage==null?null:usage.get("due_date"));
        }
    }
    private void attach(List<Map<String,Object>> rows) {
        if(rows.isEmpty())return;List<Object> ids=rows.stream().map(r->r.get("die_id")).toList();
        Map<Long,List<String>> models=new HashMap<>();
        Set<Long> effective=new HashSet<>();
        for(int from=0;from<ids.size();from+=400) {
            List<Object> part=ids.subList(from,Math.min(from+400,ids.size()));
            for(var r:jdbc.queryForList("SELECT resource_id,machine_model,product_id FROM engineering_resource_product_rel WHERE resource_type='DIE' AND is_active=1 AND resource_id IN ("+marks(part.size())+") ORDER BY machine_model",part.toArray())) {
                long dieId=((Number)r.get("resource_id")).longValue();
                if(r.get("machine_model")!=null)models.computeIfAbsent(dieId,k->new ArrayList<>()).add(String.valueOf(r.get("machine_model")));
                if(r.get("product_id")!=null)effective.add(dieId);
            }
        }
        for(var r:rows) { long dieId=((Number)r.get("die_id")).longValue(); List<String> list=models.getOrDefault(dieId,List.of());r.put("machine_models",list);r.put("product_refs",String.join("；",list));r.put("is_effective",effective.contains(dieId)); }
    }
    /** 刀模位置（dev-20261215-022）：按 location_id 单表批量 IN 取标准库位，返回码/名+序号；location 同步为展示串。 */
    private void attachLocations(List<Map<String,Object>> rows) {
        if(rows.isEmpty())return;
        List<Long> ids=new ArrayList<>();
        for(var row:rows){Object raw=row.get("location_id");if(raw instanceof Number n)ids.add(n.longValue());}
        Map<Long,Map<String,Object>> locations=new HashMap<>();
        for(int from=0;from<ids.size();from+=400) {
            List<Long> part=ids.subList(from,Math.min(from+400,ids.size()));
            if(part.isEmpty())continue;
            for(var r:jdbc.queryForList("SELECT location_id,location_code,location_name FROM inventory_storage_location WHERE location_id IN ("+marks(part.size())+")",part.toArray()))
                locations.put(((Number)r.get("location_id")).longValue(),r);
        }
        for(var row:rows) {
            Object raw=row.get("location_id");
            Map<String,Object> location=raw instanceof Number n?locations.get(n.longValue()):null;
            row.put("location_code",location==null?null:location.get("location_code"));
            row.put("location_name",location==null?null:location.get("location_name"));
            String name=location==null?null:Objects.toString(location.get("location_name"),null);
            if(name!=null&&!name.isBlank()) {
                Object slot=row.get("slot_no");
                row.put("location",slot instanceof Number n&&n.intValue()>=1&&n.intValue()<=99?name+"-"+n.intValue():name);
            }
        }
    }
    public List<Map<String,Object>> products(String type,long id) {
        List<Map<String,Object>> links=jdbc.queryForList("SELECT product_id,machine_model,purpose FROM engineering_resource_product_rel WHERE resource_type=? AND resource_id=? AND is_active=1 ORDER BY machine_model,product_id",type,id);
        List<Object> ids=links.stream().map(r->r.get("product_id")).filter(Objects::nonNull).distinct().toList();Map<Long,Map<String,Object>> products=new HashMap<>();
        if(!ids.isEmpty())for(var p:jdbc.queryForList("SELECT product_id,product_code,product_name FROM product WHERE product_id IN ("+marks(ids.size())+")",ids.toArray()))products.put(((Number)p.get("product_id")).longValue(),p);
        for(var r:links)if(r.get("product_id") instanceof Number n) {var p=products.get(n.longValue());if(p!=null)r.putAll(p);}
        return links;
    }
    public List<Map<String,Object>> byProduct(long product) {
        List<String> models=jdbc.queryForList("SELECT machine_model FROM product WHERE product_id=?",String.class,product);
        String model=models.isEmpty()?null:models.get(0);
        List<Long> ids=jdbc.queryForList("SELECT resource_id FROM engineering_resource_product_rel WHERE resource_type='DIE' AND is_active=1 AND (product_id=? OR machine_model=?)",Long.class,product,model);
        if(ids.isEmpty())return List.of();
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT die_id AS resourceId,die_no AS resourceNo,die_name AS resourceName,detail,specification,version,location,location_id,slot_no,status,purpose FROM engineering_die WHERE del_flag='0' AND die_id IN ("+marks(ids.size())+") ORDER BY die_no",ids.toArray());
        attachLocations(rows);
        return rows;
    }
    /** 编辑刀模时读取当前状态，用于判断 SCRAPPED/REPLACED 是否允许不填位置。 */
    public String dieStatus(long dieId) {
        List<String> values=jdbc.queryForList("SELECT status FROM engineering_die WHERE die_id=? AND del_flag='0'",String.class,dieId);
        if(values.isEmpty())throw new BusinessException("刀模不存在：" + dieId);
        return values.get(0);
    }
    private String marks(int n){return String.join(",",Collections.nCopies(n,"?"));}
}
