package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.enums.StorageLocationStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 读模型：位置扩展与主数据按PK JOIN展示；跨聚合批次按有索引的location_id批量IN装配。 */
@Repository
@RequiredArgsConstructor
public class InkLocationQuery {
    private final JdbcTemplate jdbc;
    /** 小格号业务上限（与刀模/库存口径一致）。 */
    public static final int MAX_SLOT = 99;
    private static final int DEFAULT_LIMIT = 200;
    private static final int MAX_LIMIT = 200;
    private record SearchResult(List<Map<String,Object>> records,long total,long freeCount) {}

    public List<Map<String,Object>> list(String keyword,boolean availableOnly) {
        return list(keyword,availableOnly,null);
    }
    /** 兼容旧调用：关键字与空闲过滤已下推 SQL，默认最多返回 200 条。 */
    public List<Map<String,Object>> list(String keyword,boolean availableOnly,Long locationId) {
        return search(keyword,availableOnly,locationId,null,0,DEFAULT_LIMIT).records();
    }
    /** 选择器/位置页入口：返回 records/total/freeCount，记录数受 limit 限制。 */
    public Map<String,Object> page(String keyword,boolean availableOnly,Long locationId,Integer limit) {
        return page(keyword,availableOnly,locationId,limit,0);
    }
    /** 选择器分页入口：offset 下推 SQL，total/freeCount 仍为过滤后的全量计数。 */
    public Map<String,Object> page(String keyword,boolean availableOnly,Long locationId,Integer limit,Integer offset) {
        int size=limit==null?DEFAULT_LIMIT:Math.max(1,Math.min(limit,MAX_LIMIT));
        int start=offset==null?0:Math.max(0,offset);
        var result=search(keyword,availableOnly,locationId,null,start,size);
        var value=new LinkedHashMap<String,Object>();
        value.put("records",result.records());value.put("total",result.total());value.put("freeCount",result.freeCount());
        return value;
    }
    /** 调配位置选择器：WH-INK 启用末级库位（含已登记/未登记），关键字匹配编码/名称，offset 分页。 */
    public Map<String,Object> selectableLeaves(String keyword,Integer limit,Integer offset) {
        var warehouses=jdbc.queryForList("SELECT warehouse_id,status FROM inventory_warehouse WHERE warehouse_code='WH-INK'");
        if(warehouses.isEmpty() || !String.valueOf(com.jjx.common.enums.StatusEnum.NORMAL.getCode()).equals(warehouses.getFirst().get("status")))
            return leavesPage(List.of(),0);
        long warehouse=((Number)warehouses.getFirst().get("warehouse_id")).longValue();
        var nodes=nodes(warehouse);
        var parentIds=new HashSet<Long>();
        nodes.values().forEach(n->{if(n.get("parent_id") instanceof Number p) parentIds.add(p.longValue());});
        String text=Objects.toString(keyword,"").trim();
        String needle=text.isEmpty()?null:text.toLowerCase(Locale.ROOT);
        var matched=new ArrayList<Map<String,Object>>();
        for(var node:nodes.values()) {
            long id=((Number)node.get("location_id")).longValue();
            if(!StorageLocationStatusEnum.NORMAL.getCode().equals(node.get("status")) || parentIds.contains(id)) continue;
            if(!enabledAncestors(id,nodes)) continue;
            String code=Objects.toString(node.get("location_code"),""),name=Objects.toString(node.get("location_name"),"");
            if(needle!=null && !code.toLowerCase(Locale.ROOT).contains(needle) && !name.toLowerCase(Locale.ROOT).contains(needle)) continue;
            matched.add(ref(id,code,name));
        }
        int size=limit==null?10:Math.max(1,Math.min(limit,200));
        int start=offset==null?0:Math.max(0,offset);
        int from=Math.min(start,matched.size()),to=Math.min(from+size,matched.size());
        return leavesPage(new ArrayList<>(matched.subList(from,to)),matched.size());
    }
    private static Map<String,Object> leavesPage(List<Map<String,Object>> records,int total) {
        var value=new LinkedHashMap<String,Object>();
        value.put("records",records);value.put("total",total);return value;
    }
    /** 选择器回显：返回已登记油墨位（含区域/占用等展示字段）。 */
    public Map<String,Object> detail(long locationId) {
        var rows=search(null,false,null,locationId,0,1).records();
        return rows.isEmpty()?null:rows.getFirst();
    }
    /** 指定位置已占/空闲序号：整格占用时无空闲；excludeBatchId 用于编辑当前批次时排除自身。 */
    public Map<String,Object> slots(long locationId,Long excludeBatchId) {
        var rows=jdbc.queryForList("""
            SELECT l.location_id AS locationId,l.location_code AS locationCode,COALESCE(p.capacity,99) AS capacity
              FROM inventory_storage_location l
              JOIN inventory_warehouse w ON w.warehouse_id=l.warehouse_id AND w.warehouse_code='WH-INK'
              LEFT JOIN ink_location p ON p.location_id=l.location_id
             WHERE l.location_id=?
            """,locationId);
        if(rows.isEmpty()) throw new BusinessException(404,"油墨位置不存在");
        var row=rows.getFirst();
        var args=new ArrayList<Object>();args.add(InkBatchStatus.AVAILABLE.name());args.add(locationId);
        String sql="SELECT slot_no FROM ink_batch WHERE status=? AND location_id=?";
        if(excludeBatchId!=null){sql+=" AND batch_id<>?";args.add(excludeBatchId);}
        sql+=" ORDER BY slot_no,batch_id";
        var slots=jdbc.queryForList(sql,Integer.class,args.toArray());
        boolean whole=false;var occupied=new TreeSet<Integer>();
        for(Integer slot:slots) {
            if(slot==null) whole=true;
            else if(slot>=1 && slot<=MAX_SLOT) occupied.add(slot);
        }
        var free=new ArrayList<Integer>();
        if(!whole) for(int i=1;i<=MAX_SLOT;i++) if(!occupied.contains(i)) free.add(i);
        var value=new LinkedHashMap<String,Object>();
        value.put("locationId",((Number)row.get("locationId")).longValue());
        value.put("locationCode",row.get("locationCode"));
        value.put("capacity",row.get("capacity"));
        value.put("maxSlot",MAX_SLOT);
        value.put("wholeOccupied",whole);
        value.put("occupiedSlots",new ArrayList<>(occupied));
        value.put("freeSlots",free);
        value.put("freeSlotCount",free.size());
        return value;
    }

    private SearchResult search(String keyword,boolean availableOnly,Long subtreeId,Long exactId,Integer offset,Integer limit) {
        var warehouses=jdbc.queryForList("SELECT warehouse_id,status FROM inventory_warehouse WHERE warehouse_code='WH-INK'");
        if(warehouses.isEmpty()) return new SearchResult(List.of(),0,0);
        long warehouse=((Number)warehouses.getFirst().get("warehouse_id")).longValue();
        boolean warehouseActive=String.valueOf(com.jjx.common.enums.StatusEnum.NORMAL.getCode()).equals(warehouses.getFirst().get("status"));
        var nodes=nodes(warehouse);
        Set<Long> subtree=null;
        if(subtreeId!=null) {
            subtree=descendantIds(subtreeId,nodes);
            if(subtree.isEmpty()) return new SearchResult(List.of(),0,0);
        }
        Set<Long> enabledLeafIds=new LinkedHashSet<>();
        if(warehouseActive) {
            var parentIds=new HashSet<Long>();
            nodes.values().forEach(n->{if(n.get("parent_id") instanceof Number p) parentIds.add(p.longValue());});
            for(var entry:nodes.entrySet()) {
                long id=entry.getKey();
                if(!parentIds.contains(id) && enabledAncestors(id,nodes)) enabledLeafIds.add(id);
            }
        }
        String kw=Objects.toString(keyword,"").trim();
        String pattern=likePattern(kw);
        String agg="""
            LEFT JOIN (
              SELECT location_id AS batchLocationId,
                     SUM(CASE WHEN slot_no IS NULL THEN 1 ELSE 0 END) AS whole_count,
                     COUNT(DISTINCT CASE WHEN slot_no IS NOT NULL THEN slot_no END) AS slot_count,
                     MAX(CASE WHEN batch_no LIKE ? OR color_no LIKE ? THEN 1 ELSE 0 END) AS batch_match
                FROM ink_batch
               WHERE status='AVAILABLE'
               GROUP BY location_id
            ) agg ON agg.batchLocationId=l.location_id
            """;
        var args=new ArrayList<Object>();args.add(pattern);args.add(pattern);
        var where=new StringBuilder(" WHERE l.warehouse_id=?");
        args.add(warehouse);
        if(exactId!=null){where.append(" AND l.location_id=?");args.add(exactId);}
        if(subtree!=null){where.append(" AND l.location_id IN (").append(marks(subtree.size())).append(")");args.addAll(subtree);}
        if(!kw.isEmpty()) {
            where.append(" AND (l.location_code LIKE ? OR l.location_name LIKE ? OR p.area LIKE ? OR COALESCE(agg.batch_match,0)=1)");
            args.add(pattern);args.add(pattern);args.add(pattern);
        }
        String inner="""
            SELECT l.location_id AS locationId,l.location_code AS code,l.location_name AS name,l.parent_id AS parentId,l.status,
                   p.area AS area,p.capacity AS capacity,l.sort_order AS sortOrder,
                   agg.whole_count AS wholeCount,agg.slot_count AS slotCount
              FROM ink_location p
              JOIN inventory_storage_location l ON l.location_id=p.location_id
            """+agg+where;
        String freePredicate="COALESCE(t.wholeCount,0)=0 AND COALESCE(t.slotCount,0)<"+MAX_SLOT;
        long total;long freeCount;
        if(availableOnly) {
            if(enabledLeafIds.isEmpty()) return new SearchResult(List.of(),0,0);
            var countArgs=new ArrayList<>(args);countArgs.addAll(enabledLeafIds);
            String countSql="SELECT COUNT(*) FROM ("+inner+") t WHERE t.locationId IN ("+marks(enabledLeafIds.size())+") AND "+freePredicate;
            Long count=jdbc.queryForObject(countSql,Long.class,countArgs.toArray());
            total=count==null?0:count;freeCount=total;
        } else {
            var totalArgs=new ArrayList<>(args);
            Long count=jdbc.queryForObject("SELECT COUNT(*) FROM ("+inner+") t",Long.class,totalArgs.toArray());
            total=count==null?0:count;
            if(enabledLeafIds.isEmpty()) {
                freeCount=0;
            } else {
                var freeArgs=new ArrayList<>(args);freeArgs.addAll(enabledLeafIds);
                Long free=jdbc.queryForObject("SELECT COUNT(*) FROM ("+inner+") t WHERE t.locationId IN ("+marks(enabledLeafIds.size())+") AND "+freePredicate,Long.class,freeArgs.toArray());
                freeCount=free==null?0:free;
            }
        }
        String outerWhere=availableOnly?" WHERE t.locationId IN ("+marks(enabledLeafIds.size())+") AND "+freePredicate:"";
        var dataArgs=new ArrayList<>(args);
        if(availableOnly) dataArgs.addAll(enabledLeafIds);
        dataArgs.add(limit);dataArgs.add(offset);
        String dataSql="SELECT t.* FROM ("+inner+") t"+outerWhere+" ORDER BY t.sortOrder,t.locationId LIMIT ? OFFSET ?";
        var rows=jdbc.queryForList(dataSql,dataArgs.toArray());
        if(rows.isEmpty()) return new SearchResult(List.of(),total,freeCount);
        var ids=rows.stream().map(r->((Number)r.get("locationId")).longValue()).toList();
        Map<Long,List<Map<String,Object>>> batchesByLocation=new HashMap<>();
        var batchArgs=new ArrayList<Object>();batchArgs.add(InkBatchStatus.AVAILABLE.name());batchArgs.addAll(ids);
        jdbc.queryForList("SELECT location_id AS locationId,batch_id AS batchId,batch_no AS batchNo,color_no AS colorNo,remaining_grams AS remainingGrams,revision,slot_no AS slotNo FROM ink_batch WHERE status=? AND location_id IN ("+marks(ids.size())+") ORDER BY slot_no,batch_id",batchArgs.toArray())
                .forEach(b->batchesByLocation.computeIfAbsent(((Number)b.get("locationId")).longValue(),k->new ArrayList<>()).add(b));
        for(var row:rows) {
            long id=((Number)row.get("locationId")).longValue();
            row.remove("wholeCount");row.remove("slotCount");row.remove("sortOrder");
            var batches=batchesByLocation.getOrDefault(id,List.of());
            var occupiedSlots=new TreeSet<Integer>();
            boolean wholeOccupied=false;
            for(var batch:batches) {
                Object slot=batch.get("slotNo");
                if(slot==null) wholeOccupied=true;
                else occupiedSlots.add(((Number)slot).intValue());
            }
            int freeSlotCount=wholeOccupied?0:Math.max(0,MAX_SLOT-occupiedSlots.size());
            row.put("enabled",warehouseActive && enabledLeafIds.contains(id));
            row.put("free",freeSlotCount>0);
            row.put("wholeOccupied",wholeOccupied);
            row.put("occupiedSlots",new ArrayList<>(occupiedSlots));
            row.put("freeSlotCount",freeSlotCount);
            row.put("batches",batches);
            if(!batches.isEmpty()) {
                var first=batches.getFirst();
                row.put("batchId",first.get("batchId"));row.put("batchNo",first.get("batchNo"));row.put("colorNo",first.get("colorNo"));
                row.put("remainingGrams",first.get("remainingGrams"));row.put("revision",first.get("revision"));row.put("slotNo",first.get("slotNo"));
            }
        }
        return new SearchResult(rows,total,freeCount);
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
        return jdbc.queryForList("SELECT move_id AS moveId,batch_id AS batchId,from_code AS fromCode,to_code AS toCode,from_slot AS fromSlot,to_slot AS toSlot,operator,reason,move_time AS moveTime FROM ink_location_move WHERE batch_id=? ORDER BY move_id DESC LIMIT 200",batchId);
    }
    public List<Map<String,Object>> historyAt(String code) {
        long id=new InkLocationRepository(jdbc).known(code).id();
        return jdbc.queryForList("SELECT move_id AS moveId,batch_id AS batchId,from_code AS fromCode,to_code AS toCode,from_slot AS fromSlot,to_slot AS toSlot,operator,reason,move_time AS moveTime FROM ink_location_move WHERE from_location_id=? OR to_location_id=? ORDER BY move_id DESC LIMIT 200",id,id);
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
    private static String likePattern(String text) {
        return "%"+text.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
    }
    private static String marks(int size) {
        return String.join(",",Collections.nCopies(size,"?"));
    }
}
