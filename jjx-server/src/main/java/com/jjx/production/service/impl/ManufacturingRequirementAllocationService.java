package com.jjx.production.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.*;
import com.jjx.inventory.enums.StockItemStatusEnum;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import com.jjx.inventory.mapper.InventoryStockMapper;
import com.jjx.production.domain.model.ManufacturingRequirementState.*;
import com.jjx.production.domain.vo.*;
import com.jjx.production.enums.ManufacturingRequirementEnums.*;
import com.jjx.production.mapper.ManufacturingRequirementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** 制造需求的按量分配，与现有库存批次reserved共享入口；不维护第二份余额。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor=Exception.class)
public class ManufacturingRequirementAllocationService {
    private final ManufacturingRequirementRepository repository;
    private final InventoryStockItemMapper stocks;
    private final InventoryStockMapper summaries;
    private final com.jjx.production.mapper.ManufacturingSupplySnapshotMapper supplyMapper;
    public boolean installed() { return repository.installedTables()==3; }
    static BigDecimal zero(BigDecimal value) { return value==null?BigDecimal.ZERO:value; }
    static BigDecimal outstanding(Allocation row) { return zero(row.getOccupiedQty()).subtract(zero(row.getConsumedQty())).subtract(zero(row.getReleasedQty())); }
    static BigDecimal quantity(String exact) {
        if(exact==null)return BigDecimal.ZERO;
        String[] pair=exact.split("/");
        try {
            BigDecimal value=new BigDecimal(pair[0]).divide(pair.length==1?BigDecimal.ONE:new BigDecimal(pair[1]));
            if(value.stripTrailingZeros().scale()>4) throw new ArithmeticException("precision");
            return value;
        } catch(ArithmeticException e) { throw new BusinessException("确认数量不能精确表示为库存0.0001粒度，请先明确实际投料/生产批量，不能截断精确比例"); }
    }
    public void lockStocks(List<RequirementSupplyVO> sources) {
        for(Long id:sources.stream().filter(s->s.getType()==SupplyType.STOCK).map(RequirementSupplyVO::getSourceId).distinct().sorted().toList()) stocks.selectByIdForUpdate(id);
    }
    public void reserve(Request request, RequirementSummaryVO summary) {
        var product=summary.getProductRequirement();
        if(product!=null) reserveFrom(request,"FULFILLMENT",product.getAllocatedStock(),SupplyType.STOCK,product.getSupplies(),new HashMap<>());
        for(var semi:summary.getSemiCoverage()) {
            if(semi==null||semi.getAllocatedQty()==null||semi.getAllocatedQty().signum()<=0)continue;
            reserveFrom(request,"SEMI:"+semi.getMaterialId(),semi.getAllocatedQty(),SupplyType.STOCK,
                    semi.getSupplies()==null?List.of():semi.getSupplies(),new HashMap<>());
        }
        for(var line:summary.getLines()) {
            Map<String,BigDecimal> used=new HashMap<>();
            for(var source:line.getSources()) {
                String node="NODE:"+source.getParentNodeId();
                reserveFrom(request,node,quantity(source.getAllocatedStockExact()),SupplyType.STOCK,line.getSupplies(),used);
                reserveFrom(request,node,quantity(source.getAllocatedProductionExact()),SupplyType.PRODUCTION,line.getSupplies(),used);
                reserveFrom(request,node,quantity(source.getAllocatedPurchaseExact()),SupplyType.PURCHASE,line.getSupplies(),used);
            }
        }
    }
    private void reserveFrom(Request request,String node,BigDecimal desired,SupplyType type,List<RequirementSupplyVO> candidates,Map<String,BigDecimal> used) {
        BigDecimal remaining=zero(desired);
        if(remaining.stripTrailingZeros().scale()>4) throw new BusinessException("供给分配数量超过库存实际精度，禁止静默舍入");
        for(var source:candidates) {
            if(remaining.signum()<=0)break;
            if(source.getType()!=type)continue;
            String key=type+":"+source.getSourceId();
            BigDecimal capacity=zero(source.getAvailableQty()).subtract(used.getOrDefault(key,BigDecimal.ZERO));
            if(capacity.signum()<=0)continue;
            BigDecimal covered=remaining.min(capacity), occupied=covered;
            InventoryStockItem stock=null;
            if(type==SupplyType.STOCK) {
                stock=stocks.selectByIdForUpdate(source.getSourceId());
                if(stock==null || !StockItemStatusEnum.ACTIVE.getValue().equals(stock.getStatus())
                    || !Objects.equals(source.getInventoryItemId(),stock.getInventoryItemId())
                    || !Objects.equals(source.getWarehouseId(),stock.getWarehouseId())
                    || !Objects.equals(source.getLocationId(),stock.getLocationId())
                    || !Objects.equals(source.getBatchNo(),stock.getBatchNo())
                    || !Objects.equals(source.getRollNo(),stock.getRollNo())
                    || (request.getWarehouseId()!=null && !Objects.equals(request.getWarehouseId(),stock.getWarehouseId()))
                    || (stock.getExpiryDate()!=null && stock.getExpiryDate().isBefore(request.getDemandDate())))
                    throw new BusinessException("库存批次身份/仓库/资格已变化，请重新试算");
                if(stock.getRollNo()!=null) {
                    if(zero(stock.getReservedQuantity()).signum()!=0) throw new BusinessException("该卷已被其他需求占用");
                    occupied=stock.getQuantity();
                }
                if(stocks.reserveAvailable(stock.getItemId(),occupied,StockItemStatusEnum.ACTIVE.getValue())!=1)throw new BusinessException("批次可用量不足，整单确认已回滚");
                summaries.refreshSummaryByInventoryItemId(stock.getInventoryItemId());
            }
            Allocation row=new Allocation();row.setRequirementId(request.getId());row.setNodeKey(node);
            row.setSupplyType(type);row.setSourceId(source.getSourceId());row.setSourceOrderId(source.getSourceOrderId());
            row.setItemType(source.getItemType());row.setItemSourceId(source.getItemSourceId());row.setInventoryItemId(source.getInventoryItemId());row.setWarehouseId(source.getWarehouseId());row.setUnit(source.getUnit());
            row.setSourceUnitFactor(source.getSourceUnitFactor());row.setCoveredQty(covered);row.setOccupiedQty(occupied);
            row.setStatus(AllocationStatus.ACTIVE);row.setCreateBy(ManufacturingRequirementConfirmationService.actor());
            repository.insertAllocation(row);
            used.merge(key,occupied,BigDecimal::add);remaining=remaining.subtract(covered);
        }
        if(remaining.signum()>0)throw new BusinessException("可核对的"+type+"供给不足，整单确认已回滚；请检查库存身份/实际批次");
    }
    public void release(Request header,RequirementStatus status,String reason) {
        var rows=repository.allocations(header.getId());
        lockStocks(rows.stream().filter(r->r.getStatus()==AllocationStatus.ACTIVE && r.getSupplyType()==SupplyType.STOCK).map(r->{var s=new RequirementSupplyVO();s.setType(SupplyType.STOCK);s.setSourceId(r.getSourceId());return s;}).toList());
        for(var row:rows) {
            if(row.getStatus()!=AllocationStatus.ACTIVE)continue;
            BigDecimal remaining=outstanding(row);
            if(row.getSupplyType()==SupplyType.STOCK && remaining.signum()>0) {
                var stock=stocks.selectByIdForUpdate(row.getSourceId());
                if(stock==null||stocks.releaseReserved(stock.getItemId(),remaining)!=1)throw new BusinessException("需求预留与批次不一致，释放已回滚");
                summaries.refreshSummaryByInventoryItemId(stock.getInventoryItemId());
            }
            row.setReleasedQty(zero(row.getReleasedQty()).add(remaining));row.setStatus(AllocationStatus.RELEASED);
            row.setReason(reason);row.setUpdateBy(ManufacturingRequirementConfirmationService.actor());repository.updateAllocation(row);
        }
        header.setStatus(status);header.setReason(reason);header.setUpdateBy(ManufacturingRequirementConfirmationService.actor());repository.updateRequest(header);
    }
    private Execution owner(InventoryOutboundOrder order) {
        if(order==null||order.getSourceId()==null||!installed())return null;
        if("work_order".equals(order.getSourceType()))return repository.executionOwner(DocumentType.PRODUCTION,order.getSourceId());
        if("manufacturing_requirement".equals(order.getSourceType())) {
            Execution result=new Execution();result.setRequirementId(order.getSourceId());result.setNodeKey("FULFILLMENT");return result;
        }
        return null;
    }
    public BigDecimal ownedQuantity(InventoryOutboundOrder order,Long stockId) {
        var owner=owner(order);if(owner==null)return BigDecimal.ZERO;
        return repository.activeOnSource(SupplyType.STOCK,stockId,AllocationStatus.ACTIVE).stream()
                .filter(a->Objects.equals(owner.getRequirementId(),a.getRequirementId())&&Objects.equals(owner.getNodeKey(),a.getNodeKey()))
                .map(ManufacturingRequirementAllocationService::outstanding).reduce(BigDecimal.ZERO,BigDecimal::add);
    }
    /**
     * 领料预览只读口径：返回本工单已确认制造需求在库存批次上的自有预占，不包含其他工单/订单预占。
     * 只读查询，不消费、不释放、不新建预占；CONFIRMED 且存在 ACTIVE 批次分配才属于已预占自有量。
     */
    public Map<Long,BigDecimal> ownedStockQuantitiesForWorkOrder(Long workOrderId) {
        if(workOrderId==null||!installed())return Map.of();
        Execution owner=repository.executionOwner(DocumentType.PRODUCTION,workOrderId);
        if(owner==null||owner.getRequirementId()==null)return Map.of();
        Request header=repository.request(owner.getRequirementId());
        if(header==null||header.getStatus()!=RequirementStatus.CONFIRMED)return Map.of();
        Map<Long,BigDecimal> result=new HashMap<>();
        for(Allocation row:repository.allocations(owner.getRequirementId())) {
            if(row.getSupplyType()!=SupplyType.STOCK||row.getStatus()!=AllocationStatus.ACTIVE
                    ||row.getSourceId()==null||!Objects.equals(owner.getNodeKey(),row.getNodeKey()))continue;
            BigDecimal remaining=outstanding(row);
            if(remaining.signum()>0)result.merge(row.getSourceId(),remaining,BigDecimal::add);
        }
        return result;
    }
    public BigDecimal protectedQuantity(Long stockId) {
        return installed()?repository.allocated(SupplyType.STOCK,stockId,AllocationStatus.ACTIVE):BigDecimal.ZERO;
    }
    /** 在实际applyDelta之前消费同一批次的自有预留；余量仍受全体预留保护。 */
    public void beforeIssue(InventoryOutboundOrder order,InventoryStockItem stock,BigDecimal quantity) {
        if(!installed())return;
        var current=stocks.selectByIdForUpdate(stock.getItemId());
        BigDecimal owned=ownedQuantity(order,stock.getItemId());
        BigDecimal available=zero(current.getQuantity()).subtract(zero(current.getReservedQuantity())).add(owned);
        if(quantity.compareTo(available)>0)throw new BusinessException("所选批次被其他需求占用，可发量不足");
        BigDecimal consume=quantity.min(owned);
        var owner=owner(order);
        if(consume.signum()>0) {
            var header=repository.request(owner.getRequirementId());
            if(header==null||header.getStatus()!=RequirementStatus.CONFIRMED)throw new BusinessException("来源需求已失效，需先处理需求再发料");
            for(var row:repository.activeOnSource(SupplyType.STOCK,stock.getItemId(),AllocationStatus.ACTIVE)) {
                if(!Objects.equals(owner.getRequirementId(),row.getRequirementId())||!Objects.equals(owner.getNodeKey(),row.getNodeKey()))continue;
                BigDecimal used=consume.min(outstanding(row));
                if(stocks.releaseReserved(stock.getItemId(),used)!=1)throw new BusinessException("需求预留消费不一致，出库已回滚");
                row.setConsumedQty(zero(row.getConsumedQty()).add(used));
                if(outstanding(row).signum()==0)row.setStatus(AllocationStatus.CONSUMED);
                row.setReason("按来源工单/需求实际出库消费");row.setUpdateBy(ManufacturingRequirementConfirmationService.actor());repository.updateAllocation(row);
                consume=consume.subtract(used);if(consume.signum()==0)break;
            }
            summaries.refreshSummaryByInventoryItemId(current.getInventoryItemId());
        }
    }
    /** 来源已确定的实收入库，把候选供应转为真实批次预留，不重复覆盖需求。 */
    public void afterReceipt(SupplyType type,Long sourceId,InventoryStockItem stock,BigDecimal receiptQty) {
        if(sourceId==null||!installed())return;
        BigDecimal remaining=receiptQty;
        for(var row:repository.activeOnSource(type,sourceId,AllocationStatus.ACTIVE)) {
            if(remaining.signum()<=0)break;
            var header=repository.request(row.getRequirementId());
            if(header==null||header.getStatus()!=RequirementStatus.CONFIRMED)continue;
            if(row.getWarehouseId()!=null&&!Objects.equals(row.getWarehouseId(),stock.getWarehouseId()))throw new BusinessException("已分配供应实际入库仓不符，请处理需求分配后重试");
            var identity=supplyMapper.selectInventoryIdentity(stock.getInventoryItemId());
            if(identity==null||!Objects.equals(identity.getItemType(),row.getItemType())
                    ||!Objects.equals(identity.getSourceId(),row.getItemSourceId())||!Objects.equals(identity.getUnit(),row.getUnit()))
                throw new BusinessException("实际入库身份或单位与需求分配不符，禁止跨产品/材料转移预留");
            BigDecimal covered=remaining.min(outstanding(row));
            BigDecimal occupied=stock.getRollNo()==null?covered:stock.getQuantity();
            if(stock.getRollNo()!=null && zero(stocks.selectByIdForUpdate(stock.getItemId()).getReservedQuantity()).signum()>0)break;
            if(stocks.reserveAvailable(stock.getItemId(),occupied,StockItemStatusEnum.ACTIVE.getValue())!=1)throw new BusinessException("实收供应转批次预留失败，入库已回滚");
            Allocation child=new Allocation();child.setRequirementId(row.getRequirementId());child.setNodeKey(row.getNodeKey());
            child.setSupplyType(SupplyType.STOCK);child.setSourceId(stock.getItemId());child.setInventoryItemId(stock.getInventoryItemId());
            child.setItemType(row.getItemType());child.setItemSourceId(row.getItemSourceId());child.setWarehouseId(stock.getWarehouseId());child.setUnit(row.getUnit());child.setSourceUnitFactor(BigDecimal.ONE);
            child.setCoveredQty(covered);child.setOccupiedQty(occupied);child.setParentAllocationId(row.getId());
            child.setStatus(AllocationStatus.ACTIVE);child.setReason("实际收货/入库转批次预留");child.setCreateBy(ManufacturingRequirementConfirmationService.actor());repository.insertAllocation(child);
            row.setConsumedQty(zero(row.getConsumedQty()).add(covered));
            if(outstanding(row).signum()==0)row.setStatus(AllocationStatus.TRANSFERRED);
            row.setReason("供应已转实际批次，保留分配追溯");row.setUpdateBy(ManufacturingRequirementConfirmationService.actor());repository.updateAllocation(row);
            remaining=remaining.subtract(covered);if(stock.getRollNo()!=null)break;
        }
        summaries.refreshSummaryByInventoryItemId(stock.getInventoryItemId());
    }
    /** 用户触发核查：失效整单受控释放；不是自动开单/定时重算。读模型批量IN组装，禁止跨聚合JOIN。 */
    public String invalidReason(Request header,RequirementSummaryVO snapshot,com.jjx.production.mapper.ManufacturingSupplySnapshotMapper mapper) {
        for(var basis:snapshot.getBomFingerprints().entrySet()) {
            var bom=mapper.selectBom(basis.getKey());
            if(bom==null||!basis.getValue().equals(ManufacturingRequirementConfirmationService.digest(
                    ManufacturingRequirementConfirmationService.json(List.of(bom,mapper.selectBomLines(basis.getKey()))))))return "BOM依据已变更，请重新试算";
        }
        var product=mapper.selectProduct(header.getProductId());
        if(product==null||!Objects.equals(product.getUnit(),snapshot.getProductUnit()))return "成品档案或单位已变化";
        var materials=new HashMap<Long,com.jjx.production.mapper.ManufacturingSupplySnapshotMapper.MaterialRow>();
        var materialIds=snapshot.getLines().stream().map(RequirementLineVO::getMaterialId).distinct().toList();
        if(!materialIds.isEmpty())for(var material:mapper.selectMaterialsForValidation(materialIds))materials.put(material.getMaterialId(),material);
        for(var line:snapshot.getLines()) {
            var material=materials.get(line.getMaterialId());
            if(material==null||!com.jjx.common.enums.StatusEnum.NORMAL.getCode().equals(material.getStatus())
                    ||!Objects.equals(line.getStockUnit(),material.getUnit()))return "物料档案/单位或启停状态已变化："+line.getMaterialCode();
        }
        var active=repository.allocations(header.getId()).stream().filter(r->r.getStatus()==AllocationStatus.ACTIVE).toList();
        for(var row:active)if(row.getSupplyType()==SupplyType.STOCK) {
            var stock=stocks.selectByIdForUpdate(row.getSourceId());
            if(stock==null||!StockItemStatusEnum.ACTIVE.getValue().equals(stock.getStatus())
                    ||!Objects.equals(stock.getInventoryItemId(),row.getInventoryItemId())||!Objects.equals(stock.getWarehouseId(),row.getWarehouseId())
                    ||zero(stock.getQuantity()).compareTo(zero(stock.getReservedQuantity()))<0
                    ||(stock.getExpiryDate()!=null&&stock.getExpiryDate().isBefore(header.getDemandDate())))return "已分配库存批次失效或余额异常："+row.getSourceId();
        }
        var ownedPurchase=new HashSet<Long>();var ownedProduction=new HashSet<Long>();
        for(var execution:repository.executions(header.getId())) {
            if(execution.getDocumentType()==DocumentType.PURCHASE)ownedPurchase.add(execution.getDocumentId());else ownedProduction.add(execution.getDocumentId());
        }
        var purchaseIds=active.stream().filter(r->r.getSupplyType()==SupplyType.PURCHASE).map(Allocation::getSourceId).distinct().sorted().toList();
        if(!purchaseIds.isEmpty()) {
            var items=mapper.selectPurchaseItemsForValidation(purchaseIds);
            var itemMap=new HashMap<Long,com.jjx.production.mapper.ManufacturingSupplySnapshotMapper.PurchaseSupplyRow>();items.forEach(i->itemMap.put(i.getItemId(),i));
            var orderIds=items.stream().map(com.jjx.production.mapper.ManufacturingSupplySnapshotMapper.PurchaseSupplyRow::getOrderId).distinct().toList();
            var orders=new HashMap<Long,com.jjx.production.mapper.ManufacturingSupplySnapshotMapper.PurchaseSupplyRow>();
            if(!orderIds.isEmpty())mapper.selectPurchaseOrdersForValidation(orderIds).forEach(o->orders.put(o.getOrderId(),o));
            var committed=new HashMap<Long,BigDecimal>();repository.committedBySources(SupplyType.PURCHASE,purchaseIds).forEach(r->committed.put(r.getSourceId(),r.getOccupiedQty()));
            for(var row:active)if(row.getSupplyType()==SupplyType.PURCHASE) {
                var item=itemMap.get(row.getSourceId());var order=item==null?null:orders.get(item.getOrderId());
                if(order==null||order.getExpectedDeliveryDate()==null||order.getExpectedDeliveryDate().isAfter(header.getDemandDate())
                        ||!approvalEligible(order.getApprovalStatus(),ownedPurchase.contains(order.getOrderId()))
                        ||!"MATERIAL".equals(row.getItemType())||!Objects.equals(item.getMaterialId(),row.getItemSourceId())
                        ||!unitEligible(item.getUnit(),row,materials)
                        ||zero(item.getQuantity()).multiply(row.getSourceUnitFactor()).compareTo(committed.get(row.getSourceId()))<0)
                    return "采购供应资格、数量、单位或交期已变化："+row.getSourceId();
            }
        }
        var productionIds=active.stream().filter(r->r.getSupplyType()==SupplyType.PRODUCTION).map(Allocation::getSourceId).distinct().sorted().toList();
        if(!productionIds.isEmpty()) {
            var orders=new HashMap<Long,com.jjx.production.mapper.ManufacturingSupplySnapshotMapper.MaterialProductionSupplyRow>();
            mapper.selectProductionForValidation(productionIds).forEach(o->orders.put(o.getOrderId(),o));
            var committed=new HashMap<Long,BigDecimal>();repository.committedBySources(SupplyType.PRODUCTION,productionIds).forEach(r->committed.put(r.getSourceId(),r.getOccupiedQty()));
            for(var row:active)if(row.getSupplyType()==SupplyType.PRODUCTION) {
                var order=orders.get(row.getSourceId());
                if(order==null||!(approvalEligible(order.getApprovalStatus(),ownedProduction.contains(row.getSourceId()))
                        || (ownedProduction.contains(row.getSourceId())&&com.jjx.production.enums.ProductionOrderStatusEnum.DRAFT.getValue().equals(order.getOrderStatus())
                            &&!com.jjx.common.enums.ApproveStatusEnum.REJECTED.getValue().equals(order.getApprovalStatus())
                            &&!com.jjx.common.enums.ApproveStatusEnum.CANCELLED.getValue().equals(order.getApprovalStatus())))
                        || order.getOrderStatus()==null
                        || Set.of(com.jjx.production.enums.ProductionOrderStatusEnum.CANCELLED.getValue(),com.jjx.production.enums.ProductionOrderStatusEnum.CLOSED.getValue(),
                                  com.jjx.production.enums.ProductionOrderStatusEnum.REJECTED.getValue(),com.jjx.production.enums.ProductionOrderStatusEnum.OVERDUE.getValue()).contains(order.getOrderStatus())
                        ||order.getPlanEndDate()==null||order.getPlanEndDate().isAfter(header.getDemandDate())
                        ||!unitEligible(order.getProductUnit(),row,materials)
                        ||zero(order.getPlannedQuantity()).multiply(row.getSourceUnitFactor()).compareTo(committed.get(row.getSourceId()))<0)
                    return "生产供应资格、数量、单位或交期已变化："+row.getSourceId();
            }
        }
        return null;
    }
    private boolean approvalEligible(Integer status,boolean ownDraft) {
        return com.jjx.common.enums.ApproveStatusEnum.APPROVED.getValue().equals(status)
                ||(ownDraft&&(com.jjx.common.enums.ApproveStatusEnum.DRAFT.getValue().equals(status)||com.jjx.common.enums.ApproveStatusEnum.PENDING.getValue().equals(status)));
    }
    private boolean unitEligible(String current,Allocation row,Map<Long,com.jjx.production.mapper.ManufacturingSupplySnapshotMapper.MaterialRow> materials) {
        if(current!=null&&current.trim().equalsIgnoreCase(row.getUnit().trim()))return BigDecimal.ONE.compareTo(row.getSourceUnitFactor())==0;
        var material=materials.get(row.getItemSourceId());
        return "MATERIAL".equals(row.getItemType())&&material!=null&&Objects.equals(material.getUnit(),row.getUnit())&&Objects.equals(material.getUnitAlt(),current)
                &&material.getUnitConv()!=null&&material.getUnitConv().compareTo(row.getSourceUnitFactor())==0;
    }

    public void assertSourceEditable(SupplyType type,Long sourceOrderId) {
        if(installed()&&!repository.activeOnOrder(type,sourceOrderId,AllocationStatus.ACTIVE).isEmpty())
            throw new BusinessException("该单据已关联确认需求，请先取消/释放来源需求再修改数量、单位或交期");
    }
    public void invalidateSourceOrder(SupplyType type,Long sourceOrderId,String reason) {
        if(!installed())return;
        var ids=repository.activeOnOrder(type,sourceOrderId,AllocationStatus.ACTIVE).stream().map(Allocation::getRequirementId).distinct().sorted().toList();
        for(Long id:ids) {var header=repository.lockRequest(id);if(header!=null&&header.getStatus()==RequirementStatus.CONFIRMED)release(header,RequirementStatus.INVALIDATED,reason);}
    }
    public void invalidateSource(SupplyType type,Long sourceId,String reason) {
        if(!installed())return;
        var ids=repository.activeOnSource(type,sourceId,AllocationStatus.ACTIVE).stream().map(Allocation::getRequirementId).distinct().sorted().toList();
        for(Long id:ids) {
            var header=repository.lockRequest(id);
            if(header!=null&&header.getStatus()==RequirementStatus.CONFIRMED)release(header,RequirementStatus.INVALIDATED,reason);
        }
    }
}
