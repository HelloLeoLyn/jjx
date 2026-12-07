package com.jjx.engineering.printing.film;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import static com.jjx.engineering.printing.film.FilmVersionModels.*;

/** 版本维护独立入口；旧 /films 继续表示历史设计素材，004/005按本协议接入。 */
@RestController
@RequestMapping("/engineering/printing/products/{productId}/film-master")
@RequiredArgsConstructor
public class FilmVersionController {
    private final FilmVersionService service;
    @PostMapping
    @SaCheckPermission("engineering:film:edit")
    public Result<?> createMaster(@PathVariable long productId) { return Result.success(service.createMaster(productId)); }
    @GetMapping("/versions")
    @SaCheckPermission("engineering:film:view")
    public Result<?> versions(@PathVariable long productId,@RequestParam(defaultValue="1") int pageNum,
                              @RequestParam(defaultValue="20") int pageSize) { return Result.success(service.list(productId,pageNum,pageSize)); }
    @GetMapping("/versions/{versionId}")
    @SaCheckPermission("engineering:film:view")
    public Result<?> detail(@PathVariable long productId,@PathVariable long versionId) { return Result.success(service.detail(productId,versionId)); }
    @PostMapping("/versions")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> create(@PathVariable long productId,@RequestBody Draft input) { return Result.success(service.create(productId,input)); }
    @PutMapping("/versions/{versionId}")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> update(@PathVariable long productId,@PathVariable long versionId,@RequestBody Draft input) { return Result.success(service.update(productId,versionId,input)); }
    @PostMapping("/versions/{versionId}/publish")
    @SaCheckPermission("engineering:film:edit")
    public Result<?> publish(@PathVariable long productId,@PathVariable long versionId,@RequestBody Revision input) { return Result.success(service.publish(productId,versionId,input)); }
}
