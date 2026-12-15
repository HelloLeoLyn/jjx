package com.jjx.sales.confirmation;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/sales/orders/{orderId}/confirmation/receipts")
@RequiredArgsConstructor
public class CustomerReceiptController {
    private final CustomerReceiptService service;

    @GetMapping
    @SaCheckPermission("sales:order:view")
    public Result<List<Map<String, Object>>> list(@PathVariable long orderId) {
        return Result.success(service.list(orderId));
    }

    @PostMapping
    @SaCheckPermission("sales:order:confirmation:receipt:edit")
    @Log(module = "销售订单客户回签", businessType = BusinessType.UPDATE, bizType = "'order'", bizId = "#orderId",
            action = "登记客户回签", detail = "T(com.jjx.system.utils.OperLogDetailBuilder).changes(T(java.util.List).of('登记客户回签并确认订单，记录确认时规范版本快照'))")
    public Result<Long> confirm(@PathVariable long orderId, @RequestBody CustomerReceiptService.Request request) {
        return Result.success(service.confirm(orderId, request));
    }
}
