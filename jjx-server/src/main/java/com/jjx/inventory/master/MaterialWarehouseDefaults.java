package com.jjx.inventory.master;

import com.jjx.common.enums.StatusEnum;
import com.jjx.inventory.domain.InventoryWarehouse;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/** 新档案的默认仓库建议；显式选择和历史档案由调用方保留。 */
@Service
@RequiredArgsConstructor
public class MaterialWarehouseDefaults {
    private final InventoryWarehouseMapper warehouses;

    public Long resolve(MaterialMasterCatalog.Configuration configuration) {
        if (configuration == null) return null;
        var category = configuration.category();
        boolean inkBranch = configuration.path().stream()
                .anyMatch(node -> "RAW_INK".equals(node.categoryCode()));
        String type = category.materialType();
        String code;
        if (inkBranch || Objects.equals(type, MaterialMasterCatalog.ROOT_TYPES.get("RAW_INK"))) code = "WH-INK";
        else if (Objects.equals(type, MaterialMasterCatalog.ROOT_TYPES.get("RAW"))) code = "WH-RAW";
        else if (Objects.equals(type, MaterialMasterCatalog.ROOT_TYPES.get("SEMI"))) code = "WH-SEMI";
        else if (Objects.equals(type, MaterialMasterCatalog.ROOT_TYPES.get("FINISHED"))) code = "WH-FG";
        else return null;
        // 复用仓库聚合的既有单表读接口，不选择停用仓库或名称相似的其它仓库。
        List<Long> matches = warehouses.selectAllEnabled().stream()
                .filter(row -> code.equals(row.getWarehouseCode()))
                .filter(row -> StatusEnum.NORMAL.getCode().toString().equals(row.getStatus()))
                .map(InventoryWarehouse::getWarehouseId).filter(Objects::nonNull).distinct().toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }
}
