package com.jjx.engineering.query;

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
        StringBuilder sql=new StringBuilder();
        if(keyword!=null&&!keyword.isBlank()) {
            sql.append(" AND (d.die_no LIKE ? OR d.die_name LIKE ? OR d.purpose LIKE ? OR d.location LIKE ? OR d.remark LIKE ? OR d.detail LIKE ? OR EXISTS (SELECT 1 FROM engineering_resource_product_rel m WHERE m.resource_type='DIE' AND m.resource_id=d.die_id AND m.is_active=1 AND m.machine_model LIKE ?))");
            for(int i=0;i<7;i++)args.add("%"+keyword.trim()+"%");
        }
        if(status!=null&&!status.isBlank()) {com.jjx.engineering.enums.EngineeringResourceEnums.DieStatus.valueOf(status);sql.append(" AND d.status=?");args.add(status);}
        if(Boolean.TRUE.equals(borrowed)) {sql.append(" AND EXISTS (SELECT 1 FROM engineering_die_usage WHERE die_id=d.die_id AND "+com.jjx.engineering.repository.EngineeringDieUsageRepository.UNRETURNED+")");args.add(com.jjx.engineering.enums.EngineeringResourceEnums.DieUsageStatus.BORROWED.name());}
        // 有效刀模=已关联已建档产品；只有机种号的为待关联（dev-20261205-020）。
        if(effective!=null)sql.append(effective?" AND EXISTS (SELECT 1 FROM engineering_resource_product_rel e WHERE e.resource_type='DIE' AND e.resource_id=d.die_id AND e.is_active=1 AND e.product_id IS NOT NULL)":" AND NOT EXISTS (SELECT 1 FROM engineering_resource_product_rel e WHERE e.resource_type='DIE' AND e.resource_id=d.die_id AND e.is_active=1 AND e.product_id IS NOT NULL)");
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
        if(limit!=null)attachUsage(rows);return rows;
    }
    private void attachUsage(List<Map<String,Object>> rows) {
        if(rows.isEmpty())return;
        List<Object> args=new ArrayList<>(rows.stream().map(r->r.get("die_id")).toList());
        String predicate=com.jjx.engineering.repository.EngineeringDieUsageRepository.UNRETURNED;
        String sql="SELECT usage_id,die_id,borrower,due_date FROM engineering_die_usage WHERE die_id IN ("+marks(args.size())+") AND "+predicate+" ORDER BY usage_id DESC";
        args.add(com.jjx.engineering.enums.EngineeringResourceEnums.DieUsageStatus.BORROWED.name());
        Map<Long,Map<String,Object>> usages=new HashMap<>();
        for(var usage:jdbc.queryForList(sql,args.toArray()))usages.putIfAbsent(((Number)usage.get("die_id")).longValue(),usage);
        for(var row:rows) {
            var usage=usages.get(((Number)row.get("die_id")).longValue());row.put("is_borrowed",usage!=null);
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
        return jdbc.queryForList("SELECT die_id AS resourceId,die_no AS resourceNo,die_name AS resourceName,detail,specification,version,location,status,purpose FROM engineering_die WHERE del_flag='0' AND die_id IN ("+marks(ids.size())+") ORDER BY die_no",ids.toArray());
    }
    private String marks(int n){return String.join(",",Collections.nCopies(n,"?"));}
}
