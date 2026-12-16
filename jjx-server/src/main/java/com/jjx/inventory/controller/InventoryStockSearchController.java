package com.jjx.inventory.controller;
import cn.dev33.satoken.annotation.SaCheckPermission;
import com.jjx.common.core.result.Result;
import com.jjx.inventory.service.*;
import com.jjx.inventory.scope.InventoryScope;
import com.jjx.inventory.scope.InventoryScopeAccess;
import com.jjx.inventory.scope.InventoryScopeContext;
import com.jjx.inventory.scope.InventoryScopeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/** 只提供库存查询所需选项，不要求仓库/库位管理权限。 */
@RestController
@RequestMapping("/inventory/stock/search")
@RequiredArgsConstructor
public class InventoryStockSearchController {
    private final InventoryWarehouseService warehouses;
    private final InventoryStorageLocationService locations;
    private InventoryScopeService scopeService;

    @org.springframework.beans.factory.annotation.Autowired
    public void setScopeService(InventoryScopeService scopeService) {
        this.scopeService = scopeService;
    }
    public record Option(Long value,String label) { }
    @GetMapping("/warehouses")
    @SaCheckPermission(value = {"inventory:stock:view", "ink:view"}, mode = cn.dev33.satoken.annotation.SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:stock:view"})
    public Result<List<Option>> warehouses() {
        InventoryScope scope = InventoryScopeContext.current();
        var options = warehouses.getOptions();
        if (scope.isInk()) {
            options = options.stream().filter(w -> "WH-RAW".equals(w.getWarehouseCode())).toList();
        }
        return Result.success(options.stream().map(w->new Option(w.getWarehouseId(),w.getWarehouseName())).toList());
    }
    @GetMapping("/locations")
    @SaCheckPermission(value = {"inventory:stock:view", "ink:view"}, mode = cn.dev33.satoken.annotation.SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:stock:view"})
    public Result<List<Option>> locations(@RequestParam Long warehouseId) {
        InventoryScope scope = InventoryScopeContext.current();
        if (scope.isInk() && !scopeService.inkWarehouseId().equals(warehouseId)) {
            throw new com.jjx.common.exception.BusinessException("油墨原料库位只能查询 WH-RAW 原料仓");
        }
        var rows=locations.getByWarehouseId(warehouseId);
        var parentIds=rows.stream().map(com.jjx.inventory.domain.InventoryStorageLocation::getParentId).filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        return Result.success(rows.stream().filter(l->!parentIds.contains(l.getLocationId()))
            .map(l->new Option(l.getLocationId(),l.getLocationCode()+" · "+l.getLocationName())).toList());
    }
}
