package com.jjx.engineering.printing.ink;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.result.Result;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.location.LocationHierarchyService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/engineering/printing/ink-locations")
@RequiredArgsConstructor
public class InkLocationController {
    private final InkLocationService service;private final InkLocationQuery query;private final LocationHierarchyService hierarchy;
    @GetMapping @SaCheckPermission("ink:view")
    public Result<Map<String,Object>> list(@RequestParam(required=false)String keyword,@RequestParam(defaultValue="false")boolean availableOnly,@RequestParam(required=false)Long locationId,@RequestParam(defaultValue="200")Integer limit,@RequestParam(defaultValue="0")Integer offset) {
        return Result.success(query.page(keyword,availableOnly,locationId,limit,offset));
    }
    /** 左侧 WH-INK 懒加载树：复用 021 的逐层 children 实现，权限沿用 ink:view 且只允许油墨仓。 */
    @GetMapping("/tree/children") @SaCheckPermission("ink:view")
    public Result<List<LocationHierarchyService.Node>> treeChildren(@RequestParam Long warehouseId,@RequestParam(required=false) Long parentId){
        if(!Long.valueOf(service.warehouseId()).equals(warehouseId))throw new BusinessException("仅支持油墨仓 WH-INK 库位树");
        return Result.success(hierarchy.children(warehouseId,parentId));
    }
    /** 油墨位置选择器/新增登记使用的 WH-INK 仓库ID。 */
    @GetMapping("/warehouse") @SaCheckPermission(value={"ink:view","ink:edit"},mode=SaMode.OR)
    public Result<Long> warehouse(){return Result.success(service.warehouseId());}
    /** 新增油墨位：WH-INK 现有启用末级、尚未登记为油墨位的库位。 */
    @GetMapping("/register-leaves") @SaCheckPermission(value={"ink:view","ink:edit"},mode=SaMode.OR)
    public Result<List<Map<String,Object>>> registerLeaves(@RequestParam(required=false)String keyword,@RequestParam(defaultValue="50")Integer limit){
        return Result.success(query.candidateLeaves(keyword,limit));}
    /** 新增油墨位：已选库位回显（仅 WH-INK 内）。 */
    @GetMapping("/register-leaves/{locationId}") @SaCheckPermission(value={"ink:view","ink:edit"},mode=SaMode.OR)
    public Result<Map<String,Object>> registerLeaf(@PathVariable long locationId){return Result.success(query.leaf(locationId));}
    /** 调配位置选择器：WH-INK 启用末级库位（不要求已登记），关键字 + offset 分页。 */
    @GetMapping("/leaves") @SaCheckPermission(value={"ink:view","ink:edit"},mode=SaMode.OR)
    public Result<Map<String,Object>> leaves(@RequestParam(required=false)String keyword,@RequestParam(defaultValue="10")Integer limit,@RequestParam(defaultValue="0")Integer offset){
        return Result.success(query.selectableLeaves(keyword,limit,offset));}
    /** 调配位置选择器回显：WH-INK 库位（不要求已登记油墨位）。 */
    @GetMapping("/leaves/{locationId}") @SaCheckPermission(value={"ink:view","ink:edit"},mode=SaMode.OR)
    public Result<Map<String,Object>> leaf(@PathVariable long locationId){return Result.success(query.leaf(locationId));}
    /** 已登记油墨位详情：位置选择器回显。 */
    @GetMapping("/{locationId}") @SaCheckPermission("ink:view")
    public Result<Map<String,Object>> detail(@PathVariable long locationId){return Result.success(query.detail(locationId));}
    /** 指定位置已占/空闲小格号（1-99；整格占用时无空闲）。 */
    @GetMapping("/{locationId}/slots") @SaCheckPermission("ink:view")
    public Result<Map<String,Object>> slots(@PathVariable long locationId,@RequestParam(required=false)Long excludeBatchId){return Result.success(query.slots(locationId,excludeBatchId));}
    @PostMapping @SaCheckPermission("ink:edit")
    public Result<Long> create(@RequestBody InkLocationService.Save input){return Result.success(service.create(input));}
    @PutMapping("/{code}") @SaCheckPermission("ink:edit")
    public Result<Void> edit(@PathVariable String code,@RequestBody InkLocationService.Save input){service.edit(code,input.area());return Result.success();}
    public record Active(boolean enabled) {}
    @PutMapping("/{code}/status") @SaCheckPermission("ink:edit")
    public Result<Void> status(@PathVariable String code,@RequestBody Active input){service.status(code,input.enabled());return Result.success();}
    @PostMapping("/batches/{batchId}/moves") @SaCheckPermission("ink:edit")
    public Result<Void> move(@PathVariable long batchId,@RequestBody InkLocationService.Move input){service.move(batchId,input);return Result.success();}
    @GetMapping("/batches/{batchId}/moves") @SaCheckPermission("ink:view")
    public Result<List<Map<String,Object>>> history(@PathVariable long batchId){return Result.success(query.history(batchId));}
    @GetMapping("/legacy") @SaCheckPermission("ink:view")
    public Result<List<Map<String,Object>>> legacy(){return Result.success(query.legacy());}
    @GetMapping("/{code}/moves") @SaCheckPermission("ink:view")
    public Result<List<Map<String,Object>>> historyAt(@PathVariable String code){return Result.success(query.historyAt(code));}
}
