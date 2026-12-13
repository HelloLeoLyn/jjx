package com.jjx.inventory.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

/**
 * 格内序号（dev-20261213-017）：一个格放多样东西时，每件/每批编 1-99，便于找货。
 *
 * <p>口径：序号只是找货标识，展示为「库位路径-序号」；不写库存流水、不进批次号、
 * 不参与先进先出与成本；旧数据不回填（空=未编号）。同格唯一由
 * {@code uk_stock_slot(location_id, slot_no)} 与 {@code chk_stock_slot} 兜底，
 * 本服务只做入口处的友好校验与取号。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventorySlotNoService {

    public static final int MIN_SLOT = 1;
    public static final int MAX_SLOT = 99;

    private final InventoryStockItemMapper stocks;

    /** 1-99 校验；空值表示“不编号”，原样返回 null。 */
    public Integer requireValid(Integer slotNo) {
        if (slotNo == null) return null;
        if (slotNo < MIN_SLOT || slotNo > MAX_SLOT) {
            throw new BusinessException("格内序号须为 " + MIN_SLOT + "-" + MAX_SLOT);
        }
        return slotNo;
    }

    /** 该格已占用的序号（含 0 结存但尚未释放的历史行）；排除指定库存行。 */
    public TreeSet<Integer> usedSlots(Long locationId, Long excludeItemId) {
        var result = new TreeSet<Integer>();
        if (locationId == null) return result;
        var wrapper = new LambdaQueryWrapper<InventoryStockItem>()
                .select(InventoryStockItem::getSlotNo)
                .eq(InventoryStockItem::getLocationId, locationId)
                .isNotNull(InventoryStockItem::getSlotNo);
        if (excludeItemId != null) wrapper.ne(InventoryStockItem::getItemId, excludeItemId);
        for (var row : stocks.selectList(wrapper)) {
            if (row.getSlotNo() != null) result.add(row.getSlotNo());
        }
        return result;
    }

    /** 目标格最小空闲序号；1-99 用完时报错（不静默覆盖别人的号）。 */
    public int nextFree(Long locationId, Long excludeItemId) {
        if (locationId == null) throw new BusinessException("未选库位不能编格内序号");
        var used = usedSlots(locationId, excludeItemId);
        for (int i = MIN_SLOT; i <= MAX_SLOT; i++) if (!used.contains(i)) return i;
        throw new BusinessException("该格" + MIN_SLOT + "-" + MAX_SLOT + "号已用完，请先清理已用尽批次");
    }

    /** 指定序号须为 1-99 且该格未被占用。 */
    public Integer requireFree(Long locationId, Integer slotNo, Long excludeItemId) {
        var value = requireValid(slotNo);
        if (value == null) return null;
        if (locationId == null) throw new BusinessException("未选库位不能编格内序号");
        if (usedSlots(locationId, excludeItemId).contains(value)) {
            throw new BusinessException("该格格内序号 " + value + " 已被占用，请换号");
        }
        return value;
    }

    /**
     * 给已存在的库存行编/改序号：同号幂等；未编号则占用；已编号且不同则拒绝，
     * 避免把整行（可能已并入多件）的既有编号悄悄挪走。
     */
    public void applyRequested(InventoryStockItem row, Long locationId, Integer requestedSlot) {
        if (requestedSlot == null) return;
        var value = requireFree(locationId, requestedSlot, row.getItemId());
        if (Objects.equals(row.getSlotNo(), value)) return;
        if (row.getSlotNo() != null) {
            throw new BusinessException("该批次在本格已有格内序号 " + row.getSlotNo()
                    + "，如需改号请到库存明细调整");
        }
        persist(row.getItemId(), value);
        row.setSlotNo(value);
    }

    /** 取消移库等回补场景：原位序号仍空闲则恢复；已被他人占用则保持不编号，不抢号。 */
    public void restore(InventoryStockItem row, Integer originalSlot) {
        if (originalSlot == null || row == null || row.getItemId() == null) return;
        var value = requireValid(originalSlot);
        if (usedSlots(row.getLocationId(), row.getItemId()).contains(value)) {
            log.warn("回补时原格内序号 {} 已被占用，库存行 {} 保持未编号", value, row.getItemId());
            return;
        }
        persist(row.getItemId(), value);
        row.setSlotNo(value);
    }

    /** 该格内已编号的批次（入库/移库选号时展示，避免撞号）。 */
    public List<Map<String, Object>> occupancy(Long locationId) {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (locationId == null) return rows;
        var wrapper = new LambdaQueryWrapper<InventoryStockItem>()
                .eq(InventoryStockItem::getLocationId, locationId)
                .isNotNull(InventoryStockItem::getSlotNo)
                .orderByAsc(InventoryStockItem::getSlotNo);
        for (var row : stocks.selectList(wrapper)) {
            var view = new LinkedHashMap<String, Object>();
            view.put("slotNo", row.getSlotNo());
            view.put("itemId", row.getItemId());
            view.put("materialCode", row.getMaterialCode());
            view.put("materialName", row.getMaterialName());
            view.put("batchNo", row.getBatchNo());
            view.put("quantity", row.getQuantity() == null ? BigDecimal.ZERO : row.getQuantity());
            rows.add(view);
        }
        return rows;
    }

    private void persist(Long itemId, Integer slotNo) {
        if (stocks.update(null, new LambdaUpdateWrapper<InventoryStockItem>()
                .eq(InventoryStockItem::getItemId, itemId)
                .set(InventoryStockItem::getSlotNo, slotNo)) != 1) {
            throw new BusinessException("保存格内序号失败");
        }
    }
}
