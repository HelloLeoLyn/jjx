package com.jjx.sales.confirmation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 读模型，订单/明细/规范逐个聚合单表读取，无跨聚合JOIN。 */
@Repository
@RequiredArgsConstructor
public class OrderConfirmationQuery {
    private final JdbcTemplate jdbc;
    public Map<String,Object> order(long id) {
        return first(jdbc.queryForList("SELECT order_id AS orderId,customer_id AS customerId FROM sales_order WHERE order_id=? AND deleted=0",id));
    }
    /** 明细的销售申报随草稿读取；历史空值不推断客户版本。 */
    public List<Map<String,Object>> items(long orderId) {
        return jdbc.queryForList("SELECT id AS itemId,product_id AS productId,product_code AS productCode,product_name AS productName,work_spec_version_id AS specVersionId,specification,customer_material_no AS customerMaterialNo,customer_version AS customerVersion,change_description AS changeDescription FROM sales_order_product WHERE order_id=? ORDER BY id",orderId);
    }
    public boolean published(long productId,long versionId) {
        return !jdbc.queryForList("SELECT id FROM product_work_spec_version WHERE id=? AND product_id=? AND status='PUBLISHED' AND deleted=0",versionId,productId).isEmpty();
    }
    /** 作业规范版本行（草稿/待审核/已发布均按同一行读取，不要求已发布）。 */
    public Map<String,Object> version(long id) {
        return first(jdbc.queryForList("SELECT id AS versionId,product_id AS productId,version_no AS versionNo,status FROM product_work_spec_version WHERE id=? AND deleted=0",id));
    }
    /** 当前编辑中的未发布行（DRAFT/PENDING）；没有则 null。 */
    public Map<String,Object> activeVersion(long productId) {
        return first(jdbc.queryForList("SELECT id AS versionId,product_id AS productId,version_no AS versionNo,status FROM product_work_spec_version WHERE product_id=? AND status IN ('DRAFT','PENDING') AND deleted=0 ORDER BY id DESC LIMIT 1",productId));
    }
    /** 当前最新已发布版本；没有则 null。 */
    public Map<String,Object> latestPublished(long productId) {
        return first(jdbc.queryForList("SELECT id AS versionId,product_id AS productId,version_no AS versionNo,status FROM product_work_spec_version WHERE product_id=? AND status='PUBLISHED' AND deleted=0 ORDER BY published_at DESC,id DESC LIMIT 1",productId));
    }
    public List<Map<String,Object>> spec(long id) {
        return jdbc.queryForList("SELECT resource_type AS resourceType,source_id AS sourceId,snapshot_json AS snapshot,content_hash AS contentHash FROM product_work_spec_item WHERE spec_version_id=? ORDER BY resource_type,sort_order,id",id);
    }
    public List<Map<String,Object>> history(long customer,long product) {
        return history(customer,product,100,0);
    }
    public List<Map<String,Object>> history(long customer,long product,int limit,int offset) {
        return jdbc.queryForList("SELECT id,record_json AS recordJson FROM sales_order_confirmation WHERE customer_id=? AND product_id=? AND stage=? ORDER BY id DESC LIMIT ? OFFSET ?",
                customer,product,OrderConfirmation.Stage.CUSTOMER_CONFIRMED.name(),limit,offset);
    }
    /** 历史确认的规范版本摘要（版本号/状态）；单表批量 IN，避免逐条查询。 */
    public Map<Long,Map<String,Object>> versions(List<Long> ids) {
        if(ids==null||ids.isEmpty()) return Map.of();
        List<Long> unique=ids.stream().filter(Objects::nonNull).distinct().toList();
        if(unique.isEmpty()) return Map.of();
        String placeholders=String.join(",",Collections.nCopies(unique.size(),"?"));
        Map<Long,Map<String,Object>> result=new LinkedHashMap<>();
        for(var row:jdbc.queryForList(
                "SELECT id AS versionId,version_no AS versionNo,status FROM product_work_spec_version WHERE id IN ("+placeholders+") AND deleted=0",
                unique.toArray()))
            if(row.get("versionId") instanceof Number n) result.put(n.longValue(),row);
        return result;
    }
    /** 批量读取订单最新客户回签快照原文；单表 IN 查询，读模型。 */
    public Map<Long,String> receiptSnapshots(List<Long> orderIds) {
        if(orderIds==null || orderIds.isEmpty()) return Map.of();
        List<Long> ids=new ArrayList<>(new LinkedHashSet<>(orderIds));
        String placeholders=String.join(",",Collections.nCopies(ids.size(),"?"));
        List<Map<String,Object>> rows=jdbc.queryForList(
                "SELECT order_id AS orderId,CAST(confirmed_spec_versions AS CHAR(1000000)) AS snapshot FROM sales_order_customer_receipt "
                        + "WHERE order_id IN ("+placeholders+") AND confirmed_spec_versions IS NOT NULL ORDER BY id",
                ids.toArray());
        Map<Long,String> result=new LinkedHashMap<>();
        for(var row:rows) if(row.get("orderId") instanceof Number n && row.get("snapshot")!=null)
            result.put(n.longValue(),row.get("snapshot").toString());
        return result;
    }
    public Map<String,Object> latest(long order,long item) {
        return first(jdbc.queryForList("SELECT id,record_json AS recordJson FROM sales_order_confirmation WHERE order_id=? AND order_item_id=? ORDER BY id DESC LIMIT 1",order,item));
    }
    public Map<String,Object> record(long id) {
        return first(jdbc.queryForList("SELECT id,record_json AS recordJson FROM sales_order_confirmation WHERE id=?",id));
    }
    public Map<String,Object> attachment(long id) {
        return first(jdbc.queryForList("SELECT id,sha256,biz_type AS bizType,biz_id AS bizId,upload_state AS uploadState,file_type AS fileType,deleted,version FROM sys_attachment WHERE id=?",id));
    }
    public boolean protectsAttachment(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM sales_order_confirmation WHERE image_attachment_id=?",Long.class,id)>0;
    }
    private Map<String,Object> first(List<Map<String,Object>> rows) { return rows.isEmpty()?null:rows.getFirst(); }
}
