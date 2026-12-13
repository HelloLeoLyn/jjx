package com.jjx.inventory.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jjx.inventory.domain.InventoryItem;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.domain.InventoryMaterialCategory;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.domain.InventoryStorageLocation;
import com.jjx.inventory.domain.InventoryTransaction;
import com.jjx.inventory.dto.vo.SemiBatchRowVO;
import com.jjx.inventory.dto.vo.SemiLedgerRowVO;
import com.jjx.inventory.mapper.InventoryItemMapper;
import com.jjx.inventory.mapper.InventoryMaterialCategoryMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import com.jjx.inventory.mapper.InventoryStorageLocationMapper;
import com.jjx.inventory.mapper.InventoryTransactionMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 半成品台账（dev-20261213-026）。
 *
 * <p>不新建台账表：结存取库存行、收发取流水，期初 = 结存 − 收 + 发。
 * 全部单表查询后在内存组装，避免跨聚合 JOIN。</p>
 */
@Service
@RequiredArgsConstructor
public class SemiLedgerQueryService {

    private static final String SEMI_ROOT = "SEMI";
    private static final String ITEM_TYPE_MATERIAL = "MATERIAL";

    private final InventoryMaterialCategoryMapper categoryMapper;
    private final InventoryMaterialMapper materialMapper;
    private final InventoryItemMapper itemMapper;
    private final InventoryStockItemMapper stockItemMapper;
    private final InventoryTransactionMapper transactionMapper;
    private final InventoryStorageLocationMapper locationMapper;
    private final com.jjx.product.mapper.ProductMapper productMapper;

    public List<SemiLedgerRowVO> ledger(LocalDate start, LocalDate end, String keyword) {
        LocalDate from = start == null ? LocalDate.now().withDayOfMonth(1) : start;
        LocalDate to = end == null ? LocalDate.now() : end;
        if (to.isBefore(from)) {
            LocalDate swap = from;
            from = to;
            to = swap;
        }

        List<InventoryMaterial> materials = semiMaterials(keyword);
        if (materials.isEmpty()) {
            return List.of();
        }
        Map<Long, InventoryMaterial> materialById = materials.stream()
                .collect(Collectors.toMap(InventoryMaterial::getMaterialId, Function.identity(), (a, b) -> a));
        List<InventoryItem> items = itemMapper.selectList(new LambdaQueryWrapper<InventoryItem>()
                .eq(InventoryItem::getItemType, ITEM_TYPE_MATERIAL)
                .in(InventoryItem::getSourceId, materialById.keySet()));
        if (items.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> itemToMaterial = new HashMap<>();
        for (InventoryItem item : items) {
            itemToMaterial.put(item.getInventoryItemId(), item.getSourceId());
        }
        Set<Long> itemIds = itemToMaterial.keySet();

        Map<Long, BigDecimal> closingByItem = new HashMap<>();
        Map<Long, LocalDateTime> lastStockTime = new HashMap<>();
        for (InventoryStockItem stock : stockItemMapper.selectList(new LambdaQueryWrapper<InventoryStockItem>()
                .in(InventoryStockItem::getInventoryItemId, itemIds)
                .eq(InventoryStockItem::getStatus, 1))) {
            closingByItem.merge(stock.getInventoryItemId(),
                    stock.getQuantity() == null ? BigDecimal.ZERO : stock.getQuantity(), BigDecimal::add);
            LocalDateTime time = stock.getLastInboundTime() != null ? stock.getLastInboundTime() : stock.getCreateTime();
            if (time != null) {
                lastStockTime.merge(stock.getInventoryItemId(), time,
                        (a, b) -> a.isAfter(b) ? a : b);
            }
        }

        Map<Long, BigDecimal> inboundByItem = new HashMap<>();
        Map<Long, BigDecimal> outboundByItem = new HashMap<>();
        Map<Long, LocalDateTime> lastTxTime = new HashMap<>();
        for (InventoryTransaction tx : transactionMapper.selectList(new LambdaQueryWrapper<InventoryTransaction>()
                .in(InventoryTransaction::getInventoryItemId, itemIds)
                .ge(InventoryTransaction::getTransactionTime, from.atStartOfDay())
                .lt(InventoryTransaction::getTransactionTime, to.plusDays(1).atStartOfDay()))) {
            BigDecimal qty = tx.getQuantity() == null ? BigDecimal.ZERO : tx.getQuantity();
            if (qty.signum() >= 0) {
                inboundByItem.merge(tx.getInventoryItemId(), qty, BigDecimal::add);
            } else {
                outboundByItem.merge(tx.getInventoryItemId(), qty.negate(), BigDecimal::add);
            }
            if (tx.getTransactionTime() != null) {
                lastTxTime.merge(tx.getInventoryItemId(), tx.getTransactionTime(),
                        (a, b) -> a.isAfter(b) ? a : b);
            }
        }

        Map<Long, com.jjx.product.domain.entity.Product> products = productsOf(materials);
        Map<Long, SemiLedgerRowVO> byMaterial = new HashMap<>();
        for (InventoryItem item : items) {
            Long materialId = itemToMaterial.get(item.getInventoryItemId());
            InventoryMaterial material = materialById.get(materialId);
            if (material == null) {
                continue;
            }
            SemiLedgerRowVO row = byMaterial.get(materialId);
            if (row == null) {
                row = new SemiLedgerRowVO();
                row.setMaterialId(materialId);
                row.setMaterialCode(material.getMaterialCode());
                row.setMaterialName(material.getMaterialName());
                row.setUnit(material.getUnit());
                com.jjx.product.domain.entity.Product product =
                        material.getProductId() == null ? null : products.get(material.getProductId());
                row.setProductCode(product == null ? null : product.getProductCode());
                row.setProductName(product == null ? null : product.getProductName());
                row.setOpening(BigDecimal.ZERO);
                row.setInboundQuantity(BigDecimal.ZERO);
                row.setOutboundQuantity(BigDecimal.ZERO);
                row.setClosing(BigDecimal.ZERO);
                byMaterial.put(materialId, row);
            }
            row.setClosing(row.getClosing().add(closingByItem.getOrDefault(item.getInventoryItemId(), BigDecimal.ZERO)));
            row.setInboundQuantity(row.getInboundQuantity()
                    .add(inboundByItem.getOrDefault(item.getInventoryItemId(), BigDecimal.ZERO)));
            row.setOutboundQuantity(row.getOutboundQuantity()
                    .add(outboundByItem.getOrDefault(item.getInventoryItemId(), BigDecimal.ZERO)));
            LocalDateTime last = lastTxTime.get(item.getInventoryItemId());
            if (last == null) {
                last = lastStockTime.get(item.getInventoryItemId());
            }
            if (last != null && (row.getLastMovementTime() == null || last.isAfter(row.getLastMovementTime()))) {
                row.setLastMovementTime(last);
            }
        }

        List<SemiLedgerRowVO> rows = new ArrayList<>(byMaterial.values());
        for (SemiLedgerRowVO row : rows) {
            // 期初 = 结存 − 收 + 发（结存 = 期初 + 收 − 发）
            row.setOpening(row.getClosing().subtract(row.getInboundQuantity()).add(row.getOutboundQuantity()));
        }
        rows.sort((a, b) -> {
            String ka = (a.getProductCode() == null ? "" : a.getProductCode()) + a.getMaterialCode();
            String kb = (b.getProductCode() == null ? "" : b.getProductCode()) + b.getMaterialCode();
            return ka.compareTo(kb);
        });
        return rows;
    }

    public List<SemiBatchRowVO> batches(Long materialId) {
        if (materialId == null) {
            return List.of();
        }
        List<InventoryItem> items = itemMapper.selectList(new LambdaQueryWrapper<InventoryItem>()
                .eq(InventoryItem::getItemType, ITEM_TYPE_MATERIAL)
                .eq(InventoryItem::getSourceId, materialId));
        if (items.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> itemToMaterial = new HashMap<>();
        for (InventoryItem item : items) {
            itemToMaterial.put(item.getInventoryItemId(), item.getSourceId());
        }
        Set<Long> itemIds = itemToMaterial.keySet();
        List<InventoryStockItem> stocks = stockItemMapper.selectList(new LambdaQueryWrapper<InventoryStockItem>()
                .in(InventoryStockItem::getInventoryItemId, itemIds)
                .eq(InventoryStockItem::getStatus, 1)
                .gt(InventoryStockItem::getQuantity, BigDecimal.ZERO)
                .orderByAsc(InventoryStockItem::getLastInboundTime));
        if (stocks.isEmpty()) {
            return List.of();
        }
        Set<Long> locationIds = stocks.stream().map(InventoryStockItem::getLocationId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, String> locationNames = new HashMap<>();
        if (!locationIds.isEmpty()) {
            for (InventoryStorageLocation location : locationMapper.selectBatchIds(locationIds)) {
                locationNames.put(location.getLocationId(),
                        location.getLocationName() == null ? location.getLocationCode() : location.getLocationName());
            }
        }
        return toBatchRows(stocks, itemToMaterial, Map.of());
    }

    /**
     * 超龄批次（dev-20261213-034）：库龄达到阈值仍有余量的半成品批次，按库龄倒序。
     * 只读派生，不写预警表；阈值默认 180 天。
     */
    public List<SemiBatchRowVO> agedBatches(Integer days) {
        int threshold = days == null || days <= 0 ? 180 : days;
        LocalDateTime cutoff = LocalDate.now().minusDays(threshold).atStartOfDay();
        List<InventoryMaterial> materials = semiMaterials(null);
        if (materials.isEmpty()) {
            return List.of();
        }
        Map<Long, InventoryMaterial> materialById = materials.stream()
                .collect(Collectors.toMap(InventoryMaterial::getMaterialId, Function.identity(), (a, b) -> a));
        List<InventoryItem> items = itemMapper.selectList(new LambdaQueryWrapper<InventoryItem>()
                .eq(InventoryItem::getItemType, ITEM_TYPE_MATERIAL)
                .in(InventoryItem::getSourceId, materialById.keySet()));
        if (items.isEmpty()) {
            return List.of();
        }
        Map<Long, Long> itemToMaterial = new HashMap<>();
        for (InventoryItem item : items) {
            itemToMaterial.put(item.getInventoryItemId(), item.getSourceId());
        }
        List<InventoryStockItem> stocks = stockItemMapper.selectList(new LambdaQueryWrapper<InventoryStockItem>()
                .in(InventoryStockItem::getInventoryItemId, itemToMaterial.keySet())
                .eq(InventoryStockItem::getStatus, 1)
                .gt(InventoryStockItem::getQuantity, BigDecimal.ZERO));
        List<SemiBatchRowVO> rows = toBatchRows(stocks.stream()
                .filter(s -> {
                    LocalDateTime base = s.getLastInboundTime() != null ? s.getLastInboundTime() : s.getCreateTime();
                    return base != null && base.isBefore(cutoff);
                }).toList(), itemToMaterial, materialById);
        rows.sort((a, b) -> Long.compare(
                b.getAgeDays() == null ? -1 : b.getAgeDays(),
                a.getAgeDays() == null ? -1 : a.getAgeDays()));
        return rows;
    }

    /** SEMI 分类根及其子类下的启用物料；keyword 过滤编码/名称。 */
    private List<InventoryMaterial> semiMaterials(String keyword) {
        List<InventoryMaterialCategory> categories = categoryMapper.selectList(
                new LambdaQueryWrapper<InventoryMaterialCategory>()
                        .likeRight(InventoryMaterialCategory::getCategoryPath, SEMI_ROOT));
        Set<Long> categoryIds = categories.stream().map(InventoryMaterialCategory::getCategoryId)
                .collect(Collectors.toSet());
        if (categoryIds.isEmpty()) {
            return List.of();
        }
        LambdaQueryWrapper<InventoryMaterial> query = new LambdaQueryWrapper<InventoryMaterial>()
                .in(InventoryMaterial::getCategoryId, categoryIds)
                .eq(InventoryMaterial::getStatus, 1);
        if (keyword != null && !keyword.isBlank()) {
            String like = keyword.trim();
            query.and(w -> w.like(InventoryMaterial::getMaterialCode, like)
                    .or().like(InventoryMaterial::getMaterialName, like));
        }
        return materialMapper.selectList(query);
    }

    /** 批次行组装：库位名 + 库龄；带物料信息时一并填入（超龄列表用）。 */
    private List<SemiBatchRowVO> toBatchRows(List<InventoryStockItem> stocks,
                                             Map<Long, Long> itemToMaterial,
                                             Map<Long, InventoryMaterial> materialById) {
        if (stocks.isEmpty()) {
            return List.of();
        }
        Set<Long> locationIds = stocks.stream().map(InventoryStockItem::getLocationId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, String> locationNames = new HashMap<>();
        if (!locationIds.isEmpty()) {
            for (InventoryStorageLocation location : locationMapper.selectBatchIds(locationIds)) {
                locationNames.put(location.getLocationId(),
                        location.getLocationName() == null ? location.getLocationCode() : location.getLocationName());
            }
        }
        List<SemiBatchRowVO> rows = new ArrayList<>();
        for (InventoryStockItem stock : stocks) {
            SemiBatchRowVO row = new SemiBatchRowVO();
            Long materialId = itemToMaterial.get(stock.getInventoryItemId());
            row.setMaterialId(materialId);
            InventoryMaterial material = materialId == null ? null : materialById.get(materialId);
            if (material != null) {
                row.setMaterialCode(material.getMaterialCode());
                row.setMaterialName(material.getMaterialName());
            }
            row.setBatchNo(stock.getBatchNo());
            row.setWarehouseId(stock.getWarehouseId());
            row.setLocationId(stock.getLocationId());
            row.setLocationName(stock.getLocationId() == null ? null : locationNames.get(stock.getLocationId()));
            row.setQuantity(stock.getQuantity());
            LocalDateTime base = stock.getLastInboundTime() != null ? stock.getLastInboundTime() : stock.getCreateTime();
            row.setLastInboundTime(base);
            row.setAgeDays(base == null ? null : ChronoUnit.DAYS.between(base.toLocalDate(), LocalDate.now()));
            rows.add(row);
        }
        return rows;
    }

    private Map<Long, com.jjx.product.domain.entity.Product> productsOf(Collection<InventoryMaterial> materials) {
        Set<Long> productIds = materials.stream().map(InventoryMaterial::getProductId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (productIds.isEmpty()) {
            return Map.of();
        }
        return productMapper.selectBatchIds(productIds).stream()
                .collect(Collectors.toMap(com.jjx.product.domain.entity.Product::getProductId,
                        Function.identity(), (a, b) -> a));
    }
}
