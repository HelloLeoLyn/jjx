package com.jjx.inventory.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryInboundItem;
import com.jjx.inventory.domain.InventoryInboundOrder;
import com.jjx.inventory.domain.InventoryMaterial;
import com.jjx.inventory.enums.InventoryItemTypeEnum;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.mapper.InventoryInboundItemMapper;
import com.jjx.inventory.mapper.InventoryInboundOrderMapper;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.master.SemiFinishedMaterialService;
import com.jjx.inventory.service.InventoryItemService;
import com.jjx.production.domain.entity.ProductionOrder;
import com.jjx.production.mapper.ProductionOrderMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 半成品入库（dev-20261213-025）。
 *
 * <p>工单是产品级，半成品不是工单产出，只能由人在停工/完工时按「项目集合」登记：
 * 勾选的项目即半成品身份，档案不存在则自动建档；数量不校验工单累计合格上限（已定口径）。
 * 生成的是「待确认入库」单，仓库确认选库位后才过账。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SemiFinishedInboundService {

    /** 允许办半成品入库的工单状态：进行中(6)、已暂停(7)、已完成(8)。 */
    private static final Set<Integer> ALLOWED_ORDER_STATUS = Set.of(6, 7, 8);

    private final ProductionOrderMapper productionOrderMapper;
    private final InventoryInboundOrderMapper inboundOrderMapper;
    private final InventoryInboundItemMapper inboundItemMapper;
    private final InventoryMaterialMapper materialMapper;
    private final InventoryItemService inventoryItemService;
    private final SemiFinishedMaterialService semiFinishedMaterialService;

    @Transactional(rollbackFor = Exception.class)
    public Long createFromProduction(Long orderId, List<Long> processIds, BigDecimal quantity, String remark) {
        ProductionOrder order = orderId == null ? null : productionOrderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException("工单不存在，无法办理半成品入库");
        }
        if (!ALLOWED_ORDER_STATUS.contains(order.getOrderStatus())) {
            throw new BusinessException("只有进行中/已暂停/已完成的工单可以办半成品入库（当前状态："
                    + order.getOrderStatus() + "）");
        }
        if (quantity == null || quantity.signum() <= 0) {
            throw new BusinessException("入库数量必须大于 0");
        }
        if (order.getProductId() == null) {
            throw new BusinessException("工单未绑定机种，无法建立半成品档案");
        }

        SemiFinishedMaterialService.EnsureResult material =
                semiFinishedMaterialService.ensure(order.getProductId(), processIds);
        InventoryMaterial materialRow = materialMapper.selectById(material.materialId());
        if (materialRow == null) {
            throw new BusinessException("半成品档案不存在：" + material.materialCode());
        }
        if (materialRow.getDefaultWarehouseId() == null) {
            throw new BusinessException("半成品[" + material.materialCode()
                    + "]未设置默认仓，请先在半成品档案上选择半成品仓");
        }

        String inboundNo = nextInboundNo(order.getOrderNo());
        InventoryInboundOrder inbound = new InventoryInboundOrder();
        inbound.setInboundNo(inboundNo);
        inbound.setInboundType("production");
        inbound.setSourceType("PRODUCTION");
        inbound.setSourceId(order.getOrderId());
        inbound.setSourceNo(order.getOrderNo());
        inbound.setTraceId(order.getTraceId());
        inbound.setInboundDate(LocalDate.now());
        inbound.setWarehouseId(materialRow.getDefaultWarehouseId());
        inbound.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        inbound.setTotalQuantity(quantity);
        inbound.setRemark(remark == null || remark.isBlank()
                ? "半成品入库：" + material.materialName()
                : "半成品入库：" + material.materialName() + "；" + remark.trim());
        inboundOrderMapper.insert(inbound);

        InventoryInboundItem item = new InventoryInboundItem();
        item.setInboundId(inbound.getInboundId());
        item.setInventoryItemId(inventoryItemService.ensure(
                InventoryItemTypeEnum.MATERIAL, materialRow.getMaterialId(),
                materialRow.getMaterialCode(), materialRow.getMaterialName(), null,
                materialRow.getUnit() == null ? "PCS" : materialRow.getUnit()).getInventoryItemId());
        item.setMaterialId(materialRow.getMaterialId());
        item.setMaterialCode(materialRow.getMaterialCode());
        item.setMaterialName(materialRow.getMaterialName());
        item.setSpecification(materialRow.getSpecification());
        item.setUnit(materialRow.getUnit() == null ? "PCS" : materialRow.getUnit());
        item.setQuantity(quantity);
        item.setBatchNo("BATCH-" + order.getOrderNo() + "-" + inboundNo.substring(inboundNo.lastIndexOf("-SF") + 1));
        item.setSortOrder(1);
        inboundItemMapper.insert(item);

        log.info("半成品入库单已生成: inboundNo={}, orderNo={}, material={}, qty={}",
                inboundNo, order.getOrderNo(), materialRow.getMaterialCode(), quantity);
        return inbound.getInboundId();
    }

    /** 同一工单的序号：<工单号>-SF01、SF02…（不依赖单号全库递增，避免并发抢号）。 */
    private String nextInboundNo(String orderNo) {
        String prefix = orderNo + "-SF";
        long used = inboundOrderMapper.selectCount(new LambdaQueryWrapper<InventoryInboundOrder>()
                .likeRight(InventoryInboundOrder::getInboundNo, prefix));
        return prefix + String.format("%02d", used + 1);
    }
}
