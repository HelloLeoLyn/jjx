package com.jjx.sales.handover;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 订单交接确认（dev-20261213-003）：商务提交前的工程任务/打样交接，不阻断商务审核。 */
@Tag(name = "订单交接确认")
@RestController
@RequestMapping("/sales/orders")
@RequiredArgsConstructor
public class OrderHandoverController {
    private final OrderHandoverService service;
    private final OrderHandoverSampleService samples;
    private final OrderWorkItemDispatchService workItems;
    private final com.jjx.event.outbox.AsyncEventOutboxService asyncEvents;

    @Operation(summary = "交接可选工程承接人")
    @SaCheckPermission(value = {"sales:order:view", "engineering:work-item:view"},
            mode = cn.dev33.satoken.annotation.SaMode.OR)
    @GetMapping("/handover/engineers")
    public Result<java.util.List<Map<String, Object>>> engineers() {
        return Result.success(service.engineerOptions());
    }

    @Operation(summary = "订单交接确认预览")
    @SaCheckPermission("sales:order:view")
    @GetMapping("/{orderId}/handover")
    public Result<Map<String, Object>> preview(@PathVariable long orderId) {
        return Result.success(service.preview(orderId));
    }

    @Operation(summary = "保存订单交接确认（打样勾选与交接说明）")
    @Log(module = "订单交接确认", businessType = BusinessType.UPDATE,
            bizType = "'sales_order'", bizId = "#orderId", action = "保存交接确认")
    @SaCheckPermission("sales:order:edit")
    @PutMapping("/{orderId}/handover")
    public Result<Void> save(@PathVariable long orderId, @RequestBody OrderHandoverDTO dto) {
        service.save(orderId, dto);
        return Result.success();
    }

    @Operation(summary = "重试审核通过后失败的工程任务派发")
    @Log(module = "订单交接确认", businessType = BusinessType.UPDATE,
            bizType = "'sales_order'", bizId = "#orderId", action = "重试派发工程任务")
    @SaCheckPermission(value = {"engineering:work-item:manage", "sales:order:approve"},
            mode = cn.dev33.satoken.annotation.SaMode.OR)
    @PostMapping("/{orderId}/handover/work-item-retry")
    public Result<Map<String, Object>> retryWorkItems(@PathVariable long orderId) {
        workItems.dispatchAfterApproval(orderId);
        return Result.success(service.preview(orderId));
    }

    @Operation(summary = "重试生成审核通过时失败的样品单")
    @Log(module = "订单交接确认", businessType = BusinessType.UPDATE,
            bizType = "'sales_order'", bizId = "#orderId", action = "重试生成样品单")
    @SaCheckPermission(value = {"sales:order:edit", "sales:order:approve"}, mode = cn.dev33.satoken.annotation.SaMode.OR)
    @PostMapping("/{orderId}/handover/sample-retry")
    public Result<Map<String, Object>> retrySamples(@PathVariable long orderId) {
        samples.retryFailed(orderId);
        return Result.success(service.preview(orderId));
    }

    @Operation(summary = "重试审核后处理失败项（异步事件）")
    @Log(module = "订单交接确认", businessType = BusinessType.UPDATE,
            bizType = "'sales_order'", bizId = "#orderId", action = "重试审核后处理")
    @SaCheckPermission(value = {"sales:order:edit", "sales:order:approve"}, mode = cn.dev33.satoken.annotation.SaMode.OR)
    @PostMapping("/{orderId}/handover/async-retry")
    public Result<Map<String, Object>> retryAsyncEvents(@PathVariable long orderId) {
        asyncEvents.retryFailedForOrder(orderId);
        return Result.success(service.preview(orderId));
    }
}
