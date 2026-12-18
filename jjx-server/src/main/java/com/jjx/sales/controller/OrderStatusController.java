package com.jjx.sales.controller;

import com.jjx.common.constant.LogActions;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import com.jjx.sales.domain.dto.ReviewDTO;
import com.jjx.sales.domain.entity.SalesDelivery;
import com.jjx.sales.domain.vo.ReviewHistoryVO;
import com.jjx.sales.domain.vo.ReviewStatusVO;
import com.jjx.sales.domain.vo.ProductionPlanVersionCheckVO;
import com.jjx.sales.domain.vo.ProductionSubmitPrecheckVO;
import com.jjx.sales.domain.vo.ProductionSubmitResultVO;
import com.jjx.sales.service.IOrderStatusService;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "订单状态管理", description = "订单审核流程相关接口")
@RestController
@RequestMapping("/sales/orders")
@RequiredArgsConstructor
@Validated
public class OrderStatusController {

    private final IOrderStatusService orderStatusService;

    /**
     * 提交审核
     */
    @Operation(summary = "提交审核")
    @Log(module = "订单状态管理", businessType = BusinessType.UPDATE, bizType = "'order'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SalesOrderStatusEnum).PENDING_REVIEW.getLabel()",
            detail = "T(com.jjx.system.utils.OperLogDetailBuilder).changes(T(java.util.List).of('订单状态：草稿/已驳回 → 待审核'))", action = LogActions.ORDER_STATUS_SUBMIT)
    @SaCheckPermission("sales:order:submit")
    @PutMapping("/{orderId}/status/submissions")
    public Result<Void> submitReview(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId) {
        orderStatusService.submitReview(orderId);
        return Result.success();
    }

    /**
     * 开始审核
     */
    @Operation(summary = "开始审核")
    @Log(module = "订单状态管理", businessType = BusinessType.UPDATE, bizType = "'order'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SalesOrderStatusEnum).REVIEWING.getLabel()",
            detail = "T(com.jjx.system.utils.OperLogDetailBuilder).changes(T(java.util.List).of('订单状态：待审核 → 审核中'))", action = LogActions.ORDER_STATUS_START)
    @SaCheckPermission("sales:order:review")
    @PutMapping("/{orderId}/status/review")
    public Result<Void> startReview(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId) {
        orderStatusService.startReview(orderId);
        return Result.success();
    }

    /**
     * 审核通过
     */
    @Operation(summary = "审核通过")
    @Log(module = "订单状态管理", businessType = BusinessType.APPROVE, bizType = "'order'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SalesOrderStatusEnum).APPROVED.getLabel()",
            detail = "T(com.jjx.system.utils.OperLogDetailBuilder).changes(T(java.util.List).of('订单状态：审核中 → 已审核'))", action = LogActions.ORDER_STATUS_APPROVE)
    @SaCheckPermission("sales:order:approve")
    @PutMapping("/{orderId}/status/approval")
    public Result<Void> approveOrder(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId,
            @Valid @RequestBody ReviewDTO reviewDTO) {
        reviewDTO.setOrderId(orderId);
        orderStatusService.approveOrder(reviewDTO);
        return Result.success();
    }

    /**
     * 审核驳回
     */
    @Operation(summary = "审核驳回")
    @Log(module = "订单状态管理", businessType = BusinessType.APPROVE, bizType = "'order'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SalesOrderStatusEnum).REJECTED.getLabel()",
            detail = "T(com.jjx.system.utils.OperLogDetailBuilder).changes(T(java.util.List).of('订单状态：审核中 → 已驳回'))", action = LogActions.ORDER_STATUS_REJECT)
    @SaCheckPermission("sales:order:approve")
    @PutMapping("/{orderId}/status/rejection")
    public Result<Void> rejectOrder(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId,
            @Valid @RequestBody ReviewDTO reviewDTO) {
        reviewDTO.setOrderId(orderId);
        orderStatusService.rejectOrder(reviewDTO);
        return Result.success();
    }

    /**
     * 重新提交审核（驳回后）
     */
    @Operation(summary = "重新提交审核（驳回后）")
    @Log(module = "订单状态管理", businessType = BusinessType.UPDATE, bizType = "'order'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SalesOrderStatusEnum).PENDING_REVIEW.getLabel()",
            detail = "T(com.jjx.system.utils.OperLogDetailBuilder).changes(T(java.util.List).of('订单状态：已驳回 → 待审核'))", action = LogActions.ORDER_STATUS_RESUBMIT)
    @SaCheckPermission("sales:order:submit")
    @PutMapping("/{orderId}/status/resubmissions")
    public Result<Void> resubmit(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId) {
        orderStatusService.resubmit(orderId);
        return Result.success();
    }

    /**
     * 取消订单
     */
    @Operation(summary = "取消订单")
    @Log(module = "订单状态管理", businessType = BusinessType.UPDATE, bizType = "'order'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SalesOrderStatusEnum).CANCELLED.getLabel()",
            detail = "T(com.jjx.system.utils.OperLogDetailBuilder).changes(T(java.util.List).of('订单状态：可取消状态 → 已取消','关联生产工单按规则联动取消'))", action = LogActions.ORDER_STATUS_CANCEL)
    @SaCheckPermission("sales:order:edit")
    @DeleteMapping("/{orderId}/status")
    public Result<Void> cancelOrder(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId,
            @Parameter(description = "取消原因")
            @RequestParam(required = false) String reason) {
        orderStatusService.cancelOrder(orderId, reason);
        return Result.success();
    }

    /**
     * 获取订单审核状态
     */
    @Operation(summary = "获取订单审核状态")
    @SaCheckPermission("sales:order:view")
    @GetMapping("/{orderId}/reviews/status")
    public Result<ReviewStatusVO> getReviewStatus(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId) {
        ReviewStatusVO status = orderStatusService.getReviewStatus(orderId);
        return Result.success(status);
    }

    /**
     * 获取订单审核历史
     */
    @Operation(summary = "获取订单审核历史")
    @SaCheckPermission("sales:order:view")
    @GetMapping("/{orderId}/reviews/history")
    public Result<List<ReviewHistoryVO>> getReviewHistory(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId) {
        List<ReviewHistoryVO> history = orderStatusService.getReviewHistory(orderId);
        return Result.success(history);
    }

    /**
     * 排产前检查：默认拦更新未发布版本 / 客户回签版本不一致，返回逐产品问题。
     */
    @Operation(summary = "生成生产计划前规范版本检查")
    @SaCheckPermission("sales:order:edit")
    @GetMapping("/{orderId}/status/generate-plan/precheck")
    public Result<ProductionPlanVersionCheckVO> generatePlanPrecheck(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId) {
        return Result.success(orderStatusService.checkProductionPlanVersions(orderId));
    }

    /**
     * 提交生产前检查：客户回签为入口前提；规范资料/资源只提醒（dev-20261217-021）。
     */
    @Operation(summary = "提交生产前检查")
    @SaCheckPermission("sales:order:edit")
    @GetMapping("/{orderId}/production-submit/precheck")
    public Result<ProductionSubmitPrecheckVO> precheckSubmitProduction(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId) {
        return Result.success(orderStatusService.precheckProductionSubmit(orderId));
    }

    /**
     * 提交生产并自动为每个产品生成生产计划/待补资料；不预占库存、不固定最终生产数量（dev-20261217-021）。
     */
    @Operation(summary = "提交生产（自动生成计划，不预占、不固定最终数量）")
    @Log(module = "订单状态管理", businessType = BusinessType.UPDATE, bizType = "'order'", bizId = "#orderId",
            detail = "T(com.jjx.system.utils.OperLogDetailBuilder).changes(T(java.util.List).of('提交生产并自动生成生产计划；资源只提醒、不预占库存；订单确认状态不变'))", action = LogActions.ORDER_STATUS_SUBMIT_PRODUCTION)
    @SaCheckPermission("sales:order:edit")
    @PostMapping("/{orderId}/production-submit")
    public Result<ProductionSubmitResultVO> submitProduction(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId,
            @RequestBody(required = false) PlanConfirm body) {
        return Result.success(orderStatusService.submitProduction(orderId,
                body != null && Boolean.TRUE.equals(body.confirmVersion())));
    }

    public record PlanConfirm(Boolean confirmVersion) {}

    /**
     * 发货（025：生产中→已发货）
     */
    @Operation(summary = "创建待发货单并生成OQC检验批")
    @Log(module = "订单状态管理", businessType = BusinessType.INSERT, bizType = "'order'", bizId = "#orderId",
            detail = "T(com.jjx.system.utils.OperLogDetailBuilder).changes(T(java.util.List).of('创建待发货单，等待OQC放行'))", action = LogActions.ORDER_STATUS_SHIP)
    @SaCheckPermission("sales:order:edit")
    @PutMapping("/{orderId}/status/ship")
    public Result<Void> shipOrder(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId,
            @RequestBody(required = false) SalesDelivery delivery) {
        orderStatusService.shipOrder(orderId, delivery);
        return Result.success();
    }

    /**
     * 完成订单
     */
    @Operation(summary = "完成订单")
    @Log(module = "订单状态管理", businessType = BusinessType.UPDATE, bizType = "'order'", bizId = "#orderId", bizStatus = "T(com.jjx.sales.enums.SalesOrderStatusEnum).COMPLETED.getLabel()",
            detail = "T(com.jjx.system.utils.OperLogDetailBuilder).changes(T(java.util.List).of('订单状态：已发货 → 已完成'))", action = LogActions.ORDER_STATUS_COMPLETE)
    @SaCheckPermission("sales:order:edit")
    @PutMapping("/{orderId}/status/complete")
    public Result<Void> completeOrder(
            @Parameter(description = "订单ID", required = true)
            @PathVariable @NotNull Long orderId) {
        orderStatusService.completeOrder(orderId);
        return Result.success();
    }

}
