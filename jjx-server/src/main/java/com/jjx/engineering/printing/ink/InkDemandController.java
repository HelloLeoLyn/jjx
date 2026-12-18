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
    /** 009：合并调墨拣选池（未关闭的消耗需求行）。 */
    @GetMapping("/open-lines") @SaCheckPermission("ink:view") public Result<?> openLines(@RequestParam(required=false)String colorNo){return Result.success(query.openLines(colorNo));}
    @GetMapping("/orders/{orderId}/colors") @SaCheckPermission("ink:view") public Result<?> colors(@PathVariable long orderId){return Result.success(query.orderColors(orderId));}
    @GetMapping("/orders/{orderId}/active") @SaCheckPermission("ink:view")
    public Result<?> orderDemands(@PathVariable long orderId){return Result.success(query.orderDemands(orderId));}
    @PostMapping("/orders/{orderId}/consume") @SaCheckPermission("ink:edit")
    public Result<?> createForOrder(@PathVariable long orderId,@RequestBody InkDemandCommands.Create input){return Result.success(service.createForOrder(orderId,input));}
    /** 打样工作台：按真实样品单+轮次(+印刷工序)读取当前油墨需求。 */
    @GetMapping("/sample") @SaCheckPermission("ink:view") public Result<?> sample(@RequestParam long sampleOrderId,@RequestParam int roundNo,@RequestParam(required=false) Long processId){return Result.success(query.sampleDemands(sampleOrderId,roundNo,processId));}
    @GetMapping("/{id}") @SaCheckPermission("ink:view") public Result<?> detail(@PathVariable long id){return Result.success(query.detail(id));}
    @PostMapping @SaCheckPermission("ink:edit") public Result<?> create(@RequestBody InkDemandCommands.Create input){return Result.success(service.create(input));}
    /** 009：合并调墨预检，返回色号与建议克数，不落库。 */
    @PostMapping("/mix-plan") @SaCheckPermission("ink:edit") public Result<?> mixPlan(@RequestBody InkDemandCommands.MixPlan input){return Result.success(service.mixPlan(input));}
    /** 009：合并调墨=一张调配单入库+需求行 PLANNED 分配（同一事务、幂等）。 */
    @PostMapping("/mix") @SaCheckPermission("ink:edit") public Result<?> mixCreate(@RequestBody InkDemandCommands.MixCreate input){return Result.success(service.mixCreate(input));}
    @GetMapping("/lines/{lineId}/batches") @SaCheckPermission("ink:view") public Result<?> batches(@PathVariable long lineId){return Result.success(query.batches(lineId));}
    @PostMapping("/lines/{lineId}/reservations") @SaCheckPermission("ink:edit") public Result<?> reserve(@PathVariable long lineId,@RequestBody InkDemandCommands.Reserve input){service.reserve(lineId,input);return Result.success();}
    @PostMapping("/lines/{lineId}/allocations") @SaCheckPermission("ink:edit") public Result<?> allocate(@PathVariable long lineId,@RequestBody InkDemandCommands.Allocate input){service.allocate(lineId,input);return Result.success();}
    @PostMapping("/{id}/close") @SaCheckPermission("ink:edit") public Result<?> close(@PathVariable long id,@RequestBody InkDemandCommands.Close input){service.close(id,input==null?null:input.reason());return Result.success();}
}
