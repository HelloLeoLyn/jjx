package com.jjx.engineering.printing.ink;

import com.fasterxml.jackson.databind.JsonNode;
import com.jjx.common.enums.StatusEnum;
import com.jjx.common.exception.BusinessException;
import com.jjx.common.util.UnitCodes;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.service.InventoryOutboundService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * dev-20261216-008：调配保存自动扣原料。
 *
 * <p>口径（Owner 已定）：原料库存底层与库存模块同一套表和逻辑，入口在油墨管理；
 * 只用油墨仓 WH-INK、只操作 materialMeta=INK 的物料、按克（G）扣减；
 * 原料入库仍走采购收货，油墨管理不做入库。</p>
 *
 * <p>扣减方式：生成来源为调配单的原料出库单，再调用现有
 * {@link InventoryOutboundService#confirm}（FIFO + InventoryStockMutationService.applyDelta 唯一写入口），
 * 不直接 UPDATE 余额、不写第二份流水。调用方（InkBatchService.create）与本服务在同一事务内执行，
 * 任一校验/扣减失败都整单回滚。幂等键：source_type=ink_batch + source_id=调配单ID。</p>
 */
@Service
@RequiredArgsConstructor
public class InkRawStockService {
    /** 原料出库单来源类型：对齐库存既有 source_type 机制，登记为调配单。 */
    public static final String SOURCE_TYPE = "ink_batch";
    /** 与库存出库类型体系区分，避免被当作生产领料/打样领料处理。 */
    public static final String OUTBOUND_TYPE = "ink_raw";
    public static final String GRAM_UNIT = "G";

    private final InkBatchQuery query;
    private final InventoryOutboundService outboundService;

    /** 调配单是否已生成原料出库单（用于禁止已扣料后再改配方）。 */
    public boolean hasDeducted(long batchId) {
        return query.findRawOutbound(SOURCE_TYPE, batchId) != null;
    }

    /**
     * 撤销调配前校验：原料出库单存在、已完成扣减且未被红冲；返回原出库单ID。
     * 任一不满足都拒绝撤销（报废不退回原料，仍可继续使用）。
     */
    public long requireReversible(long batchId) {
        var existing = query.findRawOutbound(SOURCE_TYPE, batchId);
        if (existing == null) throw new BusinessException("该调配单没有原料出库单，不能撤销调配");
        if (InventoryOrderStatusEnum.CANCELLED.getValue().equals(existing.orderStatus()))
            throw new BusinessException("原料出库单已取消，不能撤销调配");
        if (!InventoryOrderStatusEnum.COMPLETED.getValue().equals(existing.orderStatus()))
            throw new BusinessException("原料出库单尚未完成扣减，不能撤销调配");
        if (query.hasRawOutboundReversal(existing.outboundId()))
            throw new BusinessException("原料出库单已红冲，不能重复撤销调配");
        return existing.outboundId();
    }

    /**
     * 撤销调配：同一事务内红冲原料出库单——退回原批次/库位、写红冲流水，原单与原流水保留。
     * 出库红冲复用 {@link InventoryOutboundService#reverse}，不删除/修改原出库单与原始流水。
     */
    @Transactional(rollbackFor = Exception.class)
    public long reverse(long batchId, String reason) {
        long outboundId = requireReversible(batchId);
        return outboundService.reverse(outboundId, reason);
    }

    /**
     * 同一事务内：校验 WH-INK 的 INK 原料可用量 → 生成来源为调配单的原料出库单 → 走现有出库确认扣减。
     * 任一原料不足或扣减失败都抛异常，由调用方事务整单回滚；重试命中同一张已完成出库单时不重复扣减。
     */
    @Transactional(rollbackFor = Exception.class)
    public void deduct(long batchId, String batchNo, JsonNode materials) {
        var existing = query.findRawOutbound(SOURCE_TYPE, batchId);
        if (existing != null) {
            if (InventoryOrderStatusEnum.COMPLETED.getValue().equals(existing.orderStatus())) return;
            if (InventoryOrderStatusEnum.PENDING.getValue().equals(existing.orderStatus())
                    || InventoryOrderStatusEnum.APPROVED.getValue().equals(existing.orderStatus())) {
                confirmAndVerify(existing.outboundId());
                return;
            }
            throw new BusinessException("调配单对应的原料出库单状态异常，不能重复扣减，请人工核查");
        }
        var required = aggregate(materials);
        var materialsById = query.rawMaterials(required.keySet());
        for (var entry : required.entrySet()) {
            var profile = materialsById.get(entry.getKey());
            if (profile == null || !StatusEnum.NORMAL.getCode().equals(profile.status()))
                throw new BusinessException("原料物料不存在或已停用，请重新选择");
            if (!"INK".equalsIgnoreCase(profile.materialMeta()))
                throw new BusinessException("原料[" + profile.materialName() + "]不是油墨原料（materialMeta 须为 INK），不能从油墨仓扣减");
            requireGram(profile.unit(), "原料[" + profile.materialName() + "]");
        }
        var itemsById = query.inventoryItemsByMaterial(required.keySet());
        for (var entry : required.entrySet()) {
            var profile = materialsById.get(entry.getKey());
            var item = itemsById.get(entry.getKey());
            if (item != null) requireGram(item.unit(), "原料[" + profile.materialName() + "]的库存物品");
        }
        long warehouseId = query.rawWarehouseId();
        var itemIds = itemsById.values().stream().map(InkBatchQuery.RawInventoryItem::inventoryItemId).toList();
        var available = query.availableByInventoryItem(warehouseId, itemIds);
        var outside = query.availableOutsideWarehouse(warehouseId, itemIds);
        var shortages = new ArrayList<String>();
        for (var entry : required.entrySet()) {
            long materialId = entry.getKey();
            var profile = materialsById.get(materialId);
            var item = itemsById.get(materialId);
            BigDecimal need = entry.getValue();
            BigDecimal have = item == null ? BigDecimal.ZERO : available.getOrDefault(item.inventoryItemId(), BigDecimal.ZERO);
            if (item != null) {
                BigDecimal elsewhere = outside.getOrDefault(item.inventoryItemId(), BigDecimal.ZERO);
                if (elsewhere.signum() > 0) {
                    throw new BusinessException("原料[" + profile.materialName() + "]在 WH-INK 以外的仓库仍有可用库存 "
                            + grams(elsewhere) + " g，调配单只从油墨仓 WH-INK 扣减，请先归集到 WH-INK");
                }
            }
            if (have.compareTo(need) < 0) {
                shortages.add(profile.materialName() + "（" + profile.materialCode() + "）缺 " + grams(need.subtract(have))
                        + " g（需 " + grams(need) + " g，WH-INK 可用 " + grams(have) + " g）");
            }
        }
        if (!shortages.isEmpty())
            throw new BusinessException("原料库存不足：" + String.join("；", shortages));

        var items = new ArrayList<Map<String, Object>>();
        for (var entry : required.entrySet()) {
            long materialId = entry.getKey();
            var profile = materialsById.get(materialId);
            var item = itemsById.get(materialId);
            Map<String, Object> row = new HashMap<>();
            row.put("inventoryItemId", item.inventoryItemId());
            row.put("materialId", materialId);
            row.put("materialCode", profile.materialCode());
            row.put("materialName", profile.materialName());
            row.put("unit", GRAM_UNIT);
            row.put("quantity", entry.getValue());
            row.put("remark", "油墨调配单 " + batchNo + " 自动扣料");
            items.add(row);
        }
        var params = new HashMap<String, Object>();
        params.put("outboundType", OUTBOUND_TYPE);
        params.put("sourceType", SOURCE_TYPE);
        params.put("sourceId", batchId);
        params.put("sourceNo", batchNo);
        params.put("warehouseId", warehouseId);
        params.put("items", items);
        long outboundId = outboundService.create(params);
        confirmAndVerify(outboundId);
    }

    private void confirmAndVerify(long outboundId) {
        boolean confirmed;
        try {
            confirmed = outboundService.confirm(outboundId, SecurityUtils.getUserId(), SecurityUtils.getUsername());
        } catch (BusinessException error) {
            if (error.getMessage() != null && error.getMessage().contains("库存不足"))
                throw new BusinessException("原料库存不足：" + error.getMessage());
            throw error;
        }
        if (!confirmed) throw new BusinessException("原料出库确认失败，调配单未保存");
        long warehouseId = query.rawWarehouseId();
        if (query.countTransactionsOutsideWarehouse(SOURCE_TYPE, outboundId, warehouseId) > 0)
            throw new BusinessException("原料出库扣减超出油墨仓 WH-INK，调配单已回滚");
    }

    /** 按物料汇总克数；同一原料出现多行时合并扣减，但明细行仍按原配方保留。 */
    private static Map<Long, BigDecimal> aggregate(JsonNode materials) {
        if (materials == null || !materials.isArray() || materials.isEmpty())
            throw new BusinessException("配方须有原料才能扣减原料库存");
        var required = new LinkedHashMap<Long, BigDecimal>();
        for (JsonNode row : materials) {
            if (row == null || !row.isObject() || !row.hasNonNull("materialId") || row.path("materialId").asLong() <= 0)
                throw new BusinessException("原料明细必须选择物料（materialId 必填）后才能扣减原料库存");
            BigDecimal weight = row.path("weight").isNumber() ? row.path("weight").decimalValue() : null;
            if (weight == null || weight.signum() <= 0)
                throw new BusinessException("原料重量须大于0，单位克");
            required.merge(row.path("materialId").asLong(), weight, BigDecimal::add);
        }
        return required;
    }

    /** 单位口径统一收口：当前只接受克（G）；未来若支持 KG 等换算，在此扩展并保留校验提示。 */
    private static void requireGram(String unit, String label) {
        if (!GRAM_UNIT.equals(UnitCodes.normalize(unit)))
            throw new BusinessException(label + "单位为" + (unit == null || unit.isBlank() ? "空" : unit)
                    + "，调配仅支持按克（G）扣减；请先统一物料基本单位与库存单位");
    }

    private static String grams(BigDecimal value) {
        return value.setScale(3, RoundingMode.HALF_UP).toPlainString();
    }
}