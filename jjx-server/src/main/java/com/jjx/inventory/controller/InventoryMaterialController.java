package com.jjx.inventory.controller;

import com.jjx.common.constant.LogActions;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaCheckLogin;
import com.jjx.inventory.dto.vo.MaterialCategoryOptionVO;
import cn.dev33.satoken.annotation.SaMode;
import com.jjx.common.core.page.PageResult;
import com.jjx.common.core.result.Result;

import com.jjx.common.exception.BusinessException;
import com.jjx.common.enums.StatusEnum;
import com.jjx.common.utils.ExcelUtils;
import com.jjx.framework.common.controller.BaseController;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryMaterialCategory;
import com.jjx.inventory.domain.InventoryWarehouse;
import com.jjx.inventory.dto.imports.MaterialImportDTO;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.dto.query.MaterialCheckDTO;
import com.jjx.inventory.dto.query.MaterialQueryDTO;
import com.jjx.inventory.dto.save.MaterialSaveDTO;
import com.jjx.inventory.dto.update.MaterialUpdateDTO;
import com.jjx.inventory.dto.vo.MaterialExportVO;
import com.jjx.inventory.dto.vo.MaterialVO;
import com.jjx.inventory.service.InventoryMaterialCategoryService;
import com.jjx.inventory.service.InventoryMaterialService;
import com.jjx.inventory.service.InventoryWarehouseService;
import com.jjx.inventory.scope.InventoryScope;
import com.jjx.inventory.scope.InventoryScopeAccess;
import com.jjx.inventory.scope.InventoryScopeContext;
import com.jjx.inventory.scope.InventoryScopeService;
import io.swagger.v3.oas.annotations.Operation;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import com.jjx.system.domain.entity.SysTag;
import com.jjx.system.service.ISysTagService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 物料管理Controller
 */
@Slf4j
@RestController
@RequestMapping("/inventory/material")
@RequiredArgsConstructor
public class InventoryMaterialController extends BaseController {

    private final InventoryMaterialService materialService;

    private final InventoryMaterialMapper materialMapper;

    private final InventoryMaterialCategoryService categoryService;

    private final InventoryWarehouseService warehouseService;

    private final ISysTagService tagService;

    private final com.jjx.inventory.master.MaterialMasterExcelService masterExcelService;

    /** 非 final + setter 注入，保持既有 Controller 构造器签名不变（旧测试/旧调用方兼容）。 */
    private InventoryScopeService scopeService;

    @org.springframework.beans.factory.annotation.Autowired
    public void setScopeService(InventoryScopeService scopeService) {
        this.scopeService = scopeService;
    }

    /**
     * 获取物料总数
     */
    @GetMapping("/count")
    @InventoryScopeAccess
    public Result<Long> count() {
        InventoryScope scope = InventoryScopeContext.current();
        if (scope.isInk()) {
            return Result.success(materialService.count(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<InventoryMaterial>()
                            .eq(InventoryMaterial::getMaterialMeta, "INK")));
        }
        return Result.success(materialService.count());
    }

    /**
     * 分页查询物料列表
     */
    @GetMapping("/page")
    @InventoryScopeAccess
    public Result<PageResult<MaterialVO>> page(MaterialQueryDTO queryDTO) {
        InventoryScope scope = InventoryScopeContext.current();
        if (scope.isInk()) scopeService.apply(queryDTO, scope);
        return Result.success(materialService.pageQuery(queryDTO));
    }

    @GetMapping("/search")
    @InventoryScopeAccess
    public Result<PageResult<MaterialVO>> search(MaterialQueryDTO queryDTO) {
        InventoryScope scope = InventoryScopeContext.current();
        if (scope.isInk()) scopeService.apply(queryDTO, scope);
        return Result.success(materialService.search(queryDTO));
    }

    @GetMapping("/list")
    @InventoryScopeAccess
    public Result<List<MaterialVO>> list(MaterialQueryDTO queryDTO) {
        InventoryScope scope = InventoryScopeContext.current();
        if (scope.isInk()) scopeService.apply(queryDTO, scope);
        return Result.success(materialService.selectList(queryDTO));
    }

    @GetMapping("/category-options")
    @SaCheckLogin
    public Result<List<MaterialCategoryOptionVO>> categoryOptions() {
        return Result.success(materialService.getCategoryOptions());
    }

    @GetMapping("/tags")
    @SaCheckPermission(value = {"inventory:material:view", "engineering:bom:add", "engineering:bom:edit", "ink:view"}, mode = SaMode.OR)
    public Result<List<SysTag>> tags() {
        return Result.success(tagService.listTags("material_attribute", null, StatusEnum.NORMAL.getCode()));
    }

    @GetMapping("/code")
    public Result<String> code(@RequestParam(required = false) Long categoryId) {
        return Result.success(materialService.generateCode(categoryId));
    }

    /**
     * 获取物料详情
     */
    @GetMapping("/{id:\\d+}")
    @SaCheckPermission(value = {"inventory:material:view", "engineering:bom:add", "engineering:bom:edit", "ink:view"}, mode = SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:material:view", "engineering:bom:add", "engineering:bom:edit"})
    public Result<MaterialVO> getById(@PathVariable Long id) {
        InventoryScope scope = InventoryScopeContext.current();
        if (scope.isInk()) scopeService.requireInkMaterial(id);
        MaterialVO material = materialService.getDetailById(id);
        if (material == null) {
            throw new BusinessException("物料不存在");
        }
        return Result.success(material);
    }

    /**
     * 新增物料
     */
    @PostMapping
    @Log(module = "物料管理", businessType = BusinessType.INSERT, bizType = "'material'", bizId = "#dto.materialId", action = LogActions.MATERIAL_CREATE)
    @SaCheckPermission(value = {"inventory:material:add", "engineering:bom:add", "engineering:bom:edit"}, mode = SaMode.OR)
    public Result<Void> add(@RequestBody MaterialSaveDTO dto) {
        // 检查物料编码是否已存在
        if (materialService.existsByCode(dto.getMaterialCode())) {
            throw new BusinessException("物料编码已存在");
        }

        // DTO转换为Entity
        InventoryMaterial material = new InventoryMaterial();
        BeanUtils.copyProperties(dto, material);

        // 调用Service创建
        materialService.create(material, dto.getTagIds(), getUsername());
        return Result.success();
    }

    /**
     * 修改物料
     */
    @PutMapping
    @Log(module = "物料管理", businessType = BusinessType.UPDATE, bizType = "'material'", bizId = "#dto.materialId", action = LogActions.MATERIAL_EDIT)
    @SaCheckPermission("inventory:material:edit")
    public Result<Void> update(@RequestBody MaterialUpdateDTO dto) {
        if (dto.getMaterialId() == null) {
            throw new BusinessException("物料ID不能为空");
        }

        // DTO转换为Entity
        InventoryMaterial material = new InventoryMaterial();
        BeanUtils.copyProperties(dto, material);

        // 调用Service更新
        materialService.update(material, dto.getTagIds(), getUsername());
        return Result.success();
    }

    /**
     * 删除物料
     */
    @DeleteMapping("/{id}")
    @Log(module = "物料管理", businessType = BusinessType.DELETE, bizType = "'material'", bizId = "#id", action = LogActions.MATERIAL_DELETE)
    @SaCheckPermission("inventory:material:delete")
    public Result<Void> delete(@PathVariable Long id) {
        materialService.deleteWithCheck(id);
        return Result.success();
    }

    /**
     * 更新物料状态
     */
    @PutMapping("/{id}/status")
    @Log(module = "物料管理", businessType = BusinessType.UPDATE, bizType = "'material'", bizId = "#id", action = LogActions.MATERIAL_STATUS)
    @SaCheckPermission(value = {"inventory:material:edit", "ink:edit"}, mode = SaMode.OR)
    @InventoryScopeAccess(inventory = {"inventory:material:edit"}, ink = InventoryScopeAccess.Action.EDIT)
    public Result<Void> updateStatus(@PathVariable Long id, @RequestParam Integer status) {
        InventoryScope scope = InventoryScopeContext.current();
        if (scope.isInk()) scopeService.requireInkMaterial(id);
        // 调用Service更新状态
        materialService.batchUpdateStatus(List.of(id), status);
        return Result.success();
    }

    /**
     * 批量更新物料状态
     */
    @PutMapping("/batch-status")
    @Log(module = "物料管理", businessType = BusinessType.UPDATE, bizType = "'material'", bizId = "#ids[0]", action = LogActions.MATERIAL_BATCH_STATUS)
    @SaCheckPermission("inventory:material:edit")
    public Result<Void> batchUpdateStatus(@RequestParam List<Long> ids, @RequestParam Integer status) {
        if (ids == null || ids.isEmpty()) {
            throw new BusinessException("请选择要更新的物料");
        }

        // 调用Service批量更新状态
        materialService.batchUpdateStatus(ids, status);
        return Result.success();
    }

    /**
     * 检查物料编码是否重复
     */
    @GetMapping("/check-code")
    @SaCheckPermission(value = {"inventory:material:view", "engineering:bom:add", "engineering:bom:edit"}, mode = SaMode.OR)
    public Result<Boolean> checkCode(@RequestParam String materialCode) {
        boolean exists = materialService.existsByCode(materialCode);
        return Result.success(!exists);
    }

    /**
     * 校验物料是否存在（根据名称、规格等条件）
     * 用于导入时校验物料是否已建档
     */
    @PostMapping("/check")
    @SaCheckPermission(value = {"inventory:material:view", "engineering:bom:add", "engineering:bom:edit"}, mode = SaMode.OR)
    public Result<MaterialVO> check(@RequestBody MaterialCheckDTO checkDTO) {
        MaterialVO material = materialService.checkMaterial(checkDTO);
        return Result.success(material);
    }

    /**
     * 查询物料简单列表（用于下拉框）
     */
    @GetMapping("/options")
    @SaCheckPermission(value = {"inventory:material:view", "engineering:bom:add", "engineering:bom:edit"}, mode = SaMode.OR)
    public Result<List<Map<String, Object>>> options(@RequestParam(required = false) String keyword) {
        List<Map<String, Object>> options = materialService.getOptions(keyword);
        return Result.success(options);
    }
    /**
     * 导出物料列表Excel（dev-20260911-001）
     * 权限口径与 /list 一致：inventory:material:view 可见即可导出
     */
    @Operation(summary = "导出物料列表Excel")
    @GetMapping("/export")
    @SaCheckPermission("inventory:material:view")
    public void export(MaterialQueryDTO queryDTO, HttpServletResponse response) {
        List<InventoryMaterial> list = materialService.selectEntities(queryDTO);

        // 列表VO未做关联字段填充，导出时补齐分类名/默认仓库名
        Map<Long, String> categoryMap = new HashMap<>();
        Map<Long, String> rootNames = new HashMap<>();
        for (InventoryMaterialCategory category : categoryService.list()) {
            categoryMap.put(category.getCategoryId(), category.getCategoryName());
            rootNames.put(category.getCategoryId(), com.jjx.inventory.util.MaterialClassification.rootNameOf(
                    category.getCategoryPath() == null ? null : Map.of("category_path", category.getCategoryPath())));
        }
        Map<Long, String> warehouseMap = new HashMap<>();
        for (InventoryWarehouse warehouse : warehouseService.list()) {
            warehouseMap.put(warehouse.getWarehouseId(), warehouse.getWarehouseName());
        }

        List<MaterialExportVO> rows = new ArrayList<>();
        for (InventoryMaterial entity : list) {
            MaterialExportVO row = new MaterialExportVO();
            BeanUtils.copyProperties(entity, row);
            row.setCategoryRootName(rootNames.get(entity.getCategoryId()));
            row.setCategoryName(
                    entity.getCategoryId() == null ? null : categoryMap.get(entity.getCategoryId()));
            row.setDefaultWarehouseName(entity.getDefaultWarehouseId() == null ? null
                    : warehouseMap.get(entity.getDefaultWarehouseId()));
            row.setStatusDesc(materialStatusText(entity.getStatus()));
            row.setBatchControlDesc(Boolean.TRUE.equals(entity.getBatchControl()) ? "是" : "否");
            row.setCreateTime(formatDateTime(entity.getCreateTime()));
            rows.add(row);
        }

        ExcelUtils.export(response, rows, MaterialExportVO.class, "物料列表");
    }

    private static final java.time.format.DateTimeFormatter EXPORT_DATE_TIME =
            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 导出用时间格式化
     */
    private static String formatDateTime(java.time.LocalDateTime value) {
        return value == null ? "" : EXPORT_DATE_TIME.format(value);
    }

    /**
     * 物料状态文本（inventory_material.status：1启用 0停用 2废弃）
     */
    private static String materialStatusText(Integer status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case 1 -> "启用";
            case 0 -> "停用";
            case 2 -> "废弃";
            default -> String.valueOf(status);
        };
    }

    /**
     * 导入物料数据
     */
    @PostMapping("/import")
    @Log(module = "物料管理", businessType = BusinessType.IMPORT, bizType = "'material'", bizId = "'batch'", action = LogActions.MATERIAL_IMPORT)
    @SaCheckPermission(value = {"inventory:material:add", "inventory:material:import"}, mode = SaMode.OR)
    public Result<com.jjx.inventory.dto.vo.MaterialImportResultVO> importMaterial(@RequestParam MultipartFile file,
            @RequestParam(defaultValue = "false") boolean preview, @RequestParam(defaultValue = "false") boolean autoClassify) {
        var result = masterExcelService.importExcel(file, null, preview, getUsername(),
                cn.dev33.satoken.stp.StpUtil.hasPermission("inventory:material:edit"), autoClassify);
        return Result.success(com.jjx.inventory.master.MaterialMasterExcelService.legacyResult(result));
    }

    /** 下载统一1A模板；与主数据入口共享模板生成和服务端校验。 */
    @PostMapping("/importTemplate")
    @SaCheckPermission(value = {"inventory:material:add", "inventory:material:import"}, mode = SaMode.OR)
    public void importTemplate(HttpServletResponse response) throws java.io.IOException {
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=material-template.xlsx");
        response.getOutputStream().write(masterExcelService.template(null));
    }
}
