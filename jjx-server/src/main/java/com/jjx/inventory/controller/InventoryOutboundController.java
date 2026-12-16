package com.jjx.inventory.controller;

import com.jjx.common.constant.LogActions;
import com.jjx.common.exception.BusinessException;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.jjx.common.core.result.Result;
import com.jjx.inventory.dto.query.OutboundQueryDTO;
import com.jjx.inventory.dto.vo.OutboundVO;
import com.jjx.inventory.dto.vo.PickOrderPrintVO;
import com.jjx.inventory.service.InventoryOutboundService;
import com.jjx.inventory.scope.InventoryScope;
import com.jjx.inventory.scope.InventoryScopeAccess;
import com.jjx.inventory.scope.InventoryScopeContext;
import com.jjx.inventory.scope.InventoryScopeService;
import com.jjx.inventory.dto.request.ProductionSupplementPickDTO;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 出库管理Controller
 */
@RestController
@RequestMapping("/inventory/outbound")
@RequiredArgsConstructor
@Tag(name = "出库管理", description = "出库管理相关接口")
public class InventoryOutboundController {

    private final InventoryOutboundService outboundService;

    /** 非 final + setter 注入，保持既有 Controller 构造器签名不变（旧测试/旧调用方兼容）。 */
    private InventoryScopeService scopeService;

    @org.springframework.beans.factory.annotation.Autowired
    public void setScopeService(InventoryScopeService scopeService) {
        this.scopeService = scopeService;
    }

    @GetMapping("/list")
    @Operation(summary = "分页查询出库单")
    @SaCheckPermission(value = {"inventory:outbound:view", "ink:view"}, mode = SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:outbound:view"})
    public Result<IPage<OutboundVO>> list(OutboundQueryDTO query) {
        InventoryScope scope = InventoryScopeContext.current();
        scopeService.apply(query, scope);
        return Result.success(outboundService.page(query));
    }

    @GetMapping("/{outboundId}")
    @Operation(summary = "获取出库单详情")
    @SaCheckPermission(value = {"inventory:outbound:view", "ink:view"}, mode = SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:outbound:view"})
    public Result<OutboundVO> getById(@PathVariable Long outboundId) {
        OutboundVO detail = outboundService.getDetail(outboundId);
        if (InventoryScopeContext.current().isInk()) {
            scopeService.requireInkOutbound(detail);
        }
        return Result.success(detail);
    }

    @GetMapping("/{outboundId}/pick-print")
    @Operation(summary = "获取 JJX-QR-031 领料单纸版打印数据")
    @SaCheckPermission("inventory:outbound:view")
    public Result<PickOrderPrintVO> getPickOrderPrint(@PathVariable Long outboundId) {
        return Result.success(outboundService.getPickOrderPrint(outboundId));
    }

    @PostMapping("/create")
    @Operation(summary = "创建出库单")
    @Log(module = "出库管理", businessType = BusinessType.INSERT, bizType = "'outbound'", bizId = "#result.data", action = LogActions.OUTBOUND_CREATE)
    @SaCheckPermission(value = {"inventory:outbound:add", "ink:issue"}, mode = SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:outbound:add"}, ink = InventoryScopeAccess.Action.ISSUE)
    public Result<Long> create(@RequestBody Map<String, Object> params) {
        if (InventoryScopeContext.current().isInk()) {
            scopeService.validateInkOutboundPayload(params, true);
        }
        return Result.success(outboundService.create(params));
    }

    @PostMapping("/confirm/{outboundId}")
    @Operation(summary = "确认出库")
    @Log(module = "出库管理", businessType = BusinessType.UPDATE, bizType = "'outbound'", bizId = "#outboundId", bizStatus = "T(com.jjx.inventory.enums.InventoryOrderStatusEnum).COMPLETED.getLabel()", action = LogActions.OUTBOUND_CONFIRM)
    @SaCheckPermission(value = {"inventory:outbound:edit", "ink:issue"}, mode = SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:outbound:edit"}, ink = InventoryScopeAccess.Action.ISSUE)
    public Result<Boolean> confirm(@PathVariable Long outboundId,
                                   @RequestParam Long operatorId,
                                   @RequestParam String operatorName) {
        if (InventoryScopeContext.current().isInk()) {
            scopeService.requireInkOutbound(outboundService.getDetail(outboundId));
        }
        return Result.success(outboundService.confirm(outboundId, operatorId, operatorName));
    }

    @PutMapping("/update")
    @Operation(summary = "更新出库单（含明细）")
    @Log(module = "出库管理", businessType = BusinessType.UPDATE, bizType = "'outbound'", bizId = "#params.outboundId", action = LogActions.OUTBOUND_EDIT)
    @SaCheckPermission(value = {"inventory:outbound:edit", "ink:issue"}, mode = SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:outbound:edit"}, ink = InventoryScopeAccess.Action.ISSUE)
    public Result<Boolean> update(@RequestBody Map<String, Object> params) {
        if (InventoryScopeContext.current().isInk()) {
            Object idValue = params == null ? null : params.get("outboundId");
            if (idValue == null) throw new BusinessException("outboundId 不能为空");
            scopeService.requireInkOutbound(outboundService.getDetail(Long.valueOf(idValue.toString())));
            scopeService.validateInkOutboundPayload(params, false);
        }
        return Result.success(outboundService.update(params));
    }

    @PostMapping("/cancel/{outboundId}")
    @Operation(summary = "取消出库单")
    @Log(module = "出库管理", businessType = BusinessType.UPDATE, bizType = "'outbound'", bizId = "#outboundId", bizStatus = "T(com.jjx.inventory.enums.InventoryOrderStatusEnum).CANCELLED.getLabel()", action = LogActions.OUTBOUND_CANCEL)
    @SaCheckPermission(value = {"inventory:outbound:edit", "ink:issue"}, mode = SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:outbound:edit"}, ink = InventoryScopeAccess.Action.ISSUE)
    public Result<Boolean> cancel(@PathVariable Long outboundId,
                                  @RequestParam String reason) {
        if (InventoryScopeContext.current().isInk()) {
            scopeService.requireInkOutbound(outboundService.getDetail(outboundId));
        }
        return Result.success(outboundService.cancel(outboundId, reason));
    }

    @PostMapping("/submit-approve/{outboundId}")
    @Operation(summary = "提交审批")
    @Log(module = "出库管理", businessType = BusinessType.UPDATE, bizType = "'outbound'", bizId = "#outboundId", bizStatus = "T(com.jjx.inventory.enums.InventoryOrderStatusEnum).PENDING.getLabel()", action = LogActions.OUTBOUND_SUBMIT)
    @SaCheckPermission("inventory:outbound:edit")
    public Result<Boolean> submitApprove(@PathVariable Long outboundId) {
        return Result.success(outboundService.submitApprove(outboundId));
    }

    @PostMapping("/approve/{outboundId}")
    @Operation(summary = "审批通过")
    @Log(module = "出库管理", businessType = BusinessType.APPROVE, bizType = "'outbound'", bizId = "#outboundId", bizStatus = "T(com.jjx.inventory.enums.InventoryOrderStatusEnum).APPROVED.getLabel()", action = LogActions.OUTBOUND_APPROVE)
    @SaCheckPermission("inventory:outbound:approve")
    public Result<Boolean> approve(@PathVariable Long outboundId,
                                   @RequestParam Long approverId,
                                   @RequestParam String approverName,
                                   @RequestParam(required = false) String remark) {
        return Result.success(outboundService.approve(outboundId, approverId, approverName, remark));
    }

    @PostMapping("/reject/{outboundId}")
    @Operation(summary = "审批驳回")
    @Log(module = "出库管理", businessType = BusinessType.APPROVE, bizType = "'outbound'", bizId = "#outboundId", bizStatus = "T(com.jjx.inventory.enums.InventoryOrderStatusEnum).REJECTED.getLabel()", action = LogActions.OUTBOUND_REJECT)
    @SaCheckPermission("inventory:outbound:approve")
    public Result<Boolean> reject(@PathVariable Long outboundId,
                                  @RequestParam Long approverId,
                                  @RequestParam String approverName,
                                  @RequestParam String remark) {
        return Result.success(outboundService.reject(outboundId, approverId, approverName, remark));
    }

    @PostMapping("/create-from-production/{workOrderId}")
    @Operation(summary = "从生产工单创建出库单")
    @Log(module = "出库管理", businessType = BusinessType.INSERT, bizType = "'outbound'", bizId = "#workOrderId", action = LogActions.OUTBOUND_FROM_PRODUCTION)
    @SaCheckPermission("inventory:outbound:add")
    public Result<Long> createFromProduction(@PathVariable Long workOrderId,
                                             @RequestBody(required = false) java.util.List<java.util.Map<String, Object>> adjustedItems,
                                             @RequestParam(required = false) String overIssueReason) {
        return Result.success(outboundService.createFromProduction(workOrderId, adjustedItems, overIssueReason));
    }

    @PostMapping("/create-from-production-expanded/{workOrderId}")
    @Operation(summary = "按制造BOM展开行创建领料单")
    @SaCheckPermission("inventory:outbound:add")
    public Result<Long> createFromProductionExpanded(@PathVariable Long workOrderId,
                                                     @RequestBody java.util.Map<String, Object> body) {
        @SuppressWarnings("unchecked")
        java.util.List<java.util.Map<String, Object>> items =
                body.get("items") instanceof java.util.List
                        ? (java.util.List<java.util.Map<String, Object>>) body.get("items")
                        : java.util.List.of();
        String reason = body.get("overIssueReason") == null ? null : String.valueOf(body.get("overIssueReason"));
        return Result.success(outboundService.createFromProductionExpanded(workOrderId, items, reason));
    }

    @GetMapping("/pick-count/{workOrderId}")
    public Result<Long> countPickOrders(@PathVariable Long workOrderId) {
        return Result.success(outboundService.countPickOrders(workOrderId));
    }

    @GetMapping("/pick-preview/{workOrderId}")
    @Operation(summary = "生产领料预览（BOM展开+可用量+替代料，8-18）")
    @SaCheckPermission("inventory:outbound:view")
    public Result<java.util.List<java.util.Map<String, Object>>> pickPreview(
            @PathVariable Long workOrderId,
            @RequestParam(required = false) java.math.BigDecimal supplementQuantity,
            @RequestParam(required = false) String groupBy,
            @RequestParam(defaultValue = "false") boolean includeMfg) {
        return Result.success(outboundService.previewPick(workOrderId, supplementQuantity, groupBy, includeMfg));
    }

    @GetMapping("/sample-pick/preview/{sampleOrderId}")
    @Operation(summary = "打样领料预览（样品BOM展开+匹配物料+可用量；dev-20260929-023）")
    @SaCheckPermission("inventory:outbound:view")
    public Result<java.util.List<java.util.Map<String, Object>>> samplePickPreview(@PathVariable Long sampleOrderId) {
        return Result.success(outboundService.previewSamplePick(sampleOrderId));
    }

    @GetMapping("/sample-pick/status/{sampleOrderId}")
    @Operation(summary = "打样备料状态（未备料/备料中/齐套，按打样出库单派生；dev-20261110-003）")
    @SaCheckPermission(value = {"inventory:outbound:view", "sales:sample:view", "engineering:sample:workbench"}, mode = SaMode.OR)
    public Result<java.util.Map<String, Object>> samplePickStatus(@PathVariable Long sampleOrderId) {
        return Result.success(outboundService.samplePickStatus(sampleOrderId));
    }

    @PostMapping("/sample-pick/{sampleOrderId}")
    @Operation(summary = "打样领料（从样品单创建，复用出库/预占/确认发料；单号 PICK-样品单号-序号）")
    @Log(module = "出库管理", businessType = BusinessType.INSERT, bizType = "'outbound'", bizId = "#sampleOrderId", action = LogActions.OUTBOUND_PRODUCTION_PICK)
    @SaCheckPermission("inventory:outbound:add")
    public Result<Long> createSamplePick(@PathVariable Long sampleOrderId,
                                         @RequestBody java.util.List<java.util.Map<String, Object>> items) {
        return Result.success(outboundService.createSamplePick(sampleOrderId, items));
    }

    @PostMapping("/create-production-pick/{workOrderId}")
    @Operation(summary = "追加领料（033多次领料：Σ累计领料≤BOM需求量，剩余量校验）")
    @Log(module = "出库管理", businessType = BusinessType.INSERT, bizType = "'outbound'", bizId = "#workOrderId", action = LogActions.OUTBOUND_PRODUCTION_PICK)
    @SaCheckPermission("inventory:outbound:add")
    public Result<Long> createProductionPick(@PathVariable Long workOrderId,
                                             @RequestBody java.util.List<java.util.Map<String, Object>> items) {
        return Result.success(outboundService.createProductionPick(workOrderId, items));
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.jjx.inventory.service.impl.ProductionPickAllocationService pickAllocationService;

    @GetMapping("/{outboundId}/allocation")
    @SaCheckPermission("inventory:outbound:view")
    public Result<com.jjx.inventory.service.impl.ProductionPickAllocationService.AllocationView> allocation(@PathVariable Long outboundId) {
        return Result.success(pickAllocationService.view(outboundId));
    }

    @PutMapping("/{outboundId}/allocation")
    @SaCheckPermission("inventory:outbound:edit")
    public Result<com.jjx.inventory.service.impl.ProductionPickAllocationService.AllocationView> saveAllocation(@PathVariable Long outboundId,
            @RequestBody com.jjx.inventory.service.impl.ProductionPickAllocationService.SaveRequest request) {
        return Result.success(pickAllocationService.save(outboundId, request));
    }

    @PostMapping("/{outboundId}/mixed-batch-review")
    @SaCheckPermission("outbound:pick:mixed-batch:approve")
    public Result<com.jjx.inventory.service.impl.ProductionPickAllocationService.AllocationView> reviewAllocation(@PathVariable Long outboundId,
            @RequestBody com.jjx.inventory.service.impl.ProductionPickAllocationService.ReviewRequest request) {
        return Result.success(pickAllocationService.review(outboundId, request));
    }

    @PostMapping("/{outboundId}/allocate")
    @Operation(summary = "生产领料按 FIFO 分配库位/批次（幂等）")
    @SaCheckPermission("inventory:outbound:edit")
    public Result<java.util.Map<String, Object>> allocateProductionPick(@PathVariable Long outboundId) {
        return Result.success(outboundService.allocateProductionPick(outboundId));
    }

    @PostMapping("/create-calculated-production-pick/{workOrderId}")
    @Operation(summary = "按工单用料计算方案生成领料单，保留替代关系与抵扣量")
    @Log(module = "出库管理", businessType = BusinessType.INSERT, bizType = "'outbound'", bizId = "#workOrderId", action = LogActions.OUTBOUND_PRODUCTION_PICK)
    @SaCheckPermission("inventory:outbound:add")
    public Result<Long> createCalculatedProductionPick(@PathVariable Long workOrderId,
                                                        @RequestBody java.util.List<java.util.Map<String, Object>> items) {
        return Result.success(outboundService.createCalculatedProductionPick(workOrderId, items));
    }

    @PostMapping("/create-production-supplement/{workOrderId}")
    @Operation(summary = "创建通用工单补料单（超耗 / 报废补产）")
    @Log(module = "出库管理", businessType = BusinessType.INSERT, bizType = "'outbound'", bizId = "#workOrderId", action = LogActions.OUTBOUND_PRODUCTION_SUPPLEMENT)
    @SaCheckPermission("inventory:outbound:supplement")
    public Result<Long> createProductionSupplement(@PathVariable Long workOrderId,
                                                   @Valid @RequestBody ProductionSupplementPickDTO dto) {
        return Result.success(outboundService.createProductionSupplement(workOrderId, dto.getReasonType(),
                dto.getReason(), dto.getNcrId(), dto.getProductionQuantity(), dto.getItems()));
    }

    @PostMapping("/create-rework-supplement/{workOrderId}/{ncrId}")
    @Operation(summary = "创建返工补料单（不占用 BOM 剩余定额）")
    @SaCheckPermission("inventory:outbound:add")
    public Result<Long> createReworkSupplement(@PathVariable Long workOrderId,
                                               @PathVariable Long ncrId,
                                               @RequestBody java.util.List<java.util.Map<String, Object>> items) {
        return Result.success(outboundService.createReworkSupplement(workOrderId, ncrId,
                com.jjx.system.utils.SecurityUtils.getDisplayName(), items));
    }

    @GetMapping("/pick-remaining/{workOrderId}")
    @Operation(summary = "查询工单剩余可领料量（033：剩余=BOM需求量-Σ已领料）")
    @SaCheckPermission("inventory:outbound:view")
    public Result<java.util.List<java.util.Map<String, Object>>> getPickRemaining(@PathVariable Long workOrderId) {
        return Result.success(outboundService.getPickRemaining(workOrderId));
    }

    @PostMapping("/create-from-sales/{salesOrderId}")
    @Operation(summary = "旧销售出库入口（请从发货管理确认发货）")
    @Log(module = "出库管理", businessType = BusinessType.INSERT, bizType = "'outbound'", bizId = "#salesOrderId", bizStatus = "T(com.jjx.inventory.enums.InventoryOrderStatusEnum).COMPLETED.getLabel()", action = LogActions.OUTBOUND_FROM_SALES)
    @SaCheckPermission("inventory:outbound:add")
    public Result<Long> createFromSales(@PathVariable Long salesOrderId) {
        throw new com.jjx.common.exception.BusinessException("销售出库请在发货管理中完成OQC放行后确认发货，不能按订单直接出库");
    }

    @GetMapping("/pending-approval")
    @Operation(summary = "查询待审批的出库单")
    @SaCheckPermission("inventory:outbound:view")
    public Result<List<OutboundVO>> getPendingApproval() {
        return Result.success(outboundService.getPendingApproval());
    }

    @GetMapping("/date-range")
    @Operation(summary = "查询日期范围内的出库单")
    @SaCheckPermission("inventory:outbound:view")
    public Result<List<OutboundVO>> getByDateRange(@RequestParam String startDate,
                                                   @RequestParam String endDate) {
        return Result.success(outboundService.getByDateRange(startDate, endDate));
    }

    @GetMapping("/source")
    @Operation(summary = "根据来源单据查询出库单")
    @SaCheckPermission("inventory:outbound:view")
    public Result<OutboundVO> getBySource(@RequestParam String sourceType,
                                          @RequestParam Long sourceId) {
        return Result.success(outboundService.getBySource(sourceType, sourceId));
    }

    @GetMapping("/by-product/{productId}")
    @Operation(summary = "某产品关联的领料记录（打样领料 + 生产领料；作业规范页只读，dev-20261011-026）")
    @SaCheckPermission(value = {"inventory:outbound:view", "engineering:work-spec:view"}, mode = SaMode.OR)
    public Result<List<Map<String, Object>>> listPickByProduct(@PathVariable Long productId) {
        return Result.success(outboundService.listPickByProduct(productId));
    }

    @PostMapping("/update-status/{outboundId}")
    @Operation(summary = "更新出库单状态")
    @Log(module = "出库管理", businessType = BusinessType.UPDATE, bizType = "'outbound'", bizId = "#outboundId", action = LogActions.OUTBOUND_UPDATE_STATUS)
    @SaCheckPermission(value = {"inventory:outbound:edit", "ink:issue"}, mode = SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:outbound:edit"}, ink = InventoryScopeAccess.Action.ISSUE)
    public Result<Boolean> updateStatus(@PathVariable Long outboundId,
                                        @RequestParam Integer status) {
        if (InventoryScopeContext.current().isInk()) {
            scopeService.requireInkOutbound(outboundService.getDetail(outboundId));
        }
        return Result.success(outboundService.updateStatus(outboundId, status));
    }



    @GetMapping("/dashboard")
    @Operation(summary = "获取出库仪表板数据")
    @SaCheckPermission("inventory:outbound:view")
    public Result<Map<String, Object>> getDashboard() {
        // 这里可以添加一些统计信息，比如今日出库数量、金额等
        return Result.success(Map.of(
                "todayOutboundCount", 0,
                "todayOutboundAmount", 0,
                "pendingApprovalCount", 0,
                "pendingConfirmCount", 0
        ));
    }
}
