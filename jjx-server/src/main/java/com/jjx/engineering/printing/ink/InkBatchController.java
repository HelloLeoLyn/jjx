package com.jjx.engineering.printing.ink;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.List;
import com.fasterxml.jackson.databind.node.ObjectNode;

@RestController
@RequestMapping("/engineering/printing/ink-batches")
@RequiredArgsConstructor
public class InkBatchController {
    private final InkBatchService service;
    private final InkBatchQuery query;
    @GetMapping @SaCheckPermission("engineering:film:view")
    public Result<Map<String,Object>> list(@RequestParam(required=false) String keyword,@RequestParam(required=false) String colorNo,
        @RequestParam(defaultValue="false") boolean available,@RequestParam(required=false) Long productId,
        @RequestParam(defaultValue="1") int pageNum,@RequestParam(defaultValue="20") int pageSize) {
        return Result.success(query.list(keyword,colorNo,available,productId,Math.max(1,pageNum),Math.max(1,Math.min(100,pageSize))));
    }
    @GetMapping("/print-records") @SaCheckPermission("engineering:film:view")
    public Result<List<ObjectNode>> printRecords(@RequestParam long productId) {
        if(productId<=0) throw new com.jjx.common.exception.BusinessException("产品无效");
        return Result.success(query.printRecords(productId));
    }
    @GetMapping("/locations") @SaCheckPermission("engineering:film:view")
    public Result<List<String>> recentLocations(@RequestParam(defaultValue="20") int limit) {
        return Result.success(query.recentLocations(limit));
    }
    @GetMapping("/{id}") @SaCheckPermission("engineering:film:view")
    public Result<?> detail(@PathVariable long id) {return Result.success(query.detail(id));}
    @PostMapping @SaCheckPermission("engineering:film:edit")
    public Result<?> create(@RequestBody InkBatchCommands.Save input) {return Result.success(service.create(input));}
    @PutMapping("/{id}") @SaCheckPermission("engineering:film:edit")
    public Result<?> update(@PathVariable long id,@RequestBody InkBatchCommands.Save input) {return Result.success(service.update(id,input));}
}
