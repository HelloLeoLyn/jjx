package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/** 读模型：单表查询、跨聚合批量 IN；color/status/remaining 使用复合索引，product_id 使用 idx_ink_batch_product。 */
@Repository
@RequiredArgsConstructor
public class InkBatchQuery {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public Map<String,Object> list(String keyword,String colorNo,boolean available,Long productId,int page,int size) {
        var args=new ArrayList<Object>();
        String where=" WHERE 1=1";
        if(keyword!=null&&!keyword.isBlank()) { where+=" AND (tank_no LIKE ? OR color_no LIKE ?)";args.add("%"+keyword.trim()+"%");args.add("%"+keyword.trim()+"%"); }
        if(colorNo!=null&&!colorNo.isBlank()) {where+=" AND color_no=?";args.add(InkBatchService.color(colorNo));}
        if(available) {where+=" AND status=? AND remaining_grams>0";args.add(InkBatchStatus.AVAILABLE.name());}
        if(productId!=null&&productId>0) {where+=" AND product_id=?";args.add(productId);}
        Long total=jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch"+where,Long.class,args.toArray());
        args.add(size);args.add((page-1)*size);
        var records=jdbc.query("SELECT batch_id,revision,content_json,tank_no,color_no,status,remaining_grams,product_id,source_type,source_id,source_no,source_process,batch_no,location_id,slot_no FROM ink_batch"+where+" ORDER BY batch_id DESC LIMIT ? OFFSET ?",
            (rs,n)-> read(rs),args.toArray());
        records.forEach(value->value.remove("history"));
        fillProductSnapshots(records);
        return Map.of("records",records,"total",total==null?0:total);
    }

    public ObjectNode detail(long id) {
        var rows=jdbc.query("SELECT batch_id,revision,content_json,tank_no,color_no,status,remaining_grams,product_id,source_type,source_id,source_no,source_process,batch_no,location_id,slot_no FROM ink_batch WHERE batch_id=?",(rs,n)->read(rs),id);
        if(rows.isEmpty()) throw new BusinessException(404,"油墨调配记录不存在");
        var value=rows.getFirst();var materials=json.createArrayNode();
        jdbc.query("SELECT material_id,material_name,weight_grams FROM ink_batch_material WHERE batch_id=? ORDER BY line_no",rs->{var item=materials.addObject();if(rs.getObject(1)!=null)item.put("materialId",rs.getLong(1));item.put("name",rs.getString(2));item.put("weight",rs.getBigDecimal(3));},id);
        InkBatchRecipe.enrich(value,materials);
        fillProductSnapshots(java.util.List.of(value));
        return value;
    }

    /** 打印读模型：按产品索引查调配记录，再批量 IN 读取原料，不逐罐回表。 */
    public List<ObjectNode> printRecords(long productId) {
        var records=jdbc.query("SELECT batch_id,revision,content_json,tank_no,color_no,status,remaining_grams,product_id,source_type,source_id,source_no,source_process,batch_no,location_id,slot_no FROM ink_batch WHERE product_id=? ORDER BY batch_id",
            (rs,n)->read(rs),productId);
        if(records.isEmpty()) return records;
        var materials=new HashMap<Long,ArrayNode>();
        var ids=new ArrayList<Object>();
        for(var record:records) {
            long id=record.path("batchId").asLong();
            ids.add(id);
            materials.put(id,json.createArrayNode());
        }
        jdbc.query("SELECT batch_id,material_id,material_name,weight_grams FROM ink_batch_material WHERE batch_id IN ("+marks(ids.size())+") ORDER BY batch_id,line_no",
            rs->{
                var item=materials.get(rs.getLong(1)).addObject();
                if(rs.getObject(2)!=null) item.put("materialId",rs.getLong(2));
                item.put("name",rs.getString(3));
                item.put("weight",rs.getBigDecimal(4));
            },ids.toArray());
        for(var record:records) InkBatchRecipe.enrich(record,materials.get(record.path("batchId").asLong()));
        fillProductSnapshots(records);
        return records;
    }

    /** 存量兜底：当前月份已有单号的最大流水+1；空表返回 0，交由编号规则从 1 起。 */
    public long nextBatchSequenceFloor(String prefix) {
        Long max=jdbc.queryForObject("SELECT MAX(CAST(SUBSTRING_INDEX(batch_no,'-',-1) AS UNSIGNED)) FROM ink_batch WHERE batch_no LIKE ?",Long.class,prefix+"%");
        return max==null?0L:max+1;
    }

    /** 最近使用的油墨位置：只查主表，按最近一次调配倒序。 */
    public java.util.List<String> recentLocations(int limit) {
        return jdbc.queryForList("SELECT tank_no FROM ink_batch GROUP BY tank_no ORDER BY MAX(batch_id) DESC LIMIT ?",String.class,Math.max(1,Math.min(50,limit)));
    }

    /** 单个产品名（机种快照用，单表查询）。 */
    public String productName(long productId) {
        var rows = jdbc.queryForList("SELECT product_name FROM product WHERE product_id=?", String.class, productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 产品机种号（单表查询）：调配未填机种时用它兜底，不再用产品名称。 */
    public String machineModel(long productId) {
        var rows = jdbc.queryForList("SELECT machine_model FROM product WHERE product_id=?", String.class, productId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /** 产品名与机种批量补齐（单表 IN，不跨聚合 JOIN）：机种为空时回填产品当前机种 machine_model，不再回填产品名称。 */
    void fillProductSnapshots(java.util.List<com.fasterxml.jackson.databind.node.ObjectNode> values) {
        java.util.Set<Long> ids = new java.util.LinkedHashSet<>();
        for (var value : values) if (value.hasNonNull("productId")) ids.add(value.path("productId").asLong());
        if (ids.isEmpty()) return;
        java.util.Map<Long,String> names = new java.util.HashMap<>();
        java.util.Map<Long,String> machineModels = new java.util.HashMap<>();
        jdbc.query("SELECT product_id,product_name,machine_model FROM product WHERE product_id IN ("+marks(ids.size())+")",
                rs->{names.put(rs.getLong(1),rs.getString(2));machineModels.put(rs.getLong(1),rs.getString(3));},ids.toArray());
        for (var value : values) {
            if (!value.hasNonNull("productId")) continue;
            long productId = value.path("productId").asLong();
            String name = names.get(productId);
            if (name != null) value.put("productName", name);
            if (!value.hasNonNull("machineType") || value.path("machineType").asText().isBlank()) {
                String machineModel = machineModels.get(productId);
                value.put("machineType", machineModel == null ? "" : machineModel);
            }
        }
    }

    public Map<String,Integer> available(Collection<String> colors) {
        if(colors.isEmpty()) return Map.of();
        var args=new ArrayList<Object>();args.add(InkBatchStatus.AVAILABLE.name());args.addAll(colors);
        var result=new HashMap<String,Integer>();
        jdbc.query("SELECT color_no,COUNT(*) FROM ink_batch WHERE status=? AND remaining_grams>0 AND color_no IN ("+marks(colors.size())+") GROUP BY color_no",
            rs->{result.put(InkBatchService.color(rs.getString(1)),rs.getInt(2));},args.toArray());
        return result;
    }

    public Map<Long,String> materialNames(Collection<Long> ids) {
        if(ids.isEmpty()) return Map.of();
        var found=new HashMap<Long,String>();
        var args=new ArrayList<Object>(ids);args.add(com.jjx.common.enums.StatusEnum.NORMAL.getCode());
        jdbc.query("SELECT material_id,material_name FROM inventory_material WHERE material_id IN ("+marks(ids.size())+") AND status=?",
            rs->{found.put(rs.getLong(1),rs.getString(2));},args.toArray());
        return found;
    }

    public String orderSnapshot(long orderId) {
        var versions=jdbc.queryForList("SELECT work_spec_version_id FROM production_order WHERE order_id=?",Long.class,orderId);
        if(versions.isEmpty()) throw new BusinessException(404,"工单不存在");
        if(versions.getFirst()==null) return null;
        var snapshots=jdbc.queryForList("SELECT snapshot_json FROM product_work_spec_item WHERE spec_version_id=? AND resource_type='DOCSET_JSON'",String.class,versions.getFirst());
        return snapshots.size()==1?snapshots.getFirst():null;
    }

    /** 产品预检读模型：产品当前路线→印刷行→网版来源，单表批量IN组装，无跨聚合JOIN。 */
    public ObjectNode productRouting(long productId) {
        var products=jdbc.queryForList("SELECT current_route_id FROM product WHERE product_id=?",Long.class,productId);
        if(products.isEmpty()) throw new BusinessException(404,"产品不存在");
        Long routeId=products.getFirst();
        if(routeId==null) throw new BusinessException("产品未绑定当前工艺路线，油墨需求未核验");
        var route=jdbc.queryForList("SELECT routing_id FROM engineering_routing WHERE routing_id=?",Long.class,routeId);
        if(route.isEmpty()) throw new BusinessException("产品当前工艺路线不存在，油墨需求未核验");
        var rows=jdbc.queryForList("""
            SELECT detail_id AS itemId, process_name AS processName, major_category AS majorCategory,
                   print_requirements AS printRequirements,film_style_json AS filmStyleJson,default_plate_id AS plateId
            FROM engineering_routing_item WHERE routing_id=? AND major_category='PRINT'
            ORDER BY workflow_seq,process_order,detail_id
            """,routeId);
        Set<Long> plateIds=new LinkedHashSet<>();
        for(var row:rows) if(row.get("plateId") instanceof Number id) plateIds.add(id.longValue());
        Map<Long,Object> sources=new HashMap<>();
        if(!plateIds.isEmpty()) for(var plate:jdbc.queryForList("SELECT plate_id,sources_json FROM engineering_screen_plate WHERE plate_id IN ("+marks(plateIds.size())+")",plateIds.toArray()))
            sources.put(((Number)plate.get("plate_id")).longValue(),plate.get("sources_json"));
        ObjectNode result=json.createObjectNode();var items=result.putArray("items");
        for(var row:rows) {
            ObjectNode item=json.valueToTree(row);
            if(row.get("plateId") instanceof Number id && sources.get(id.longValue())!=null) item.set("plateSources",readJson(sources.get(id.longValue())));
            items.add(item);
        }
        return result;
    }

    private com.fasterxml.jackson.databind.JsonNode readJson(Object raw) {
        try { return json.readTree(raw.toString()); }
        catch(com.fasterxml.jackson.core.JsonProcessingException error) { throw new BusinessException("产品工艺路线的印刷来源格式无效，油墨需求未核验"); }
    }

    private static String marks(int size) { return String.join(",",Collections.nCopies(size,"?")); }
    private ObjectNode read(java.sql.ResultSet rs) throws java.sql.SQLException {
        var value=parse(rs.getString(3));value.put("batchId",rs.getLong(1));value.put("revision",rs.getInt(2));value.put("tankNo",rs.getString(4));value.put("colorNo",rs.getString(5));value.put("status",rs.getString(6));value.put("remainingGrams",rs.getBigDecimal(7));if(rs.getString(13)!=null)value.put("batchNo",rs.getString(13));if(rs.getObject(14)!=null)value.put("locationId",rs.getLong(14));if(rs.getObject(15)!=null)value.put("slotNo",rs.getInt(15));else value.putNull("slotNo");InkBatchRepository.putLinkage(value,rs);return value;
    }
    private ObjectNode parse(String raw) {
        try { return (ObjectNode)json.readTree(raw); }
        catch(Exception error) { throw new BusinessException("油墨调配记录内容无法读取"); }
    }
}
