package com.jjx.inventory.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.jjx.inventory.domain.InventoryStockItem;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.List;

/**
 * 库存批次明细表 Mapper
 */
@Mapper
public interface InventoryStockItemMapper extends BaseMapper<InventoryStockItem> {

    @Select("SELECT * FROM inventory_stock_item WHERE item_id = #{itemId} FOR UPDATE")
    InventoryStockItem selectByIdForUpdate(@Param("itemId") Long itemId);

    @Select("SELECT * FROM inventory_stock_item WHERE material_id=#{materialId} AND warehouse_id=#{warehouseId} AND status=#{status} AND quantity>0 ORDER BY last_inbound_time,item_id FOR UPDATE")
    List<InventoryStockItem> selectProductionPickCandidates(@Param("materialId") Long materialId, @Param("warehouseId") Long warehouseId, @Param("status") Integer status);

    @Select("SELECT * FROM inventory_stock_item WHERE material_id=#{materialId} AND warehouse_id=#{warehouseId} AND status=#{status} AND quantity>0 ORDER BY last_inbound_time,item_id")
    List<InventoryStockItem> selectProductionPickCandidatesReadOnly(@Param("materialId") Long materialId, @Param("warehouseId") Long warehouseId, @Param("status") Integer status);

    /** 物理卷可跨库位保留零余额历史行；统一锁序避免发退交叉。 */
    @Select("SELECT * FROM inventory_stock_item WHERE roll_no = #{rollNo} ORDER BY item_id FOR UPDATE")
    List<InventoryStockItem> selectRollForUpdate(@Param("rollNo") String rollNo);

    /**
     * 根据物料ID查询所有生效的明细
     */
    @Select("SELECT * FROM inventory_stock_item WHERE material_id = #{materialId} AND status = 1 ORDER BY expiry_date ASC, last_inbound_time ASC")
    List<InventoryStockItem> selectActiveByMaterialId(@Param("materialId") Long materialId);

    /**
     * 根据物料ID和仓库ID查询生效的明细
     */
    @Select("SELECT * FROM inventory_stock_item WHERE material_id = #{materialId} AND warehouse_id = #{warehouseId} AND status = 1 ORDER BY expiry_date ASC, last_inbound_time ASC")
    List<InventoryStockItem> selectActiveByMaterialAndWarehouse(@Param("materialId") Long materialId, @Param("warehouseId") Long warehouseId);

    /**
     * 按FIFO顺序获取可用的批次明细（用于出库扣减）
     */
    @Select("SELECT * FROM inventory_stock_item WHERE material_id = #{materialId} AND status = 1 AND quantity - reserved_quantity > 0 ORDER BY expiry_date ASC, last_inbound_time ASC")
    List<InventoryStockItem> selectFIFOAvailable(@Param("materialId") Long materialId);

    @Select("SELECT * FROM inventory_stock_item WHERE inventory_item_id = #{inventoryItemId} AND status = 1 " +
            "AND quantity - reserved_quantity > 0 ORDER BY expiry_date ASC, last_inbound_time ASC")
    List<InventoryStockItem> selectFIFOAvailableByInventoryItemId(@Param("inventoryItemId") Long inventoryItemId);

    @Select("SELECT * FROM inventory_stock_item WHERE inventory_item_id = #{inventoryItemId} AND location_id = #{locationId} " +
            "AND status = 1 AND quantity - reserved_quantity > 0 ORDER BY expiry_date ASC, last_inbound_time ASC")
    List<InventoryStockItem> selectFIFOAvailableByInventoryItemAndLocation(
            @Param("inventoryItemId") Long inventoryItemId, @Param("locationId") Long locationId);

    /**
     * 按FIFO顺序获取指定库位的可用批次明细（用于按库位拣货扣减，DEV-693）
     */
    @Select("SELECT * FROM inventory_stock_item WHERE material_id = #{materialId} AND location_id = #{locationId} AND status = 1 AND quantity - reserved_quantity > 0 ORDER BY expiry_date ASC, last_inbound_time ASC")
    List<InventoryStockItem> selectFIFOAvailableByLocation(@Param("materialId") Long materialId, @Param("locationId") Long locationId);

    /**
     * 获取指定物料的总数量
     */
    @Select("SELECT COALESCE(SUM(quantity), 0) FROM inventory_stock_item WHERE material_id = #{materialId} AND status = 1")
    BigDecimal sumQuantityByMaterialId(@Param("materialId") Long materialId);

    /**
     * 获取指定物料的总预留数量
     */
    @Select("SELECT COALESCE(SUM(reserved_quantity), 0) FROM inventory_stock_item WHERE material_id = #{materialId} AND status = 1")
    BigDecimal sumReservedByMaterialId(@Param("materialId") Long materialId);

    /**
     * 获取指定物料的最早有效期
     */
    @Select("SELECT MIN(expiry_date) FROM inventory_stock_item WHERE material_id = #{materialId} AND status = 1 AND quantity > 0 AND expiry_date IS NOT NULL")
    java.time.LocalDate selectEarliestExpiry(@Param("materialId") Long materialId);

    /**
     * 获取指定物料最早批次所在的库位ID
     */
    @Select("SELECT location_id FROM inventory_stock_item WHERE material_id = #{materialId} AND status = 1 AND quantity > 0 ORDER BY expiry_date ASC, last_inbound_time ASC LIMIT 1")
    Long selectEarliestLocationId(@Param("materialId") Long materialId);

    /**
     * 增加指定批次的预留数量
     */
    @Update("UPDATE inventory_stock_item SET reserved_quantity = reserved_quantity + #{quantity} WHERE item_id = #{itemId}")
    int addReserved(@Param("itemId") Long itemId, @Param("quantity") BigDecimal quantity);

    /** 制造需求的条件预留：仍由本库存聚合入口写入，调用方持有批次行锁。 */
    @Update("UPDATE inventory_stock_item SET reserved_quantity=reserved_quantity+#{quantity} WHERE item_id=#{itemId} " +
            "AND status=#{active} AND #{quantity}>0 AND quantity-reserved_quantity>=#{quantity}")
    int reserveAvailable(@Param("itemId") Long itemId,@Param("quantity") BigDecimal quantity,@Param("active") Integer active);

    /**
     * 释放指定批次的预留数量
     */
    @Update("UPDATE inventory_stock_item SET reserved_quantity = reserved_quantity - #{quantity} WHERE item_id = #{itemId} AND reserved_quantity >= #{quantity}")
    int releaseReserved(@Param("itemId") Long itemId, @Param("quantity") BigDecimal quantity);

    /**
     * 2026-09-09 dev-20260909-001 方案A：FIFO 可用批次（行锁，领料单生成预占用，防并发超占）
     */
    @Select("SELECT * FROM inventory_stock_item WHERE material_id = #{materialId} AND status = 1 AND quantity - reserved_quantity > 0 ORDER BY expiry_date ASC, last_inbound_time ASC FOR UPDATE")
    List<InventoryStockItem> selectFIFOAvailableForUpdate(@Param("materialId") Long materialId);

    /**
     * 2026-09-09 dev-20260909-001 方案A：FIFO 有预占批次（行锁，取消/驳回/确认发料释放预占用）
     */
    @Select("SELECT * FROM inventory_stock_item WHERE material_id = #{materialId} AND status = 1 AND reserved_quantity > 0 ORDER BY expiry_date ASC, last_inbound_time ASC FOR UPDATE")
    List<InventoryStockItem> selectFIFOReservedForUpdate(@Param("materialId") Long materialId);

    @Select("SELECT * FROM inventory_stock_item WHERE inventory_item_id = #{inventoryItemId} AND status = 1 " +
            "AND reserved_quantity > 0 ORDER BY expiry_date ASC, last_inbound_time ASC FOR UPDATE")
    List<InventoryStockItem> selectFIFOReservedByInventoryItemForUpdate(@Param("inventoryItemId") Long inventoryItemId);

    /** 格内序号释放（dev-20261213-017）：只改找货元数据，不动数量/成本/流水。 */
    @Update("UPDATE inventory_stock_item SET slot_no = NULL WHERE item_id = #{itemId} AND slot_no IS NOT NULL")
    int clearSlotNo(@Param("itemId") Long itemId);
}
