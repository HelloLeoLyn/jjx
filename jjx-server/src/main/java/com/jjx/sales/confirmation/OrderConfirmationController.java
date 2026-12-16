package com.jjx.sales.confirmation;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import static com.jjx.sales.confirmation.OrderConfirmation.*;
import com.jjx.sales.confirmation.OrderConfirmation.Record;

@RestController
@RequestMapping("/sales/orders/{orderId}/confirmation")
@RequiredArgsConstructor
public class OrderConfirmationController {
    private final OrderConfirmationService service;
    private final OrderConfirmationImageService images;
    @GetMapping @SaCheckPermission("sales:order:view")
    public Result<Summary> summary(@PathVariable long orderId) { return Result.success(service.summary(orderId)); }
    /** 订单明细确认图（取作业规范草稿/已发布版本 ENG_CFM 附件，不读订单单独上传的确认图）。 */
    @GetMapping("/images") @SaCheckPermission("sales:order:view")
    public Result<java.util.List<OrderConfirmationImageService.LineView>> images(@PathVariable long orderId) {
        return Result.success(images.list(orderId));
    }
    /** 提交审核前逐明细建议；MANUAL_REVIEW 项即阻断提交的关键字段缺口。 */
    @GetMapping("/submit-check") @SaCheckPermission("sales:order:view")
    public Result<SubmitCheck> submitCheck(@PathVariable long orderId) { return Result.success(service.submitCheck(orderId)); }
    @GetMapping("/items/{itemId}/history") @SaCheckPermission("sales:order:view")
    public Result<java.util.Map<String,Object>> history(@PathVariable long orderId,@PathVariable long itemId,
            @RequestParam(defaultValue="1") int pageNum,@RequestParam(defaultValue="20") int pageSize) {
        return Result.success(service.history(orderId,itemId,pageNum,pageSize));
    }
    @PostMapping("/items/{itemId}/assessment") @SaCheckPermission("sales:order:view")
    public Result<Assessment> assess(@PathVariable long orderId,@PathVariable long itemId,@RequestBody Declaration declaration) {
        return Result.success(service.assess(orderId,itemId,declaration));
    }
    @PostMapping("/items/{itemId}/decisions") @SaCheckPermission("sales:order:approve")
    public Result<Record> decide(@PathVariable long orderId,@PathVariable long itemId,@RequestBody Decision command) {
        return Result.success(service.decide(orderId,itemId,command));
    }
    public record Waiver(long expectedRecordId,String reason) {}
    @PostMapping("/items/{itemId}/waiver-approval") @SaCheckPermission("sales:order:confirmation:waive")
    public Result<Record> waive(@PathVariable long orderId,@PathVariable long itemId,@RequestBody Waiver input) {
        return Result.success(service.approveWaiver(orderId,itemId,input.expectedRecordId(),input.reason()));
    }
}
