package com.jjx.inventory.scope;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.exception.BusinessExceptionEnum;
import com.jjx.inventory.domain.InventoryItem;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.dto.query.OutboundQueryDTO;
import com.jjx.inventory.dto.query.StockQueryDTO;
import com.jjx.inventory.dto.query.StocktakeQueryDTO;
import com.jjx.inventory.dto.query.TransactionQueryDTO;
import com.jjx.inventory.dto.query.MaterialQueryDTO;
import com.jjx.inventory.dto.vo.OutboundItemVO;
import com.jjx.inventory.dto.vo.OutboundVO;
import com.jjx.inventory.dto.vo.StocktakeItemVO;
import com.jjx.inventory.dto.vo.StocktakeVO;
import com.jjx.inventory.enums.InventoryItemTypeEnum;
import com.jjx.inventory.mapper.InventoryItemMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 库存范围策略唯一入口：范围解析、权限判定、范围过滤参数、油墨范围业务校验。
 *
 * <p>关键约束：
 * 1) scope 非法值直接拒绝；scope=INK 时服务端强制 materialMeta=INK、warehouse=WH-RAW，
 *    不信任前端传来的 materialMeta / warehouseId / 过滤条件；
 * 2) scope 为空时先按库存权限判定，库存权限不足但持有 ink 权限时才落到油墨范围（兼容旧调用方，
 *    同时避免仅持 ink:* 的管理员绕过过滤读取全量库存）；
 * 3) 写操作（出库、盘点）在油墨范围必须持有 ink:issue，并校验单据/明细/仓库均属于油墨原料范围。
 */
@Service
@RequiredArgsConstructor
public class InventoryScopeService {

    public static final String INK_MATERIAL_META = "INK";
    public static final String INK_WAREHOUSE_CODE = "WH-RAW";
    public static final String INK_VIEW = "ink:view";
    public static final String INK_EDIT = "ink:edit";
    public static final String INK_ISSUE = "ink:issue";

    private final InventoryWarehouseMapper warehouseMapper;
    private final InventoryMaterialMapper materialMapper;
    private final InventoryItemMapper inventoryItemMapper;

    /** 解析 scope 参数：空=未指定；大小写不敏感；其它值一律非法。 */
    public InventoryScope parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "INK" -> InventoryScope.INK;
            case "INVENTORY" -> InventoryScope.INVENTORY;
            default -> throw new BusinessException(BusinessExceptionEnum.INVALID_PARAM,
                    "非法范围参数 scope=" + value);
        };
    }

    /**
     * 解析本次请求范围并完成权限判定。
     *
     * @param rawScope        请求参数 scope
     * @param inventoryPerms  库存范围任一即可；为空表示原接口只要求登录（任何非 ink 权限兼容）
     * @param action          油墨范围动作：读 ink:view / 写 ink:issue
     */
    public InventoryScope resolveRequestScope(String rawScope, String[] inventoryPerms,
                                              InventoryScopeAccess.Action action) {
        InventoryScope requested = parse(rawScope);
        boolean inkAllowed = hasInkPermission(action);
        boolean inventoryAllowed = hasInventoryPermission(inventoryPerms);
        if (requested == InventoryScope.INK) {
            if (!inkAllowed) {
                throw noPermission("无权限访问油墨原料范围");
            }
            return InventoryScope.INK;
        }
        if (requested == InventoryScope.INVENTORY) {
            if (!inventoryAllowed) {
                throw noPermission("无权限访问库存范围");
            }
            return InventoryScope.INVENTORY;
        }
        // 未显式传 scope：优先保持库存入口默认口径；仅当库存权限不足而持有 ink 权限时才自动落到油墨范围。
        if (inventoryAllowed) {
            return InventoryScope.INVENTORY;
        }
        if (inkAllowed) {
            return InventoryScope.INK;
        }
        throw noPermission("无权限访问库存/油墨原料范围");
    }

    private boolean hasInkPermission(InventoryScopeAccess.Action action) {
        if (action == InventoryScopeAccess.Action.ISSUE) {
            return StpUtil.hasPermission(INK_ISSUE);
        }
        if (action == InventoryScopeAccess.Action.EDIT) {
            return StpUtil.hasPermission(INK_EDIT);
        }
        return StpUtil.hasPermission(INK_VIEW);
    }

    private boolean hasInventoryPermission(String[] inventoryPerms) {
        if (inventoryPerms == null || inventoryPerms.length == 0) {
            return hasAnyNonInkPermission();
        }
        for (String perm : inventoryPerms) {
            if (perm != null && !perm.isBlank() && StpUtil.hasPermission(perm)) {
                return true;
            }
        }
        return false;
    }

    /** 原“登录即可”接口的兼容口径：持有任意一个非 ink 权限（超管 * 命中）。 */
    private boolean hasAnyNonInkPermission() {
        List<String> permissions = StpUtil.getPermissionList();
        return permissions != null && permissions.stream()
                .anyMatch(p -> p != null && !p.startsWith("ink:"));
    }

    private BusinessException noPermission(String message) {
        return new BusinessException(BusinessExceptionEnum.NO_PERMISSION, message);
    }

    /** 油墨原料仓 WH-RAW 的仓库 ID；缺失时明确报错，不回退到任何其它仓库。 */
    public Long inkWarehouseId() {
        Long id = warehouseMapper.selectWarehouseIdByCode(INK_WAREHOUSE_CODE);
        if (id == null) {
            throw new BusinessException("油墨原料仓 " + INK_WAREHOUSE_CODE + " 不存在，不能使用油墨原料范围");
        }
        return id;
    }

    // ==================== 查询参数统一过滤 ====================

    /** 物料查询：油墨范围强制 materialMeta=INK（覆盖客户端传入值）。 */
    public void apply(MaterialQueryDTO query, InventoryScope scope) {
        if (scope.isInk()) {
            query.setMaterialMeta(INK_MATERIAL_META);
        }
    }

    /** 库存查询：油墨范围强制 materialMeta=INK、warehouseId=WH-RAW、itemType=MATERIAL。 */
    public void apply(StockQueryDTO query, InventoryScope scope) {
        if (!scope.isInk()) {
            return;
        }
        query.setMaterialMeta(INK_MATERIAL_META);
        query.setWarehouseId(inkWarehouseId());
        query.setItemType(InventoryItemTypeEnum.MATERIAL.getCode());
    }

    /** 收发明细：油墨范围强制 warehouseId=WH-RAW 且 materialMeta=INK。 */
    public void apply(TransactionQueryDTO query, InventoryScope scope) {
        if (scope.isInk()) {
            query.setWarehouseId(inkWarehouseId());
            query.setScopeMaterialMeta(INK_MATERIAL_META);
        } else {
            // 库存范围也必须清掉客户端可能伪造的范围字段。
            query.setScopeMaterialMeta(null);
        }
    }

    /** 出库列表：油墨范围强制 warehouseId=WH-RAW 且只保留明细全为 INK 的单据。 */
    public void apply(OutboundQueryDTO query, InventoryScope scope) {
        if (scope.isInk()) {
            query.setWarehouseId(inkWarehouseId());
            query.setScopeMaterialMeta(INK_MATERIAL_META);
        } else {
            query.setScopeMaterialMeta(null);
        }
    }

    /** 盘点列表：油墨范围强制 warehouseId=WH-RAW 且只保留明细全为 INK 的单据。 */
    public void apply(StocktakeQueryDTO query, InventoryScope scope) {
        if (scope.isInk()) {
            query.setWarehouseId(inkWarehouseId());
            query.setScopeMaterialMeta(INK_MATERIAL_META);
        } else {
            query.setScopeMaterialMeta(null);
        }
    }

    // ==================== 油墨范围物料校验 ====================

    /** 校验物料存在且 materialMeta=INK。 */
    public InventoryMaterial requireInkMaterial(Long materialId) {
        if (materialId == null) {
            throw new BusinessException("油墨原料ID不能为空");
        }
        InventoryMaterial material = materialMapper.selectById(materialId);
        if (material == null) {
            throw new BusinessException("物料不存在：" + materialId);
        }
        if (!INK_MATERIAL_META.equals(material.getMaterialMeta())) {
            throw new BusinessException("该物料不是油墨原料（materialMeta≠INK），不能通过油墨原料入口操作");
        }
        return material;
    }

    public void requireInkMaterialIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        Set<Long> distinct = ids.stream().filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        if (distinct.isEmpty()) {
            throw new BusinessException("油墨原料ID不能为空");
        }
        List<InventoryMaterial> rows = materialMapper.selectBatchIds(distinct);
        if (rows == null || rows.size() != distinct.size()) {
            throw new BusinessException("存在不存在的物料，不能通过油墨原料入口操作");
        }
        for (InventoryMaterial row : rows) {
            if (!INK_MATERIAL_META.equals(row.getMaterialMeta())) {
                throw new BusinessException("物料 " + row.getMaterialCode() + " 不是油墨原料（materialMeta≠INK）");
            }
        }
    }

    /** 启用且 materialMeta=INK 的物料 ID 列表（盘点全盘预载用）。 */
    public List<Long> inkMaterialIds(boolean enabledOnly) {
        LambdaQueryWrapper<InventoryMaterial> wrapper = new LambdaQueryWrapper<>();
        wrapper.select(InventoryMaterial::getMaterialId)
                .eq(InventoryMaterial::getMaterialMeta, INK_MATERIAL_META);
        if (enabledOnly) {
            wrapper.eq(InventoryMaterial::getStatus, 1);
        }
        return materialMapper.selectList(wrapper).stream()
                .map(InventoryMaterial::getMaterialId)
                .filter(Objects::nonNull)
                .toList();
    }

    private InventoryItem requireInkInventoryItem(Long inventoryItemId) {
        InventoryItem item = inventoryItemMapper.selectById(inventoryItemId);
        if (item == null) {
            throw new BusinessException("库存物品不存在：" + inventoryItemId);
        }
        if (!InventoryItemTypeEnum.MATERIAL.getCode().equalsIgnoreCase(item.getItemType())) {
            throw new BusinessException("油墨原料入口只能操作 materialMeta=INK 的物料库存");
        }
        if (item.getSourceId() != null) {
            requireInkMaterial(item.getSourceId());
        }
        return item;
    }

    // ==================== 出库/盘点范围校验 ====================

    /** 校验油墨原料出库参数：仓库必须 WH-RAW，明细物料必须 INK。 */
    public void validateInkOutboundPayload(Map<String, Object> params, boolean requireWarehouse) {
        if (params == null) {
            throw new BusinessException("出库参数不能为空");
        }
        Long inkWarehouseId = inkWarehouseId();
        Object warehouseValue = params.get("warehouseId");
        if (warehouseValue == null || String.valueOf(warehouseValue).isBlank()) {
            if (requireWarehouse) {
                throw new BusinessException("请选择出库仓库");
            }
        } else if (!inkWarehouseId.equals(parseLong(warehouseValue, "warehouseId"))) {
            throw new BusinessException("油墨原料出库只能使用 " + INK_WAREHOUSE_CODE + " 原料仓");
        }
        Object itemsValue = params.get("items");
        if (itemsValue instanceof Collection<?> items) {
            for (Object item : items) {
                if (item instanceof Map<?, ?> row) {
                    validateOutboundItem(row);
                }
            }
        }
    }

    private void validateOutboundItem(Map<?, ?> row) {
        Long materialId = parseLong(row.get("materialId"), "materialId");
        Long inventoryItemId = parseLong(row.get("inventoryItemId"), "inventoryItemId");
        if (materialId == null && inventoryItemId == null) {
            throw new BusinessException("油墨原料出库明细缺少物料/库存物品身份");
        }
        if (materialId != null) {
            requireInkMaterial(materialId);
        }
        if (inventoryItemId != null) {
            InventoryItem item = requireInkInventoryItem(inventoryItemId);
            if (materialId != null && item.getSourceId() != null && !Objects.equals(item.getSourceId(), materialId)) {
                throw new BusinessException("出库明细的物料与库存物品身份不一致");
            }
        }
    }

    /** 校验已存在出库单属于油墨原料范围（WH-RAW，且所有明细物料为 INK）。 */
    public void requireInkOutbound(OutboundVO detail) {
        if (detail == null) {
            throw new BusinessException("出库单不存在");
        }
        if (!Objects.equals(detail.getWarehouseId(), inkWarehouseId())) {
            throw new BusinessException("该出库单不在 " + INK_WAREHOUSE_CODE + " 原料仓范围，不能通过油墨原料入口操作");
        }
        List<OutboundItemVO> items = detail.getItems();
        if (items != null) {
            for (OutboundItemVO item : items) {
                if (item == null) {
                    continue;
                }
                if (item.getMaterialId() != null) {
                    requireInkMaterial(item.getMaterialId());
                } else {
                    throw new BusinessException("出库明细缺少油墨原料物料身份");
                }
            }
        }
    }

    /**
     * 校验并补齐油墨原料盘点创建参数：
     * - 仓库缺失补 WH-RAW，传其它仓库直接拒绝；
     * - 指定物料必须全部 INK；未指定/全盘时只预载启用的 INK 物料。
     */
    public void validateInkStocktakeCreate(Map<String, Object> params) {
        if (params == null) {
            throw new BusinessException("盘点参数不能为空");
        }
        Long inkWarehouseId = inkWarehouseId();
        Object warehouseValue = params.get("warehouseId");
        if (warehouseValue == null || String.valueOf(warehouseValue).isBlank()) {
            params.put("warehouseId", inkWarehouseId);
        } else if (!inkWarehouseId.equals(parseLong(warehouseValue, "warehouseId"))) {
            throw new BusinessException("油墨原料盘点只能使用 " + INK_WAREHOUSE_CODE + " 原料仓");
        }
        Object materialIdsValue = params.get("materialIds");
        String materialIdsText = materialIdsValue == null ? "" : String.valueOf(materialIdsValue).trim();
        if (!materialIdsText.isEmpty() && !"all".equalsIgnoreCase(materialIdsText)) {
            List<Long> ids = parseIds(materialIdsText);
            if (ids.isEmpty()) {
                throw new BusinessException("油墨原料盘点物料参数无效");
            }
            requireInkMaterialIds(ids);
            return;
        }
        List<Long> inkIds = inkMaterialIds(true);
        if (inkIds.isEmpty()) {
            throw new BusinessException("没有可盘点的油墨原料（materialMeta=INK）");
        }
        params.put("materialIds", inkIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
    }

    /** 校验盘点单属于油墨原料范围（WH-RAW，且明细物料为 INK）。 */
    public void requireInkStocktake(StocktakeVO detail) {
        if (detail == null) {
            throw new BusinessException("盘点单不存在");
        }
        if (!Objects.equals(detail.getWarehouseId(), inkWarehouseId())) {
            throw new BusinessException("该盘点单不在 " + INK_WAREHOUSE_CODE + " 原料仓范围，不能通过油墨原料入口操作");
        }
        List<StocktakeItemVO> items = detail.getItems();
        if (items != null) {
            for (StocktakeItemVO item : items) {
                if (item == null) {
                    continue;
                }
                if (item.getMaterialId() == null) {
                    throw new BusinessException("盘点明细缺少油墨原料物料身份");
                }
                requireInkMaterial(item.getMaterialId());
            }
        }
    }

    private Long parseLong(Object value, String field) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Long.valueOf(text);
        } catch (NumberFormatException ex) {
            throw new BusinessException(BusinessExceptionEnum.INVALID_PARAM, field + " 格式错误：" + value);
        }
    }

    private List<Long> parseIds(String text) {
        List<Long> ids = new ArrayList<>();
        for (String part : text.split(",")) {
            String trimmed = part == null ? "" : part.trim();
            if (!trimmed.isEmpty()) {
                ids.add(parseLong(trimmed, "materialIds"));
            }
        }
        return ids;
    }
}
