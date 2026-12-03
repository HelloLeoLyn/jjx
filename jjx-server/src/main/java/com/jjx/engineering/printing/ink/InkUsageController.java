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
    @SaCheckPermission("engineering:film:edit")
    public Result<?> record(@RequestBody InkUsageCommands.Record input) {
        return Result.success(service.record(input));
    }

    @GetMapping
    @SaCheckPermission("engineering:film:view")
    public Result<?> list(@RequestParam long orderId) {
        return Result.success(service.byOrder(orderId));
    }
}
