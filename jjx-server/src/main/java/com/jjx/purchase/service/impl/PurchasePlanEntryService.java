package com.jjx.purchase.service.impl;

import com.jjx.common.enums.ApproveStatusEnum;
import com.jjx.common.enums.StatusEnum;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.util.UnitCodes;
import com.jjx.inventory.domain.InventoryMaterial;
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
        var expansion = demandCalculator().expandMaterial(id, quantity);
        r.put("bomRelation", demandCalculator().relationPayload(expansion, demandQuantity));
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

    /** 一个 BOM 组叶物料的采购明细与本次供应商。 */
    public record SchemeItem(Long supplierId, PurchaseOrderItemDTO item) {}

    public record SchemeRequest(Long sourceMaterialId, BigDecimal demandQuantity, Long supplierId,
                                LocalDate needDate, LocalDate expectedDeliveryDate, PurchaseOrderItemDTO item,
                                String purchaseMode, List<SchemeItem> groupItems) {
        public SchemeRequest(Long sourceMaterialId, BigDecimal demandQuantity, Long supplierId,
                             LocalDate needDate, LocalDate expectedDeliveryDate, PurchaseOrderItemDTO item) {
            this(sourceMaterialId, demandQuantity, supplierId, needDate, expectedDeliveryDate, item, null, null);
        }
    }

    public record SchemeItemPreview(Long supplierId, String supplierName, PurchaseOrderItemDTO item,
                                    PurchasePlanSchemeStatus status, String message) {}

    public record SchemePreview(PurchaseOrderItemDTO item, String supplierName,
                                PurchasePlanSchemeStatus status, BigDecimal coveredQuantity,
                                BigDecimal remainingQuantity, String message,
                                Map<String, Object> materialRelation,
                                List<SchemeItemPreview> items) {}

    /** 只读校核：数量/金额沿用采购订单规则；本料与 BOM 组二选一，不混用/重复采购。 */
    @Transactional(readOnly=true)
    public SchemePreview scheme(SchemeRequest request) {
        if (request == null || (request.item() == null
                && (request.groupItems() == null || request.groupItems().isEmpty()))) {
            throw new BusinessException("请选择采购物料");
        }
        var source = requireMaterial(request.sourceMaterialId());
        if (!StatusEnum.NORMAL.getCode().equals(source.getStatus())) {
            throw new BusinessException("原需求物料已停用，请重新选择");
        }
        if (request.demandQuantity() != null && request.demandQuantity().signum() < 0) {
            throw new BusinessException("原始需求不能为负数");
        }
        BigDecimal demand = request.demandQuantity();
        BigDecimal expansionDemand = demand == null || demand.signum() <= 0 ? BigDecimal.ONE : demand;
        // 后端唯一展开规则：需求物料有显式制造 BOM 时递归展开整组叶物料；缺 BOM/歧义/环保持待确认。
        var expansion = demandCalculator().expandMaterial(source.getMaterialId(), expansionDemand);
        Map<String, Object> relation = demandCalculator().relationPayload(expansion, demand);
        boolean late = request.needDate() != null && request.expectedDeliveryDate() != null
                && request.expectedDeliveryDate().isAfter(request.needDate());
        String deliveryNote = late ? "；预计到货晚于需求日期，请核对交期" : "";
        String mode = purchaseMode(request, source, expansion);

        if ("SELF".equals(mode)) {
            return selfScheme(request, source, expansion, relation, demand, deliveryNote);
        }
        if ("GROUP".equals(mode)) {
            return groupScheme(request, source, expansion, relation, demand, deliveryNote);
        }
        return mismatchScheme(request, source, expansion, relation, deliveryNote);
    }

    private String purchaseMode(SchemeRequest request, InventoryMaterial source,
                                BomMaterialDemandService.Expansion expansion) {
        String raw = request.purchaseMode();
        if (raw != null) {
            if ("self".equalsIgnoreCase(raw) || "child".equalsIgnoreCase(raw)) return "SELF";
            if ("group".equalsIgnoreCase(raw) || "parent".equalsIgnoreCase(raw)
                    || "bom".equalsIgnoreCase(raw)) return "GROUP";
        }
        if (request.groupItems() != null && !request.groupItems().isEmpty()) return "GROUP";
        if (request.item() != null) {
            if (Objects.equals(request.item().getMaterialId(), source.getMaterialId())) return "SELF";
            if (expansion.ok() && expansion.leaves().stream()
                    .anyMatch(leaf -> Objects.equals(leaf.materialId(), request.item().getMaterialId()))) {
                return "GROUP";
            }
        }
        return null;
    }

    private SchemePreview selfScheme(SchemeRequest request, InventoryMaterial source,
                                     BomMaterialDemandService.Expansion expansion,
                                     Map<String, Object> relation, BigDecimal demand, String deliveryNote) {
        if (request.item() == null) throw new BusinessException("请选择采购物料");
        if (!Objects.equals(source.getMaterialId(), request.item().getMaterialId())) {
            String reason = "本料方案只能采购原需求物料[" + source.getMaterialCode()
                    + "]，不能生成 BOM 组或替代物料采购单，待技术确认";
            return needsConfirmation(request.item(), request.supplierId(), relation, reason + deliveryNote);
        }
        String supplierName = validateSupplier(request.supplierId());
        var priced = price(source, request.item(), request.supplierId());
        BigDecimal covered = demand == null ? null : priced.getQuantity().min(demand);
        BigDecimal remaining = demand == null ? null : demand.subtract(covered).max(BigDecimal.ZERO);
        String message = demand == null ? "未提供原始需求，本次只校核采购数量与金额"
                : "同一物料（本料），覆盖量按物料基本单位计算；不表示已经到货";
        if (request.supplierId() == null) {
            return new SchemePreview(priced, null, PurchasePlanSchemeStatus.UNARRANGED, covered,
                    remaining, "请选择本次采购供应商" + deliveryNote, relation,
                    List.of(new SchemeItemPreview(null, null, priced,
                            PurchasePlanSchemeStatus.UNARRANGED, "请选择本次采购供应商" + deliveryNote)));
        }
        return new SchemePreview(priced, supplierName, PurchasePlanSchemeStatus.READY, covered,
                remaining, message + deliveryNote, relation,
                List.of(new SchemeItemPreview(request.supplierId(), supplierName, priced,
                        PurchasePlanSchemeStatus.READY, message + deliveryNote)));
    }

    private SchemePreview groupScheme(SchemeRequest request, InventoryMaterial source,
                                      BomMaterialDemandService.Expansion expansion,
                                      Map<String, Object> relation, BigDecimal demand, String deliveryNote) {
        if (!expansion.ok()) {
            String reason = expansion.message() == null || expansion.message().isBlank()
                    ? "BOM 组无法确定，保持待确认" : expansion.message();
            return new SchemePreview(null, null, PurchasePlanSchemeStatus.NEEDS_CONFIRMATION,
                    null, null, reason + deliveryNote, relation, List.of());
        }
        List<SchemeItem> requested = new ArrayList<>();
        if (request.groupItems() != null) requested.addAll(request.groupItems());
        if (requested.isEmpty() && request.item() != null) {
            requested.add(new SchemeItem(request.supplierId(), request.item()));
        }
        Map<Long, BomMaterialDemandService.Leaf> leaves = new LinkedHashMap<>();
        for (var leaf : expansion.leaves()) leaves.put(leaf.materialId(), leaf);
        Map<Long, SchemeItem> provided = new LinkedHashMap<>();
        for (SchemeItem groupItem : requested) {
            if (groupItem == null || groupItem.item() == null || groupItem.item().getMaterialId() == null) {
                return groupNeedsConfirmation(relation, "BOM 组明细缺少采购物料" + deliveryNote);
            }
            Long materialId = groupItem.item().getMaterialId();
            if (Objects.equals(materialId, source.getMaterialId())) {
                return groupNeedsConfirmation(relation, "BOM 组方案只能采购展开叶物料，不能同时采购原需求物料["
                        + source.getMaterialCode() + "]" + deliveryNote);
            }
            if (!leaves.containsKey(materialId)) {
                return groupNeedsConfirmation(relation, "采购物料[" + groupItem.item().getMaterialCode()
                        + "]不在 BOM 展开叶物料中" + deliveryNote);
            }
            if (provided.put(materialId, groupItem) != null) {
                return groupNeedsConfirmation(relation, "BOM 组同一叶物料重复，不能重复采购/抵扣" + deliveryNote);
            }
        }
        List<String> missing = new ArrayList<>();
        for (var leaf : expansion.leaves()) {
            if (!provided.containsKey(leaf.materialId())) missing.add(leaf.materialCode());
        }
        if (!missing.isEmpty()) {
            return groupNeedsConfirmation(relation, "BOM 组须整组采购，缺少叶物料[" + String.join("、", missing)
                    + "]" + deliveryNote);
        }

        List<SchemeItemPreview> previews = new ArrayList<>();
        List<BigDecimal> coverages = new ArrayList<>();
        boolean noSupplier = false;
        for (var leaf : expansion.leaves()) {
            SchemeItem groupItem = provided.get(leaf.materialId());
            var actual = requireMaterial(leaf.materialId());
            if (!StatusEnum.NORMAL.getCode().equals(actual.getStatus())) {
                throw new BusinessException("采购物料[" + actual.getMaterialCode() + "]已停用，请重新选择");
            }
            String supplierName = validateSupplier(groupItem.supplierId());
            var priced = price(actual, groupItem.item(), groupItem.supplierId());
            String itemMessage = "按 BOM 组叶物料：" + source.getMaterialCode() + " "
                    + (demand == null ? "" : demand.stripTrailingZeros().toPlainString() + " ")
                    + Objects.requireNonNullElse(expansion.sourceUnit(), "")
                    + " → " + leaf.materialCode() + " "
                    + Objects.requireNonNullElse(leaf.quantity(), BigDecimal.ZERO).stripTrailingZeros().toPlainString()
                    + " " + Objects.requireNonNullElse(leaf.unit(), "")
                    + (leaf.conversionText() == null ? "" : "（" + leaf.conversionText() + "）");
            if (groupItem.supplierId() == null) {
                noSupplier = true;
                previews.add(new SchemeItemPreview(null, null, priced,
                        PurchasePlanSchemeStatus.UNARRANGED, "请选择本次采购供应商" + deliveryNote));
                continue;
            }
            if (demand != null && leaf.unitQuantity() != null && leaf.unitQuantity().signum() > 0) {
                coverages.add(priced.getQuantity().divide(leaf.unitQuantity(), 6, RoundingMode.HALF_UP)
                        .min(demand).max(BigDecimal.ZERO));
            }
            previews.add(new SchemeItemPreview(groupItem.supplierId(), supplierName, priced,
                    PurchasePlanSchemeStatus.READY, itemMessage + deliveryNote));
        }
        BigDecimal covered = null;
        BigDecimal remaining = null;
        if (demand != null && coverages.size() == expansion.leaves().size() && !coverages.isEmpty()) {
            covered = coverages.stream().min(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
            remaining = demand.subtract(covered).max(BigDecimal.ZERO);
        }
        String leafText = expansion.leaves().stream()
                .map(leaf -> leaf.materialCode() + " "
                        + Objects.requireNonNullElse(leaf.quantity(), BigDecimal.ZERO).stripTrailingZeros().toPlainString()
                        + Objects.requireNonNullElse(leaf.unit(), ""))
                .collect(java.util.stream.Collectors.joining("、"));
        String message = noSupplier
                ? "请为 BOM 组内每个叶物料选择本次供应商" + deliveryNote
                : "按母规格（BOM 组，" + expansion.leaves().size() + " 个叶物料）：" + source.getMaterialCode() + " "
                    + (demand == null ? "" : demand.stripTrailingZeros().toPlainString() + " ")
                    + Objects.requireNonNullElse(expansion.sourceUnit(), "")
                    + " → " + leafText
                    + "；整组进入采购计划，覆盖量/剩余缺口按原需求单位折算；不表示已经到货" + deliveryNote;
        PurchaseOrderItemDTO first = previews.isEmpty() ? request.item() : previews.get(0).item();
        String firstSupplier = previews.isEmpty() ? null : previews.get(0).supplierName();
        return new SchemePreview(first, firstSupplier,
                noSupplier ? PurchasePlanSchemeStatus.UNARRANGED : PurchasePlanSchemeStatus.READY,
                covered, remaining, message, relation, List.copyOf(previews));
    }

    private SchemePreview groupNeedsConfirmation(Map<String, Object> relation, String message) {
        return new SchemePreview(null, null, PurchasePlanSchemeStatus.NEEDS_CONFIRMATION,
                null, null, message, relation, List.of());
    }

    private SchemePreview needsConfirmation(PurchaseOrderItemDTO item, Long supplierId,
                                            Map<String, Object> relation, String message) {
        String supplierName = null;
        PurchaseOrderItemDTO priced = null;
        if (item != null && item.getMaterialId() != null) {
            var actual = requireMaterial(item.getMaterialId());
            if (!StatusEnum.NORMAL.getCode().equals(actual.getStatus())) {
                throw new BusinessException("采购物料已停用，请重新选择");
            }
            supplierName = validateSupplier(supplierId);
            priced = price(actual, item, supplierId);
        }
        return new SchemePreview(priced, supplierName, PurchasePlanSchemeStatus.NEEDS_CONFIRMATION,
                null, null, message, relation,
                priced == null ? List.of() : List.of(new SchemeItemPreview(supplierId, supplierName,
                        priced, PurchasePlanSchemeStatus.NEEDS_CONFIRMATION, message)));
    }

    private SchemePreview mismatchScheme(SchemeRequest request, InventoryMaterial source,
                                         BomMaterialDemandService.Expansion expansion,
                                         Map<String, Object> relation, String deliveryNote) {
        if (request.item() == null) throw new BusinessException("请选择采购物料");
        String reason;
        if (expansion.status() == BomMaterialDemandService.ExpansionStatus.PENDING) {
            reason = expansion.message();
        } else if (expansion.ok()) {
            reason = "采购物料与 BOM 展开结果不一致或未整组选择，BOM 组共 " + expansion.leaves().size()
                    + " 个叶物料，须整组采购，待技术确认";
        } else {
            reason = "原需求物料没有制造 BOM，不能按母规格展开，不能生成替代采购单或抵扣原缺口，待技术确认；不凭名称/面积相似自动替代";
        }
        return needsConfirmation(request.item(), request.supplierId(), relation, reason + deliveryNote);
    }

    private String validateSupplier(Long supplierId) {
        if (supplierId == null) return null;
        var supplier = suppliers.selectById(supplierId);
        if (supplier == null || !StatusEnum.NORMAL.getCode().equals(supplier.getStatus())) {
            throw new BusinessException("请选择有效且正常的供应商");
        }
        return supplier.getSupplierName();
    }

    private PurchaseOrderItemDTO price(InventoryMaterial actual, PurchaseOrderItemDTO item, Long supplierId) {
        item.setMaterialCode(actual.getMaterialCode());
        item.setMaterialName(actual.getMaterialName());
        item.setMaterialSpec(actual.getSpecification());
        item.setSupplierMaterialName(actual.getSupplierMaterialName());
        item.setUnit(UnitCodes.requireDictUnit(actual.getUnit(), "采购物料基本单位"));
        var order = new PurchaseOrderDTO();
        order.setSupplierId(supplierId);
        order.setItems(List.of(item));
        return orders.previewPricing(order).getItems().get(0);
    }

    private BomMaterialDemandService demandCalculator() {
        return new BomMaterialDemandService(materials, bomMapper, bomItemMapper);
    }

    private InventoryMaterial requireMaterial(Long id) {
        var m=id==null?null:materials.selectById(id);
        if(m==null)throw new BusinessException("请选择有效物料");
        return m;
    }
}
