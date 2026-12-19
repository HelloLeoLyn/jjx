package com.jjx.inventory.location;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import java.util.List;
import java.util.Map;

/** 只读占用摘要：仓库索引过滤库存批次单表，不跨聚合 JOIN，不另存占用或余额。 */
@Mapper
public interface LocationPlacementQuery {
    @Select("SELECT location_id,material_code,material_name,COUNT(DISTINCT batch_no) AS batch_count,COUNT(*) AS stock_count FROM inventory_stock_item WHERE warehouse_id=#{warehouseId} AND location_id IS NOT NULL AND (quantity>0 OR reserved_quantity>0) GROUP BY location_id,material_code,material_name")
    List<Map<String,Object>> occupants(Long warehouseId);
}
