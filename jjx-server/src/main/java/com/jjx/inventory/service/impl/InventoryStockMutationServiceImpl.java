package com.jjx.inventory.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.domain.InventoryTransaction;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import com.jjx.inventory.mapper.InventoryStockMapper;
import com.jjx.inventory.mapper.InventoryTransactionMapper;
import com.jjx.inventory.service.InventoryStockMutationService;
import com.jjx.inventory.enums.StockItemStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class InventoryStockMutationServiceImpl implements InventoryStockMutationService {

    private final InventoryStockItemMapper stockItemMapper;
    private final InventoryStockMapper stockMapper;
    private final InventoryTransactionMapper transactionMapper;
    private com.jjx.inventory.location.LocationHierarchyPolicy locationPolicy;
    private com.jjx.production.service.impl.ManufacturingRequirementAllocationService manufacturingAllocations;

    @org.springframework.beans.factory.annotation.Autowired
    public void setManufacturingAllocations(com.jjx.production.service.impl.ManufacturingRequirementAllocationService allocations) { this.manufacturingAllocations=allocations; }

    @org.springframework.beans.factory.annotation.Autowired
    public void setLocationPolicy(com.jjx.inventory.location.LocationHierarchyPolicy locationPolicy) { this.locationPolicy=locationPolicy; }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public InventoryStockItem initializeZero(InventoryStockItem stock) {
        if (stock == null || stock.getItemId() != null || stock.getInventoryItemId() == null
                || stock.getSourceInboundItemId() == null || stock.getBatchNo() == null
                || stock.getQuantity() == null || stock.getQuantity().signum() != 0
                || stock.getReservedQuantity() == null || stock.getReservedQuantity().signum() != 0) {
            throw new BusinessException("零库存初始化须为带来源凭证的新建0数量批次");
        }
        if(locationPolicy!=null){locationPolicy.lockWarehouse(stock.getWarehouseId());locationPolicy.validateIncoming(stock,BigDecimal.ZERO);}
        stock.setStatus(StockItemStatusEnum.ACTIVE.getValue());
        stockItemMapper.insert(stock);
        stockMapper.refreshSummaryByInventoryItemId(stock.getInventoryItemId());
        return stock;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public InventoryStockItem applyDelta(InventoryStockItem stock, BigDecimal delta, InventoryTransaction transaction) {
        if (stock == null || stock.getInventoryItemId() == null) {
            throw new BusinessException("库存变动缺少批次或库存物品身份");
        }
        if (delta == null || delta.signum() == 0) {
            throw new BusinessException("库存变动数量不能为 0");
        }
        if (transaction == null || transaction.getTransactionType() == null) {
            throw new BusinessException("库存变动必须携带流水业务类型");
        }

        if(locationPolicy!=null)locationPolicy.lockWarehouse(stock.getWarehouseId());
        if (stock.getItemId() != null) {
            Long requestedInventoryItemId = stock.getInventoryItemId();
            InventoryStockItem locked = stockItemMapper.selectByIdForUpdate(stock.getItemId());
            if (locked == null || (locked.getInventoryItemId() != null
                    && !requestedInventoryItemId.equals(locked.getInventoryItemId()))) {
                throw new BusinessException("库存批次不存在或身份已变化");
            }
            if (locked.getInventoryItemId() == null) locked.setInventoryItemId(requestedInventoryItemId);
            stock = locked;
        }
        if(locationPolicy!=null)locationPolicy.validateIncoming(stock,delta);
        if (stock.getRollNo() != null) {
            if (transaction.getSourceItemId() == null || stock.getRollWidthMm() == null
                    || stock.getOriginalRollLengthM() == null || stock.getSourceInboundItemId() == null) {
                throw new BusinessException("卷材变动必须关联原卷及入/出库明细，请从逐卷收发退入口操作");
            }
            if (transaction.getRollNo() != null && !stock.getRollNo().equals(transaction.getRollNo())) {
                throw new BusinessException("流水卷号与库存卷号不一致");
            }
            if ((transaction.getInventoryItemId() != null && !transaction.getInventoryItemId().equals(stock.getInventoryItemId()))
                    || (transaction.getWarehouseId() != null && !transaction.getWarehouseId().equals(stock.getWarehouseId()))
                    || (transaction.getLocationId() != null && !transaction.getLocationId().equals(stock.getLocationId()))
                    || (transaction.getBatchNo() != null && !transaction.getBatchNo().equals(stock.getBatchNo()))) {
                throw new BusinessException("卷材流水身份与实际库存位置不一致");
            }
            if (delta.scale() > 4 && delta.stripTrailingZeros().scale() > 4) {
                throw new BusinessException("卷材面积最多保留4位小数");
            }
        }
        BigDecimal before = stock.getItemId() == null ? BigDecimal.ZERO : value(stock.getQuantity());
        BigDecimal after = before.add(delta);
        if (after.signum() < 0) {
            throw new BusinessException("库存变动后不能为负数（批次 " + stock.getBatchNo()
                    + "，当前 " + before.toPlainString() + "，变动 " + delta.toPlainString() + "）");
        }

        if (delta.signum() < 0 && stock.getItemId() != null && manufacturingAllocations != null
                && after.compareTo(manufacturingAllocations.protectedQuantity(stock.getItemId())) < 0) {
            throw new BusinessException("该批次已分配给制造需求，请先消费本需求预留或受控释放，不能由其他扣减抢占");
        }
        if (stock.getRollNo() != null && delta.signum() > 0 && transaction.getUnitCost() != null) {
            stock.setUnitCost(transaction.getUnitCost());
        }
        // 参数快照和流水/余额同事务；出库沿用被扣批次快照，余卷归还携带新的实测参数。
        if (transaction.getMeasurementSnapshot()==null) transaction.setMeasurementSnapshot(stock.getMeasurementSnapshot());
        if (transaction.getMeasurementSnapshot()!=null) {
            if(delta.signum()>0 && before.signum()>0 && stock.getMeasurementSnapshot()!=null
                    && !sameMeasurementRate(stock.getMeasurementSnapshot(),transaction.getMeasurementSnapshot()))
                throw new BusinessException("本批次实际计量依据不同，请使用独立批次收货");
            if(delta.signum()>0) stock.setMeasurementSnapshot(transaction.getMeasurementSnapshot());
        }
        stock.setQuantity(after);
        if (delta.signum() > 0) {
            stock.setLastInboundTime(LocalDateTime.now());
        } else {
            stock.setLastOutboundTime(LocalDateTime.now());
        }
        if (stock.getItemId() == null) {
            stock.setReservedQuantity(value(stock.getReservedQuantity()));
            stock.setStatus(StockItemStatusEnum.ACTIVE.getValue());
            stockItemMapper.insert(stock);
        } else {
            stockItemMapper.updateById(stock);
        }
        // dev-20261213-017：0 结存行不再占用格内序号（序号仅找货标识，源格随移出/用尽自动释放）。
        if (after.signum() == 0 && stock.getItemId() != null && stock.getSlotNo() != null) {
            stockItemMapper.clearSlotNo(stock.getItemId());
            stock.setSlotNo(null);
        }

        stockMapper.refreshSummaryByInventoryItemId(stock.getInventoryItemId());

        fillTransactionIdentity(transaction, stock);
        transaction.setQuantity(delta);
        transaction.setBeforeQuantity(before);
        transaction.setAfterQuantity(after);
        transaction.setTransactionTime(transaction.getTransactionTime() == null
                ? LocalDateTime.now() : transaction.getTransactionTime());
        if (transaction.getAmount() == null && transaction.getUnitCost() != null) {
            transaction.setAmount(transaction.getUnitCost().multiply(delta));
        }
        transactionMapper.insert(transaction);
        return stock;
    }

    private void fillTransactionIdentity(InventoryTransaction tx, InventoryStockItem stock) {
        if (tx.getStockItemId() != null && !tx.getStockItemId().equals(stock.getItemId())) {
            throw new BusinessException("流水库存行与实际变动行不一致");
        }
        // dev-20261111-012：流水必须记录实际变动的库存行，不限卷料。
        // 013 引入 stock_item_id 时只在卷料路径回填，普通入库/出库流水该列为空（008 验收实测）。
        if (stock.getItemId() != null) tx.setStockItemId(stock.getItemId());
        tx.setRollNo(stock.getRollNo());
        if (tx.getInventoryItemId() == null) tx.setInventoryItemId(stock.getInventoryItemId());
        if (tx.getMaterialId() == null) tx.setMaterialId(stock.getMaterialId());
        if (tx.getMaterialCode() == null) tx.setMaterialCode(stock.getMaterialCode());
        if (tx.getMaterialName() == null) tx.setMaterialName(stock.getMaterialName());
        if (tx.getWarehouseId() == null) tx.setWarehouseId(stock.getWarehouseId());
        if (tx.getLocationId() == null) tx.setLocationId(stock.getLocationId());
        if (tx.getBatchNo() == null) tx.setBatchNo(stock.getBatchNo());
        if (tx.getIqcBatchId() == null) tx.setIqcBatchId(stock.getIqcBatchId());
        if (tx.getUnitCost() == null) tx.setUnitCost(stock.getUnitCost());
    }

    private boolean sameMeasurementRate(String old,String incoming) {
        var a=InventoryMeasurementSnapshotService.read(old);var b=InventoryMeasurementSnapshotService.read(incoming);
        return a.policy().equals(b.policy()) && a.result().priceQuantity().multiply(b.result().physicalQuantity())
            .compareTo(b.result().priceQuantity().multiply(a.result().physicalQuantity()))==0
            && java.util.Objects.equals(a.result().actual().widthMm(),b.result().actual().widthMm())
            && java.util.Objects.equals(a.result().actual().lengthMm(),b.result().actual().lengthMm());
    }
    private BigDecimal value(BigDecimal quantity) {
        return quantity == null ? BigDecimal.ZERO : quantity;
    }
}
