package com.jjx.inventory.controller;

import com.jjx.common.constant.LogActions;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.common.core.result.Result;
import com.jjx.inventory.dto.query.StockCheckDTO;
import com.jjx.inventory.dto.query.StockBatchCheckItemDTO;
import com.jjx.inventory.dto.query.StockImportDTO;
import com.jjx.inventory.dto.query.StockQueryDTO;
import org.springframework.beans.BeanUtils;
import com.jjx.inventory.dto.vo.StockCheckVO;
import com.jjx.inventory.dto.vo.StockBatchCheckItemVO;
import com.jjx.inventory.dto.vo.StockImportResultVO;
import com.jjx.inventory.dto.vo.StockSummaryVO;
import com.jjx.inventory.dto.vo.StockVO;
import com.jjx.inventory.dto.vo.StockOptionVO;
import com.jjx.inventory.service.InventoryStockService;
import com.jjx.inventory.scope.InventoryScope;
import com.jjx.inventory.scope.InventoryScopeAccess;
import com.jjx.inventory.scope.InventoryScopeContext;
import com.jjx.inventory.scope.InventoryScopeService;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaCheckLogin;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 库存汇总 Controller
 */
@RestController
@RequestMapping("/inventory/stock")
@RequiredArgsConstructor
@Tag(name = "库存汇总", description = "库存汇总查询接口")
public class InventoryStockController {

    private final InventoryStockService stockService;

    /** 非 final + setter 注入，保持既有 Controller 构造器签名不变（旧测试/旧调用方兼容）。 */
    private InventoryScopeService scopeService;

    @org.springframework.beans.factory.annotation.Autowired
    public void setScopeService(InventoryScopeService scopeService) {
        this.scopeService = scopeService;
    }

    @GetMapping("/list")
    @Operation(summary = "分页查询库存汇总列表")
    @SaCheckPermission(value = {"inventory:stock:view", "ink:view"}, mode = cn.dev33.satoken.annotation.SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:stock:view"})
    public Result<IPage<StockVO>> list(StockQueryDTO query) {
        InventoryScope scope = InventoryScopeContext.current();
        if (scope.isInk()) scopeService.apply(query, scope);
        return Result.success(stockService.page(query));
    }

    @GetMapping("/selector")
    @Operation(summary = "库存物品只读选择列表（不含成本）")
    @SaCheckLogin
    @InventoryScopeAccess
    public Result<IPage<StockOptionVO>> selector(StockQueryDTO query) {
        InventoryScope scope = InventoryScopeContext.current();
        if (scope.isInk()) scopeService.apply(query, scope);
        IPage<StockVO> page = stockService.page(query);
        Page<StockOptionVO> result = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        result.setRecords(page.getRecords().stream().map(row -> {
            StockOptionVO option = new StockOptionVO();
            BeanUtils.copyProperties(row, option);
            return option;
        }).toList());
        return Result.success(result);
    }

    @GetMapping("/summary")
    @Operation(summary = "获取库存汇总")
    @SaCheckPermission(value = {"inventory:stock:view", "ink:view"}, mode = cn.dev33.satoken.annotation.SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:stock:view"})
    public Result<StockSummaryVO> summary(StockQueryDTO query) {
        InventoryScope scope = InventoryScopeContext.current();
        if (scope.isInk()) scopeService.apply(query, scope);
        return Result.success(stockService.getSummary(query));
    }

    @GetMapping("/{stockId}")
    @Operation(summary = "获取库存汇总详情")
    @SaCheckPermission("inventory:stock:view")
    public Result<StockVO> getById(@PathVariable Long stockId) {
        return Result.success(stockService.getById(stockId));
    }

    @GetMapping("/material/{materialId}")
    @Operation(summary = "根据物料查询库存汇总")
    @SaCheckPermission("inventory:stock:view")
    public Result<StockVO> getByMaterial(@PathVariable Long materialId) {
        return Result.success(stockService.getByMaterialId(materialId));
    }

    @GetMapping("/warehouse/{warehouseId}")
    @Operation(summary = "根据仓库查询库存汇总")
    @SaCheckPermission("inventory:stock:view")
    public Result<List<StockVO>> getByWarehouse(@PathVariable Long warehouseId) {
        return Result.success(stockService.getByWarehouseId(warehouseId));
    }

    @GetMapping("/alert")
    @Operation(summary = "获取库存预警信息")
    @SaCheckPermission("inventory:stock:view")
    public Result<Map<String, Object>> getAlertInfo() {
        return Result.success(stockService.getAlertInfo());
    }

    @GetMapping("/low-stock")
    @Operation(summary = "查询低库存物料")
    @SaCheckPermission("inventory:stock:view")
    public Result<List<StockVO>> getLowStock() {
        return Result.success(stockService.getLowStock());
    }

    @GetMapping("/expiring")
    @Operation(summary = "查询临期库存")
    @SaCheckPermission("inventory:stock:view")
    public Result<List<StockVO>> getExpiring() {
        return Result.success(stockService.getExpiring());
    }

    @GetMapping("/obsolete")
    @Operation(summary = "查询呆滞库存")
    @SaCheckPermission("inventory:stock:view")
    public Result<List<StockVO>> getObsolete() {
        return Result.success(stockService.getObsolete());
    }

    @GetMapping("/dashboard")
    @Operation(summary = "获取库存仪表板数据")
    @SaCheckPermission("inventory:stock:view")
    public Result<Map<String, Object>> getDashboard() {
        return Result.success(stockService.getDashboardData());
    }

    @PostMapping("/check")
    @Operation(summary = "校验物料并解析仓库库位（用于导入）")
    @SaCheckPermission("inventory:stock:view")
    public Result<StockCheckVO> check(@RequestBody StockCheckDTO checkDTO) {
        return Result.success(stockService.check(checkDTO));
    }

    @PostMapping("/batch-check")
    @Operation(summary = "批量校验导入数据（DEV-697 模式③：逐行返回校验结果）")
    @SaCheckPermission("inventory:stock:view")
    public Result<java.util.List<StockBatchCheckItemVO>> batchCheck(@RequestBody java.util.List<StockBatchCheckItemDTO> items) {
        return Result.success(stockService.batchCheck(items));
    }

    @PostMapping("/batch-import")
    @Operation(summary = "批量导入库存")
    @Log(module = "库存管理", businessType = BusinessType.IMPORT, bizType = "'stock'", bizId = "#list[0].materialCode", action = LogActions.STOCK_BATCH_IMPORT)
    @SaCheckPermission("inventory:stock:import")
    public Result<StockImportResultVO> batchImport(@RequestBody List<StockImportDTO> list) {
        return Result.success(stockService.batchImport(list));
    }

    /**
     * 下载库存导入模板（DEV-672：模板统一由后端生成，不再用静态文件）
     */
    @Operation(summary = "下载库存导入模板")
    @SaCheckPermission("inventory:stock:import")
    @GetMapping("/importTemplate")
    public void importTemplate(jakarta.servlet.http.HttpServletResponse response) {
        com.jjx.common.utils.ExcelUtils.downloadTemplate(response,
                com.jjx.inventory.dto.imports.StockImportTemplateDTO.class, "库存导入模板");
    }
}
