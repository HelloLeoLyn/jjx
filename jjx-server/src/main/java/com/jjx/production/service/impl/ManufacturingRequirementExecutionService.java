package com.jjx.production.service.impl;

import com.jjx.common.enums.ApproveStatusEnum;
import com.jjx.common.enums.StatusEnum;
import com.jjx.common.exception.BusinessException;
import com.jjx.production.domain.dto.RequirementExecutionRequest;
import com.jjx.production.domain.model.ManufacturingRequirementState.*;
import com.jjx.production.domain.vo.*;
import com.jjx.production.enums.ManufacturingRequirementEnums.*;
import com.jjx.production.mapper.*;
import com.jjx.purchase.mapper.PurchaseOrderItemMapper;
import com.jjx.purchase.mapper.PurchaseSupplierMapper;
import com.jjx.purchase.service.impl.PurchaseOrderServiceImpl;
import com.jjx.product.enums.ProductEnums;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.*;

/** 用户明确开单，复用既有生产/采购服务；开单与需求关联同事务，幂等且不二次净额。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor=Exception.class)
public class ManufacturingRequirementExecutionService {
    private final ManufacturingRequirementConfirmationService confirmations;
    private final ManufacturingRequirementRepository repository;
    private final ManufacturingSupplySnapshotMapper sources;
    private final ProductionOrderServiceImpl production;
    private final PurchaseOrderServiceImpl purchasing;
    private final PurchaseOrderItemMapper purchaseItems;
    private final PurchaseSupplierMapper suppliers;
    private final ManufacturingRequirementAllocationService allocations;

    @Transactional(readOnly=true)
    public Execution source(DocumentType type,Long documentId) { confirmations.requireInstalled();return repository.executionOwner(type,documentId); }

    public Execution create(Long id,DocumentType type,RequirementExecutionRequest request) {
        confirmations.requireInstalled();
        if(request==null||request.getActionKey()==null||!request.getActionKey().matches("[A-Za-z0-9_-]{8,80}")||request.getNodeKey()==null)
            throw new BusinessException("请提供有效开单动作键和需求节点");
        String actionHash=ManufacturingRequirementConfirmationService.digest(request.getActionKey());
        String hash=ManufacturingRequirementConfirmationService.digest(type+"|"+ManufacturingRequirementConfirmationService.json(request));
        Request header=repository.lockRequest(id);
        if(header==null)throw new BusinessException("需求确认单不存在");
        for(var existing:repository.executions(id)) {
            if(Objects.equals(actionHash,existing.getActionKey())) {
                if(type!=existing.getDocumentType()||!hash.equals(existing.getRequestHash()))throw new BusinessException("同一开单动作键内容不同");
                return existing;
            }
            if(type==existing.getDocumentType()&&Objects.equals(request.getNodeKey(),existing.getNodeKey()))throw new BusinessException("该需求节点已有执行单据，请查看原单，不能重复开单");
        }
        if(header.getStatus()!=RequirementStatus.CONFIRMED)throw new BusinessException("需求已取消或失效，不能继续开单");
        var snapshot=ManufacturingRequirementConfirmationService.read(header.getResultSnapshot(),RequirementSummaryVO.class);
        // 不重算净需求（自有预留已影响可用量），只校核冻结的BOM/行依据仍一致。
        if(snapshot.getBomFingerprints()==null||snapshot.getBomFingerprints().isEmpty())throw new BusinessException("需求缺少BOM依据快照，请取消后重新确认");
        for(var basis:snapshot.getBomFingerprints().entrySet()) {
            var bom=sources.selectBom(basis.getKey());
            if(bom==null||!basis.getValue().equals(ManufacturingRequirementConfirmationService.digest(
                    ManufacturingRequirementConfirmationService.json(List.of(bom,sources.selectBomLines(basis.getKey()))))))
                throw new BusinessException("BOM依据已变化，请处理原需求并重新确认");
        }
        Execution result=new Execution();result.setRequirementId(id);result.setNodeKey(request.getNodeKey());
        result.setDocumentType(type);result.setActionKey(actionHash);result.setRequestHash(hash);
        result.setCreateBy(ManufacturingRequirementConfirmationService.actor());
        var command=ManufacturingRequirementConfirmationService.read(ManufacturingRequirementConfirmationService.json(request),RequirementExecutionRequest.class);
        if(type==DocumentType.PRODUCTION) createProduction(header,snapshot,command,result);
        else createPurchase(header,snapshot,command,result);
        repository.insertExecution(result);
        return result;
    }
    private void createProduction(Request header,RequirementSummaryVO snapshot,RequirementExecutionRequest request,Execution result) {
        var node=snapshot.getNodes().stream().filter(n->("NODE:"+n.getNodeId()).equals(request.getNodeKey())).findFirst()
                .orElseThrow(()->new BusinessException("生产需求节点不存在"));
        BigDecimal qty=ManufacturingRequirementAllocationService.quantity(node.getExpandQtyExact());
        if(qty.signum()<=0)throw new BusinessException("该节点无需新增生产");
        var dto=request.getProduction();
        if(dto==null||dto.getOrderNo()==null||dto.getOrderNo().isBlank()||dto.getPlanStartDate()==null||dto.getPlanEndDate()==null
                ||dto.getPlanStartDate().isAfter(dto.getPlanEndDate())||dto.getPlanEndDate().isAfter(header.getDemandDate()))
            throw new BusinessException("请填写工单编号及不晚于需求日期的有效计划起止日期");
        dto.setOrderType("WORK_ORDER");dto.setParentOrderId(null);dto.setSalesOrderId(null);dto.setSalesOrderNo(null);
        dto.setProductId(header.getProductId());dto.setProductCode(node.getOutputCode());dto.setProductName(node.getOutputName());
        dto.setProductUnit(node.getOutputUnit());dto.setOutputType(node.getOutputType());dto.setOutputId(node.getOutputId());
        dto.setBomId(node.getBomId());dto.setBomCode(node.getBomCode());dto.setPlannedQuantity(qty);
        if(dto.getRoutingId()!=null) {
            var route=sources.selectRoutingForRequirement(dto.getRoutingId());
            if(route==null||!ApproveStatusEnum.APPROVED.getValue().equals(route.getApproveStatus())
                    || !Objects.equals(node.getOutputType(),route.getOutputType()==null?"PRODUCT":route.getOutputType())
                    || !Objects.equals(node.getOutputId(),route.getOutputId()==null?route.getProductId():route.getOutputId()))
                throw new BusinessException("所选工艺路线未批准或产出身份与本节点不符");
        }
        Long orderId=production.createOrder(dto);
        result.setDocumentId(orderId);result.setDocumentNo(dto.getOrderNo());result.setQuantity(qty);result.setUnit(node.getOutputUnit());
        if("PRODUCT".equals(node.getOutputType())) {
            future(header,"FULFILLMENT",SupplyType.PRODUCTION,orderId,orderId,qty,node.getOutputUnit(),"PRODUCT",header.getProductId());
        } else {
            var line=snapshot.getLines().stream().filter(l->Objects.equals(l.getMaterialId(),node.getOutputId())).findFirst().orElseThrow();
            for(var source:line.getSources()) if(Objects.equals(node.getBomId(),source.getSubBomId())) {
                BigDecimal coverage=ManufacturingRequirementAllocationService.quantity(source.getGapQtyExact());
                if(coverage.signum()>0) future(header,"NODE:"+source.getParentNodeId(),SupplyType.PRODUCTION,orderId,orderId,coverage,line.getStockUnit(),"MATERIAL",line.getMaterialId());
            }
        }
    }
    private void createPurchase(Request header,RequirementSummaryVO snapshot,RequirementExecutionRequest request,Execution result) {
        var line=snapshot.getLines().stream().filter(l->("BUY:"+l.getMaterialId()).equals(request.getNodeKey())).findFirst()
                .orElseThrow(()->new BusinessException("采购需求节点不存在"));
        BigDecimal qty=ManufacturingRequirementAllocationService.quantity(line.getPurchaseGapQtyExact());
        if(qty.signum()<=0)throw new BusinessException("该节点无需新增采购");
        var dto=request.getPurchase();
        if(dto==null||dto.getSupplierId()==null||dto.getOrderDate()==null||dto.getExpectedDeliveryDate()==null
                ||dto.getExpectedDeliveryDate().isAfter(header.getDemandDate())||dto.getOrderDate().isAfter(dto.getExpectedDeliveryDate())
                ||dto.getItems()==null||dto.getItems().size()!=1)
            throw new BusinessException("请填写供应商、有效采购日期/交期和该物料的单行采购信息");
        var supplier=suppliers.selectById(dto.getSupplierId());
        if(supplier==null||!StatusEnum.NORMAL.getCode().equals(supplier.getStatus()))throw new BusinessException("供应商不存在或已停用");
        var material=sources.selectMaterial(line.getMaterialId());
        if(material==null||!StatusEnum.NORMAL.getCode().equals(material.getStatus())||!Objects.equals(material.getUnit(),line.getStockUnit()))
            throw new BusinessException("需求物料状态或单位已变化，请重新确认需求");
        var item=dto.getItems().getFirst();
        // 强制同料基本单位；分切/替代及卷类实际包装参数仍由采购既有计算器校核。
        item.setItemId(null);item.setMaterialId(line.getMaterialId());item.setMaterialCode(line.getMaterialCode());item.setMaterialName(line.getMaterialName());
        item.setUnit(line.getStockUnit());item.setQuantity(qty);
        if(item.getPurchaseUnit()==null||item.getPurchaseUnit().equals(line.getStockUnit())) {item.setPurchaseUnit(line.getStockUnit());item.setPurchaseQuantity(qty);}
        dto.setOrderId(null);dto.setSaveAsPlan(false);dto.setApprovalStatus(ApproveStatusEnum.DRAFT.getValue());dto.setSupplierName(supplier.getSupplierName());
        purchasing.insertOrder(dto);
        var items=purchaseItems.selectItemsByOrderId(dto.getOrderId());
        if(items.size()!=1||items.getFirst().getQuantity().compareTo(qty)!=0||!Objects.equals(items.getFirst().getUnit(),line.getStockUnit()))
            throw new BusinessException("采购计算结果与冻结需求不一致，开单和关联已回滚");
        result.setDocumentId(dto.getOrderId());result.setDocumentNo(dto.getOrderNo());result.setQuantity(qty);result.setUnit(line.getStockUnit());
        for(var source:line.getSources()) if(!"make".equalsIgnoreCase(source.getSourceType())) {
            BigDecimal coverage=ManufacturingRequirementAllocationService.quantity(source.getGapQtyExact());
            if(coverage.signum()>0)future(header,"NODE:"+source.getParentNodeId(),SupplyType.PURCHASE,items.getFirst().getItemId(),dto.getOrderId(),coverage,line.getStockUnit(),"MATERIAL",line.getMaterialId());
        }
    }
    private void future(Request header,String node,SupplyType type,Long sourceId,Long sourceOrderId,BigDecimal qty,String unit,String itemType,Long itemSourceId) {
        Allocation row=new Allocation();row.setRequirementId(header.getId());row.setNodeKey(node);row.setSupplyType(type);
        row.setItemType(itemType);row.setItemSourceId(itemSourceId);row.setWarehouseId(header.getWarehouseId());row.setSourceId(sourceId);row.setSourceOrderId(sourceOrderId);row.setUnit(unit);row.setSourceUnitFactor(BigDecimal.ONE);
        row.setOccupiedQty(qty);row.setCoveredQty(qty);row.setStatus(AllocationStatus.ACTIVE);row.setCreateBy(ManufacturingRequirementConfirmationService.actor());
        repository.insertAllocation(row);
    }
}
