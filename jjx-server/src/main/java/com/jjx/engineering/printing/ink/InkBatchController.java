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
    @GetMapping @SaCheckPermission("ink:view")
    public Result<Map<String,Object>> list(@RequestParam(required=false) String keyword,@RequestParam(required=false) String colorNo,
        @RequestParam(defaultValue="false") boolean available,@RequestParam(required=false) Long productId,
        @RequestParam(defaultValue="1") int pageNum,@RequestParam(defaultValue="20") int pageSize) {
        return Result.success(query.list(keyword,colorNo,available,productId,Math.max(1,pageNum),Math.max(1,Math.min(100,pageSize))));
    }
    @GetMapping("/print-records") @SaCheckPermission("ink:view")
    public Result<List<ObjectNode>> printRecords(@RequestParam long productId) {
        if(productId<=0) throw new com.jjx.common.exception.BusinessException("产品无效");
        return Result.success(query.printRecords(productId));
    }
    @GetMapping("/locations") @SaCheckPermission("ink:view")
    public Result<List<String>> recentLocations(@RequestParam(defaultValue="20") int limit) {
        return Result.success(query.recentLocations(limit));
    }
    /** 008：调配表单原料行查 WH-RAW 可用量；一次批量查询，避免逐行请求。 */
    @GetMapping("/raw-stock") @SaCheckPermission("ink:view")
    public Result<List<InkBatchQuery.RawStock>> rawStock(@RequestParam(required=false) String materialIds) {
        var ids=new java.util.LinkedHashSet<Long>();
        if(materialIds!=null&&!materialIds.isBlank()) for(String raw:materialIds.split(",")) {
            String token=raw.trim();if(token.isEmpty()) continue;
            long id;
            try { id=Long.parseLong(token); }
            catch(NumberFormatException error) { throw new com.jjx.common.exception.BusinessException("原料ID无效"); }
            if(id<=0) throw new com.jjx.common.exception.BusinessException("原料ID无效");
            ids.add(id);
        }
        if(ids.size()>100) throw new com.jjx.common.exception.BusinessException("一次最多查询100个原料");
        return Result.success(query.rawStock(ids));
    }
    @GetMapping("/{id}") @SaCheckPermission("ink:view")
    public Result<?> detail(@PathVariable long id) {return Result.success(query.detail(id));}
    @PostMapping @SaCheckPermission("ink:edit")
    public Result<?> create(@RequestBody InkBatchCommands.Save input) {return Result.success(service.create(input));}
    @PutMapping("/{id}") @SaCheckPermission("ink:edit")
    public Result<?> update(@PathVariable long id,@RequestBody InkBatchCommands.Save input) {return Result.success(service.update(id,input));}
    /** 011：撤销调配（未领用且原料出库可红冲）；报废仍走 update status=VOID。 */
    @PostMapping("/{id}/cancel") @SaCheckPermission("ink:edit")
    public Result<?> cancel(@PathVariable long id,@RequestBody InkBatchCommands.Cancel input) {return Result.success(service.cancel(id,input));}
}
