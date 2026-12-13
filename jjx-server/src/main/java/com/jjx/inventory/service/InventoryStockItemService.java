package com.jjx.inventory.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.jjx.inventory.dto.query.StockItemQueryDTO;
import com.jjx.inventory.dto.vo.StockItemVO;

import java.util.List;

/**
 * 库存批次明细 Service 接口
 */
public interface InventoryStockItemService {

    /**
     * 分页查询库存明细
     */
    IPage<StockItemVO> page(StockItemQueryDTO query);

    /**
     * 根据ID查询明细
     */
    StockItemVO getById(Long itemId);

    /**
     * 根据物料ID查询所有生效明细
     */
    List<StockItemVO> getByMaterialId(Long materialId);

    /**
     * 根据物料ID和仓库ID查询生效明细
     */
    List<StockItemVO> getByMaterialAndWarehouse(Long materialId, Long warehouseId);

    /**
     * 设置/清除格内序号（dev-20261213-017）：1-99、同格唯一；只改找货元数据，
     * 不动数量/成本/流水；旧数据不回填。
     */
    void updateSlotNo(Long itemId, Integer slotNo);

    /**
     * 该库位已占用的格内序号与所在批次（入库/移库选号时展示）。
     */
    List<java.util.Map<String, Object>> locationSlots(Long locationId);
}
