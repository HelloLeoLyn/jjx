package com.jjx.engineering.printing.ink;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/engineering/printing/color-archive")
@RequiredArgsConstructor
public class ColorArchiveController {
    private final ColorArchiveService service;
    @GetMapping @SaCheckPermission("ink:view")
    public Result<Map<String,Object>> list(@RequestParam(required=false) String keyword,@RequestParam(required=false) Boolean active,
            @RequestParam(required=false) String book,
            @RequestParam(required=false) List<String> groups,@RequestParam(required=false) String group,
            @RequestParam(required=false) Boolean ungrouped,
            @RequestParam(defaultValue="1") int pageNum,@RequestParam(defaultValue="20") int pageSize) {
        List<String> filters=new ArrayList<>();
        if(groups!=null)filters.addAll(groups);
        if(group!=null)filters.add(group);
        return Result.success(service.list(keyword,active,book,filters,ungrouped,pageNum,pageSize));
    }
    @PostMapping @SaCheckPermission("ink:edit")
    public Result<Void> create(@RequestBody ColorArchiveService.Input input) {service.save(null,input);return Result.success();}
    @PutMapping("/{id}") @SaCheckPermission("ink:edit")
    public Result<Void> update(@PathVariable long id,@RequestBody ColorArchiveService.Input input) {service.save(id,input);return Result.success();}
    public record Active(boolean active) {}
    @PutMapping("/{id}/status") @SaCheckPermission("ink:edit")
    public Result<Void> status(@PathVariable long id,@RequestBody Active input) {service.active(id,input.active());return Result.success();}
}
