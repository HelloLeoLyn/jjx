package com.jjx.engineering.printing.ink;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import java.util.*;

/** 读模型：位置扩展与主数据按PK JOIN展示；跨聚合批次按有索引的location_id批量IN装配。 */
@Repository
@RequiredArgsConstructor
public class InkLocationQuery {
    private final JdbcTemplate jdbc;
    public List<Map<String,Object>> list(String keyword,boolean availableOnly) {
        return list(keyword,availableOnly,null);
    }
    /** locationId 非空时只返回其子树内（含自身）的油墨位；子树从已加载的仓库节点索引推出，主表按主键 IN 过滤。 */
    public List<Map<String,Object>> list(String keyword,boolean availableOnly,Long locationId) {
        var warehouses=jdbc.queryForList("SELECT warehouse_id,status FROM inventory_warehouse WHERE warehouse_code='WH-INK'");
        if(warehouses.isEmpty())return List.of();long warehouse=((Number)warehouses.getFirst().get("warehouse_id")).longValue();
        boolean warehouseActive=String.valueOf(com.jjx.common.enums.StatusEnum.NORMAL.getCode()).equals(warehouses.getFirst().get("status"));
        var nodes=nodes(warehouse);
        Set<Long> subtree=null;
        if(locationId!=null) {
            subtree=descendantIds(locationId,nodes);
            if(subtree.isEmpty())return List.of();
        }
        var rowArgs=new ArrayList<Object>();rowArgs.add(warehouse);
        String rowSql="""
            SELECT l.location_id AS locationId,l.location_code AS code,l.location_name AS name,l.parent_id AS parentId,l.status,
                   p.area,p.capacity
              FROM ink_location p JOIN inventory_storage_location l ON l.location_id=p.location_id
             WHERE l.warehouse_id=?""";
        if(subtree!=null){rowSql+=" AND l.location_id IN ("+String.join(",",Collections.nCopies(subtree.size(),"?"))+")";rowArgs.addAll(subtree);}
        rowSql+=" ORDER BY l.sort_order,l.location_id";
        var rows=jdbc.queryForList(rowSql,rowArgs.toArray());
        var ids=rows.stream().map(r->((Number)r.get("locationId")).longValue()).toList();
        Map<Long,Map<String,Object>> batches=new HashMap<>();
        if(!ids.isEmpty()) {
            var batchArgs=new ArrayList<Object>();batchArgs.add(InkBatchStatus.AVAILABLE.name());batchArgs.addAll(ids);
            jdbc.queryForList("SELECT location_id AS locationId,batch_id AS batchId,batch_no AS batchNo,color_no AS colorNo,remaining_grams AS remainingGrams,revision FROM ink_batch WHERE status=? AND location_id IN ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")",batchArgs.toArray())
                    .forEach(b->batches.put(((Number)b.get("locationId")).longValue(),b));
        }
        String kw=Objects.toString(keyword,"").trim().toUpperCase(Locale.ROOT);
        for(var row:rows) {
            long rowLocationId=((Number)row.get("locationId")).longValue();
            boolean active=warehouseActive&&enabledAncestors(rowLocationId,nodes);
            boolean leaf=nodes.values().stream().noneMatch(n->n.get("parent_id") instanceof Number p && p.longValue()==rowLocationId);
            row.put("enabled",active && leaf);row.put("free",!batches.containsKey(rowLocationId));
            row.putAll(batches.getOrDefault(rowLocationId,Map.of()));
        }
        return rows.stream().filter(r->!availableOnly || Boolean.TRUE.equals(r.get("enabled")) && Boolean.TRUE.equals(r.get("free")))
                .filter(r->kw.isBlank() || List.of("code","name","area","batchNo","colorNo").stream().anyMatch(k->Objects.toString(r.get(k),"").toUpperCase(Locale.ROOT).contains(kw))).toList();
    }
    /** 选择器回显：返回已登记油墨位（含区域/占用等展示字段）。 */
    public Map<String,Object> detail(long locationId) {
        return list(null,false).stream().filter(r->r.get("locationId") instanceof Number id && id.longValue()==locationId).findFirst().orElse(null);
    }
    /** 新增油墨位：WH-INK 复用现有末级库位，排除已登记为油墨位的行。 */
    public List<Map<String,Object>> candidateLeaves(String keyword,Integer limit) {
        var warehouses=jdbc.queryForList("SELECT warehouse_id,status FROM inventory_warehouse WHERE warehouse_code='WH-INK'");
        if(warehouses.isEmpty() || !String.valueOf(com.jjx.common.enums.StatusEnum.NORMAL.getCode()).equals(warehouses.getFirst().get("status")))
            return List.of();
        long warehouse=((Number)warehouses.getFirst().get("warehouse_id")).longValue();
        var nodes=nodes(warehouse);
        var parentIds=new HashSet<Long>();
        nodes.values().forEach(n->{if(n.get("parent_id") instanceof Number p) parentIds.add(p.longValue());});
        var registered=new HashSet<Long>(jdbc.queryForList("SELECT location_id FROM ink_location",Long.class));
        int size=limit==null?50:Math.max(1,Math.min(limit,200));
        String text=Objects.toString(keyword,"").trim();
        String needle=text.isEmpty()?null:text.toLowerCase(Locale.ROOT);
        var result=new ArrayList<Map<String,Object>>();
        for(var node:nodes.values()) {
            long id=((Number)node.get("location_id")).longValue();
            if(!StorageLocationStatusEnum.NORMAL.getCode().equals(node.get("status")) || parentIds.contains(id) || registered.contains(id)) continue;
            if(!enabledAncestors(id,nodes)) continue;
            String code=Objects.toString(node.get("location_code"),""),name=Objects.toString(node.get("location_name"),"");
            if(needle!=null && !code.toLowerCase(Locale.ROOT).contains(needle) && !name.toLowerCase(Locale.ROOT).contains(needle)) continue;
            result.add(ref(id,code,name));
            if(result.size()>=size) break;
        }
        return result;
    }
    /** 已选库位回显（仅 WH-INK 内，不限是否已登记）。 */
    public Map<String,Object> leaf(long locationId) {
        var rows=jdbc.queryForList("""
            SELECT l.location_id AS locationId,l.location_code AS locationCode,l.location_name AS locationName,l.status
              FROM inventory_storage_location l JOIN inventory_warehouse w ON w.warehouse_id=l.warehouse_id AND w.warehouse_code='WH-INK'
             WHERE l.location_id=?
            """,locationId);
        return rows.isEmpty()?null:rows.getFirst();
    }
    public List<Map<String,Object>> history(long batchId) {
        return jdbc.queryForList("SELECT move_id AS moveId,batch_id AS batchId,from_code AS fromCode,to_code AS toCode,operator,reason,move_time AS moveTime FROM ink_location_move WHERE batch_id=? ORDER BY move_id DESC LIMIT 200",batchId);
    }
    public List<Map<String,Object>> historyAt(String code) {
        long id=new InkLocationRepository(jdbc).known(code).id();
        return jdbc.queryForList("SELECT move_id AS moveId,batch_id AS batchId,from_code AS fromCode,to_code AS toCode,operator,reason,move_time AS moveTime FROM ink_location_move WHERE from_location_id=? OR to_location_id=? ORDER BY move_id DESC LIMIT 200",id,id);
    }
    public List<Map<String,Object>> legacy() {
        return jdbc.queryForList("SELECT b.batch_id AS batchId,b.batch_no AS batchNo,b.tank_no AS legacyText,b.status,b.revision FROM ink_batch b WHERE NOT EXISTS (SELECT 1 FROM inventory_storage_location l JOIN ink_location p ON p.location_id=l.location_id WHERE l.location_code=b.tank_no) ORDER BY b.batch_id LIMIT 200");
    }
    private Map<Long,Map<String,Object>> nodes(long warehouse) {
        var result=new LinkedHashMap<Long,Map<String,Object>>();
        jdbc.queryForList("SELECT location_id,parent_id,location_code,location_name,status FROM inventory_storage_location WHERE warehouse_id=? ORDER BY sort_order,location_id",warehouse)
                .forEach(node->result.put(((Number)node.get("location_id")).longValue(),node));
        return result;
    }
    /** 从已加载的仓库节点索引递归收集子树（含选中节点自身），环路安全。 */
    private static Set<Long> descendantIds(long rootId,Map<Long,Map<String,Object>> nodes) {
        if(!nodes.containsKey(rootId))return Set.of();
        Map<Long,List<Long>> childrenByParent=new HashMap<>();
        for(var entry:nodes.entrySet()) {
            Object parent=entry.getValue().get("parent_id");
            if(parent instanceof Number p) childrenByParent.computeIfAbsent(p.longValue(),key->new ArrayList<>()).add(entry.getKey());
        }
        Set<Long> result=new LinkedHashSet<>();
        var queue=new ArrayDeque<Long>();queue.add(rootId);
        while(!queue.isEmpty()) {
            long id=queue.poll();
            if(!result.add(id))continue;
            queue.addAll(childrenByParent.getOrDefault(id,List.of()));
        }
        return result;
    }
    private static boolean enabledAncestors(long locationId,Map<Long,Map<String,Object>> index) {
        var visited=new HashSet<Long>();Long id=locationId;
        while(id!=null) {
            if(!visited.add(id)) return false;
            var node=index.get(id);
            if(node==null || !StorageLocationStatusEnum.NORMAL.getCode().equals(node.get("status"))) return false;
            id=node.get("parent_id") instanceof Number parent?parent.longValue():null;
        }
        return true;
    }
    private static Map<String,Object> ref(long id,String code,String name) {
        var value=new LinkedHashMap<String,Object>();
        value.put("locationId",id);value.put("locationCode",code);value.put("locationName",name);value.put("status",StorageLocationStatusEnum.NORMAL.getCode());
        return value;
    }
}
