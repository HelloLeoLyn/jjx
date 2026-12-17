package com.jjx.engineering.printing.ink;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/engineering/printing/ink-usages")
@RequiredArgsConstructor
public class InkUsageController {
    private final InkUsageService service;

    @PostMapping
    @SaCheckPermission("ink:edit")
    public Result<?> record(@RequestBody InkUsageCommands.Record input) {
        return Result.success(service.record(input));
    }

    @GetMapping
    @SaCheckPermission("ink:view")
    public Result<?> list(@RequestParam long orderId) {
        return Result.success(service.byOrder(orderId));
    }

    /** 打样用墨/退回记录：按真实样品单+轮次(+印刷工序)读取；生产工单接口保持不变。 */
    @GetMapping("/sample")
    @SaCheckPermission("ink:view")
    public Result<?> sampleList(@RequestParam long sampleOrderId, @RequestParam int roundNo,
                                @RequestParam(required = false) Long processId) {
        return Result.success(service.sampleList(sampleOrderId, roundNo, processId));
    }

    @PostMapping("/sample")
    @SaCheckPermission("ink:edit")
    public Result<?> recordSample(@RequestBody InkUsageCommands.SampleRecord input) {
        return Result.success(service.recordSample(input));
    }

    @PostMapping("/{usageId}/returns")
    @SaCheckPermission("ink:edit")
    public Result<?> returnSample(@PathVariable long usageId, @RequestBody InkUsageCommands.Return input) {
        return Result.success(service.returnSample(usageId, input));
    }
}
