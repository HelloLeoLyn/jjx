package com.jjx.engineering.workitem;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.page.PageResult;
import com.jjx.common.core.result.Result;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 工程任务（dev-20261213-002）：规范准备（产品级）与工程出图（订单明细级）统一入口。 */
@Tag(name = "工程任务")
@RestController
@RequestMapping("/engineering/work-items")
@RequiredArgsConstructor
public class EngineeringWorkItemController {
    private final EngineeringWorkItemService service;

    @Operation(summary = "工程任务分页")
    @SaCheckPermission("engineering:work-item:view")
    @GetMapping
    public Result<PageResult<EngineeringWorkItem.View>> page(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long assigneeId,
            @RequestParam(defaultValue = "false") boolean overdue,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(service.page(status, type, keyword, assigneeId, overdue, pageNum, pageSize));
    }

    @Operation(summary = "工程任务详情（含订单明细需求）")
    @SaCheckPermission("engineering:work-item:view")
    @GetMapping("/{id}")
    public Result<EngineeringWorkItem.View> detail(@PathVariable long id) {
        return Result.success(service.detail(id));
    }

    @Operation(summary = "按订单明细人工发起工程任务")
    @Log(module = "工程任务", businessType = BusinessType.INSERT,
            bizType = "'engineering_work_item'", bizId = "#result.data.id", action = "发起工程任务")
    @SaCheckPermission(value = {"engineering:work-item:edit", "sales:order:approve"}, mode = SaMode.OR)
    @PostMapping("/orders/{orderId}/items/{itemId}")
    public Result<EngineeringWorkItem.View> initiate(@PathVariable long orderId, @PathVariable long itemId) {
        return Result.success(service.initiate(orderId, itemId));
    }

    @Operation(summary = "完成出图任务")
    @Log(module = "工程任务", businessType = BusinessType.UPDATE,
            bizType = "'engineering_work_item'", bizId = "#id", action = "完成工程出图")
    @SaCheckPermission("engineering:work-item:edit")
    @PostMapping("/{id}/complete")
    public Result<EngineeringWorkItem.View> complete(@PathVariable long id, @RequestBody(required = false) Complete body) {
        return Result.success(service.complete(id, body == null ? null : body.attachmentId()));
    }

    @Operation(summary = "催办工程任务")
    @Log(module = "工程任务", businessType = BusinessType.UPDATE,
            bizType = "'engineering_work_item'", bizId = "#id", action = "催办工程任务")
    @SaCheckPermission("engineering:work-item:manage")
    @PostMapping("/{id}/urge")
    public Result<EngineeringWorkItem.View> urge(@PathVariable long id) {
        return Result.success(service.urge(id));
    }

    @Operation(summary = "改派工程任务责任人")
    @Log(module = "工程任务", businessType = BusinessType.UPDATE,
            bizType = "'engineering_work_item'", bizId = "#id", action = "改派工程任务")
    @SaCheckPermission("engineering:work-item:manage")
    @PostMapping("/{id}/reassign")
    public Result<EngineeringWorkItem.View> reassign(@PathVariable long id, @RequestBody Reassign body) {
        return Result.success(service.reassign(id, body == null ? null : body.assigneeId(),
                body == null ? null : body.assigneeName()));
    }

    @Operation(summary = "撤回工程任务")
    @Log(module = "工程任务", businessType = BusinessType.UPDATE,
            bizType = "'engineering_work_item'", bizId = "#id", action = "撤回工程任务")
    @SaCheckPermission("engineering:work-item:manage")
    @PostMapping("/{id}/withdraw")
    public Result<EngineeringWorkItem.View> withdraw(@PathVariable long id, @RequestBody Withdraw body) {
        return Result.success(service.withdraw(id, body == null ? null : body.reason()));
    }

    @Operation(summary = "重开工程出图任务")
    @Log(module = "工程任务", businessType = BusinessType.INSERT,
            bizType = "'engineering_work_item'", bizId = "#id", action = "重开工程出图")
    @SaCheckPermission("engineering:work-item:edit")
    @PostMapping("/{id}/reopen")
    public Result<EngineeringWorkItem.View> reopen(@PathVariable long id) {
        return Result.success(service.reopen(id));
    }

    public record Complete(Long attachmentId) {}
    public record Reassign(Long assigneeId, String assigneeName) {}
    public record Withdraw(String reason) {}
}
