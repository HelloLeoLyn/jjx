package com.jjx.inventory.master;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.enums.StatusEnum;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryMaterialCategory;
import com.jjx.inventory.domain.InventoryWarehouse;
import com.jjx.inventory.mapper.InventoryMaterialCategoryMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import com.jjx.product.domain.entity.Product;
import com.jjx.product.domain.entity.ProductStandardProcess;
import com.jjx.product.mapper.ProductMapper;
import com.jjx.product.mapper.ProductStandardProcessMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 半成品档案自动建档（dev-20261213-021）。
 *
 * <p>半成品 = 机种 + 项目集合；建档键是生成的编码，同一组合永远命中同一条档案。
 * 项目集合不同就是不同的半成品，允许同机种多条并存，不做版本。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SemiFinishedMaterialService {

    /** 语义同 material.class_source：显式指定分类，不是规则推断。 */
    private static final String CLASS_SOURCE_MANUAL = "MANUAL";
    private static final String SEMI_CATEGORY_CODE = "SEMI";
    private static final String DEFAULT_UNIT = "PCS";

    private final ProductMapper productMapper;
    private final ProductStandardProcessMapper processMapper;
    private final InventoryMaterialMapper materialMapper;
    private final InventoryMaterialCategoryMapper categoryMapper;
    private final InventoryWarehouseMapper warehouseMapper;

    /** 建档结果；created=false 表示命中已有档案（幂等复用）。 */
    public record EnsureResult(Long materialId, String materialCode, String materialName, boolean created) {
    }

    @Transactional(rollbackFor = Exception.class)
    public EnsureResult ensure(Long productId, List<Long> processIds) {
        Product product = productId == null ? null : productMapper.selectById(productId);
        if (product == null) {
            throw new BusinessException("机种不存在，无法建立半成品档案");
        }
        if (product.getProductCode() == null || product.getProductCode().isBlank()) {
            throw new BusinessException("机种[" + product.getProductId() + "]缺少机种号，无法生成半成品编码");
        }

        List<Long> ids = processIds == null ? List.of()
                : processIds.stream().filter(Objects::nonNull).distinct().sorted().toList();
        if (ids.isEmpty()) {
            throw new BusinessException("至少选择一个项目");
        }
        Map<Long, ProductStandardProcess> byId = new LinkedHashMap<>();
        for (ProductStandardProcess process : processMapper.selectBatchIds(ids)) {
            byId.put(process.getProcessId(), process);
        }
        for (Long id : ids) {
            ProductStandardProcess process = byId.get(id);
            if (process == null) {
                throw new BusinessException("项目不存在：" + id);
            }
            if (!Integer.valueOf(1).equals(process.getIsEnabled())) {
                throw new BusinessException("项目已停用：" + process.getProcessName());
            }
        }

        List<String> codes = ids.stream().map(id -> byId.get(id).getProcessCode()).toList();
        List<String> names = ids.stream().map(id -> byId.get(id).getProcessName()).toList();
        String materialCode = SemiFinishedCodeRule.code(product.getProductCode(), codes);
        String materialName = SemiFinishedCodeRule.name(product.getProductCode(), names);

        InventoryMaterial existing = materialMapper.selectOne(new LambdaQueryWrapper<InventoryMaterial>()
                .eq(InventoryMaterial::getMaterialCode, materialCode)
                .last("LIMIT 1"));
        if (existing != null) {
            if (!StatusEnum.NORMAL.getCode().equals(existing.getStatus())) {
                throw new BusinessException("半成品档案【" + existing.getMaterialCode() + "】已停用，请启用后再入库");
            }
            return new EnsureResult(existing.getMaterialId(), existing.getMaterialCode(),
                    existing.getMaterialName(), false);
        }

        InventoryMaterialCategory semi = categoryMapper.selectOne(new LambdaQueryWrapper<InventoryMaterialCategory>()
                .eq(InventoryMaterialCategory::getCategoryCode, SEMI_CATEGORY_CODE)
                .last("LIMIT 1"));
        if (semi == null) {
            throw new BusinessException("缺少 SEMI（半成品）根分类，无法自动建档");
        }

        InventoryMaterial material = new InventoryMaterial();
        material.setProductId(product.getProductId());
        material.setMaterialCode(materialCode);
        material.setMaterialName(materialName);
        material.setCategoryId(semi.getCategoryId());
        // 显式指定分类（不是规则推断），后续自动归类不覆盖。
        material.setClassSource(CLASS_SOURCE_MANUAL);
        material.setClassConfirmed(true);
        material.setUnit(DEFAULT_UNIT);
        material.setBatchControl(true);
        material.setStatus(StatusEnum.NORMAL.getCode());
        material.setDefaultWarehouseId(semiWarehouseId());
        materialMapper.insert(material);

        log.info("半成品档案自动建档: code={}, name={}, productId={}, projects={}",
                materialCode, materialName, product.getProductId(), ids);
        return new EnsureResult(material.getMaterialId(), materialCode, materialName, true);
    }

    /**
     * 半成品仓：仓库类型标准未定前，按名称识别「含“半成品”的启用仓」取最小 id；
     * 识别不到则留空，由入库时的人工选择兜底（dev-20261213-020 定的预留口径）。
     */
    private Long semiWarehouseId() {
        List<InventoryWarehouse> warehouses = warehouseMapper.selectList(new LambdaQueryWrapper<InventoryWarehouse>()
                .eq(InventoryWarehouse::getStatus, String.valueOf(StatusEnum.NORMAL.getCode()))
                .like(InventoryWarehouse::getWarehouseName, "半成品")
                .orderByAsc(InventoryWarehouse::getWarehouseId));
        return warehouses.isEmpty() ? null : warehouses.get(0).getWarehouseId();
    }
}
