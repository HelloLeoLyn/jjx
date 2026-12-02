package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jjx.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

/** 读模型：单表查询、跨聚合批量 IN；color/status/remaining 使用复合索引。 */
@Repository
@RequiredArgsConstructor
public class InkBatchQuery {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public Map<String,Object> list(String keyword,String colorNo,boolean available,int page,int size) {
        var args=new ArrayList<Object>();
        String where=" WHERE 1=1";
        if(keyword!=null&&!keyword.isBlank()) { where+=" AND (tank_no LIKE ? OR color_no LIKE ?)";args.add("%"+keyword.trim()+"%");args.add("%"+keyword.trim()+"%"); }
        if(colorNo!=null&&!colorNo.isBlank()) {where+=" AND color_no=?";args.add(InkBatchService.color(colorNo));}
        if(available) {where+=" AND status=? AND remaining_grams>0";args.add(InkBatchStatus.AVAILABLE.name());}
        Long total=jdbc.queryForObject("SELECT COUNT(*) FROM ink_batch"+where,Long.class,args.toArray());
        args.add(size);args.add((page-1)*size);
        var records=jdbc.query("SELECT batch_id,revision,content_json,tank_no,color_no,status,remaining_grams FROM ink_batch"+where+" ORDER BY batch_id DESC LIMIT ? OFFSET ?",
            (rs,n)-> read(rs),args.toArray());
        records.forEach(value->value.remove("history"));
        return Map.of("records",records,"total",total==null?0:total);
    }

    public ObjectNode detail(long id) {
        var rows=jdbc.query("SELECT batch_id,revision,content_json,tank_no,color_no,status,remaining_grams FROM ink_batch WHERE batch_id=?",(rs,n)->read(rs),id);
        if(rows.isEmpty()) throw new BusinessException(404,"油墨调配记录不存在");
        var value=rows.getFirst();var materials=json.createArrayNode();
        jdbc.query("SELECT material_id,material_name,weight_grams FROM ink_batch_material WHERE batch_id=? ORDER BY line_no",rs->{var item=materials.addObject();if(rs.getObject(1)!=null)item.put("materialId",rs.getLong(1));item.put("name",rs.getString(2));item.put("weight",rs.getBigDecimal(3));},id);
        InkBatchRecipe.enrich(value,materials);
        return value;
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

    private static String marks(int size) { return String.join(",",Collections.nCopies(size,"?")); }
    private ObjectNode read(java.sql.ResultSet rs) throws java.sql.SQLException {
        var value=parse(rs.getString(3));value.put("batchId",rs.getLong(1));value.put("revision",rs.getInt(2));value.put("tankNo",rs.getString(4));value.put("colorNo",rs.getString(5));value.put("status",rs.getString(6));value.put("remainingGrams",rs.getBigDecimal(7));return value;
    }
    private ObjectNode parse(String raw) {
        try { return (ObjectNode)json.readTree(raw); }
        catch(Exception error) { throw new BusinessException("油墨调配记录内容无法读取"); }
    }
}
