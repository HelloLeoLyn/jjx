package com.jjx.inventory.controller;

import com.jjx.common.constant.LogActions;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.annotation.SaCheckLogin;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.jjx.common.core.page.PageResult;
import com.jjx.common.core.result.Result;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.utils.ExcelUtils;
import com.jjx.framework.common.controller.BaseController;
import com.jjx.inventory.domain.InventoryStorageLocation;
import com.jjx.inventory.domain.InventoryWarehouse;
import com.jjx.inventory.dto.imports.StorageLocationImportDTO;
import com.jjx.inventory.dto.query.StorageLocationQueryDTO;
import com.jjx.inventory.dto.save.StorageLocationSaveDTO;
import com.jjx.inventory.dto.update.StorageLocationUpdateDTO;
import com.jjx.inventory.dto.vo.StorageLocationExportVO;
import com.jjx.inventory.dto.vo.StorageLocationVO;
import com.jjx.inventory.location.LocationHierarchyPolicy;
import com.jjx.inventory.service.InventoryStorageLocationService;
import com.jjx.inventory.service.InventoryWarehouseService;
import com.jjx.system.annotation.BusinessType;
import com.jjx.system.annotation.Log;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 库位管理Controller
 */
@Slf4j
@RestController
@RequestMapping("/inventory/storage-location")
@RequiredArgsConstructor
public class InventoryStorageLocationController extends BaseController {

    private final InventoryStorageLocationService storageLocationService;

    private final InventoryWarehouseService warehouseService;

    private final com.jjx.inventory.location.LocationHierarchyService hierarchy;

    @GetMapping("/tree")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<List<com.jjx.inventory.location.LocationHierarchyService.Node>> tree(@RequestParam Long warehouseId) {
        return Result.success(hierarchy.tree(warehouseId));
    }

    /** 位置树逐层懒加载：parentId 为空只返回区，展开后再按 parentId 取下一层。 */
    @GetMapping("/tree/children")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<List<com.jjx.inventory.location.LocationHierarchyService.Node>> treeChildren(
            @RequestParam Long warehouseId, @RequestParam(required = false) Long parentId) {
        return Result.success(hierarchy.children(warehouseId, parentId));
    }

    /** 叶子位远程搜索：只返回启用且末级的格，默认限 50 条。 */
    @GetMapping("/leaf-search")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<List<StorageLocationVO>> leafSearch(
            @RequestParam Long warehouseId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false, defaultValue = "50") Integer limit) {
        return Result.success(convertToVOList(hierarchy.searchLeaves(warehouseId, keyword, limit)));
    }

    @GetMapping("/{id}/inventory")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<List<Map<String,Object>>> inventory(@PathVariable Long id) {
        return Result.success(hierarchy.inventory(id));
    }

    @PostMapping("/{id}/subdivide")
    @SaCheckPermission({"inventory:storage-location:add", "inventory:storage-location:edit", "inventory:transfer:add", "inventory:transfer:edit", "inventory:transfer:approve"})
    public Result<com.jjx.inventory.location.LocationHierarchyService.SubdivisionResult> subdivide(
            @PathVariable Long id, @RequestBody com.jjx.inventory.location.LocationHierarchyService.Subdivision request) {
        return Result.success(hierarchy.subdivide(id,request,com.jjx.system.utils.SecurityUtils.getUsername(),
                com.jjx.system.utils.SecurityUtils.getUserId(),com.jjx.system.utils.SecurityUtils.getDisplayName()));
    }

    /**
     * 分页查询库位列表
     */
    @GetMapping("/page")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<PageResult<StorageLocationVO>> page(StorageLocationQueryDTO queryDTO) {
        // 构建查询条件
        LambdaQueryWrapper<InventoryStorageLocation> wrapper = buildQueryWrapper(queryDTO);

        // 构建分页参数
        Page<InventoryStorageLocation> page = new Page<>(queryDTO.getCurrent(), queryDTO.getSize());

        // 调用Service分页查询
        IPage<InventoryStorageLocation> result = storageLocationService.page(page, wrapper);

        // 转换为VO列表
        List<StorageLocationVO> voList = convertToVOList(result.getRecords());

        // 返回分页数据
        return Result.success(PageResult.of(result, voList));
    }

    /**
     * 导出库位列表Excel（dev-20260911-001）
     * 权限口径与 /page 一致：inventory:storage-location:view 可见即可导出
     */
    @Operation(summary = "导出库位列表Excel")
    @GetMapping("/export")
    @SaCheckPermission("inventory:storage-location:view")
    public void export(StorageLocationQueryDTO queryDTO, HttpServletResponse response) {
        List<InventoryStorageLocation> list = storageLocationService.list(buildQueryWrapper(queryDTO));

        // 列表VO未关联仓库名，导出时补齐
        Map<Long, String> warehouseMap = new HashMap<>();
        for (InventoryWarehouse warehouse : warehouseService.list()) {
            warehouseMap.put(warehouse.getWarehouseId(), warehouse.getWarehouseName());
        }

        List<StorageLocationExportVO> rows = new ArrayList<>();
        for (InventoryStorageLocation location : list) {
            StorageLocationExportVO row = new StorageLocationExportVO();
            BeanUtils.copyProperties(location, row);
            row.setWarehouseName(
                    location.getWarehouseId() == null ? null : warehouseMap.get(location.getWarehouseId()));
            row.setLocationTypeDesc(locationTypeText(location.getLocationType()));
            row.setStatusDesc(locationStatusText(location.getStatus()));
            row.setCreateTime(formatDateTime(location.getCreateTime()));
            rows.add(row);
        }

        ExcelUtils.export(response, rows, StorageLocationExportVO.class, "库位列表");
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
     * 库位类型文本
     */
    private static String locationTypeText(String type) {
        if (type == null || type.isEmpty()) {
            return "";
        }
        return switch (type) {
            case "normal" -> "普通库位";
            case "frozen" -> "冷冻库位";
            case "flammable" -> "易燃库位";
            case "valuable" -> "贵重库位";
            default -> type;
        };
    }

    /**
     * 库位状态文本，沿用库位域枚举（0正常、1停用）。
     */
    private static String locationStatusText(String status) {
        if (status == null || status.isEmpty()) {
            return "";
        }
        return com.jjx.inventory.enums.StorageLocationStatusEnum.NORMAL.getCode().equals(status) ? "正常" : com.jjx.inventory.enums.StorageLocationStatusEnum.DISABLED.getCode().equals(status) ? "停用" : status;
    }

    /**
     * 查询指定仓库下的库位列表
     */
    @GetMapping("/warehouse/{warehouseId}")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<List<StorageLocationVO>> getByWarehouseId(@PathVariable Long warehouseId) {
        List<InventoryStorageLocation> locations = storageLocationService.getByWarehouseId(warehouseId);
        List<StorageLocationVO> voList = convertToVOList(locations);
        return Result.success(voList);
    }

    /**
     * 获取库位详情
     */
    @GetMapping("/{id:\\d+}")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<StorageLocationVO> getById(@PathVariable Long id) {
        InventoryStorageLocation location = storageLocationService.getById(id);
        if (location == null) {
            throw new BusinessException("库位不存在");
        }

        StorageLocationVO vo = convertToVO(location);
        return Result.success(vo);
    }

    /**
     * 新增库位
     */
    @PostMapping
    @Log(module = "库位管理", businessType = BusinessType.INSERT, bizType = "'storage_location'", bizId = "#dto.locationId", action = LogActions.LOCATION_CREATE)
    @SaCheckPermission("inventory:storage-location:add")
    public Result<Void> add(@RequestBody StorageLocationSaveDTO dto) {
        // 名称/编码由区/架/层/格段生成；伪造编码或非标名称在这里就被拒绝
        InventoryStorageLocation location = toEntity(dto, null);

        // 检查库位编码是否已存在
        if (location.getLocationCode() != null && !location.getLocationCode().isBlank()
                && storageLocationService.existsByCode(location.getLocationCode())) {
            throw new BusinessException("库位编码已存在");
        }

        // 初始化已使用容量为0
        location.setUsedCapacity(new BigDecimal("0"));

        // 调用Service创建（区/架/层父节点由服务端自动补齐）
        hierarchy.saveNode(location,com.jjx.system.utils.SecurityUtils.getUsername());
        return Result.success();
    }

    /**
     * 修改库位
     */
    @PutMapping
    @Log(module = "库位管理", businessType = BusinessType.UPDATE, bizType = "'storage_location'", bizId = "#dto.locationId", action = LogActions.LOCATION_EDIT)
    @SaCheckPermission("inventory:storage-location:edit")
    public Result<Void> update(@RequestBody StorageLocationUpdateDTO dto) {
        if (dto.getLocationId() == null) {
            throw new BusinessException("库位ID不能为空");
        }

        // 检查库位是否存在
        InventoryStorageLocation existingLocation = storageLocationService.getById(dto.getLocationId());
        if (existingLocation == null) {
            throw new BusinessException("库位不存在");
        }

        // 名称/编码仍由段生成；已有非标名称只在编辑其他属性时由服务端承接
        InventoryStorageLocation location = toEntity(dto, dto.getLocationId());
        if (location.getWarehouseId() == null) {
            location.setWarehouseId(existingLocation.getWarehouseId());
        }

        // 保留已使用容量
        location.setUsedCapacity(existingLocation.getUsedCapacity());

        // 调用Service更新
        hierarchy.saveNode(location,com.jjx.system.utils.SecurityUtils.getUsername());
        return Result.success();
    }

    /**
     * 删除库位
     */
    @DeleteMapping("/{id}")
    @Log(module = "库位管理", businessType = BusinessType.DELETE, bizType = "'storage_location'", bizId = "#id", action = LogActions.LOCATION_DELETE)
    @SaCheckPermission("inventory:storage-location:delete")
    public Result<Void> delete(@PathVariable Long id) {
        storageLocationService.deleteWithCheck(id);
        return Result.success();
    }

    /**
     * 更新库位状态
     */
    @PutMapping("/{id}/status")
    @Log(module = "库位管理", businessType = BusinessType.UPDATE, bizType = "'storage_location'", bizId = "#id", action = LogActions.LOCATION_STATUS)
    @SaCheckPermission("inventory:storage-location:edit")
    public Result<Void> updateStatus(@PathVariable Long id, @RequestParam String status) {
        // 验证状态值
        if (!com.jjx.inventory.enums.StorageLocationStatusEnum.NORMAL.getCode().equals(status) && !com.jjx.inventory.enums.StorageLocationStatusEnum.DISABLED.getCode().equals(status)) {
            throw new BusinessException("状态值无效，只能为0（启用）或1（停用）");
        }

        // 调用Service更新状态
        storageLocationService.updateStatus(id, status);
        return Result.success();
    }

    /**
     * 批量更新库位状态
     */
    @PutMapping("/batch-status")
    @Log(module = "库位管理", businessType = BusinessType.UPDATE, bizType = "'storage_location'", bizId = "#ids[0]", action = LogActions.LOCATION_BATCH_STATUS)
    @SaCheckPermission("inventory:storage-location:edit")
    public Result<Void> batchUpdateStatus(@RequestParam List<Long> ids, @RequestParam String status) {
        // 验证状态值
        if (!com.jjx.inventory.enums.StorageLocationStatusEnum.NORMAL.getCode().equals(status) && !com.jjx.inventory.enums.StorageLocationStatusEnum.DISABLED.getCode().equals(status)) {
            throw new BusinessException("状态值无效，只能为0（启用）或1（停用）");
        }

        if (ids == null || ids.isEmpty()) {
            throw new BusinessException("请选择要更新的库位");
        }

        // 批量更新状态
        hierarchy.batchStatus(ids,status,com.jjx.system.utils.SecurityUtils.getUsername());
        return Result.success();
    }

    /**
     * 检查库位编码是否重复
     */
    @GetMapping("/check-code")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<Boolean> checkCode(@RequestParam String locationCode) {
        boolean exists = storageLocationService.existsByCode(locationCode);
        return Result.success(!exists);
    }

    /**
     * 获取库位下拉选项
     */
    @GetMapping("/options")
    @SaCheckLogin
    public Result<List<Map<String, Object>>> getOptions(@RequestParam(required = false) Long warehouseId) {
        List<Map<String, Object>> options = storageLocationService.getOptions(warehouseId);
        return Result.success(options);
    }

    /**
     * 检查库位容量是否充足
     */
    @GetMapping("/check-capacity")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<Boolean> checkCapacity(@RequestParam Long locationId, @RequestParam BigDecimal quantity) {
        boolean hasCapacity = storageLocationService.hasCapacity(locationId, quantity);
        return Result.success(hasCapacity);
    }

    /**
     * 推荐入库库位
     */
    @GetMapping("/recommend")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<StorageLocationVO> recommendLocation(@RequestParam Long warehouseId,
                                                       @RequestParam Long materialId,
                                                       @RequestParam BigDecimal quantity) {
        InventoryStorageLocation location = storageLocationService.recommendLocation(warehouseId, materialId, quantity);
        if (location == null) {
            throw new BusinessException("没有合适的库位");
        }

        StorageLocationVO vo = convertToVO(location);
        return Result.success(vo);
    }

    /**
     * 获取所有启用的库位
     */
    @GetMapping("/enabled")
    @SaCheckLogin
    public Result<List<StorageLocationVO>> getAllEnabled() {
        LambdaQueryWrapper<InventoryStorageLocation> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(InventoryStorageLocation::getStatus, com.jjx.inventory.enums.StorageLocationStatusEnum.NORMAL.getCode());
        wrapper.orderByAsc(InventoryStorageLocation::getSortOrder);

        List<InventoryStorageLocation> locations = storageLocationService.list(wrapper);
        List<StorageLocationVO> voList = convertToVOList(locations);
        return Result.success(voList);
    }

    /**
     * 根据库位类型获取库位
     */
    @GetMapping("/by-type")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<List<StorageLocationVO>> getByType(@RequestParam String locationType) {
        LambdaQueryWrapper<InventoryStorageLocation> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(InventoryStorageLocation::getLocationType, locationType);
        wrapper.eq(InventoryStorageLocation::getStatus, com.jjx.inventory.enums.StorageLocationStatusEnum.NORMAL.getCode());
        wrapper.orderByAsc(InventoryStorageLocation::getSortOrder);

        List<InventoryStorageLocation> locations = storageLocationService.list(wrapper);
        List<StorageLocationVO> voList = convertToVOList(locations);
        return Result.success(voList);
    }

    /**
     * 构建查询条件
     */
    private static LambdaQueryWrapper<InventoryStorageLocation> buildQueryWrapper(StorageLocationQueryDTO queryDTO) {
        LambdaQueryWrapper<InventoryStorageLocation> wrapper = new LambdaQueryWrapper<>();

        // 查询条件
        if (queryDTO.getLocationId() != null) {
            wrapper.eq(InventoryStorageLocation::getLocationId, queryDTO.getLocationId());
        }
        if (queryDTO.getWarehouseId() != null) {
            wrapper.eq(InventoryStorageLocation::getWarehouseId, queryDTO.getWarehouseId());
        }
        if (queryDTO.getLocationCode() != null && !queryDTO.getLocationCode().isEmpty()) {
            wrapper.like(InventoryStorageLocation::getLocationCode, queryDTO.getLocationCode());
        }
        if (queryDTO.getLocationName() != null && !queryDTO.getLocationName().isEmpty()) {
            wrapper.like(InventoryStorageLocation::getLocationName, queryDTO.getLocationName());
        }
        if (queryDTO.getLocationType() != null && !queryDTO.getLocationType().isEmpty()) {
            wrapper.eq(InventoryStorageLocation::getLocationType, queryDTO.getLocationType());
        }
        if (queryDTO.getStatus() != null && !queryDTO.getStatus().isEmpty()) {
            wrapper.eq(InventoryStorageLocation::getStatus, queryDTO.getStatus());
        }

        // 排序
        wrapper.orderByDesc(InventoryStorageLocation::getCreateTime).orderByDesc(InventoryStorageLocation::getLocationId);

        return wrapper;
    }

    /**
     * 将StorageLocationQueryDTO转换为Map参数
     */
    private static Map<String, Object> convertQueryDTOToMap(StorageLocationQueryDTO queryDTO) {
        Map<String, Object> params = new HashMap<>();

        // 分页参数
        params.put("pageNum", queryDTO.getCurrent());
        params.put("pageSize", queryDTO.getSize());

        // 查询条件
        if (queryDTO.getLocationId() != null) {
            params.put("locationId", queryDTO.getLocationId());
        }
        if (queryDTO.getWarehouseId() != null) {
            params.put("warehouseId", queryDTO.getWarehouseId());
        }
        if (queryDTO.getLocationCode() != null && !queryDTO.getLocationCode().isEmpty()) {
            params.put("locationCode", queryDTO.getLocationCode());
        }
        if (queryDTO.getLocationName() != null && !queryDTO.getLocationName().isEmpty()) {
            params.put("locationName", queryDTO.getLocationName());
        }
        if (queryDTO.getLocationType() != null && !queryDTO.getLocationType().isEmpty()) {
            params.put("locationType", queryDTO.getLocationType());
        }
        if (queryDTO.getStatus() != null && !queryDTO.getStatus().isEmpty()) {
            params.put("status", queryDTO.getStatus());
        }
        if (queryDTO.getCreateTimeStart() != null && !queryDTO.getCreateTimeStart().isEmpty()) {
            params.put("createTimeStart", queryDTO.getCreateTimeStart());
        }
        if (queryDTO.getCreateTimeEnd() != null && !queryDTO.getCreateTimeEnd().isEmpty()) {
            params.put("createTimeEnd", queryDTO.getCreateTimeEnd());
        }

        return params;
    }

    /**
     * 将InventoryStorageLocation列表转换为StorageLocationVO列表
     */
    private static List<StorageLocationVO> convertToVOList(List<InventoryStorageLocation> locations) {
        return locations.stream()
                .map(InventoryStorageLocationController::convertToVO)
                .collect(Collectors.toList());
    }

    /**
     * 将InventoryStorageLocation转换为StorageLocationVO
     */
    private static StorageLocationVO convertToVO(InventoryStorageLocation location) {
        if (location == null) {
            return null;
        }

        StorageLocationVO vo = new StorageLocationVO();
        BeanUtils.copyProperties(location, vo);

        // TODO: 这里需要查询仓库信息并设置warehouseCode和warehouseName
        // 目前先设置为null，后续可以添加仓库服务调用

        return vo;
    }

    /**
     * 导入库位数据
     */
    @PostMapping("/import")
    @Log(module = "库位管理", businessType = BusinessType.IMPORT, bizType = "'storage_location'", bizId = "#warehouseId", action = LogActions.LOCATION_IMPORT)
    @SaCheckPermission("inventory:storage-location:add")
    public Result<String> importStorageLocation(@RequestBody List<StorageLocationImportDTO> importList, @RequestParam Long warehouseId) {
        String operName = com.jjx.system.utils.SecurityUtils.getUsername();
        String message = storageLocationService.importStorageLocation(importList, warehouseId, operName);
        return Result.success(message);
    }

    /**
     * 下载库位导入模板
     */
    @GetMapping("/importTemplate")
    @SaCheckPermission("inventory:storage-location:add")
    public void importTemplate(HttpServletResponse response) {
        ExcelUtils.downloadTemplate(response, StorageLocationImportDTO.class, "库位导入模板");
    }

    /**
     * 批量生成标准末级位置（dev-20261217-013）。
     * 区单选，架/层/格各按 01–09 起止范围一次生成；已存在的格跳过，区/架/层父节点复用不重复。
     * 旧参数 shelfCode/levelCode + cellFrom/cellTo 兼容（区间同样受 01–09 校验）。
     */
    @PostMapping("/generate")
    @SaCheckPermission("inventory:storage-location:add")
    public Result<List<Long>> generate(@RequestBody GenerateRequest request) {
        String operator = com.jjx.system.utils.SecurityUtils.getUsername();
        boolean ranged = request.shelfFrom() != null || request.shelfTo() != null
                || request.levelFrom() != null || request.levelTo() != null;
        List<Long> created = ranged
                ? hierarchy.generate(request.warehouseId(), request.areaCode(), request.shelfFrom(), request.shelfTo(),
                        request.levelFrom(), request.levelTo(), request.cellFrom(), request.cellTo(), operator)
                : hierarchy.generate(request.warehouseId(), request.areaCode(), request.shelfCode(),
                        request.levelCode(), request.cellFrom(), request.cellTo(), operator);
        return Result.success(created);
    }

    /** 仓库标准段提示：区第二位与仓库用途前缀，供页面生成编码预览（dev-20261213-016）。 */
    @GetMapping("/naming")
    @SaCheckPermission("inventory:storage-location:view")
    public Result<Map<String, Object>> naming(@RequestParam Long warehouseId) {
        InventoryWarehouse warehouse = warehouseService.getById(warehouseId);
        if (warehouse == null) {
            throw new BusinessException("仓库不存在");
        }
        Map<String, Object> body = new HashMap<>();
        body.put("warehouseId", warehouseId);
        body.put("warehouseCode", warehouse.getWarehouseCode());
        body.put("codePrefix", warehouse.getCodePrefix());
        body.put("tempCodePrefix", (warehouse.getCodePrefix() == null ? "?" : warehouse.getCodePrefix()) + "T-");
        return Result.success(body);
    }

    /** 批量生成参数：区单选 + 架/层/格各 01–09 起止范围；旧字段 shelfCode/levelCode 兼容单架单层。 */
    public record GenerateRequest(Long warehouseId, String areaCode, String shelfCode, String levelCode,
                                  Integer shelfFrom, Integer shelfTo, Integer levelFrom, Integer levelTo,
                                  Integer cellFrom, Integer cellTo) { }

    /**
     * 页面/导入传段 → 实体。名称与编码只认段生成；locationName/locationCode 若同时给出必须与生成结果一致，
     * 否则按伪造值拒绝（dev-20261213-016 反例口径）。
     */
    static InventoryStorageLocation toEntity(StorageLocationSaveDTO dto, Long locationId) {
        var location = new InventoryStorageLocation();
        BeanUtils.copyProperties(dto, location);
        location.setLocationId(locationId);
        boolean temp = LocationHierarchyPolicy.TEMP_TYPE.equals(dto.getLocationType())
                || (dto.getTempName() != null && !dto.getTempName().isBlank());
        if (temp) {
            String source = dto.getTempName() != null && !dto.getTempName().isBlank() ? dto.getTempName() : dto.getLocationName();
            String name = LocationHierarchyPolicy.tempName(source);
            if (dto.getLocationName() != null && !dto.getLocationName().isBlank() && !name.equals(dto.getLocationName().trim())) {
                throw new BusinessException("临时位名称与名称字段不一致，不能自定义：" + dto.getLocationName());
            }
            location.setLocationName(name);
            location.setLocationType(LocationHierarchyPolicy.TEMP_TYPE);
        } else if (dto.getAreaCode() != null && !dto.getAreaCode().isBlank()) {
            var segments = LocationHierarchyPolicy.formSegments(dto.getAreaCode(), dto.getShelfCode(), dto.getLevelCode(), dto.getPositionCode());
            String name = LocationHierarchyPolicy.standardName(segments);
            if (dto.getLocationName() != null && !dto.getLocationName().isBlank() && !name.equals(dto.getLocationName().trim())) {
                throw new BusinessException("库位名称由区/架/层/格段生成，不能自定义：" + dto.getLocationName());
            }
            location.setLocationName(name);
            if (dto.getLocationCode() != null && !dto.getLocationCode().isBlank()) {
                var codeSegments = LocationHierarchyPolicy.codeSegments(dto.getLocationCode().trim());
                if (codeSegments == null || !sameSegments(codeSegments, segments)) {
                    throw new BusinessException("库位编码须由区/架/层/格段生成，不能自定义：" + dto.getLocationCode());
                }
            }
        }
        return location;
    }

    static InventoryStorageLocation toEntity(StorageLocationUpdateDTO dto, Long locationId) {
        var location = new InventoryStorageLocation();
        BeanUtils.copyProperties(dto, location);
        location.setLocationId(locationId);
        boolean temp = LocationHierarchyPolicy.TEMP_TYPE.equals(dto.getLocationType())
                || (dto.getTempName() != null && !dto.getTempName().isBlank());
        if (temp) {
            String source = dto.getTempName() != null && !dto.getTempName().isBlank() ? dto.getTempName() : dto.getLocationName();
            String name = LocationHierarchyPolicy.tempName(source);
            if (dto.getLocationName() != null && !dto.getLocationName().isBlank() && !name.equals(dto.getLocationName().trim())) {
                throw new BusinessException("临时位名称与名称字段不一致，不能自定义：" + dto.getLocationName());
            }
            location.setLocationName(name);
            location.setLocationType(LocationHierarchyPolicy.TEMP_TYPE);
        } else if (dto.getAreaCode() != null && !dto.getAreaCode().isBlank()) {
            var segments = LocationHierarchyPolicy.formSegments(dto.getAreaCode(), dto.getShelfCode(), dto.getLevelCode(), dto.getPositionCode());
            String name = LocationHierarchyPolicy.standardName(segments);
            if (dto.getLocationName() != null && !dto.getLocationName().isBlank() && !name.equals(dto.getLocationName().trim())) {
                throw new BusinessException("库位名称由区/架/层/格段生成，不能自定义：" + dto.getLocationName());
            }
            location.setLocationName(name);
            if (dto.getLocationCode() != null && !dto.getLocationCode().isBlank()) {
                var codeSegments = LocationHierarchyPolicy.codeSegments(dto.getLocationCode().trim());
                if (codeSegments == null || !sameSegments(codeSegments, segments)) {
                    throw new BusinessException("库位编码须由区/架/层/格段生成，不能自定义：" + dto.getLocationCode());
                }
            }
        }
        return location;
    }

    private static boolean sameSegments(LocationHierarchyPolicy.Segments left, LocationHierarchyPolicy.Segments right) {
        return java.util.Objects.equals(left.area(), right.area())
                && java.util.Objects.equals(left.shelf(), right.shelf())
                && java.util.Objects.equals(left.level(), right.level())
                && java.util.Objects.equals(left.cell(), right.cell());
    }
}
