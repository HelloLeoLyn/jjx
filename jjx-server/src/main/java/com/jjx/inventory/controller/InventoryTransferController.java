package com.jjx.inventory.controller;

import com.jjx.common.constant.LogActions;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.jjx.common.core.result.Result;
import com.jjx.inventory.dto.query.TransferQueryDTO;
import com.jjx.inventory.dto.vo.TransferVO;
import com.jjx.inventory.service.InventoryTransferService;
import com.jjx.system.utils.SecurityUtils;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 调拨管理Controller
 */
@RestController
@RequestMapping("/inventory/transfer")
@RequiredArgsConstructor
@Tag(name = "调拨管理", description = "调拨管理相关接口")
public class InventoryTransferController {

    private final InventoryTransferService transferService;
    private final com.jjx.inventory.location.LocationHierarchyService hierarchy;

    @GetMapping("/locations")
    @SaCheckPermission("inventory:transfer:add")
    public Result<List<com.jjx.inventory.location.LocationHierarchyService.Node>> locations(@RequestParam Long warehouseId) {
        return Result.success(hierarchy.tree(warehouseId));
    }

    @GetMapping("/stock-options")
    @SaCheckPermission("inventory:transfer:add")
    public Result<List<Map<String,Object>>> stockOptions(@RequestParam Long locationId) {
        return Result.success(hierarchy.inventory(locationId));
    }

    @GetMapping("/list")
    @Operation(summary = "分页查询调拨单")
    @SaCheckPermission("inventory:transfer:view")
    public Result<IPage<TransferVO>> list(TransferQueryDTO query) {
        return Result.success(transferService.page(query));
    }

    @GetMapping("/{transferId}")
    @Operation(summary = "获取调拨单详情")
    @SaCheckPermission("inventory:transfer:view")
    public Result<TransferVO> getById(@PathVariable Long transferId) {
        return Result.success(transferService.getDetail(transferId));
    }

    @PostMapping("/create")
    @Operation(summary = "创建调拨单")
    @Log(module = "调拨管理", businessType = BusinessType.INSERT, bizType = "'transfer'", bizId = "#result.data", action = LogActions.TRANSFER_CREATE)
    @SaCheckPermission("inventory:transfer:add")
    public Result<Long> create(@RequestBody Map<String, Object> params) {
        return Result.success(transferService.create(params));
    }

    @PostMapping("/submit-approve/{transferId}")
    @Operation(summary = "提交审批")
    @Log(module = "调拨管理", businessType = BusinessType.UPDATE, bizType = "'transfer'", bizId = "#transferId", action = LogActions.TRANSFER_SUBMIT)
    @SaCheckPermission("inventory:transfer:edit")
    public Result<Boolean> submitApprove(@PathVariable Long transferId) {
        return Result.success(transferService.submitApprove(transferId));
    }

    @PostMapping("/approve/{transferId}")
    @Operation(summary = "审批通过")
    @Log(module = "调拨管理", businessType = BusinessType.APPROVE, bizType = "'transfer'", bizId = "#transferId", action = LogActions.TRANSFER_APPROVE)
    @SaCheckPermission("inventory:transfer:approve")
    public Result<Boolean> approve(@PathVariable Long transferId,
                                   @RequestParam(required = false) Long approverId,
                                   @RequestParam(required = false) String approverName,
                                   @RequestParam(required = false) String remark) {
        return Result.success(transferService.approve(transferId, SecurityUtils.getUserId(), SecurityUtils.getDisplayName(), remark));
    }

    @PostMapping("/reject/{transferId}")
    @Operation(summary = "审批驳回")
    @Log(module = "调拨管理", businessType = BusinessType.APPROVE, bizType = "'transfer'", bizId = "#transferId", action = LogActions.TRANSFER_REJECT)
    @SaCheckPermission("inventory:transfer:approve")
    public Result<Boolean> reject(@PathVariable Long transferId,
                                  @RequestParam(required = false) Long approverId,
                                  @RequestParam(required = false) String approverName,
                                  @RequestParam String remark) {
        return Result.success(transferService.reject(transferId, SecurityUtils.getUserId(), SecurityUtils.getDisplayName(), remark));
    }

    @PostMapping("/confirm-out/{transferId}")
    @Operation(summary = "调出确认")
    @Log(module = "调拨管理", businessType = BusinessType.UPDATE, bizType = "'transfer'", bizId = "#transferId", action = LogActions.TRANSFER_CONFIRM_OUT)
    @SaCheckPermission("inventory:transfer:approve")
    public Result<Boolean> confirmOut(@PathVariable Long transferId,
                                      @RequestParam(required = false) Long operatorId,
                                      @RequestParam(required = false) String operatorName) {
        return Result.success(transferService.confirmOut(transferId, SecurityUtils.getUserId(), SecurityUtils.getDisplayName()));
    }

    @PostMapping("/confirm-in/{transferId}")
    @Operation(summary = "调入确认")
    @Log(module = "调拨管理", businessType = BusinessType.UPDATE, bizType = "'transfer'", bizId = "#transferId", action = LogActions.TRANSFER_CONFIRM_IN)
    @SaCheckPermission("inventory:transfer:approve")
    public Result<Boolean> confirmIn(@PathVariable Long transferId,
                                     @RequestParam(required = false) Long operatorId,
                                     @RequestParam(required = false) String operatorName,
                                     @RequestBody(required = false) List<Map<String, Object>> slots) {
        java.util.Map<Long, Integer> slotByItem = null;
        if (slots != null && !slots.isEmpty()) {
            slotByItem = new java.util.HashMap<>();
            for (var entry : slots) {
                if (entry == null || entry.get("transferItemId") == null) continue;
                Long itemId = Long.valueOf(String.valueOf(entry.get("transferItemId")));
                Object raw = entry.get("slotNo");
                slotByItem.put(itemId, raw == null || String.valueOf(raw).isBlank()
                        ? null : Integer.valueOf(String.valueOf(raw).trim()));
            }
        }
        return Result.success(transferService.confirmIn(transferId, SecurityUtils.getUserId(),
                SecurityUtils.getDisplayName(), slotByItem));
    }

    /**
     * 调入取号预览（dev-20261213-017）：按目标格现有占用给出每行建议格内序号，
     * 确认调入可逐行微调；序号只是找货标识，不进流水、不进批次与成本。
     */
    @GetMapping("/{transferId}/slot-preview")
    @Operation(summary = "调入取号预览")
    @SaCheckPermission("inventory:transfer:approve")
    public Result<List<Map<String, Object>>> slotPreview(@PathVariable Long transferId) {
        return Result.success(transferService.slotPreview(transferId));
    }

    @PostMapping("/cancel/{transferId}")
    @Operation(summary = "取消调拨单")
    @Log(module = "调拨管理", businessType = BusinessType.UPDATE, bizType = "'transfer'", bizId = "#transferId", action = LogActions.TRANSFER_CANCEL)
    @SaCheckPermission("inventory:transfer:edit")
    public Result<Boolean> cancel(@PathVariable Long transferId,
                                  @RequestParam(required = false, defaultValue = "用户取消") String reason) {
        return Result.success(transferService.cancel(transferId, reason));
    }

    @GetMapping("/pending-approval")
    @Operation(summary = "查询待审批的调拨单")
    @SaCheckPermission("inventory:transfer:view")
    public Result<List<TransferVO>> getPendingApproval() {
        return Result.success(transferService.getPendingApproval());
    }

    @GetMapping("/processing")
    @Operation(summary = "查询进行中的调拨单")
    @SaCheckPermission("inventory:transfer:view")
    public Result<List<TransferVO>> getProcessing() {
        return Result.success(transferService.getProcessing());
    }

    @PostMapping("/update-status/{transferId}")
    @Operation(summary = "更新调拨单状态")
    @Log(module = "调拨管理", businessType = BusinessType.UPDATE, bizType = "'transfer'", bizId = "#transferId", action = LogActions.TRANSFER_UPDATE_STATUS)
    @SaCheckPermission("inventory:transfer:edit")
    public Result<Boolean> updateStatus(@PathVariable Long transferId,
                                        @RequestParam Integer status) {
        return Result.success(transferService.updateStatus(transferId, status));
    }

    @GetMapping("/dashboard")
    @Operation(summary = "获取调拨仪表板数据")
    @SaCheckPermission("inventory:transfer:view")
    public Result<Map<String, Object>> getDashboard() {
        // 这里可以添加一些统计信息，比如待审批的调拨数量、进行中的调拨数量等
        return Result.success(Map.of(
                "pendingApprovalCount", 0,
                "processingCount", 0,
                "completedThisMonth", 0,
                "totalTransferAmount", 0
        ));
    }
}
