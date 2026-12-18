package com.jjx.production.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.common.constant.LogActions;
import com.jjx.common.core.result.Result;
import com.jjx.sales.domain.vo.PendingPlanOrderVO;
import com.jjx.sales.domain.vo.PlanPrecheckVO;
import com.jjx.sales.domain.vo.PlanResourceDetailVO;
import com.jjx.sales.service.IOrderStatusService;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 生产计划查询/资源重试入口（dev-20261215-004）。
 * dev-20261217-021 起不再保留独立“生成生产计划”动作，计划统一由销售订单“提交生产”自动生成。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/production/order/plan")
@Tag(name = "生产计划统一入口")
public class ProductionPlanEntryController {

    private final IOrderStatusService orderStatusService;

    @Operation(summary = "待排产列表（已回签、未生成活动 PLAN）")
    @SaCheckPermission("production:order:view")
    @GetMapping("/pending")
    public Result<Page<PendingPlanOrderVO>> pending(@RequestParam(defaultValue = "1") int pageNum,
                                                    @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(orderStatusService.pagePendingPlanOrders(pageNum, pageSize));
    }

    @Operation(summary = "排产前完整检查（硬性项 + 提示项）")
    @SaCheckPermission("production:order:view")
    @GetMapping("/{salesOrderId}/precheck")
    public Result<PlanPrecheckVO> precheck(@PathVariable Long salesOrderId) {
        return Result.success(orderStatusService.precheckProductionPlan(salesOrderId));
    }

    @Operation(summary = "重试本单齐套检查")
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'order'",
            bizId = "#salesOrderId", action = LogActions.PROD_ORDER_STATUS)
    @SaCheckPermission("production:order:edit")
    @PostMapping("/{salesOrderId}/retry-check")
    public Result<PlanResourceDetailVO> retryCheck(@PathVariable Long salesOrderId) {
        return Result.success(orderStatusService.retryPlanCheck(salesOrderId));
    }

    @Operation(summary = "重试成品预留 + 原料占用")
    @Log(module = "生产工单管理", businessType = BusinessType.UPDATE, bizType = "'order'",
            bizId = "#salesOrderId", action = LogActions.PROD_ORDER_STATUS)
    @SaCheckPermission("production:order:edit")
    @PostMapping("/{salesOrderId}/retry-resource")
    public Result<PlanResourceDetailVO> retryResource(@PathVariable Long salesOrderId) {
        return Result.success(orderStatusService.retryPlanResources(salesOrderId));
    }

    @Operation(summary = "计划资源占用明细")
    @SaCheckPermission("production:order:view")
    @GetMapping("/{salesOrderId}/resource")
    public Result<PlanResourceDetailVO> resource(@PathVariable Long salesOrderId) {
        return Result.success(orderStatusService.getPlanResourceDetail(salesOrderId));
    }

}
