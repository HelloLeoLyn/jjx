package com.jjx.production.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.engineering.domain.entity.EngineeringBom;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.enums.StockItemStatusEnum;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.service.InventoryOutboundService;
import com.jjx.production.domain.dto.RequirementPreviewRequest;
import com.jjx.production.domain.dto.MaterialPlanRequest;
import com.jjx.production.domain.model.ManufacturingRequirementState;
import com.jjx.production.domain.vo.MaterialPlanView;
import com.jjx.production.domain.vo.RequirementLineVO;
import com.jjx.production.domain.vo.RequirementSummaryVO;
import com.jjx.production.domain.vo.RequirementSupplyVO;
import com.jjx.production.domain.vo.SemiCoverageRowVO;
import com.jjx.production.enums.ManufacturingRequirementEnums.AllocationStatus;
import com.jjx.production.enums.ManufacturingRequirementEnums.DocumentType;
import com.jjx.production.enums.ManufacturingRequirementEnums.RequirementStatus;
import com.jjx.production.enums.ManufacturingRequirementEnums.SupplyType;
import com.jjx.production.mapper.ManufacturingRequirementRepository;
import com.jjx.production.mapper.ManufacturingSupplySnapshotMapper;
import com.jjx.production.mapper.ManufacturingSupplySnapshotMapper.ProductInventoryRow;
import com.jjx.production.mapper.ProductionOrderMapper;
import com.jjx.production.query.MaterialPlanQuery;
import com.jjx.production.service.impl.ManufacturingRequirementAllocationService;
import com.jjx.production.service.impl.ManufacturingRequirementConfirmationService;
import com.jjx.product.domain.entity.ProductWorkSpecVersion;
import com.jjx.product.mapper.EngineeringBomMapper;
import com.jjx.product.mapper.ProductWorkSpecVersionMapper;
import com.jjx.sales.domain.entity.SalesOrder;
import com.jjx.sales.domain.entity.SalesOrderProduct;
import com.jjx.sales.mapper.OrderMapper;
import com.jjx.sales.mapper.SalesOrderProductMapper;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 工单用料计算统一方案（dev-20261218-002）。
 *
 * <p>来源只决定产品/BOM/数量；成品与半成品由制造需求试算唯一判定，物料层复用现有领料预览规则。
 * 保存写入既有 manufacturing_requirement 三表：未预占为 SAVED，预占为 CONFIRMED；不新增表/迁移。</p>
 */
@Service
@RequiredArgsConstructor
public class MaterialPlanService {
    private static final String SALES_ORDER = "salesOrder";
    private static final String WORK_ORDER = "workOrder";
    private static final String PRODUCTION_PLAN = "productionPlan";

    private final ManufacturingRequirementService requirements;
    private final ManufacturingRequirementRepository repository;
    private final ManufacturingRequirementAllocationService allocations;
    private final ManufacturingSupplySnapshotMapper supplyMapper;
    private final InventoryOutboundService outboundService;
    private final InventoryMaterialMapper materialMapper;
    private final OrderMapper orderMapper;
    private final SalesOrderProductMapper salesProductMapper;
    private final ProductionOrderMapper productionOrderMapper;
    private final ProductionOrderService productionOrderService;
    private final ProductionBomResolver productionBomResolver;
    private final EngineeringBomMapper bomMapper;
    private final ProductWorkSpecVersionMapper specVersionMapper;
    private final MaterialPlanQuery planQuery;

    private record SourceContext(String sourceType, Long sourceId, Long itemId, String sourceKey, String sourceNo,
                                 String parentSourceNo, String customerName, String remark, Long productId,
                                 BigDecimal quantity, Long bomId, Long workSpecVersionId, String workSpecVersionNo,
                                 String sourceStatus) {
    }

    private record ResolvedPlan(SourceContext source, RequirementPreviewRequest requirementRequest,
                                RequirementSummaryVO summary, MaterialPlanView view) {
    }

    @Transactional(readOnly = true)
    public MaterialPlanView preview(MaterialPlanRequest request) {
        return resolve(request, false).view;
    }

    @Transactional(rollbackFor = Exception.class)
    public MaterialPlanView save(MaterialPlanRequest request) {
        if (request == null) throw new BusinessException("用料方案请求不能为空");
        if (isProductionPlanSource(request.getSourceType()))
            throw new BusinessException("生产计划仅支持用料预览，请转为工单后保存、预占或领料");
        if (repository.installedTables() != 3)
            throw new BusinessException("需求方案存储尚未安装，请先完成已批准迁移");
        ResolvedPlan resolved = resolve(request, true);
        MaterialPlanView view = resolved.view;
        if (request.getPreviewToken() != null && !request.getPreviewToken().isBlank()
                && !request.getPreviewToken().equals(view.getPreviewToken()))
            throw new BusinessException("库存/供给或工程基准已变化，请刷新后重试");

        boolean reserve = Boolean.TRUE.equals(request.getReserve());
        Map<Long, BigDecimal> materialSelections = materialSelections(request, view);
        List<RequirementLineVO> materialLines = reservationLines(materialSelections, view);
        RequirementSummaryVO reservationSummary = reservationSummary(view, materialLines);

        ManufacturingRequirementState.Request previous = repository.latestSourcePlan(resolved.source.sourceKey());
        if (previous != null) {
            allocations.release(previous, RequirementStatus.CANCELLED, "重新保存用料方案");
        }

        String actor = ManufacturingRequirementConfirmationService.actor();
        String previewToken = view.getPreviewToken() == null ? "" : view.getPreviewToken();
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("sourceKey", resolved.source.sourceKey());
        input.put("sourceType", resolved.source.sourceType());
        input.put("sourceId", resolved.source.sourceId());
        input.put("itemId", resolved.source.itemId());
        input.put("productId", view.getProductId());
        input.put("bomId", view.getBomId());
        input.put("quantity", view.getRequestedQuantity());
        input.put("demandDate", view.getDemandDate());
        input.put("warehouseId", view.getWarehouseId());
        input.put("finishedConsume", view.getFinishedConsume());
        input.put("semiConsume", view.getSemiConsume());
        input.put("materials", materialSelections);
        input.put("reserve", reserve);
        input.put("previewToken", previewToken);

        ManufacturingRequirementState.Request header = new ManufacturingRequirementState.Request();
        header.setRequestNo("MP" + UUID.randomUUID().toString().replace("-", ""));
        header.setIdempotencyKey(ManufacturingRequirementConfirmationService.digest(UUID.randomUUID().toString()));
        header.setRequestHash(ManufacturingRequirementConfirmationService.digest(
                ManufacturingRequirementConfirmationService.json(input) + "|" + previewToken));
        header.setPreviewHash(previewToken);
        header.setProductId(view.getProductId());
        header.setBomId(view.getBomId());
        header.setDemandQty(view.getRequestedQuantity());
        header.setDemandDate(view.getDemandDate() == null ? LocalDate.now() : view.getDemandDate());
        header.setWarehouseId(view.getWarehouseId());
        header.setStatus(reserve ? RequirementStatus.CONFIRMED : RequirementStatus.SAVED);
        header.setInputSnapshot(ManufacturingRequirementConfirmationService.json(input));
        header.setResultSnapshot(ManufacturingRequirementConfirmationService.json(view));
        header.setCreateBy(actor);
        repository.insertRequest(header);
        ManufacturingRequirementState.Request locked = repository.lockByKey(header.getIdempotencyKey());
        if (locked == null) throw new BusinessException("用料方案保存失败");

        if (reserve) {
            List<RequirementSupplyVO> all = new ArrayList<>();
            if (reservationSummary.getProductRequirement() != null)
                all.addAll(reservationSummary.getProductRequirement().getSupplies());
            reservationSummary.getSemiCoverage().forEach(s -> all.addAll(s.getSupplies() == null
                    ? List.of() : s.getSupplies()));
            reservationSummary.getLines().forEach(l -> all.addAll(l.getSupplies()));
            allocations.lockStocks(all);
            allocations.reserve(locked, reservationSummary);
        }
        if (WORK_ORDER.equals(resolved.source.sourceType())) {
            bindWorkOrderExecution(locked, resolved.source, view);
        }

        view.setSavedPlanId(locked.getId());
        view.setSavedReserve(reserve);
        view.setSavedAt(LocalDateTime.now());
        locked.setResultSnapshot(ManufacturingRequirementConfirmationService.json(view));
        locked.setUpdateBy(actor);
        repository.updateRequest(locked);
        return view;
    }

    private ResolvedPlan resolve(MaterialPlanRequest request, boolean forSave) {
        if (request == null) throw new BusinessException("用料方案请求不能为空");
        SourceContext source = resolveSource(request);
        RequirementPreviewRequest requirement = new RequirementPreviewRequest();
        requirement.setProductId(source.productId());
        requirement.setBomId(source.bomId());
        requirement.setQuantity(source.quantity());
        requirement.setDemandDate(request.getDemandDate());
        requirement.setWarehouseId(request.getWarehouseId());
        requirement.setFinishedConsume(request.getFinishedConsume());
        requirement.setSemiConsume(request.getSemiConsume());
        requirement.setSourceType(source.sourceType());
        requirement.setSourceId(source.sourceId());
        requirement.setSourceItemId(source.itemId());
        requirement.setSourceKey(source.sourceKey());

        RequirementSummaryVO summary = requirements.preview(requirement);
        BigDecimal finishedQty = summary.getProductRequirement() == null
                ? BigDecimal.ZERO : zero(summary.getProductRequirement().getAllocatedStock());
        BigDecimal productionQty = summary.getProductRequirement() == null
                ? BigDecimal.ZERO : zero(summary.getProductRequirement().getProductionQtyApprox());
        BigDecimal remaining = productionQty.subtract(zero(summary.getSemiCoveredQuantity())).max(BigDecimal.ZERO);
        Map<Long, BigDecimal> projectRemaining = new LinkedHashMap<>();
        if (summary.getSemiProjectCoverage() != null) {
            for (var project : summary.getSemiProjectCoverage()) {
                if (project != null && project.getProjectId() != null) {
                    projectRemaining.put(project.getProjectId(), zero(project.getRemainingQty()));
                }
            }
        }

        MaterialPlanView view = new MaterialPlanView();
        view.setSourceType(source.sourceType());
        view.setSourceId(source.sourceId());
        view.setItemId(source.itemId());
        view.setSourceKey(source.sourceKey());
        view.setSourceNo(source.sourceNo());
        view.setSourceStatus(source.sourceStatus());
        view.setCustomerName(source.customerName());
        view.setParentSourceNo(source.parentSourceNo());
        view.setRemark(source.remark());
        view.setProductId(summary.getProductId());
        view.setProductCode(summary.getProductCode());
        view.setProductName(summary.getProductName());
        view.setProductUnit(summary.getProductUnit());
        view.setSourceQuantity(source.quantity());
        view.setBomId(summary.getBomId());
        view.setBomCode(summary.getBomCode());
        if (summary.getBomId() != null) {
            EngineeringBom bom = bomMapper.selectById(summary.getBomId());
            view.setBomVersion(bom == null ? null : bom.getBomVersion());
        }
        view.setWorkSpecVersionId(source.workSpecVersionId());
        view.setWorkSpecVersionNo(source.workSpecVersionNo());
        view.setDemandDate(summary.getDemandDate() == null ? LocalDate.now() : summary.getDemandDate());
        view.setWarehouseId(summary.getWarehouseId());
        view.setRequestedQuantity(summary.getRequestedQuantity());
        view.setFinishedConsume(finishedQty);
        view.setRemainingProductionQuantity(remaining);
        view.setFinished(summary.getProductRequirement());
        view.setSemiCoverage(summary.getSemiCoverage() == null ? List.of() : summary.getSemiCoverage());
        view.setSemiProjectCoverage(summary.getSemiProjectCoverage() == null
                ? List.of() : summary.getSemiProjectCoverage());
        view.setSemiDemandQuantity(summary.getSemiDemandQuantity());
        view.setSemiCoveredQuantity(summary.getSemiCoveredQuantity());
        view.setSemiConsume(request.getSemiConsume());
        view.setMaterialLines(summary.getLines() == null ? List.of() : summary.getLines());
        view.setWarnings(summary.getWarnings() == null ? List.of() : summary.getWarnings());
        view.setLimitations(summary.getLimitations() == null ? List.of() : summary.getLimitations());
        view.setPreviewToken(summary.getPreviewToken());
        if (remaining.signum() > 0 && summary.getBomId() != null) {
            // 物料层按各项目半成品抵扣后的剩余量分别展开，不再使用统一的剩余台数。
            view.setMaterialRows(outboundService.previewMaterialRows(summary.getBomId(), productionQty, true,
                    projectRemaining));
        }
        ManufacturingRequirementState.Request saved = PRODUCTION_PLAN.equals(source.sourceType())
                ? null : repository.latestSourcePlan(source.sourceKey());
        if (saved != null && !forSave) {
            view.setSavedPlanId(saved.getId());
            view.setSavedReserve(saved.getStatus() == RequirementStatus.CONFIRMED);
            view.setSavedAt(saved.getCreateTime());
        }
        return new ResolvedPlan(source, requirement, summary, view);
    }

    private SourceContext resolveSource(MaterialPlanRequest request) {
        if (request.getSourceId() == null) throw new BusinessException("来源单据不能为空");
        String type = normalizeSourceType(request.getSourceType());
        if (SALES_ORDER.equals(type)) {
            SalesOrder order = orderMapper.selectById(request.getSourceId());
            if (order == null) throw new BusinessException("销售订单不存在");
            LocalDate demandDate = request.getDemandDate() == null ? LocalDate.now() : request.getDemandDate();
            List<SalesOrderProduct> items = salesProductMapper.selectList(
                    new LambdaQueryWrapper<SalesOrderProduct>()
                            .eq(SalesOrderProduct::getOrderId, order.getOrderId())
                            .orderByAsc(SalesOrderProduct::getId));
            if (items.isEmpty()) throw new BusinessException("销售订单无产品明细，无法计算用料");
            SalesOrderProduct item;
            if (request.getItemId() != null) {
                item = items.stream().filter(i -> Objects.equals(i.getId(), request.getItemId())).findFirst()
                        .orElseThrow(() -> new BusinessException("销售订单产品明细不存在"));
            } else if (items.size() == 1) {
                item = items.getFirst();
            } else {
                throw new BusinessException("销售订单有多个产品明细，请指定本次计算的产品行");
            }
            if (item.getProductId() == null) throw new BusinessException("销售订单产品明细缺少产品ID");
            Long specVersionId = item.getWorkSpecVersionId();
            String specNo = null;
            Long bomId = null;
            if (specVersionId != null) {
                ProductWorkSpecVersion version = specVersionMapper.selectById(specVersionId);
                if (version == null) throw new BusinessException("销售订单采用的作业规范版本不存在");
                if (!"PUBLISHED".equals(version.getStatus()))
                    throw new BusinessException("销售订单采用的作业规范版本不是已发布版本，不能计算用料");
                specNo = version.getVersionNo();
                bomId = planQuery.workSpecBomId(specVersionId);
                if (bomId == null)
                    throw new BusinessException("销售订单采用的作业规范版本缺少BOM引用，不能计算用料");
            }
            String sourceKey = SALES_ORDER + ":" + order.getOrderId() + ":item:" + item.getId();
            return new SourceContext(SALES_ORDER, order.getOrderId(), item.getId(), sourceKey, order.getOrderNo(),
                    null, order.getCustomerName(), order.getRemark(), item.getProductId(),
                    BigDecimal.valueOf(item.getQuantity() == null ? 0 : item.getQuantity()), bomId,
                    specVersionId, specNo, String.valueOf(order.getOrderStatus()));
        }
        if (PRODUCTION_PLAN.equals(type)) return resolveProductionPlan(request);
        var order = productionOrderMapper.selectById(request.getSourceId());
        if (order == null) throw new BusinessException("生产工单不存在");
        if (!order.isWorkOrder()) throw new BusinessException("请选择已经下达的生产工单；生产计划需先转为工单");
        if (order.getPlannedQuantity() == null || order.getPlannedQuantity().signum() <= 0)
            throw new BusinessException("生产工单计划数量必须大于0");
        EngineeringBom bom = productionBomResolver.resolve(order);
        if (bom == null) throw new BusinessException("生产工单未绑定有效BOM，无法计算用料");
        String parentNo = null;
        if (order.getParentOrderId() != null) {
            var parent = productionOrderMapper.selectById(order.getParentOrderId());
            if (parent != null) parentNo = parent.getOrderNo();
        }
        Long specVersionId = order.getWorkSpecVersionId();
        String specNo = null;
        if (specVersionId != null) {
            ProductWorkSpecVersion version = specVersionMapper.selectById(specVersionId);
            if (version != null) specNo = version.getVersionNo();
        }
        String sourceKey = WORK_ORDER + ":" + order.getOrderId();
        return new SourceContext(WORK_ORDER, order.getOrderId(), null, sourceKey, order.getOrderNo(),
                parentNo, null, order.getRemark(), order.getProductId(), order.getPlannedQuantity(),
                bom.getBomId(), specVersionId, specNo, String.valueOf(order.getOrderStatus()));
    }

    /** 计划预览只读取已有动态剩余额度和已锁定规范，不回退到产品当前版本。 */
    private SourceContext resolveProductionPlan(MaterialPlanRequest request) {
        var plan = productionOrderService.getOrderById(request.getSourceId());
        if (plan == null || !"PLAN".equals(plan.getOrderType()))
            throw new BusinessException("请选择真实的生产计划进行用料预览");
        BigDecimal quantity = request.getRequestedQuantity();
        if (quantity == null || quantity.signum() <= 0 || quantity.stripTrailingZeros().scale() > 0)
            throw new BusinessException("本次下达数量必须为正整数");
        if (plan.getRemainingQuantity() == null || quantity.compareTo(plan.getRemainingQuantity()) > 0)
            throw new BusinessException("本次下达数量超过计划剩余可下达数量，请返回重新检查");
        Long versionId = plan.getWorkSpecVersionId();
        ProductWorkSpecVersion version = versionId == null ? null : specVersionMapper.selectById(versionId);
        if (version == null || !"PUBLISHED".equals(version.getStatus()))
            throw new BusinessException("生产计划缺少已发布的锁定作业规范，无法预览用料");
        boolean materialOutput = "MATERIAL".equals(plan.getOutputType());
        boolean versionMaterialOutput = "MATERIAL".equals(version.getOutputType());
        if (plan.getProductId() == null || !Objects.equals(plan.getProductId(), version.getProductId())
                || materialOutput != versionMaterialOutput
                || (materialOutput && !Objects.equals(plan.getOutputId(), version.getOutputId())))
            throw new BusinessException("生产计划与锁定作业规范的产品/产出不一致");
        Long bomId = planQuery.workSpecBomId(versionId);
        var storedPlan = productionOrderMapper.selectById(request.getSourceId());
        if (storedPlan == null || bomId == null
                || (storedPlan.getBomId() != null && !Objects.equals(bomId, storedPlan.getBomId())))
            throw new BusinessException("生产计划锁定规范的BOM引用缺失或不一致，无法预览用料");
        var reference = new com.jjx.production.domain.entity.ProductionOrder();
        reference.setProductId(plan.getProductId());
        reference.setOutputType(plan.getOutputType());
        reference.setOutputId(plan.getOutputId());
        reference.setBomId(bomId);
        EngineeringBom bom = productionBomResolver.resolve(reference);
        if (bom == null) throw new BusinessException("生产计划未绑定有效BOM，无法预览用料");
        return new SourceContext(PRODUCTION_PLAN, plan.getOrderId(), null, PRODUCTION_PLAN + ":" + plan.getOrderId(),
                plan.getOrderNo(), null, null, plan.getRemark(), plan.getProductId(), quantity, bom.getBomId(),
                versionId, version.getVersionNo(), String.valueOf(plan.getOrderStatus()));
    }

    public static boolean isProductionPlanSource(String sourceType) {
        return PRODUCTION_PLAN.equals(normalizeSourceType(sourceType));
    }

    private static String normalizeSourceType(String sourceType) {
        if (sourceType == null || sourceType.isBlank()) return WORK_ORDER;
        String value = sourceType.trim().replace("_", "").replace("-", "");
        if ("salesorder".equalsIgnoreCase(value)) return SALES_ORDER;
        if ("workorder".equalsIgnoreCase(value)) return WORK_ORDER;
        if ("productionplan".equalsIgnoreCase(value)) return PRODUCTION_PLAN;
        throw new BusinessException("不支持的用料来源类型：" + sourceType);
    }

    private Map<Long, BigDecimal> materialSelections(MaterialPlanRequest request, MaterialPlanView view) {
        Map<Long, BigDecimal> result = new LinkedHashMap<>();
        if (request.getMaterials() != null) {
            for (MaterialPlanRequest.MaterialPlanLine line : request.getMaterials()) {
                if (line == null || line.getMaterialId() == null || line.getQuantity() == null
                        || line.getQuantity().signum() < 0)
                    throw new BusinessException("用料明细或数量不正确");
                if (line.getQuantity().signum() == 0) continue;
                result.merge(line.getMaterialId(), line.getQuantity(), BigDecimal::add);
            }
            return result;
        }
        for (Map<String, Object> row : view.getMaterialRows()) {
            if (Boolean.TRUE.equals(row.get("substitute"))) continue;
            Long materialId = longValue(row.get("materialId"));
            BigDecimal qtyPick = decimal(row.get("qtyPick"));
            if (materialId != null && qtyPick != null && qtyPick.signum() > 0)
                result.merge(materialId, qtyPick, BigDecimal::add);
        }
        return result;
    }

    private List<RequirementLineVO> reservationLines(Map<Long, BigDecimal> selections, MaterialPlanView view) {
        List<RequirementLineVO> lines = new ArrayList<>();
        for (Map.Entry<Long, BigDecimal> entry : selections.entrySet()) {
            InventoryMaterial material = materialMapper.selectById(entry.getKey());
            if (material == null) throw new BusinessException("用料明细不存在：" + entry.getKey());
            List<RequirementSupplyVO> supplies = stockSupplies(entry.getKey(), view.getWarehouseId(), view.getDemandDate());
            RequirementLineVO line = new RequirementLineVO();
            line.setMaterialId(entry.getKey());
            line.setMaterialCode(material.getMaterialCode());
            line.setMaterialName(material.getMaterialName());
            line.setStockUnit(material.getUnit());
            line.setTheoreticalQtyApprox(entry.getValue());
            line.setLossAppliedQtyApprox(entry.getValue());
            line.setSupplies(supplies);
            RequirementLineVO.SourceRef source = new RequirementLineVO.SourceRef();
            source.setParentNodeId(0L);
            source.setAllocatedStockExact(entry.getValue().stripTrailingZeros().toPlainString());
            source.setAppliedQtyInStockUnitExact(entry.getValue().stripTrailingZeros().toPlainString());
            line.getSources().add(source);
            lines.add(line);
        }
        return lines;
    }

    private List<RequirementSupplyVO> stockSupplies(Long materialId, Long warehouseId, LocalDate demandDate) {
        ProductInventoryRow inventory = supplyMapper.selectMaterialInventory(materialId);
        if (inventory == null || inventory.getInventoryItemId() == null) return new ArrayList<>();
        List<RequirementSupplyVO> supplies = new ArrayList<>(supplyMapper.selectStockSources(inventory.getInventoryItemId(),
                warehouseId, demandDate, StockItemStatusEnum.ACTIVE.getValue()));
        InventoryMaterial material = materialMapper.selectById(materialId);
        for (RequirementSupplyVO supply : supplies) {
            supply.setType(SupplyType.STOCK);
            supply.setItemType("MATERIAL");
            supply.setItemSourceId(materialId);
            supply.setUnit(material == null ? null : material.getUnit());
            supply.setSourceUnitFactor(BigDecimal.ONE);
        }
        return supplies;
    }

    private RequirementSummaryVO reservationSummary(MaterialPlanView view, List<RequirementLineVO> lines) {
        RequirementSummaryVO summary = new RequirementSummaryVO();
        summary.setProductRequirement(view.getFinished());
        summary.setSemiCoverage(view.getSemiCoverage() == null ? List.of() : view.getSemiCoverage());
        summary.setLines(lines);
        summary.setRequestedQuantity(view.getRequestedQuantity());
        summary.setProductId(view.getProductId());
        summary.setBomId(view.getBomId());
        summary.setDemandDate(view.getDemandDate());
        summary.setWarehouseId(view.getWarehouseId());
        summary.setBomFingerprints(new LinkedHashMap<>());
        return summary;
    }

    private void bindWorkOrderExecution(ManufacturingRequirementState.Request header, SourceContext source,
                                        MaterialPlanView view) {
        String actionKey = "material-plan:" + source.sourceId();
        ManufacturingRequirementState.Execution existing = repository.executionByAction(actionKey);
        BigDecimal quantity = view.getMaterialRows().stream()
                .filter(row -> !Boolean.TRUE.equals(row.get("substitute")))
                .map(row -> zero(decimal(row.get("qtyPick"))))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (existing != null) {
            repository.updatePlanExecution(actionKey, header.getId(), "NODE:0", source.sourceNo(),
                    quantity.max(BigDecimal.ONE), view.getProductUnit(), header.getRequestHash());
            return;
        }
        if (repository.countProductionExecutions(source.sourceId()) > 0) return;
        ManufacturingRequirementState.Execution execution = new ManufacturingRequirementState.Execution();
        execution.setRequirementId(header.getId());
        execution.setNodeKey("NODE:0");
        execution.setDocumentType(DocumentType.PRODUCTION);
        execution.setDocumentId(source.sourceId());
        execution.setDocumentNo(source.sourceNo());
        execution.setQuantity(quantity.max(BigDecimal.ONE));
        execution.setUnit(view.getProductUnit());
        execution.setActionKey(actionKey);
        execution.setRequestHash(header.getRequestHash());
        execution.setCreateBy(SecurityUtils.getUsername());
        repository.insertExecution(execution);
    }

    private static BigDecimal zero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static Long longValue(Object value) {
        if (value instanceof Number number) return number.longValue();
        if (value instanceof String text) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) return null;
        if (value instanceof BigDecimal decimal) return decimal;
        if (value instanceof Number number) return new BigDecimal(number.toString());
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
