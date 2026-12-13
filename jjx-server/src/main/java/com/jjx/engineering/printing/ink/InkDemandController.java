package com.jjx.engineering.printing.ink;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequiredArgsConstructor
@RequestMapping("/engineering/printing/ink-demands")
public class InkDemandController {
    private final InkDemandService service;private final InkDemandQuery query;
    @GetMapping @SaCheckPermission("ink:view")
    public Result<Map<String,Object>> list(@RequestParam(required=false)String keyword,@RequestParam(defaultValue="1")int pageNum,@RequestParam(defaultValue="20")int pageSize){return Result.success(query.page(keyword,Math.max(1,pageNum),Math.max(1,Math.min(100,pageSize))));}
    @GetMapping("/gaps") @SaCheckPermission("ink:view") public Result<?> gaps(){return Result.success(query.gaps());}
    @GetMapping("/reservations") @SaCheckPermission("ink:view") public Result<?> reservations(){return Result.success(query.reservations());}
    @GetMapping("/orders/{orderId}/colors") @SaCheckPermission("ink:view") public Result<?> colors(@PathVariable long orderId){return Result.success(query.orderColors(orderId));}
    @GetMapping("/{id}") @SaCheckPermission("ink:view") public Result<?> detail(@PathVariable long id){return Result.success(query.detail(id));}
    @PostMapping @SaCheckPermission("ink:edit") public Result<?> create(@RequestBody InkDemandCommands.Create input){return Result.success(service.create(input));}
    @GetMapping("/lines/{lineId}/batches") @SaCheckPermission("ink:view") public Result<?> batches(@PathVariable long lineId){return Result.success(query.batches(lineId));}
    @PostMapping("/lines/{lineId}/reservations") @SaCheckPermission("ink:edit") public Result<?> reserve(@PathVariable long lineId,@RequestBody InkDemandCommands.Reserve input){service.reserve(lineId,input);return Result.success();}
    @PostMapping("/lines/{lineId}/allocations") @SaCheckPermission("ink:edit") public Result<?> allocate(@PathVariable long lineId,@RequestBody InkDemandCommands.Allocate input){service.allocate(lineId,input);return Result.success();}
    @PostMapping("/{id}/close") @SaCheckPermission("ink:edit") public Result<?> close(@PathVariable long id,@RequestBody InkDemandCommands.Close input){service.close(id,input==null?null:input.reason());return Result.success();}
}
