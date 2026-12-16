package com.jjx.inventory.master;

import com.jjx.inventory.domain.InventoryMaterial;
import org.apache.ibatis.annotations.*;

@Mapper
public interface MaterialMasterMapper {
    @Select("SELECT category_id FROM inventory_material_category WHERE category_id=#{id} FOR UPDATE")
    Long lockCategory(@Param("id") Long id);

    @Select("SELECT * FROM inventory_attribute_template WHERE category_id=#{id} FOR UPDATE")
    InventoryAttributeTemplate lockTemplate(@Param("id") Long id);

    @Select("SELECT * FROM inventory_material WHERE material_id=#{id} FOR UPDATE")
    InventoryMaterial lockMaterial(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM inventory_transaction WHERE material_id=#{id}")
    long transactionCount(@Param("id") Long id);

    @Select("SELECT material_id FROM inventory_material WHERE category_id=#{id} ORDER BY material_id LIMIT 1 FOR UPDATE")
    Long firstMaterialInCategory(@Param("id") Long id);
    /** 分类锁内按主键分页当前读，避免引用检查使用旧快照。 */
    @Select("SELECT material_id,material_code,material_meta,attribute_json,thickness_mm FROM inventory_material WHERE category_id=#{id} AND material_id>#{after} ORDER BY material_id LIMIT 200 FOR UPDATE")
    java.util.List<InventoryMaterial> templateReferences(@Param("id") Long id, @Param("after") Long after);

    @Select("SELECT COUNT(*) FROM inventory_stock_item WHERE material_id=#{id}")
    long stockItemCount(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM inventory_stock WHERE material_id=#{id}")
    long stockCount(@Param("id") Long id);

    /** 刀模/工程 BOM 行引用（改库存单位时可确认同步其 unit 字段）。 */
    @Select("SELECT item_id AS itemId, bom_id AS bomId, unit FROM engineering_bom_item WHERE material_id=#{id} ORDER BY item_id")
    java.util.List<java.util.Map<String, Object>> bomReferences(@Param("id") Long id);

    @Update("UPDATE engineering_bom_item SET unit=#{newUnit}, update_by=#{operator}, update_time=NOW() WHERE material_id=#{id}")
    int syncBomUnits(@Param("id") Long id, @Param("newUnit") String newUnit, @Param("operator") String operator);

    /** 其他业务表引用计数（不自动同步；存在即拦住改库存单位）。 */
    @Select("SELECT 'archive_production_quality_inspection' AS tableName, COUNT(*) AS cnt FROM archive_production_quality_inspection WHERE material_id=#{id} UNION ALL SELECT 'ink_batch_material' AS tableName, COUNT(*) AS cnt FROM ink_batch_material WHERE material_id=#{id} UNION ALL SELECT 'inventory_alert_log' AS tableName, COUNT(*) AS cnt FROM inventory_alert_log WHERE material_id=#{id} UNION ALL SELECT 'inventory_inbound_item' AS tableName, COUNT(*) AS cnt FROM inventory_inbound_item WHERE material_id=#{id} UNION ALL SELECT 'inventory_iqc_batch' AS tableName, COUNT(*) AS cnt FROM inventory_iqc_batch WHERE material_id=#{id} UNION ALL SELECT 'inventory_iqc_disposition_order' AS tableName, COUNT(*) AS cnt FROM inventory_iqc_disposition_order WHERE material_id=#{id} UNION ALL SELECT 'inventory_iqc_quarantine' AS tableName, COUNT(*) AS cnt FROM inventory_iqc_quarantine WHERE material_id=#{id} UNION ALL SELECT 'inventory_iqc_return_order' AS tableName, COUNT(*) AS cnt FROM inventory_iqc_return_order WHERE material_id=#{id} UNION ALL SELECT 'inventory_iqc_rework_order' AS tableName, COUNT(*) AS cnt FROM inventory_iqc_rework_order WHERE material_id=#{id} UNION ALL SELECT 'inventory_iqc_scrap_order' AS tableName, COUNT(*) AS cnt FROM inventory_iqc_scrap_order WHERE material_id=#{id} UNION ALL SELECT 'inventory_outbound_item' AS tableName, COUNT(*) AS cnt FROM inventory_outbound_item WHERE material_id=#{id} UNION ALL SELECT 'inventory_stocktake_item' AS tableName, COUNT(*) AS cnt FROM inventory_stocktake_item WHERE material_id=#{id} UNION ALL SELECT 'inventory_transfer_item' AS tableName, COUNT(*) AS cnt FROM inventory_transfer_item WHERE material_id=#{id} UNION ALL SELECT 'order_material_reserve' AS tableName, COUNT(*) AS cnt FROM order_material_reserve WHERE material_id=#{id} UNION ALL SELECT 'order_shortage_ledger' AS tableName, COUNT(*) AS cnt FROM order_shortage_ledger WHERE material_id=#{id} UNION ALL SELECT 'production_trace_log' AS tableName, COUNT(*) AS cnt FROM production_trace_log WHERE material_id=#{id} UNION ALL SELECT 'purchase_material_inquiry' AS tableName, COUNT(*) AS cnt FROM purchase_material_inquiry WHERE material_id=#{id} UNION ALL SELECT 'purchase_order_item' AS tableName, COUNT(*) AS cnt FROM purchase_order_item WHERE material_id=#{id} UNION ALL SELECT 'quality_lot' AS tableName, COUNT(*) AS cnt FROM quality_lot WHERE material_id=#{id} UNION ALL SELECT 'quality_ncr' AS tableName, COUNT(*) AS cnt FROM quality_ncr WHERE material_id=#{id} UNION ALL SELECT 'sales_order_stock_reserve' AS tableName, COUNT(*) AS cnt FROM sales_order_stock_reserve WHERE material_id=#{id} UNION ALL SELECT 'sales_sample_bom' AS tableName, COUNT(*) AS cnt FROM sales_sample_bom WHERE material_id=#{id}")
    java.util.List<java.util.Map<String, Object>> otherMaterialReferences(@Param("id") Long id);
}
