package com.jjx.sales.confirmation;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/sales/orders/{orderId}/confirmation/documents")
@RequiredArgsConstructor
public class OrderConfirmationDocumentController {
    private final OrderConfirmationDocumentService service;

    @GetMapping
    @SaCheckPermission("sales:order:view")
    public Result<List<Map<String, Object>>> versions(@PathVariable long orderId) {
        return Result.success(service.versions(orderId));
    }

    /** 列表/弹窗识别发送状态、内容是否变化、已回签及发送/重发记录。 */
    @GetMapping("/send-status")
    @SaCheckPermission("sales:order:view")
    public Result<Map<String, Object>> sendStatus(@PathVariable long orderId) {
        return Result.success(service.sendStatus(orderId));
    }

    @GetMapping("/{documentId}")
    @SaCheckPermission("sales:order:view")
    public Result<Map<String, Object>> detail(@PathVariable long orderId, @PathVariable long documentId) {
        return Result.success(service.detail(orderId, documentId));
    }

    @PostMapping
    @SaCheckPermission("sales:order:edit")
    public Result<Map<String, Object>> generate(@PathVariable long orderId) {
        return Result.success(service.generate(orderId));
    }

    /** 生成确认书版本并记录发送（发送时间/发送人）；内容未变时幂等返回最新已发送版本。 */
    @PostMapping("/send")
    @SaCheckPermission("sales:order:edit")
    public Result<Map<String, Object>> send(@PathVariable long orderId) {
        return Result.success(service.send(orderId));
    }
}