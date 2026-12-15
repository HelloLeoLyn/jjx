package com.jjx.purchase.service.impl;

import com.jjx.common.enums.ApproveStatusEnum;
import com.jjx.common.enums.StatusEnum;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.util.UnitCodes;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.service.impl.BomMaterialDemandService;
import com.jjx.purchase.domain.dto.PurchaseOrderDTO;
import com.jjx.purchase.domain.dto.PurchaseOrderItemDTO;
import com.jjx.purchase.domain.enums.ReceiptStatusEnum;
import com.jjx.purchase.domain.model.PurchaseQuantityPricing;
import com.jjx.purchase.mapper.PurchasePlanContextMapper;
import com.jjx.purchase.mapper.PurchaseSupplierMapper;
import com.jjx.purchase.domain.enums.PurchasePlanSchemeStatus;
import com.jjx.product.mapper.EngineeringBomItemMapper;
import com.jjx.product.mapper.EngineeringBomMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class PurchasePlanEntryService {
    private final InventoryMaterialMapper materials;
    private final PurchasePlanContextMapper context;
    private final PurchaseOrderServiceImpl orders;
    private final PurchaseSupplierMapper suppliers;
    private final EngineeringBomMapper bomMapper;
    private final EngineeringBomItemMapper bomItemMapper;

    @Transactional(readOnly=true)
    public Map<String,Object> material(Long id) {
        return material(id, null);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> material(Long id, BigDecimal demandQuantity) {
        var m=requireMaterial(id);
        String unit=UnitCodes.requireDictUnit(m.getUnit(),"物料基本单位");
        var r=new LinkedHashMap<String,Object>();
        r.put("materialId",m.getMaterialId());r.put("materialCode",m.getMaterialCode());
        r.put("materialName",m.getMaterialName());r.put("supplierMaterialName",m.getSupplierMaterialName());
        r.put("materialSpec",m.getSpecification());r.put("unit",unit);
        r.put("supplierId",m.getSupplierId());
        r.put("supplierName",m.getSupplierName());
        r.put("allowedUnits",PurchaseQuantityPricing.availableUnits(unit));
        r.put("rollWidthMm",m.getWidthMm());r.put("pieceWidthMm",m.getWidthMm());r.put("pieceLengthMm",m.getLengthMm());
        r.put("rollLengthM",m.getLengthMm()==null?null:m.getLengthMm().divide(BigDecimal.valueOf(1000)));
        r.put("archiveWidthMm",m.getWidthMm());r.put("archiveLengthMm",m.getLengthMm());
        // 查询失败直接向上传递，前端显示未读取；只有成功的空聚合才表示零。
        r.put("currentStock",context.stock(id));r.put("availableStock",context.available(id));
        r.put("inTransit",context.inTransit(id,
            List.of(ApproveStatusEnum.DRAFT.getValue(),ApproveStatusEnum.PENDING.getValue(),ApproveStatusEnum.APPROVED.getValue()),
            List.of(ReceiptStatusEnum.PENDING.getValue(),ReceiptStatusEnum.PARTIALLY_RECEIVED.getValue())));
        BigDecimal quantity = demandQuantity == null || demandQuantity.signum() <= 0 ? BigDecimal.ONE : demandQuantity;
        r.put("bomRelation", relation(demandCalculator().expandMaterial(id, quantity), demandQuantity));
        return r;
    }

    /** 不新增换算公式，计划试算委托订单保存使用的唯一入口；不接受计划客户端定价。 */
    @Transactional(readOnly=true)
    public PurchaseOrderItemDTO quantity(PurchaseOrderItemDTO item) {
        if(item==null) throw new BusinessException("请选择有效物料");
        var m=requireMaterial(item.getMaterialId());
        item.setUnit(UnitCodes.requireDictUnit(m.getUnit(),"物料基本单位"));
        item.setPriceUnit(item.getUnit());item.setUnitPrice(BigDecimal.ZERO);item.setTaxRate(BigDecimal.ZERO);
        var dto=new PurchaseOrderDTO();dto.setItems(List.of(item));
        return orders.previewPricing(dto).getItems().get(0);
    }

    public record SchemeRequest(Long sourceMaterialId, BigDecimal demandQuantity, Long supplierId,
                                LocalDate needDate, LocalDate expectedDeliveryDate, PurchaseOrderItemDTO item) {}
    public record SchemePreview(PurchaseOrderItemDTO item, String supplierName,
                                PurchasePlanSchemeStatus status, BigDecimal coveredQuantity,
                                BigDecimal remainingQuantity, String message,
                                Map<String, Object> materialRelation) {}

    /** 只读校核：数量/金额沿用采购订单规则，不从名称、面积相同或客户端状态推定跨物料可替代。 */
    @Transactional(readOnly=true)
    public SchemePreview scheme(SchemeRequest request) {
        if (request == null || request.item() == null) throw new BusinessException("请选择采购物料");
        var source = requireMaterial(request.sourceMaterialId());
        var actual = requireMaterial(request.item().getMaterialId());
        if (!StatusEnum.NORMAL.getCode().equals(source.getStatus()) || !StatusEnum.NORMAL.getCode().equals(actual.getStatus())) {
            throw new BusinessException("原需求或采购物料已停用，请重新选择");
        }
        if (request.demandQuantity() != null && request.demandQuantity().signum() < 0) {
            throw new BusinessException("原始需求不能为负数");
        }
        String supplierName = null;
        if (request.supplierId() != null) {
            var supplier = suppliers.selectById(request.supplierId());
            if (supplier == null || !StatusEnum.NORMAL.getCode().equals(supplier.getStatus())) {
                throw new BusinessException("请选择有效且正常的供应商");
            }
            supplierName = supplier.getSupplierName();
        }
        var item = request.item();
        item.setMaterialCode(actual.getMaterialCode());
        item.setMaterialName(actual.getMaterialName());
        item.setMaterialSpec(actual.getSpecification());
        item.setSupplierMaterialName(actual.getSupplierMaterialName());
        item.setUnit(UnitCodes.requireDictUnit(actual.getUnit(), "采购物料基本单位"));
        var order = new PurchaseOrderDTO();
        order.setSupplierId(request.supplierId());
        order.setItems(List.of(item));
        var priced = orders.previewPricing(order).getItems().get(0);
        BigDecimal demand = request.demandQuantity();
        BigDecimal expansionDemand = demand == null || demand.signum() <= 0 ? BigDecimal.ONE : demand;
        // 后端唯一展开规则：需求物料有显式制造 BOM 时沿 BOM 到可采购层；缺 BOM/歧义/多候选不猜。
        var expansion = demandCalculator().expandMaterial(source.getMaterialId(), expansionDemand);
        Map<String, Object> relation = relation(expansion, demand);
        boolean late = request.needDate() != null && request.expectedDeliveryDate() != null
                && request.expectedDeliveryDate().isAfter(request.needDate());
        String deliveryNote = late ? "；预计到货晚于需求日期，请核对交期" : "";

        if (Objects.equals(source.getMaterialId(), actual.getMaterialId())) {
            BigDecimal covered = demand == null ? null : priced.getQuantity().min(demand);
            BigDecimal remaining = demand == null ? null : demand.subtract(covered).max(BigDecimal.ZERO);
            String message = demand == null ? "未提供原始需求，本次只校核采购数量与金额"
                    : "同一物料（按子规格/本料），覆盖量按物料基本单位计算；不表示已经到货";
            if (request.supplierId() == null) {
                return new SchemePreview(priced, null, PurchasePlanSchemeStatus.UNARRANGED, covered, remaining,
                        "请选择本次采购供应商" + deliveryNote, relation);
            }
            return new SchemePreview(priced, supplierName, PurchasePlanSchemeStatus.READY, covered, remaining,
                    message + deliveryNote, relation);
        }

        BomMaterialDemandService.Leaf leaf = expansion.ok() && expansion.leaves().size() == 1
                ? expansion.leaves().get(0) : null;
        boolean matchesExpansion = leaf != null && Objects.equals(leaf.materialId(), actual.getMaterialId())
                && leaf.quantity() != null && leaf.quantity().signum() > 0
                && leaf.unitQuantity() != null && leaf.unitQuantity().signum() > 0;
        if (!matchesExpansion) {
            String reason;
            if (expansion.status() == BomMaterialDemandService.ExpansionStatus.PENDING) {
                reason = expansion.message();
            } else if (expansion.ok()) {
                if (expansion.leaves().size() != 1) {
                    reason = "BOM 展开对应多个可采购物料，需技术确认；不能自动替代或抵扣原缺口";
                } else if (!Objects.equals(expansion.leaves().get(0).materialId(), actual.getMaterialId())) {
                    reason = "采购物料与 BOM 展开结果[" + expansion.leaves().get(0).materialCode()
                            + "]不一致，不能自动替代或抵扣原缺口，待技术确认";
                } else {
                    reason = "BOM 展开数量或换算无法确认，待技术确认";
                }
            } else {
                reason = "原需求物料没有制造 BOM，不能按母规格展开，不能生成替代采购单或抵扣原缺口，待技术确认；不凭名称/面积相似自动替代";
            }
            return new SchemePreview(priced, supplierName, PurchasePlanSchemeStatus.NEEDS_CONFIRMATION,
                    null, null, reason + deliveryNote, relation);
        }

        BigDecimal covered = null;
        BigDecimal remaining = null;
        if (demand != null) {
            BigDecimal perSource = leaf.unitQuantity();
            if (perSource != null && perSource.signum() > 0) {
                covered = priced.getQuantity().divide(perSource, 6, RoundingMode.HALF_UP)
                        .min(demand).max(BigDecimal.ZERO);
                remaining = demand.subtract(covered).max(BigDecimal.ZERO);
            }
        }
        String message = "按母规格（BOM 展开）：" + source.getMaterialCode() + " "
                + (demand == null ? "" : demand.stripTrailingZeros().toPlainString() + " ")
                + Objects.requireNonNullElse(expansion.sourceUnit(), "")
                + " → " + leaf.materialCode() + " " + leaf.quantity().stripTrailingZeros().toPlainString()
                + " " + Objects.requireNonNullElse(leaf.unit(), "")
                + "；覆盖量/剩余缺口按原需求单位折算；不表示已经到货";
        if (request.supplierId() == null) {
            return new SchemePreview(priced, null, PurchasePlanSchemeStatus.UNARRANGED, covered, remaining,
                    "请选择本次采购供应商" + deliveryNote, relation);
        }
        return new SchemePreview(priced, supplierName, PurchasePlanSchemeStatus.READY, covered, remaining,
                message + deliveryNote, relation);
    }

    /** 展示给采购计划工作台/采购方案的关系数据；计算结论仍来自同一 BOM 展开。 */
    private Map<String, Object> relation(BomMaterialDemandService.Expansion expansion, BigDecimal demandQuantity) {
        if (expansion == null || expansion.status() == BomMaterialDemandService.ExpansionStatus.NOT_MAKE) return null;
        Map<String, Object> relation = new LinkedHashMap<>();
        relation.put("sourceMaterialId", expansion.sourceMaterialId());
        relation.put("sourceMaterialCode", expansion.sourceMaterialCode());
        relation.put("sourceMaterialName", expansion.sourceMaterialName());
        relation.put("sourceMaterialSpec", expansion.sourceMaterialSpec());
        relation.put("sourceUnit", expansion.sourceUnit());
        relation.put("bomId", expansion.bomId());
        relation.put("bomCode", expansion.bomCode());
        relation.put("bomVersion", expansion.bomVersion());
        relation.put("bomApproveStatus", expansion.bomApproveStatus());
        relation.put("bomApproveStatusLabel", expansion.bomApproveStatus() == null ? null
                : com.jjx.product.enums.ProductEnums.BomStatus.fromValue(expansion.bomApproveStatus()).getLabel());
        if (expansion.status() == BomMaterialDemandService.ExpansionStatus.PENDING) {
            relation.put("status", "MISSING_BOM");
            relation.put("message", expansion.message());
            relation.put("sourceQuantity", demandQuantity);
            return relation;
        }
        if (!expansion.ok()) return relation;
        relation.put("sourceQuantity", demandQuantity);
        if (expansion.leaves().size() != 1) {
            relation.put("status", "AMBIGUOUS");
            relation.put("message", "BOM 展开对应多个可采购物料，需技术确认");
            return relation;
        }
        var leaf = expansion.leaves().get(0);
        relation.put("status", "OK");
        relation.put("purchaseMaterialId", leaf.materialId());
        relation.put("purchaseMaterialCode", leaf.materialCode());
        relation.put("purchaseMaterialName", leaf.materialName());
        relation.put("purchaseMaterialSpec", leaf.specification());
        relation.put("purchaseUnit", leaf.unit());
        relation.put("purchaseQuantity", leaf.quantity());
        relation.put("conversionQuantity", leaf.unitQuantity());
        relation.put("conversionText", leaf.unitQuantity() != null && leaf.unitQuantity().signum() > 0
                && expansion.sourceUnit() != null && leaf.unit() != null
                ? "1 " + expansion.sourceUnit() + " = " + leaf.unitQuantity().stripTrailingZeros().toPlainString()
                    + " " + leaf.unit()
                : null);
        return relation;
    }

    private BomMaterialDemandService demandCalculator() {
        return new BomMaterialDemandService(materials, bomMapper, bomItemMapper);
    }

    private com.jjx.inventory.domain.InventoryMaterial requireMaterial(Long id) {
        var m=id==null?null:materials.selectById(id);
        if(m==null)throw new BusinessException("请选择有效物料");
        return m;
    }
}
