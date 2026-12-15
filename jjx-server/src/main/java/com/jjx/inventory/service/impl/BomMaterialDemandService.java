package com.jjx.inventory.service.impl;

import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.engineering.domain.entity.EngineeringBomItem;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.product.mapper.EngineeringBomMapper;
import com.jjx.product.mapper.EngineeringBomItemMapper;
import com.jjx.product.enums.ProductEnums;
import com.jjx.product.service.BomVersionRules;
import com.jjx.production.domain.model.BomConsumptionCalculator;
import com.jjx.production.domain.model.ExactQuantity;
import com.jjx.production.service.BomConsumptionPreviewService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** 旧预警和材料预占的需求适配层；数学规则复用生产计算器，不写库存。 */
@RequiredArgsConstructor
public final class BomMaterialDemandService {
    private final InventoryMaterialMapper materials;
    private final EngineeringBomMapper boms;
    private final EngineeringBomItemMapper items;

    /** 需求物料按显式制造关系展开后的状态；缺 BOM/歧义/环都不猜，保持待确认。 */
    public enum ExpansionStatus { OK, NOT_MAKE, PENDING }

    /** 一个可采购物料及其在本轮需求下的数量、以及每 1 个需求物料的换算数量。 */
    public record Leaf(Long materialId, String materialCode, String materialName,
                       String specification, String unit, BigDecimal quantity,
                       BigDecimal unitQuantity) {}

    /** 需求物料 → 制造 BOM → 可采购物料；bom* 是本次实际采用的下层制造 BOM。 */
    public record Expansion(ExpansionStatus status, Long sourceMaterialId, String sourceMaterialCode,
                            String sourceMaterialName, String sourceMaterialSpec, String sourceUnit,
                            BigDecimal sourceQuantity, Long bomId, String bomCode, String bomVersion,
                            Integer bomApproveStatus, List<Leaf> leaves, String message) {
        public boolean ok() { return status == ExpansionStatus.OK; }
    }

    public Demand newDemand(boolean expandManufacturing) { return new Demand(expandManufacturing); }

    /**
     * 按物料身份定位其显式制造 BOM 后展开到可采购层。
     * 只有审批通过且在有效期内的制造 BOM 可用；多条候选先取唯一当前版本，仍不唯一则待确认。
     * 物料没有制造 BOM 时按外购物料处理，不凭名称、面积或相似规格替代。
     */
    public Expansion expandMaterial(Long materialId, BigDecimal quantity) {
        if (materialId == null) throw new BusinessException("需求物料不能为空");
        InventoryMaterial source = materials.selectById(materialId);
        if (source == null) throw new BusinessException("需求物料档案不存在，不能按 BOM 展开");
        if (quantity == null || quantity.signum() < 0) throw new BusinessException("需求数量不能为负或为空");
        List<EngineeringBom> all = boms.selectList(new LambdaQueryWrapper<EngineeringBom>()
                .eq(EngineeringBom::getOutputType, "MATERIAL")
                .eq(EngineeringBom::getOutputId, materialId));
        if (all == null || all.isEmpty()) return direct(source, quantity);
        LocalDate today = LocalDate.now();
        Integer approved = ProductEnums.BomStatus.APPROVED.getValue();
        List<EngineeringBom> eligible = all.stream()
                .filter(b -> BomVersionRules.isEligible(b.getApproveStatus(), b.getEffectiveDate(),
                        b.getExpiryDate(), today, approved))
                .toList();
        if (eligible.isEmpty()) {
            return pending(source, quantity, null,
                    "缺 BOM：物料[" + source.getMaterialCode() + "]的下层制造 BOM 未批准或已失效，保持待确认");
        }
        EngineeringBom chosen;
        if (eligible.size() == 1) {
            chosen = eligible.get(0);
        } else {
            List<EngineeringBom> current = eligible.stream()
                    .filter(b -> Boolean.TRUE.equals(b.getIsCurrent())).toList();
            if (current.size() != 1) {
                return pending(source, quantity, null,
                        "物料[" + source.getMaterialCode() + "]存在多个有效制造 BOM，无法确定唯一方案，保持待确认");
            }
            chosen = current.get(0);
        }
        return expandBom(source, chosen, quantity);
    }

    /** 显式 sub_bom_id 的下层制造方案：产出身份、批准与有效期沿用既有规则。 */
    public Expansion expandSubBom(Long bomId, Long materialId, BigDecimal quantity) {
        InventoryMaterial source = materialId == null ? null : materials.selectById(materialId);
        if (source == null) return new Expansion(ExpansionStatus.PENDING, materialId, null, null, null, null,
                quantity, bomId, null, null, null, List.of(), "需求物料档案不存在，不能按 BOM 展开");
        if (bomId == null) return pending(source, quantity, null, "缺 BOM：自制件未配置下层制造 BOM，保持待确认");
        EngineeringBom bom = boms.selectById(bomId);
        if (bom == null) return pending(source, quantity, null, "缺 BOM：下层制造 BOM 不存在，保持待确认");
        if (!"MATERIAL".equalsIgnoreCase(bom.getOutputType())
                || !Objects.equals(bom.getOutputId(), materialId)) {
            return pending(source, quantity, bom, "下层制造 BOM 产出身份与需求物料不一致，保持待确认");
        }
        if (!BomVersionRules.isEligible(bom.getApproveStatus(), bom.getEffectiveDate(), bom.getExpiryDate(),
                LocalDate.now(), ProductEnums.BomStatus.APPROVED.getValue())) {
            return pending(source, quantity, bom, "缺 BOM：下层制造 BOM 未批准或已失效，保持待确认");
        }
        return expandBom(source, bom, quantity);
    }

    private Expansion expandBom(InventoryMaterial source, EngineeringBom bom, BigDecimal quantity) {
        List<EngineeringBomItem> children = items.selectList(new LambdaQueryWrapper<EngineeringBomItem>()
                .eq(EngineeringBomItem::getBomId, bom.getBomId()));
        if (children == null || children.isEmpty()) {
            return pending(source, quantity, bom, "缺 BOM：制造 BOM 没有投入明细，保持待确认");
        }
        Demand demand = new Demand(true);
        demand.add(children, quantity);
        if (!demand.issues().isEmpty()) {
            return pending(source, quantity, bom, issueMessage(demand));
        }
        Map<Long, BigDecimal> totals = demand.rounded();
        if (totals.isEmpty()) {
            return pending(source, quantity, bom, "制造 BOM 未展开到可采购物料（无 buy 层），保持待确认");
        }
        Map<Long, BigDecimal> unitTotals;
        if (quantity.compareTo(BigDecimal.ONE) == 0) {
            unitTotals = totals;
        } else {
            Demand unit = new Demand(true);
            unit.add(children, BigDecimal.ONE);
            if (!unit.issues().isEmpty()) return pending(source, quantity, bom, issueMessage(unit));
            unitTotals = unit.rounded();
        }
        List<Leaf> leaves = new ArrayList<>();
        for (Map.Entry<Long, BigDecimal> entry : totals.entrySet()) {
            InventoryMaterial archive = materials.selectById(entry.getKey());
            if (archive == null) {
                return pending(source, quantity, bom, "展开物料档案不存在，不能沿用旧ID推定单位");
            }
            leaves.add(new Leaf(archive.getMaterialId(), archive.getMaterialCode(), archive.getMaterialName(),
                    archive.getSpecification(), archive.getUnit(), entry.getValue(),
                    unitTotals.getOrDefault(entry.getKey(), BigDecimal.ZERO)));
        }
        return new Expansion(ExpansionStatus.OK, source.getMaterialId(), source.getMaterialCode(),
                source.getMaterialName(), source.getSpecification(), source.getUnit(), quantity,
                bom.getBomId(), bom.getBomCode(),
                bom.getVersion() != null && !bom.getVersion().isBlank() ? bom.getVersion() : bom.getBomVersion(),
                bom.getApproveStatus(), List.copyOf(leaves), "按制造 BOM 展开");
    }

    private Expansion direct(InventoryMaterial source, BigDecimal quantity) {
        Leaf leaf = new Leaf(source.getMaterialId(), source.getMaterialCode(), source.getMaterialName(),
                source.getSpecification(), source.getUnit(), quantity, BigDecimal.ONE);
        return new Expansion(ExpansionStatus.NOT_MAKE, source.getMaterialId(), source.getMaterialCode(),
                source.getMaterialName(), source.getSpecification(), source.getUnit(), quantity,
                null, null, null, null, List.of(leaf), "外购物料，直接按原需求处理");
    }

    private Expansion pending(InventoryMaterial source, BigDecimal quantity, EngineeringBom bom, String message) {
        return new Expansion(ExpansionStatus.PENDING, source.getMaterialId(), source.getMaterialCode(),
                source.getMaterialName(), source.getSpecification(), source.getUnit(), quantity,
                bom == null ? null : bom.getBomId(), bom == null ? null : bom.getBomCode(),
                bom == null ? null : (bom.getVersion() != null && !bom.getVersion().isBlank()
                        ? bom.getVersion() : bom.getBomVersion()),
                bom == null ? null : bom.getApproveStatus(), List.of(), message);
    }

    private String issueMessage(Demand demand) {
        return demand.issues().stream().map(issue -> String.valueOf(issue.get("message")))
                .distinct().collect(java.util.stream.Collectors.joining("；"));
    }

    public final class Demand {
        private final boolean expand;
        private final Map<Long, ExactQuantity> totals = new LinkedHashMap<>();
        private final Map<Long, InventoryMaterial> archives = new LinkedHashMap<>();
        private final List<Map<String, Object>> issues = new ArrayList<>();
        private final Set<Long> invalid = new HashSet<>();

        private Demand(boolean expand) { this.expand = expand; }

        public void add(List<EngineeringBomItem> rows, BigDecimal quantity) {
            if (quantity == null || quantity.signum() < 0) throw new BusinessException("需求数量不能为负或为空");
            if (quantity.signum() == 0 || rows == null) return;
            addRows(rows, ExactQuantity.fromDecimal(quantity), new LinkedHashSet<>(), "BOM");
        }

        private void addRows(List<EngineeringBomItem> rows, ExactQuantity output, Set<Long> path, String prefix) {
            for (EngineeringBomItem row : rows) {
                if (row == null) continue;
                String location = prefix + "/明细[" + row.getItemId() + "]/物料[" + row.getMaterialCode() + "]";
                try {
                    InventoryMaterial archive = archive(row.getMaterialId(), location);
                    ExactQuantity amount = amount(row, archive, output, location);
                    if (expand && "make".equalsIgnoreCase(row.getSourceType())) {
                        if (row.getSubBomId() == null) {
                            throw new BusinessException("自制件未配置下层制造 BOM（缺 BOM）");
                        }
                        Long id = row.getSubBomId();
                        EngineeringBom sub = boms.selectById(id);
                        if (sub == null || !"MATERIAL".equals(sub.getOutputType())
                                || !Objects.equals(sub.getOutputId(), row.getMaterialId())
                                || !BomVersionRules.isEligible(sub.getApproveStatus(), sub.getEffectiveDate(),
                                    sub.getExpiryDate(), LocalDate.now(), ProductEnums.BomStatus.APPROVED.getValue()))
                            throw new BusinessException("下层生产BOM不存在、产出身份不符或未批准/已失效");
                        if (path.size() >= 5 || !path.add(id)) throw new BusinessException("下层生产BOM循环或超过五层展开边界");
                        try {
                            List<EngineeringBomItem> children = items.selectList(new LambdaQueryWrapper<EngineeringBomItem>()
                                    .eq(EngineeringBomItem::getBomId, id));
                            if (children == null || children.isEmpty()) throw new BusinessException("下层生产BOM没有投入明细");
                            addRows(children, amount, path, location + "/生产BOM[" + id + "]");
                        } finally { path.remove(id); }
                    } else if (!invalid.contains(row.getMaterialId())) {
                        totals.merge(row.getMaterialId(), amount, ExactQuantity::add);
                    }
                } catch (BusinessException ex) {
                    invalid.add(row.getMaterialId());
                    totals.remove(row.getMaterialId());
                    Map<String, Object> issue = new LinkedHashMap<>();
                    issue.put("materialId", row.getMaterialId()); issue.put("materialCode", row.getMaterialCode());
                    issue.put("materialName", row.getMaterialName()); issue.put("path", location);
                    issue.put("message", location + "：" + ex.getMessage()); issues.add(issue);
                }
            }
        }

        private InventoryMaterial archive(Long id, String location) {
            if (id == null) throw new BusinessException(location + "物料身份缺失");
            InventoryMaterial archive = archives.computeIfAbsent(id, materials::selectById);
            if (archive == null) throw new BusinessException("物料档案不存在，不能沿用旧ID推定单位");
            return archive;
        }

        private ExactQuantity amount(EngineeringBomItem row, InventoryMaterial archive,
                                     ExactQuantity output, String location) {
            ExactQuantity value;
            boolean raw = row.getBaseQty() != null || row.getModuleQty() != null || row.getPitchMm() != null
                    || (row.getPcsPerPitch() != null && row.getPcsPerPitch() != 1);
            if (raw) {
                value = BomConsumptionCalculator.lossApplied(output.multiply(BomConsumptionPreviewService.rawUnitQuantity(
                        row.getBaseQty(), row.getModuleQty(), row.getPitchMm(), row.getPcsPerPitch(),
                        row.getUnit(), archive.getWidthMm())), row.getLossRate());
            } else if (row.getQuantity() != null) {
                value = BomConsumptionCalculator.lossApplied(output.multiply(
                        BomConsumptionCalculator.theoretical(BigDecimal.ONE, null, null, row.getQuantity())), row.getLossRate());
            } else if (row.getActualIssueQty() != null && row.getActualIssueQty().signum() >= 0) {
                value = output.multiply(ExactQuantity.fromDecimal(row.getActualIssueQty()));
            } else throw new BusinessException("原始定额及历史用量均缺失，不能按0计算");
            ExactQuantity floor = ExactQuantity.fromDecimal(row.getMinIssueQty() == null ? BigDecimal.ZERO : row.getMinIssueQty());
            if (floor.signum() < 0) throw new BusinessException("最低投料不能为负");
            if (value.compareTo(floor) < 0) value = floor;
            // 跨单位只接受已保存且有依据的系数；不把卷料名义尺寸当每件耗用。
            var conversion = BomConsumptionCalculator.conversion(row.getUnit(), archive.getUnit(), row.getUnitFactor(),
                    row.getUnitFactorBasis(), row.getUnitFactorSource(), null, null, location);
            BomConsumptionCalculator.roundStock(ExactQuantity.ZERO, archive.getUnit()); // 校验取整策略
            return value.multiply(conversion.factor());
        }

        public void merge(Demand other) {
            archives.putAll(other.archives); issues.addAll(other.issues); invalid.addAll(other.invalid);
            other.totals.forEach((id, amount) -> totals.merge(id, amount, ExactQuantity::add));
            invalid.forEach(totals::remove);
        }

        public Map<Long, BigDecimal> rounded() {
            Map<Long, BigDecimal> result = new LinkedHashMap<>();
            totals.forEach((id, exact) -> result.put(id, BomConsumptionCalculator.roundStock(exact, archives.get(id).getUnit())));
            return result;
        }
        public List<Map<String, Object>> issues() { return List.copyOf(issues); }
        public String unit(Long id) { return archives.get(id).getUnit(); }
        public void requireComplete() {
            if (!issues.isEmpty()) throw new BusinessException("需求尚无法完整计算：" + issues.stream()
                    .map(i -> (String) i.get("message")).distinct().collect(java.util.stream.Collectors.joining("；")));
        }
    }
}
