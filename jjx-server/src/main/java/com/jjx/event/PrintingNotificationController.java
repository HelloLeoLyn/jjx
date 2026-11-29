package com.jjx.event;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/engineering/printing/notifications")
@RequiredArgsConstructor
public class PrintingNotificationController {
    private final PrintingEventDelivery delivery;
    @GetMapping
    @SaCheckPermission("system:eventConfig:edit")
    public Result<List<Map<String,Object>>> list(@RequestParam(required=false) Long bizId){return Result.success(delivery.list(bizId));}
    @PostMapping("/{id}/retry")
    @SaCheckPermission("system:eventConfig:edit")
    public Result<Map<String,Object>> retry(@PathVariable long id){return Result.success(delivery.deliver(id));}
}
