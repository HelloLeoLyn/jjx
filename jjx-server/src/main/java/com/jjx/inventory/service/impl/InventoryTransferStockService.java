package com.jjx.inventory.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.*;
import com.jjx.inventory.enums.*;
import com.jjx.inventory.location.LocationHierarchyMapper;
import com.jjx.inventory.location.LocationHierarchyPolicy;
import com.jjx.inventory.mapper.*;
import com.jjx.inventory.service.InventoryStockMutationService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;

/** 普通移库的选批、来源冻结和过账。由调拨聚合事务调用，不另开事务。
 * 所有查询单表；沿用主键/位置索引，物品元数据按ID单表读取，无跨聚合JOIN。
 */
@Service
@RequiredArgsConstructor
public class InventoryTransferStockService {
    private final InventoryStockItemMapper stocks;
    private final InventoryItemMapper identities;
    private final InventoryStorageLocationMapper locations;
    private final InventoryTransferOrderMapper orders;
    private final InventoryTransferItemMapper lines;
    private final InventoryStockMutationService mutations;
    private final LocationHierarchyPolicy policy;
    private final LocationHierarchyMapper traces;
    private final ObjectMapper json;
    private final com.jjx.system.mapper.SysOperLogMapper audit;

    /** 格内序号（dev-20261213-017）；setter 注入保持既有构造签名（测试可直接构造 10 参）。 */
    private com.jjx.inventory.service.impl.InventorySlotNoService slotNos;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSlotNos(com.jjx.inventory.service.impl.InventorySlotNoService slotNos) { this.slotNos = slotNos; }

    public record Snapshot(InventoryStockItem stock, Long lotId) { }

    public void lockWarehouses(Long from, Long to) {
        if (from == null || to == null) throw new BusinessException("请选择源仓库和目标仓库");
        new TreeSet<>(List.of(from, to)).forEach(policy::lockWarehouse);
    }

    public InventoryTransferOrder lockOrder(Long id) {
        var order = orders.selectById(id);
        if (order == null) throw new BusinessException("调拨单不存在");
        com.jjx.inventory.location.LocationHierarchyService.requireMutableTransfer(order);
        lockWarehouses(order.getFromWarehouseId(), order.getToWarehouseId());
        order = orders.lock(id);
        if (order == null) throw new BusinessException("调拨单不存在");
        com.jjx.inventory.location.LocationHierarchyService.requireMutableTransfer(order);
        return order;
    }

    public void requireLeaf(Long warehouse, Long location) {
        var node = location == null ? null : locations.selectById(location);
        if (node == null || !Objects.equals(warehouse, node.getWarehouseId()))
            throw new BusinessException("请选择所属仓库的已有末级库位");
        var chain = policy.ancestors(node, policy.index(warehouse));
        if (traces.children(location) > 0 || chain.stream().anyMatch(p -> !StorageLocationStatusEnum.NORMAL.getCode().equals(p.getStatus())))
            throw new BusinessException("源库位、目标库位及其上级须启用，且只能选择末级库位");
    }

    public InventoryTransferItem prepare(InventoryTransferOrder order, Map<String,Object> input) {
        Long sourceId = id(input.get("sourceStockItemId"));
        var source = sourceId == null ? null : stocks.selectByIdForUpdate(sourceId);
        if (source == null || !Objects.equals(source.getWarehouseId(), order.getFromWarehouseId())
                || !Objects.equals(source.getLocationId(), order.getFromLocationId()))
            throw new BusinessException("请选择源库位内的具体库存批次，不能借其它库位库存");
        BigDecimal quantity;
        try { quantity = new BigDecimal(Objects.toString(input.get("quantity"), "")); }
        catch (NumberFormatException e) { throw new BusinessException("移库数量须为正数，最多4位小数"); }
        requireAvailable(source, quantity);
        var identity = identities.selectById(source.getInventoryItemId());
        if (identity == null) throw new BusinessException("库存物品不存在");
        var line = new InventoryTransferItem();
        line.setSourceStockItemId(sourceId); line.setInventoryItemId(source.getInventoryItemId());
        line.setMaterialId(source.getMaterialId()); line.setMaterialCode(source.getMaterialCode());
        line.setMaterialName(source.getMaterialName()); line.setSpecification(identity.getSpecification());
        line.setUnit(identity.getUnit()); line.setQuantity(quantity); line.setBatchNo(source.getBatchNo());
        line.setUnitCost(source.getUnitCost());
        line.setAmount(source.getUnitCost() == null ? null : source.getUnitCost().multiply(quantity));
        line.setFromLocationId(source.getLocationId()); line.setToLocationId(order.getToLocationId());
        line.setOutQuantity(BigDecimal.ZERO); line.setInQuantity(BigDecimal.ZERO);
        line.setStatus(TransferItemStatusEnum.PENDING.getValue());
        return line;
    }

    private static Long id(Object value) {
        try { return value == null ? null : Long.valueOf(value.toString()); }
        catch (NumberFormatException e) { throw new BusinessException("源库存行ID无效"); }
    }

    private void requireAvailable(InventoryStockItem source, BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0 || quantity.stripTrailingZeros().scale() > 4)
            throw new BusinessException("移库数量须为正数，最多4位小数");
        if (!StockItemStatusEnum.ACTIVE.getValue().equals(source.getStatus()) || source.getInventoryItemId() == null)
            throw new BusinessException("所选库存批次未生效或缺少物品身份");
        if (quantity.compareTo(value(source.getQuantity()).subtract(value(source.getReservedQuantity()))) > 0)
            throw new BusinessException("指定批次可用库存不足，不能移走预留量或借其它批次凑量");
        if (source.getRollNo() != null && quantity.compareTo(source.getQuantity()) != 0)
            throw new BusinessException("实物卷只能整卷移动");
    }

    public void out(InventoryTransferOrder order, InventoryTransferItem line, Long operator, String name) {
        if (line.getSourceStockItemId() == null) throw new BusinessException("旧调拨单缺少源库存引用，请取消未出库单后重新选批建单");
        var source = stocks.selectByIdForUpdate(line.getSourceStockItemId());
        if (source == null || !Objects.equals(source.getInventoryItemId(), line.getInventoryItemId())
                || !Objects.equals(source.getWarehouseId(), order.getFromWarehouseId())
                || !Objects.equals(source.getLocationId(), line.getFromLocationId())
                || !Objects.equals(source.getBatchNo(), line.getBatchNo()))
            throw new BusinessException("源库存身份或位置已变化，请重新建单");
        requireLeaf(order.getFromWarehouseId(), line.getFromLocationId());
        requireLeaf(order.getToWarehouseId(), line.getToLocationId());
        requireAvailable(source, line.getQuantity());
        var snapshot = new Snapshot(source, lot(source));
        try { line.setOutboundSnapshot(json.writeValueAsString(snapshot)); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("冻结移库来源失败"); }
        line.setUnitCost(source.getUnitCost());
        line.setAmount(source.getUnitCost() == null ? null : source.getUnitCost().multiply(line.getQuantity()));
        mutations.applyDelta(source, line.getQuantity().negate(), transaction(order, line, snapshot, TransactionTypeEnum.TRANSFER_OUT, operator, name));
        line.setOutQuantity(line.getQuantity());
        if (lines.update(line, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<InventoryTransferItem>()
                .eq("item_id", line.getItemId()).set("unit_cost", line.getUnitCost()).set("amount", line.getAmount())) != 1)
            throw new BusinessException("保存移库出库快照失败");
        audit(order, line, operator, name, "确认调出");
    }

    public void in(InventoryTransferOrder order, InventoryTransferItem line, Long operator, String name, boolean cancel) {
        in(order, line, operator, name, cancel, null);
    }

    /** 调入过账；requestedSlot 为空时按目标格最小空闲号取号，源格序号随调出释放。 */
    public void in(InventoryTransferOrder order, InventoryTransferItem line, Long operator, String name, boolean cancel,
                   Integer requestedSlot) {
        var snapshot = snapshot(line);
        Long warehouse = cancel ? order.getFromWarehouseId() : order.getToWarehouseId();
        Long location = cancel ? line.getFromLocationId() : line.getToLocationId();
        requireLeaf(warehouse, location);
        BigDecimal quantity = line.getOutQuantity();
        if (quantity == null || quantity.signum() <= 0 || value(line.getInQuantity()).signum() != 0)
            throw new BusinessException("移库实际出入数量异常，不能再次入账");
        var destination = destination(snapshot, warehouse, location);
        boolean created = destination.getItemId() == null;
        if (created) {
            // 移库到目标格重新取号：目标格最小空闲号，与同格其它批次不重号。
            destination.setSlotNo(reserve(location, requestedSlot));
        } else if (requestedSlot != null) {
            if (slotNos == null) throw new BusinessException("格内序号服务不可用");
            slotNos.applyRequested(destination, location, requestedSlot);
        }
        var tx = transaction(order, line, snapshot, TransactionTypeEnum.TRANSFER_IN, operator, name);
        if (cancel) tx.setRemark("移库取消，按实际出库量和冻结来源回补");
        mutations.applyDelta(destination, quantity, tx);
        if (!cancel) {
            line.setInQuantity(quantity); line.setStatus(TransferItemStatusEnum.COMPLETED.getValue());
            if (lines.updateById(line) != 1) throw new BusinessException("保存移库入库数量失败");
        } else if (slotNos != null && snapshot.stock().getSlotNo() != null) {
            // 取消回补：调出时源格序号已释放，回补回原位；原位已被占用则保持不编号。
            slotNos.restore(destination, snapshot.stock().getSlotNo());
        }
        audit(order, line, operator, name, cancel ? "取消回补" : "确认调入");
    }

    private void audit(InventoryTransferOrder order, InventoryTransferItem line, Long user, String name, String action) {
        var log = new com.jjx.system.domain.entity.SysOperLog();
        log.setModule("调拨管理"); log.setBusinessType(com.jjx.system.annotation.BusinessType.UPDATE.getCode());
        log.setBizType("transfer"); log.setBizId(order.getTransferId().toString()); log.setAction(action);
        log.setUserId(user); log.setRealName(name); log.setUsername(name);
        log.setStatus(com.jjx.common.enums.StatusEnum.NORMAL.getCode()); log.setCreateTime(java.time.LocalDateTime.now());
        log.setDetail(line.getOutboundSnapshot());
        if (audit.insert(log) != 1) throw new BusinessException("移库审计保存失败，过账已回滚");
    }

    private Snapshot snapshot(InventoryTransferItem line) {
        if (line.getOutboundSnapshot() == null) throw new BusinessException("旧调拨单缺少出库来源快照，须先核对原流水，不得猜测回补或入库");
        try {
            var result = json.readValue(line.getOutboundSnapshot(), Snapshot.class);
            if (result.stock() == null || !Objects.equals(result.stock().getItemId(), line.getSourceStockItemId())
                    || !Objects.equals(result.stock().getInventoryItemId(), line.getInventoryItemId())
                    || !Objects.equals(result.stock().getBatchNo(), line.getBatchNo()))
                throw new BusinessException("移库来源快照与明细不一致");
            return result;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("移库来源快照不可读，禁止猜测来源"); }
    }

    private InventoryStockItem destination(Snapshot snapshot, Long warehouse, Long location) {
        var source = snapshot.stock();
        var candidates = stocks.selectList(new LambdaQueryWrapper<InventoryStockItem>()
                .eq(InventoryStockItem::getInventoryItemId, source.getInventoryItemId())
                .eq(InventoryStockItem::getWarehouseId, warehouse).eq(InventoryStockItem::getLocationId, location)
                .eq(InventoryStockItem::getBatchNo, source.getBatchNo()).orderByAsc(InventoryStockItem::getItemId).last("FOR UPDATE"));
        for (var candidate : candidates) {
            if (StockItemStatusEnum.ACTIVE.getValue().equals(candidate.getStatus()) && sameProvenance(source, candidate)
                    && Objects.equals(snapshot.lotId(), lot(candidate))) return candidate;
        }
        var result = new InventoryStockItem(); BeanUtils.copyProperties(source, result);
        result.setItemId(null); result.setWarehouseId(warehouse); result.setLocationId(location);
        result.setLineageKey(rootKey(source)); result.setQuantity(BigDecimal.ZERO); result.setReservedQuantity(BigDecimal.ZERO);
        result.setSlotNo(null);
        result.setCreateTime(null); result.setUpdateTime(null);
        result.setLastInboundTime(null); result.setLastOutboundTime(null);
        // 同一来源键若已经存在但属性已变化，不能覆盖来源或借唯一键合并。
        if (candidates.stream().anyMatch(row -> Objects.equals(rootKey(source), row.getLineageKey()) && Objects.equals(source.getRollNo(), row.getRollNo())))
            throw new BusinessException("目标位置已有同来源但属性不同的库存，请先核对来源和计量依据");
        return result;
    }

    /** 目标格取号：人工指定须校验同格唯一，否则顺延最小空闲号。 */
    private Integer reserve(Long location, Integer requestedSlot) {
        if (slotNos == null) {
            if (requestedSlot != null) throw new BusinessException("格内序号服务不可用");
            return null;
        }
        return requestedSlot != null ? slotNos.requireFree(location, requestedSlot, null)
                : slotNos.nextFree(location, null);
    }

    private String rootKey(InventoryStockItem row) {
        return row.getLineageKey() == null || row.getLineageKey().isBlank() ? "stock:" + row.getItemId() : row.getLineageKey();
    }

    private boolean sameProvenance(InventoryStockItem source, InventoryStockItem target) {
        // 未知来源不被当成“来源相同”；只复用同一原行或同一移库根来源。
        if (source.getSourceInboundItemId() == null && source.getIqcBatchId() == null
                && !Objects.equals(source.getItemId(), target.getItemId()) && !rootKey(source).equals(rootKey(target))) return false;
        return Objects.equals(source.getSourceInboundItemId(), target.getSourceInboundItemId())
                && Objects.equals(source.getIqcBatchId(), target.getIqcBatchId())
                && Objects.equals(source.getMaterialId(), target.getMaterialId())
                && Objects.equals(source.getRollNo(), target.getRollNo())
                && equalNumber(source.getUnitCost(), target.getUnitCost())
                && equalNumber(source.getRollWidthMm(), target.getRollWidthMm())
                && equalNumber(source.getOriginalRollLengthM(), target.getOriginalRollLengthM())
                && Objects.equals(source.getProductionDate(), target.getProductionDate())
                && Objects.equals(source.getExpiryDate(), target.getExpiryDate())
                && Objects.equals(tree(source.getMeasurementSnapshot()), tree(target.getMeasurementSnapshot()));
    }

    private Object tree(String value) {
        try { return value == null ? null : json.readTree(value); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new BusinessException("库存计量快照不可读"); }
    }
    private static boolean equalNumber(BigDecimal a, BigDecimal b) { return a == null ? b == null : b != null && a.compareTo(b) == 0; }
    private static BigDecimal value(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }

    private Long lot(InventoryStockItem source) {
        var lots = new TreeSet<Long>(traces.stockLots(source.getItemId()));
        if (source.getSourceInboundItemId() != null) {
            Long inboundLot = traces.sourceLot(source.getSourceInboundItemId());
            if (inboundLot != null) lots.add(inboundLot);
        }
        if (lots.size() > 1) throw new BusinessException("库存批次对应多个检验来源，须先核对原凭证");
        return lots.isEmpty() ? null : lots.first();
    }

    private InventoryTransaction transaction(InventoryTransferOrder order, InventoryTransferItem line, Snapshot source,
                                             TransactionTypeEnum type, Long operator, String name) {
        var tx = new InventoryTransaction(); tx.setTransactionType(type.getCode());
        tx.setSourceType("INVENTORY_TRANSFER"); tx.setSourceId(order.getTransferId()); tx.setSourceNo(order.getTransferNo());
        tx.setSourceItemId(line.getItemId()); tx.setLotId(source.lotId()); tx.setUnitCost(source.stock().getUnitCost());
        tx.setMeasurementSnapshot(source.stock().getMeasurementSnapshot()); tx.setOperatorId(operator); tx.setOperatorName(name);
        tx.setRemark("已有库位之间普通移库"); return tx;
    }
}
