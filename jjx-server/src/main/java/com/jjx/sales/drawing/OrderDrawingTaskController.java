package com.jjx.sales.drawing;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.page.PageResult;
import com.jjx.common.core.result.Result;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 工程出图任务（dev-20261212-016）：订单审核结论为新出图后派给工程，
 * 完成时上传的工厂确认图归属订单明细，并回写确认子流程齐套状态。
 */
@Tag(name = "工程出图任务")
@RestController
@RequestMapping("/sales/orders")
@RequiredArgsConstructor
public class OrderDrawingTaskController {
    private final OrderDrawingTaskService service;

    @Operation(summary = "出图任务分页")
    @SaCheckPermission("sales:order:confirmation:drawing:view")
    @GetMapping("/drawing-tasks")
    public Result<PageResult<OrderDrawingTask.View>> page(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long orderId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(service.page(status, keyword, orderId, pageNum, pageSize));
    }

    @Operation(summary = "出图任务详情")
    @SaCheckPermission("sales:order:confirmation:drawing:view")
    @GetMapping("/drawing-tasks/{taskId}")
    public Result<OrderDrawingTask.View> detail(@PathVariable long taskId) {
        return Result.success(service.detail(taskId));
    }

    @Operation(summary = "催办工程出图任务")
    @Log(module = "工程出图任务", businessType = BusinessType.UPDATE,
            bizType = "'sales_order_drawing_task'", bizId = "#taskId", action = "催办工程出图")
    @SaCheckPermission("sales:order:confirmation:drawing:manage")
    @PostMapping("/drawing-tasks/{taskId}/urge")
    public Result<OrderDrawingTask.View> urge(@PathVariable long taskId) {
        return Result.success(service.urge(taskId));
    }

    @Operation(summary = "撤回工程出图任务")
    @Log(module = "工程出图任务", businessType = BusinessType.UPDATE,
            bizType = "'sales_order_drawing_task'", bizId = "#taskId", action = "撤回工程出图")
    @SaCheckPermission("sales:order:confirmation:drawing:manage")
    @PostMapping("/drawing-tasks/{taskId}/withdraw")
    public Result<OrderDrawingTask.View> withdraw(@PathVariable long taskId, @RequestBody Withdraw body) {
        return Result.success(service.withdraw(taskId, body == null ? null : body.reason()));
    }

    @Operation(summary = "完成工程出图（上传工厂确认图并回写齐套）")
    @Log(module = "工程出图任务", businessType = BusinessType.UPDATE,
            bizType = "'sales_order_drawing_task'", bizId = "#taskId", action = "完成工程出图")
    @SaCheckPermission("sales:order:confirmation:drawing:edit")
    @PostMapping("/drawing-tasks/{taskId}/complete")
    public Result<OrderDrawingTask.View> complete(@PathVariable long taskId, @RequestBody Complete body) {
        return Result.success(service.complete(taskId, body == null ? null : body.attachmentId()));
    }

    @Operation(summary = "失效/撤回后重新发起出图任务")
    @Log(module = "工程出图任务", businessType = BusinessType.INSERT,
            bizType = "'sales_order_drawing_task'", bizId = "#taskId", action = "重开工程出图")
    @SaCheckPermission("sales:order:confirmation:drawing:edit")
    @PostMapping("/drawing-tasks/{taskId}/reopen")
    public Result<OrderDrawingTask.View> reopen(@PathVariable long taskId) {
        return Result.success(service.reopen(taskId));
    }

    @Operation(summary = "按订单明细发起工程出图任务")
    @Log(module = "工程出图任务", businessType = BusinessType.INSERT,
            bizType = "'sales_order_drawing_task'", bizId = "#result.data.id", action = "发出发图任务")
    @PostMapping("/{orderId}/confirmation/items/{itemId}/drawing-task")
    public Result<OrderDrawingTask.View> initiate(@PathVariable long orderId, @PathVariable long itemId) {
        return Result.success(service.initiate(orderId, itemId));
    }

    public record Withdraw(String reason) {}

    public record Complete(Long attachmentId) {}
}
