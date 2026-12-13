package com.jjx.engineering.printing.ink;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import java.util.*;

/** 读模型：位置扩展与主数据按PK JOIN展示；跨聚合批次按有索引的tank_no批量IN装配。 */
@Repository
@RequiredArgsConstructor
public class InkLocationQuery {
    private final JdbcTemplate jdbc;
    public List<Map<String,Object>> list(String keyword,boolean availableOnly) {
        var warehouses=jdbc.queryForList("SELECT warehouse_id,status FROM inventory_warehouse WHERE warehouse_code='WH-INK'");
        if(warehouses.isEmpty())return List.of();long warehouse=((Number)warehouses.getFirst().get("warehouse_id")).longValue();
        var nodes=jdbc.queryForList("SELECT location_id,parent_id,status FROM inventory_storage_location WHERE warehouse_id=?",warehouse);
        Map<Long,Map<String,Object>> index=new HashMap<>();nodes.forEach(n->index.put(((Number)n.get("location_id")).longValue(),n));
        var rows=jdbc.queryForList("""
            SELECT l.location_id AS locationId,l.location_code AS code,l.location_name AS name,l.parent_id AS parentId,l.status,
                   p.area,p.capacity
              FROM ink_location p JOIN inventory_storage_location l ON l.location_id=p.location_id
             WHERE l.warehouse_id=? ORDER BY l.sort_order,l.location_id
            """,warehouse);
        var codes=rows.stream().map(r->r.get("code").toString()).toList();
        Map<String,Map<String,Object>> batches=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if(!codes.isEmpty()) jdbc.queryForList("SELECT tank_no AS code,batch_id AS batchId,batch_no AS batchNo,color_no AS colorNo,remaining_grams AS remainingGrams,revision FROM ink_batch WHERE status=? AND tank_no IN ("+String.join(",",Collections.nCopies(codes.size(),"?"))+")",java.util.stream.Stream.concat(java.util.stream.Stream.of(InkBatchStatus.AVAILABLE.name()),codes.stream()).toArray()).forEach(b->batches.put(b.get("code").toString(),b));
        String kw=Objects.toString(keyword,"").trim().toUpperCase(Locale.ROOT);
        for(var row:rows) {
            boolean active=String.valueOf(com.jjx.common.enums.StatusEnum.NORMAL.getCode()).equals(warehouses.getFirst().get("status"));
            Long id=((Number)row.get("locationId")).longValue();var seen=new HashSet<Long>();
            while(id!=null) {var node=index.get(id);if(node==null || !seen.add(id) || !StorageLocationStatusEnum.NORMAL.getCode().equals(node.get("status"))){active=false;break;}
                id=node.get("parent_id")==null?null:((Number)node.get("parent_id")).longValue();}
            long locationId=((Number)row.get("locationId")).longValue();
            boolean leaf=nodes.stream().noneMatch(n->n.get("parent_id") instanceof Number p && p.longValue()==locationId);
            row.put("enabled",active && leaf);row.put("free",!batches.containsKey(row.get("code").toString()));
            row.putAll(batches.getOrDefault(row.get("code").toString(),Map.of()));
        }
        return rows.stream().filter(r->!availableOnly || Boolean.TRUE.equals(r.get("enabled")) && Boolean.TRUE.equals(r.get("free")))
                .filter(r->kw.isBlank() || List.of("code","name","area","batchNo","colorNo").stream().anyMatch(k->Objects.toString(r.get(k),"").toUpperCase(Locale.ROOT).contains(kw))).toList();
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
}
