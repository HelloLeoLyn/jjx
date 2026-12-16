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
import java.util.stream.Collectors;

/** 旧预警和材料预占的需求适配层；数学规则复用生产计算器，不写库存。 */
@RequiredArgsConstructor
public final class BomMaterialDemandService {
    private final InventoryMaterialMapper materials;
    private final EngineeringBomMapper boms;
    private final EngineeringBomItemMapper items;

    /** 需求物料按显式制造关系展开后的状态；缺 BOM/歧义/环都不猜，保持待确认。 */
    public enum ExpansionStatus { OK, NOT_MAKE, PENDING }

    /** 一条制造 BOM 的链节点，供逐叶显示 BOM 链/版本。 */
    public record BomStep(Long bomId, String bomCode, String bomVersion, Integer approveStatus,
                          Long outputMaterialId, String outputMaterialCode, String outputMaterialName) {}

    /** 一个可采购物料及其在本轮需求下的数量、每 1 个需求物料的换算数量与 BOM 链。 */
    public record Leaf(Long materialId, String materialCode, String materialName,
                       String specification, String unit, BigDecimal quantity,
                       BigDecimal unitQuantity, BigDecimal conversionFactor, String conversionText,
                       Long supplierId, String supplierName,
                       List<BomStep> bomChain, List<String> bomChainTexts) {}

    /** 需求物料 → 制造 BOM 组 → 可采购叶物料；bom* 是本次实际采用的下层制造 BOM。 */
    public record Expansion(ExpansionStatus status, Long sourceMaterialId, String sourceMaterialCode,
                            String sourceMaterialName, String sourceMaterialSpec, String sourceUnit,
                            BigDecimal sourceQuantity, Long bomId, String bomCode, String bomVersion,
                            Integer bomApproveStatus, List<BomStep> bomChain, List<Leaf> leaves,
                            String message) {
        public boolean ok() { return status == ExpansionStatus.OK; }
        public boolean pending() { return status == ExpansionStatus.PENDING; }
    }

    public Demand newDemand(boolean expandManufacturing) { return new Demand(expandManufacturing); }

    /**
     * 按物料身份定位其显式制造 BOM 后展开整组到可采购层。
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
                quantity, bomId, null, null, null, List.of(), List.of(), "需求物料档案不存在，不能按 BOM 展开");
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
        BomStep top = step(bom, source.getMaterialId(), source.getMaterialCode(), source.getMaterialName());
        Set<Long> rootPath = new LinkedHashSet<>();
        rootPath.add(bom.getBomId());
        Demand demand = new Demand(true);
        demand.addWithChain(children, quantity, List.of(top), rootPath);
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
            unit.addWithChain(children, BigDecimal.ONE, List.of(top), rootPath);
            if (!unit.issues().isEmpty()) return pending(source, quantity, bom, issueMessage(unit));
            unitTotals = unit.rounded();
        }
        List<Leaf> leaves = new ArrayList<>();
        for (Map.Entry<Long, BigDecimal> entry : totals.entrySet()) {
            InventoryMaterial archive = materials.selectById(entry.getKey());
            if (archive == null) {
                return pending(source, quantity, bom, "展开物料档案不存在，不能沿用旧ID推定单位");
            }
            BigDecimal unitQuantity = unitTotals.getOrDefault(entry.getKey(), BigDecimal.ZERO);
            List<List<BomStep>> chains = demand.chainsFor(entry.getKey());
            List<BomStep> primary = chains.isEmpty() ? List.of(top) : chains.get(0);
            List<String> chainTexts = chains.stream().map(BomMaterialDemandService::chainText)
                    .distinct().toList();
            if (chainTexts.isEmpty()) chainTexts = List.of(chainText(primary));
            String conversionText = source.getUnit() != null && archive.getUnit() != null
                    ? "1 " + source.getUnit() + " = "
                        + unitQuantity.stripTrailingZeros().toPlainString() + " " + archive.getUnit()
                    : null;
            leaves.add(new Leaf(archive.getMaterialId(), archive.getMaterialCode(), archive.getMaterialName(),
                    archive.getSpecification(), archive.getUnit(), entry.getValue(), unitQuantity,
                    unitQuantity, conversionText, archive.getSupplierId(), archive.getSupplierName(),
                    primary, chainTexts));
        }
        return new Expansion(ExpansionStatus.OK, source.getMaterialId(), source.getMaterialCode(),
                source.getMaterialName(), source.getSpecification(), source.getUnit(), quantity,
                bom.getBomId(), bom.getBomCode(), versionOf(bom), bom.getApproveStatus(), List.of(top),
                List.copyOf(leaves), "按制造 BOM 展开");
    }

    private Expansion direct(InventoryMaterial source, BigDecimal quantity) {
        Leaf leaf = new Leaf(source.getMaterialId(), source.getMaterialCode(), source.getMaterialName(),
                source.getSpecification(), source.getUnit(), quantity, BigDecimal.ONE, BigDecimal.ONE,
                null, source.getSupplierId(), source.getSupplierName(), List.of(), List.of());
        return new Expansion(ExpansionStatus.NOT_MAKE, source.getMaterialId(), source.getMaterialCode(),
                source.getMaterialName(), source.getSpecification(), source.getUnit(), quantity,
                null, null, null, null, List.of(), List.of(leaf), "外购物料，直接按原需求处理");
    }

    private Expansion pending(InventoryMaterial source, BigDecimal quantity, EngineeringBom bom, String message) {
        List<BomStep> chain = bom == null ? List.of()
                : List.of(step(bom, source.getMaterialId(), source.getMaterialCode(), source.getMaterialName()));
        return new Expansion(ExpansionStatus.PENDING, source.getMaterialId(), source.getMaterialCode(),
                source.getMaterialName(), source.getSpecification(), source.getUnit(), quantity,
                bom == null ? null : bom.getBomId(), bom == null ? null : bom.getBomCode(),
                bom == null ? null : versionOf(bom), bom == null ? null : bom.getApproveStatus(),
                chain, List.of(), message);
    }

    private String issueMessage(Demand demand) {
        return demand.issues().stream().map(issue -> String.valueOf(issue.get("message")))
                .distinct().collect(Collectors.joining("；"));
    }

    private static String versionOf(EngineeringBom bom) {
        return bom.getVersion() != null && !bom.getVersion().isBlank() ? bom.getVersion() : bom.getBomVersion();
    }

    private static BomStep step(EngineeringBom bom, Long materialId, String materialCode, String materialName) {
        return new BomStep(bom.getBomId(), bom.getBomCode(), versionOf(bom), bom.getApproveStatus(),
                materialId, materialCode, materialName);
    }

    private static String chainText(List<BomStep> chain) {
        return chain.stream().map(s -> Objects.requireNonNullElse(s.bomCode(), "BOM#" + s.bomId())
                        + (s.bomVersion() == null || s.bomVersion().isBlank() ? "" : " " + s.bomVersion()))
                .collect(Collectors.joining(" → "));
    }

    /** 采购计划/缺料工作台共用：需求物料 ← BOM 链/版本 ← 整组叶物料（数量、单位、换算）。 */
    public Map<String, Object> relationPayload(Expansion expansion, BigDecimal demandQuantity) {
        if (expansion == null || expansion.status() == ExpansionStatus.NOT_MAKE) return null;
        Map<String, Object> relation = new LinkedHashMap<>();
        relation.put("status", relationStatus(expansion));
        relation.put("sourceMaterialId", expansion.sourceMaterialId());
        relation.put("sourceMaterialCode", expansion.sourceMaterialCode());
        relation.put("sourceMaterialName", expansion.sourceMaterialName());
        relation.put("sourceMaterialSpec", expansion.sourceMaterialSpec());
        relation.put("sourceUnit", expansion.sourceUnit());
        relation.put("sourceQuantity", demandQuantity != null ? demandQuantity : expansion.sourceQuantity());
        relation.put("bomId", expansion.bomId());
        relation.put("bomCode", expansion.bomCode());
        relation.put("bomVersion", expansion.bomVersion());
        relation.put("bomApproveStatus", expansion.bomApproveStatus());
        relation.put("bomApproveStatusLabel", expansion.bomApproveStatus() == null ? null
                : ProductEnums.BomStatus.fromValue(expansion.bomApproveStatus()).getLabel());
        relation.put("bomChain", expansion.bomChain().stream().map(BomMaterialDemandService::stepMap).toList());
        if (expansion.ok()) {
            List<Map<String, Object>> leafMaps = expansion.leaves().stream().map(this::leafMap).toList();
            relation.put("leaves", leafMaps);
            if (expansion.leaves().size() == 1) {
                Leaf leaf = expansion.leaves().get(0);
                relation.put("purchaseMaterialId", leaf.materialId());
                relation.put("purchaseMaterialCode", leaf.materialCode());
                relation.put("purchaseMaterialName", leaf.materialName());
                relation.put("purchaseMaterialSpec", leaf.specification());
                relation.put("purchaseUnit", leaf.unit());
                relation.put("purchaseQuantity", leaf.quantity());
                relation.put("conversionQuantity", leaf.unitQuantity());
                relation.put("conversionText", leaf.conversionText());
            } else {
                relation.put("purchaseMaterialId", null);
                relation.put("purchaseMaterialCode", null);
                relation.put("purchaseMaterialName", null);
                relation.put("purchaseMaterialSpec", null);
                relation.put("purchaseUnit", null);
                relation.put("purchaseQuantity", null);
                relation.put("conversionQuantity", null);
                relation.put("conversionText", null);
            }
        } else {
            relation.put("leaves", List.of());
            relation.put("message", expansion.message());
        }
        return relation;
    }

    private static String relationStatus(Expansion expansion) {
        if (expansion.status() == ExpansionStatus.OK) return "OK";
        String message = expansion.message() == null ? "" : expansion.message();
        if (message.contains("循环")) return "CYCLE";
        if (message.contains("多个有效") || message.contains("无法确定唯一")) return "AMBIGUOUS";
        return "MISSING_BOM";
    }

    private static Map<String, Object> stepMap(BomStep step) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("bomId", step.bomId());
        map.put("bomCode", step.bomCode());
        map.put("bomVersion", step.bomVersion());
        map.put("approveStatus", step.approveStatus());
        map.put("approveStatusLabel", step.approveStatus() == null ? null
                : ProductEnums.BomStatus.fromValue(step.approveStatus()).getLabel());
        map.put("outputMaterialId", step.outputMaterialId());
        map.put("outputMaterialCode", step.outputMaterialCode());
        map.put("outputMaterialName", step.outputMaterialName());
        return map;
    }

    private Map<String, Object> leafMap(Leaf leaf) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("materialId", leaf.materialId());
        map.put("materialCode", leaf.materialCode());
        map.put("materialName", leaf.materialName());
        map.put("specification", leaf.specification());
        map.put("unit", leaf.unit());
        map.put("quantity", leaf.quantity());
        map.put("unitQuantity", leaf.unitQuantity());
        map.put("conversionFactor", leaf.conversionFactor());
        map.put("conversionText", leaf.conversionText());
        map.put("supplierId", leaf.supplierId());
        map.put("supplierName", leaf.supplierName());
        map.put("bomChain", leaf.bomChain().stream().map(BomMaterialDemandService::stepMap).toList());
        map.put("bomChainTexts", leaf.bomChainTexts());
        map.put("bomChainText", leaf.bomChainTexts().isEmpty() ? null : leaf.bomChainTexts().get(0));
        return map;
    }

    public final class Demand {
        private final boolean expand;
        private final Map<Long, ExactQuantity> totals = new LinkedHashMap<>();
        private final Map<Long, InventoryMaterial> archives = new LinkedHashMap<>();
        private final List<Map<String, Object>> issues = new ArrayList<>();
        private final Set<Long> invalid = new HashSet<>();
        private final Map<Long, LinkedHashSet<List<BomStep>>> chains = new LinkedHashMap<>();

        private Demand(boolean expand) { this.expand = expand; }

        public void add(List<EngineeringBomItem> rows, BigDecimal quantity) {
            addWithChain(rows, quantity, List.of(), new LinkedHashSet<>());
        }

        /** 带根 BOM 链与环检测路径的展开；旧调用方保持空链。 */
        public void addWithChain(List<EngineeringBomItem> rows, BigDecimal quantity,
                                 List<BomStep> rootChain, Set<Long> rootPath) {
            if (quantity == null || quantity.signum() < 0) throw new BusinessException("需求数量不能为负或为空");
            if (quantity.signum() == 0 || rows == null) return;
            addRows(rows, ExactQuantity.fromDecimal(quantity),
                    new LinkedHashSet<>(rootPath == null ? List.of() : rootPath), "BOM",
                    rootChain == null ? List.of() : rootChain);
        }

        private void addRows(List<EngineeringBomItem> rows, ExactQuantity output, Set<Long> path,
                             String prefix, List<BomStep> chain) {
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
                        List<EngineeringBom> peers = eligibleBomsFor(row.getMaterialId());
                        if (peers.size() > 1) {
                            List<EngineeringBom> current = peers.stream()
                                    .filter(b -> Boolean.TRUE.equals(b.getIsCurrent())).toList();
                            if (current.size() != 1) {
                                throw new BusinessException("下层制造 BOM 存在多个有效版本，无法确定唯一方案（歧义）");
                            }
                        }
                        if (path.size() >= 5 || !path.add(id)) {
                            throw new BusinessException("下层生产BOM循环或超过五层展开边界（环）");
                        }
                        List<BomStep> nextChain = new ArrayList<>(chain);
                        nextChain.add(step(sub, row.getMaterialId(), row.getMaterialCode(), row.getMaterialName()));
                        try {
                            List<EngineeringBomItem> children = items.selectList(new LambdaQueryWrapper<EngineeringBomItem>()
                                    .eq(EngineeringBomItem::getBomId, id));
                            if (children == null || children.isEmpty()) throw new BusinessException("下层生产BOM没有投入明细");
                            addRows(children, amount, path, location + "/生产BOM[" + id + "]", nextChain);
                        } finally { path.remove(id); }
                    } else if (!invalid.contains(row.getMaterialId())) {
                        totals.merge(row.getMaterialId(), amount, ExactQuantity::add);
                        chains.computeIfAbsent(row.getMaterialId(), key -> new LinkedHashSet<>())
                                .add(List.copyOf(chain));
                    }
                } catch (BusinessException ex) {
                    invalid.add(row.getMaterialId());
                    totals.remove(row.getMaterialId());
                    chains.remove(row.getMaterialId());
                    Map<String, Object> issue = new LinkedHashMap<>();
                    issue.put("materialId", row.getMaterialId()); issue.put("materialCode", row.getMaterialCode());
                    issue.put("materialName", row.getMaterialName()); issue.put("path", location);
                    issue.put("message", location + "：" + ex.getMessage()); issues.add(issue);
                }
            }
        }

        private List<EngineeringBom> eligibleBomsFor(Long materialId) {
            if (materialId == null) return List.of();
            List<EngineeringBom> all = boms.selectList(new LambdaQueryWrapper<EngineeringBom>()
                    .eq(EngineeringBom::getOutputType, "MATERIAL")
                    .eq(EngineeringBom::getOutputId, materialId));
            if (all == null || all.isEmpty()) return List.of();
            LocalDate today = LocalDate.now();
            Integer approved = ProductEnums.BomStatus.APPROVED.getValue();
            return all.stream()
                    .filter(b -> BomVersionRules.isEligible(b.getApproveStatus(), b.getEffectiveDate(),
                            b.getExpiryDate(), today, approved))
                    .toList();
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
            other.chains.forEach((id, list) -> chains.computeIfAbsent(id, key -> new LinkedHashSet<>()).addAll(list));
            invalid.forEach(totals::remove);
            invalid.forEach(chains::remove);
        }

        public Map<Long, BigDecimal> rounded() {
            Map<Long, BigDecimal> result = new LinkedHashMap<>();
            totals.forEach((id, exact) -> result.put(id, BomConsumptionCalculator.roundStock(exact, archives.get(id).getUnit())));
            return result;
        }
        public List<Map<String, Object>> issues() { return List.copyOf(issues); }
        public String unit(Long id) { return archives.get(id).getUnit(); }
        public List<List<BomStep>> chainsFor(Long id) {
            return chains.getOrDefault(id, new LinkedHashSet<>()).stream().toList();
        }
        public void requireComplete() {
            if (!issues.isEmpty()) throw new BusinessException("需求尚无法完整计算：" + issues.stream()
                    .map(i -> (String) i.get("message")).distinct().collect(Collectors.joining("；")));
        }
    }
}
