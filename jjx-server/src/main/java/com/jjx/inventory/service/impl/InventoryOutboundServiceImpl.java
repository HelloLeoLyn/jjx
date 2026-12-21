package com.jjx.inventory.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.jjx.inventory.domain.InventoryOutboundItem;
import com.jjx.inventory.domain.InventoryWarehouse;
import com.jjx.inventory.dto.vo.OutboundItemVO;
import com.jjx.inventory.domain.InventoryOutboundOrder;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.domain.InventoryStorageLocation;
import com.jjx.inventory.domain.InventoryTransaction;
import com.jjx.inventory.dto.query.OutboundQueryDTO;
import com.jjx.inventory.dto.vo.OutboundVO;
import com.jjx.inventory.dto.vo.PickOrderPrintItemVO;
import com.jjx.inventory.dto.vo.PickOrderPrintVO;
import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.jjx.inventory.enums.OutboundTypeEnum;
import com.jjx.inventory.mapper.InventoryMaterialMapper;
import com.jjx.inventory.mapper.InventoryOutboundItemMapper;
import com.jjx.inventory.mapper.InventoryOutboundOrderMapper;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import com.jjx.inventory.mapper.InventoryStorageLocationMapper;
import com.jjx.inventory.mapper.InventoryStockMapper;
import com.jjx.inventory.mapper.InventoryTransactionMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import com.jjx.inventory.domain.InventoryStock;
import com.jjx.inventory.service.InventoryOutboundService;
import com.jjx.inventory.service.InventoryAlertService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Objects;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.annotation.Event;

/**
 * 出库服务实现类
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryOutboundServiceImpl extends ServiceImpl<InventoryOutboundOrderMapper, InventoryOutboundOrder>
        implements InventoryOutboundService {

    private final InventoryOutboundOrderMapper outboundOrderMapper;
    private final ProductionPickAllocationService pickAllocationService;
    /** 2026-09-21（dev-20260921-013）：库存事件改手写 payload。 */
    private final com.jjx.event.EventPublisher eventPublisher;
    private final InventoryOutboundItemMapper outboundItemMapper;
    private final InventoryStockItemMapper stockItemMapper;
    @org.springframework.beans.factory.annotation.Autowired
    private com.jjx.inventory.service.InventoryRollService rollService;
    private final InventoryStorageLocationMapper storageLocationMapper;
    private final InventoryStockMapper stockMapper;
    private final InventoryTransactionMapper transactionMapper;
    private final InventoryWarehouseMapper outboundWarehouseMapper;
    private final InventoryMaterialMapper materialMapper;
    private final com.jjx.production.mapper.ProductionOrderMapper productionOrderMapper;
    private final MaterialStockAllocationService materialAllocations;
    private final com.jjx.production.service.impl.ManufacturingRequirementAllocationService manufacturingAllocations;
    /** dev-20260924-002：报废补产在同一事务里生成补产任务（挂工单末道工序） */
    private final com.jjx.production.service.ProductionTaskService productionTaskService;
    private final JdbcTemplate jdbcTemplate;
    private final com.jjx.production.service.ProductionBomResolver productionBomResolver;
    private final com.jjx.product.mapper.EngineeringBomItemMapper productBomItemMapper;
    private final com.jjx.product.mapper.EngineeringBomMapper engineeringBomMapper;
    private final com.jjx.sales.mapper.OrderMapper salesOrderMapper;
    private final InventoryAlertService alertService;
    private final com.jjx.sales.mapper.SalesOrderProductMapper salesOrderProductMapper;
    private final InventoryAlertServiceImpl inventoryAlertService;

    // 打样领料（dev-20260929-023）
    private final com.jjx.sales.mapper.SalesSampleOrderMapper sampleOrderMapper;
    private final com.jjx.sales.mapper.SalesSampleBomMapper sampleBomMapper;
    /** 2026-09-21 dev-20260921-039：分批发货——按发货单明细出库。 */
    private final com.jjx.sales.mapper.SalesDeliveryMapper salesDeliveryMapper;
    private final com.jjx.sales.mapper.SalesDeliveryItemMapper salesDeliveryItemMapper;
    private final com.jjx.sales.service.SalesDeliveryWorkflowService deliveryWorkflow;
    private final com.jjx.inventory.service.OrderStockReserveService orderStockReserveService;
    private final com.jjx.inventory.service.InventoryItemService inventoryItemService;
    private final com.jjx.inventory.service.InventoryStockMutationService stockMutationService;
    private final com.jjx.framework.common.RedisSequenceService redisSequenceService;

    /**
     * 出库类事件统一发布（2026-09-21 dev-20260921-013 库存批）：
     * 手写 payload，bizNo 取出库单号（原注解 bizId 只能带内部 outboundId）。
     */
    private void publishOutboundEvent(String eventCode, Long outboundId) {
        InventoryOutboundOrder order = outboundId == null ? null : outboundOrderMapper.selectById(outboundId);
        java.util.Map<String, Object> payload = com.jjx.event.EventPublishSupport.payload(
                "inventory", outboundId, order == null ? null : order.getOutboundNo());
        if (order != null) {
            payload.put("outboundNo", order.getOutboundNo());
            payload.put("bizNo", order.getOutboundNo());
            payload.put("sourceNo", order.getSourceNo());
            payload.put("warehouseId", order.getWarehouseId());
        }
        com.jjx.event.EventPublishSupport.fireAfterCommit(eventPublisher, eventCode, payload);
    }

    @Override
    public IPage<OutboundVO> page(OutboundQueryDTO query) {
        LambdaQueryWrapper<InventoryOutboundOrder> wrapper = new LambdaQueryWrapper<>();
        if (query.getOutboundId() != null) wrapper.eq(InventoryOutboundOrder::getOutboundId, query.getOutboundId());
        if (query.getOutboundNo() != null && !query.getOutboundNo().isEmpty()) wrapper.like(InventoryOutboundOrder::getOutboundNo, query.getOutboundNo());
        if (query.getOutboundType() != null && !query.getOutboundType().isEmpty()) wrapper.eq(InventoryOutboundOrder::getOutboundType, query.getOutboundType());
        if (query.getWarehouseId() != null) wrapper.eq(InventoryOutboundOrder::getWarehouseId, query.getWarehouseId());
        if (query.getSourceType() != null && !query.getSourceType().isEmpty()) wrapper.eq(InventoryOutboundOrder::getSourceType, query.getSourceType());
        if (query.getSourceTypeNe() != null && !query.getSourceTypeNe().isEmpty()) wrapper.ne(InventoryOutboundOrder::getSourceType, query.getSourceTypeNe());
        if (query.getSourceNo() != null && !query.getSourceNo().isEmpty()) wrapper.like(InventoryOutboundOrder::getSourceNo, query.getSourceNo());
        // dev-20260923-025：补料来源筛选
        if (query.getSupplementReasonType() != null && !query.getSupplementReasonType().isEmpty()) {
            wrapper.eq(InventoryOutboundOrder::getSupplementReasonType, query.getSupplementReasonType());
        }
        if (query.getOrderStatus() != null && !query.getOrderStatus().isEmpty()) wrapper.eq(InventoryOutboundOrder::getOrderStatus, query.getOrderStatus());
        if (query.getApproveStatus() != null && !query.getApproveStatus().isEmpty()) wrapper.eq(InventoryOutboundOrder::getApproveStatus, query.getApproveStatus());
        if (query.getOutboundDateStart() != null) wrapper.ge(InventoryOutboundOrder::getOutboundDate, query.getOutboundDateStart());
        if (query.getOutboundDateEnd() != null) wrapper.le(InventoryOutboundOrder::getOutboundDate, query.getOutboundDateEnd());
        if (query.getCreateTimeStart() != null && !query.getCreateTimeStart().isEmpty()) wrapper.ge(InventoryOutboundOrder::getCreateTime, query.getCreateTimeStart());
        if (query.getCreateTimeEnd() != null && !query.getCreateTimeEnd().isEmpty()) wrapper.le(InventoryOutboundOrder::getCreateTime, query.getCreateTimeEnd());
        // 油墨原料范围：只保留明细全部属于 INK 物料的出库单（含明细物料缺失的行一律排除），不信任前端 warehouseId。
        if (query.getScopeMaterialMeta() != null && !query.getScopeMaterialMeta().isBlank()) {
            wrapper.apply("NOT EXISTS (SELECT 1 FROM inventory_outbound_item scope_oi "
                    + "LEFT JOIN inventory_material scope_m ON scope_m.material_id = scope_oi.material_id "
                    + "WHERE scope_oi.outbound_id = inventory_outbound_order.outbound_id "
                    + "AND (scope_m.material_meta IS NULL OR scope_m.material_meta <> {0}))",
                    query.getScopeMaterialMeta());
        }
        if (query.getOrderBy() != null && !query.getOrderBy().isEmpty()) {
            boolean isAsc = "asc".equalsIgnoreCase(query.getOrderDirection());
            switch (query.getOrderBy()) {
                case "outboundNo": wrapper.orderBy(true, isAsc, InventoryOutboundOrder::getOutboundNo); break;
                case "outboundDate": wrapper.orderBy(true, isAsc, InventoryOutboundOrder::getOutboundDate); break;
                case "createTime": wrapper.orderBy(true, isAsc, InventoryOutboundOrder::getCreateTime); break;
                case "totalAmount": wrapper.orderBy(true, isAsc, InventoryOutboundOrder::getTotalAmount); break;
                default: wrapper.orderByDesc(InventoryOutboundOrder::getCreateTime).orderByDesc(InventoryOutboundOrder::getOutboundId);
            }
        } else wrapper.orderByDesc(InventoryOutboundOrder::getCreateTime).orderByDesc(InventoryOutboundOrder::getOutboundId);

        Page<InventoryOutboundOrder> orderPage = new Page<>(query.getCurrent(), query.getSize());
        IPage<InventoryOutboundOrder> orderResult = outboundOrderMapper.selectPage(orderPage, wrapper);
        Page<OutboundVO> voPage = new Page<>(query.getCurrent(), query.getSize());
        voPage.setTotal(orderResult.getTotal());
        voPage.setPages(orderResult.getPages());
        voPage.setRecords(convertToVOList(orderResult.getRecords()));
        return voPage;
    }

/**
     * 2026-08-18：获取默认启用仓库，查不到时抛明确业务异常（原静默跳过导致 warehouse_id 为 NULL）
     */
    private InventoryWarehouse getDefaultWarehouseOrThrow() {
        try {
            InventoryWarehouse wh = outboundWarehouseMapper.selectOne(
                    new LambdaQueryWrapper<InventoryWarehouse>()
                            .eq(InventoryWarehouse::getStatus, 1)
                            .orderByAsc(InventoryWarehouse::getWarehouseId)
                            .last("LIMIT 1"));
            if (wh == null) {
                throw new BusinessException("未配置启用状态的仓库，请先在【库存→仓库管理】中启用仓库");
            }
            return wh;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("获取默认仓库失败: {}", e.getMessage());
            throw new BusinessException("获取默认仓库失败，请检查仓库配置");
        }
    }

    private void validateProductionWorkOrder(
            com.jjx.production.domain.entity.ProductionOrder productionOrder) {
        if (!productionOrder.isWorkOrder()) {
            throw new BusinessException("仅生产工单可生成或预览领料单，计划单请先转为工单");
        }
    }

    @Override
    public OutboundVO getDetail(Long outboundId) {
        InventoryOutboundOrder order = outboundOrderMapper.selectById(outboundId);
        if (order == null) {
            log.error("出库单不存在: outboundId={}", outboundId);
            return null;
        }
        OutboundVO vo = convertToVO(order);
        List<InventoryOutboundItem> items = outboundItemMapper.selectByOutboundId(outboundId);
        if (items != null && !items.isEmpty()) {
            vo.setItems(convertToItemVOList(items, storageLocationMapper));
            enrichPickDetailItems(vo, order);
        }
        return vo;
    }

    @Override
    public PickOrderPrintVO getPickOrderPrint(Long outboundId) {
        InventoryOutboundOrder order = outboundOrderMapper.selectById(outboundId);
        if (order == null) throw new BusinessException("出库单不存在");
        boolean samplePick = OutboundTypeEnum.SAMPLE.getCode().equals(order.getOutboundType())
                || "sample".equals(order.getSourceType());
        if (!OutboundTypeEnum.PRODUCTION.getCode().equals(order.getOutboundType()) && !samplePick) {
            throw new BusinessException("只有生产领料/打样领料出库单可以打印JJX-QR-031领料单");
        }
        if (order.getSourceId() == null) throw new BusinessException("领料单未关联来源单据");
        if (samplePick) {
            return buildSamplePickPrint(order);
        }

        com.jjx.production.domain.entity.ProductionOrder productionOrder = productionOrderMapper.selectById(order.getSourceId());
        if (productionOrder == null) throw new BusinessException("关联生产工单不存在");

        Map<Long, com.jjx.engineering.domain.entity.EngineeringBomItem> bomItems = new HashMap<>();
        Map<Long, com.jjx.engineering.domain.entity.EngineeringBomItem> bomItemsById = new HashMap<>();
        // 历史未绑定单据不拿“当前版本”冒充原始 BOM，项目（工序）/模数继续留空。
        com.jjx.engineering.domain.entity.EngineeringBom printBom = productionOrder.getBomId() == null
                ? null : productionBomResolver.resolve(productionOrder);
        if (printBom != null) {
            productBomItemMapper.selectList(new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                            .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId, printBom.getBomId()))
                    .forEach(item -> {
                        bomItems.putIfAbsent(item.getMaterialId(), item);
                        bomItemsById.put(item.getItemId(), item);
                    });
        }

        Map<Long, BigDecimal> stockSnapshots = new HashMap<>();
        transactionMapper.selectList(new LambdaQueryWrapper<InventoryTransaction>()
                        .eq(InventoryTransaction::getSourceId, outboundId)
                        .eq(InventoryTransaction::getTransactionType, "OUTBOUND")
                        .orderByAsc(InventoryTransaction::getTransactionId))
                .forEach(tx -> stockSnapshots.put(tx.getMaterialId(), tx.getAfterQuantity()));

        List<PickOrderPrintItemVO> printItems = new ArrayList<>();
        int sequence = 1;
        for (InventoryOutboundItem outboundItem : outboundItemMapper.selectByOutboundId(outboundId)) {
            com.jjx.engineering.domain.entity.EngineeringBomItem bomItem = outboundItem.getSourceBomItemId() != null
                    ? bomItemsById.get(outboundItem.getSourceBomItemId()) : bomItems.get(outboundItem.getMaterialId());
            PickOrderPrintItemVO item = new PickOrderPrintItemVO();
            item.setSequence(sequence++);
            item.setMaterialName(outboundItem.getSubstituteOfMaterialId() != null
                    ? outboundItem.getMaterialName() + " / " + outboundItem.getMaterialCode()
                    : outboundItem.getMaterialName());
            item.setProjectName(bomItem == null ? null : bomItem.getProcessName());
            item.setSpecification(outboundItem.getSpecification());
            item.setUnit(outboundItem.getUnit());
            item.setModuleQty(bomItem == null ? null : bomItem.getModuleQty());
            item.setIssuedQuantity(outboundItem.getQuantity());
            BigDecimal snapshot = stockSnapshots.get(outboundItem.getMaterialId());
            if (snapshot == null) {
                InventoryStock stock = stockMapper.selectByMaterialId(outboundItem.getMaterialId());
                snapshot = stock == null ? BigDecimal.ZERO : stock.getTotalQuantity();
            }
            item.setStockQuantity(Objects.requireNonNullElse(snapshot, BigDecimal.ZERO));
            String printRemark = outboundItem.getRemark();
            if (outboundItem.getSubstituteOfMaterialId() != null && bomItem != null) {
                printRemark = "替代 " + bomItem.getMaterialCode() + "；抵扣 "
                        + (outboundItem.getCoverageQuantity() == null ? "-" : outboundItem.getCoverageQuantity())
                        + " " + bomItem.getUnit();
            }
            item.setRemark(printRemark);
            printItems.add(item);
        }

        PickOrderPrintVO result = new PickOrderPrintVO();
        result.setOutboundId(order.getOutboundId());
        result.setOutboundNo(order.getOutboundNo());
        result.setMachineModel(productionOrder.getProductCode());
        result.setProductName(productionOrder.getProductName());
        result.setOrderQuantity(productionOrder.getPlannedQuantity());
        result.setDeliveryDate(productionOrder.getPlanEndDate());
        result.setPreparedDate(order.getOutboundDate() == null ? LocalDate.now() : order.getOutboundDate());
        result.setPreparedBy(order.getCreateBy());
        result.setRecordNo("JJX-QR-031");
        result.setPickTitle("生产领料单");
        result.setSourceType(order.getSourceType());
        result.setItems(printItems);
        return result;
    }

    /** 打样领料单打印数据（JJX-QR-031 抬头改「打样领料单」；dev-20260929-023） */
    private PickOrderPrintVO buildSamplePickPrint(InventoryOutboundOrder order) {
        com.jjx.sales.domain.entity.SalesSampleOrder sample = sampleOrderMapper.selectById(order.getSourceId());
        if (sample == null) throw new BusinessException("关联样品单不存在");
        java.util.Map<String, String> layerByName = new HashMap<>();
        for (com.jjx.sales.domain.entity.SalesSampleBom b : sampleBomMapper.selectList(
                new LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesSampleBom>()
                        .eq(com.jjx.sales.domain.entity.SalesSampleBom::getOrderId, order.getSourceId()))) {
            layerByName.putIfAbsent(b.getMaterialName(), b.getLayerName());
        }
        java.util.Map<Long, BigDecimal> stockSnapshots = new HashMap<>();
        transactionMapper.selectList(new LambdaQueryWrapper<InventoryTransaction>()
                        .eq(InventoryTransaction::getSourceId, order.getOutboundId())
                        .eq(InventoryTransaction::getTransactionType, "OUTBOUND")
                        .orderByAsc(InventoryTransaction::getTransactionId))
                .forEach(tx -> stockSnapshots.put(tx.getMaterialId(), tx.getAfterQuantity()));
        List<PickOrderPrintItemVO> printItems = new ArrayList<>();
        int sequence = 1;
        for (InventoryOutboundItem outboundItem : outboundItemMapper.selectByOutboundId(order.getOutboundId())) {
            PickOrderPrintItemVO item = new PickOrderPrintItemVO();
            item.setSequence(sequence++);
            item.setMaterialName(outboundItem.getMaterialName());
            item.setProjectName(layerByName.get(outboundItem.getMaterialName()));
            item.setSpecification(outboundItem.getSpecification());
            item.setUnit(outboundItem.getUnit());
            item.setIssuedQuantity(outboundItem.getQuantity());
            BigDecimal snapshot = stockSnapshots.get(outboundItem.getMaterialId());
            if (snapshot == null) {
                InventoryStock stock = stockMapper.selectByMaterialId(outboundItem.getMaterialId());
                snapshot = stock == null ? BigDecimal.ZERO : stock.getTotalQuantity();
            }
            item.setStockQuantity(Objects.requireNonNullElse(snapshot, BigDecimal.ZERO));
            item.setRemark(outboundItem.getRemark());
            printItems.add(item);
        }
        PickOrderPrintVO result = new PickOrderPrintVO();
        result.setOutboundId(order.getOutboundId());
        result.setOutboundNo(order.getOutboundNo());
        result.setMachineModel(sample.getProductCode());
        result.setProductName(sample.getProductName());
        result.setOrderQuantity(sample.getSampleQty() == null ? null : new BigDecimal(sample.getSampleQty()));
        result.setPreparedDate(order.getOutboundDate() == null ? LocalDate.now() : order.getOutboundDate());
        result.setPreparedBy(order.getCreateBy());
        result.setRecordNo("JJX-QR-031");
        result.setPickTitle("打样领料单");
        result.setSourceType("sample");
        result.setItems(printItems);
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    
    public Long create(Map<String, Object> params) {
        log.info("创建出库单: {}", params);
        InventoryOutboundOrder order = new InventoryOutboundOrder();
        order.setOutboundNo((String) params.getOrDefault("outboundNo",
                redisSequenceService.generateBusinessNumberByType("outbound_manual", "OUT", "yyMMdd", 3)));
        order.setOutboundType((String) params.getOrDefault("outboundType", "sales"));
        order.setSourceType((String) params.get("sourceType"));
        if (params.get("sourceId") != null) order.setSourceId(Long.valueOf(params.get("sourceId").toString()));
        order.setSourceNo((String) params.get("sourceNo"));
        // 2026-08-18：手动出库 warehouseId 必填（原不校验 → NULL → SQL 裸错）
        if (params.get("warehouseId") == null) {
            throw new BusinessException("请选择出库仓库");
        }
        order.setWarehouseId(Long.valueOf(params.get("warehouseId").toString()));
        // dev-20260930-042：outbound_date 是 NOT NULL 且无默认值 —— 手动建单路径原先漏设，
        // 插入直接报「Field 'outbound_date' doesn't have a default value」；没传就取今天
        Object outboundDateVal = params.get("outboundDate");
        if (outboundDateVal != null && !String.valueOf(outboundDateVal).isBlank()) {
            order.setOutboundDate(LocalDate.parse(String.valueOf(outboundDateVal)));
        } else {
            order.setOutboundDate(LocalDate.now());
        }
        order.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        outboundOrderMapper.insert(order);

        // 保存明细（DEV-695：原 create 不落 items，导致手动出库单无明细无法确认）
        Object itemsObj = params.get("items");
        if (itemsObj instanceof List<?> itemList && !itemList.isEmpty()) {
            List<InventoryOutboundItem> items = new ArrayList<>();
            int sort = 1;
            BigDecimal totalQty = BigDecimal.ZERO;
            BigDecimal totalAmt = BigDecimal.ZERO;
            for (Object obj : itemList) {
                if (!(obj instanceof Map<?, ?> m)) continue;
                InventoryOutboundItem item = new InventoryOutboundItem();
                item.setOutboundId(order.getOutboundId());
                // dev-20260930-038：前端选的是「库存物品」（成品/原材料），带上库存物品ID ——
                // 有它就不必再靠 materialId 反查物料主数据（成品不在物料主数据里 → 会报"缺少有效的库存物品身份"）
                if (m.get("inventoryItemId") != null) {
                    item.setInventoryItemId(Long.valueOf(m.get("inventoryItemId").toString()));
                }
                if (m.get("materialId") != null) item.setMaterialId(Long.valueOf(m.get("materialId").toString()));
                item.setMaterialCode((String) m.get("materialCode"));
                item.setMaterialName((String) m.get("materialName"));
                item.setSpecification((String) m.get("specification"));
                item.setUnit((String) m.get("unit"));
                if (m.get("quantity") != null) item.setQuantity(new BigDecimal(m.get("quantity").toString()));
                if (m.get("unitPrice") != null) item.setUnitPrice(new BigDecimal(m.get("unitPrice").toString()));
                if (m.get("stockItemId") != null || m.get("rollNo") != null) {
                    rollService.normalizeOutbound(order, item, m);
                }
                BigDecimal qty = item.getQuantity() != null ? item.getQuantity() : BigDecimal.ZERO;
                BigDecimal price = item.getUnitPrice() != null ? item.getUnitPrice() : BigDecimal.ZERO;
                item.setAmount(qty.multiply(price));
                item.setBatchNo((String) m.get("batchNo"));
                if (m.get("locationId") != null) item.setLocationId(Long.valueOf(m.get("locationId").toString()));
                if (m.get("remark") != null) item.setRemark(m.get("remark").toString());
                item.setSortOrder(sort++);
                items.add(item);
                totalQty = totalQty.add(qty);
                totalAmt = totalAmt.add(item.getAmount());
            }
            if (!items.isEmpty()) {
                if (items.stream().anyMatch(i -> i.getRollNo() != null)) {
                    items.forEach(outboundItemMapper::insert);
                } else {
                    outboundItemMapper.batchInsert(items);
                }
                order.setTotalQuantity(totalQty);
                order.setTotalAmount(totalAmt);
                outboundOrderMapper.updateById(order);
            }
        }
        publishOutboundEvent("inventory.outbound.created", order.getOutboundId());
        return order.getOutboundId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean update(Map<String, Object> params) {
        log.info("更新出库单: {}", params);
        Object idObj = params.get("outboundId");
        if (idObj == null) {
            throw new com.jjx.common.exception.BusinessException("outboundId 不能为空");
        }
        Long outboundId = Long.valueOf(idObj.toString());
        InventoryOutboundOrder order = outboundOrderMapper.selectById(outboundId);
        if (order == null) {
            throw new com.jjx.common.exception.BusinessException("出库单不存在: " + outboundId);
        }
        if (!InventoryOrderStatusEnum.PENDING.getValue().equals(order.getOrderStatus())) {
            throw new com.jjx.common.exception.BusinessException("仅待处理状态的出库单可编辑");
        }

        if (com.jjx.sales.service.SalesDeliveryWorkflowService.OUTBOUND_SOURCE.equals(order.getSourceType()))
            throw new com.jjx.common.exception.BusinessException("发货生成的出库凭证不能修改来源和明细，请作废发货单后重新安排");
        if (ProductionPickAllocationService.isProductionPick(order)) {
            throw new BusinessException("生产领料请使用分配明细保存接口，不能重建需求明细");
        }
        // 更新单头
        if (params.get("outboundType") != null) order.setOutboundType((String) params.get("outboundType"));
        if (params.get("sourceType") != null) order.setSourceType((String) params.get("sourceType"));
        if (params.get("sourceNo") != null) order.setSourceNo((String) params.get("sourceNo"));
        if (params.get("warehouseId") != null) order.setWarehouseId(Long.valueOf(params.get("warehouseId").toString()));
        if (params.get("remark") != null) order.setRemark((String) params.get("remark"));
        outboundOrderMapper.updateById(order);

        // 更新明细：先删旧明细再插新明细
        if (params.get("items") instanceof List<?> itemList) {
            outboundItemMapper.delete(new LambdaQueryWrapper<InventoryOutboundItem>()
                    .eq(InventoryOutboundItem::getOutboundId, outboundId));
            if (!itemList.isEmpty()) {
                List<InventoryOutboundItem> items = new ArrayList<>();
                int sort = 1;
                BigDecimal totalQty = BigDecimal.ZERO;
                BigDecimal totalAmt = BigDecimal.ZERO;
                for (Object obj : itemList) {
                    if (!(obj instanceof Map<?, ?> m)) continue;
                    InventoryOutboundItem item = new InventoryOutboundItem();
                    item.setOutboundId(outboundId);
                    // dev-20260930-042：编辑保存同样要落库存物品ID（与 create 口径一致）
                    if (m.get("inventoryItemId") != null) {
                        item.setInventoryItemId(Long.valueOf(m.get("inventoryItemId").toString()));
                    }
                    if (m.get("materialId") != null) item.setMaterialId(Long.valueOf(m.get("materialId").toString()));
                    item.setMaterialCode((String) m.get("materialCode"));
                    item.setMaterialName((String) m.get("materialName"));
                    item.setSpecification((String) m.get("specification"));
                    item.setUnit((String) m.get("unit"));
                    if (m.get("quantity") != null) item.setQuantity(new BigDecimal(m.get("quantity").toString()));
                    if (m.get("unitPrice") != null) item.setUnitPrice(new BigDecimal(m.get("unitPrice").toString()));
                    if (m.get("stockItemId") != null || m.get("rollNo") != null) {
                        rollService.normalizeOutbound(order, item, m);
                    }
                    BigDecimal qty = item.getQuantity() != null ? item.getQuantity() : BigDecimal.ZERO;
                    BigDecimal price = item.getUnitPrice() != null ? item.getUnitPrice() : BigDecimal.ZERO;
                    item.setAmount(qty.multiply(price));
                    item.setBatchNo((String) m.get("batchNo"));
                    if (m.get("locationId") != null) item.setLocationId(Long.valueOf(m.get("locationId").toString()));
                    if (m.get("remark") != null) item.setRemark(m.get("remark").toString());
                    item.setSortOrder(sort++);
                    items.add(item);
                    totalQty = totalQty.add(qty);
                    totalAmt = totalAmt.add(item.getAmount());
                }
                if (!items.isEmpty()) {
                    if (items.stream().anyMatch(i -> i.getRollNo() != null)) {
                        items.forEach(outboundItemMapper::insert);
                    } else {
                        outboundItemMapper.batchInsert(items);
                    }
                    order.setTotalQuantity(totalQty);
                    order.setTotalAmount(totalAmt);
                    outboundOrderMapper.updateById(order);
                } else {
                    order.setTotalQuantity(BigDecimal.ZERO);
                    order.setTotalAmount(BigDecimal.ZERO);
                    outboundOrderMapper.updateById(order);
                }
            }
        }
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean confirm(Long outboundId, Long operatorId, String operatorName) {
        // DEV-651 方案A：行锁查询，锁住单据行直到事务提交，并发下第二个请求阻塞后状态校验失败，杜绝重复出入库
        InventoryOutboundOrder peek = outboundOrderMapper.selectById(outboundId);
        boolean deliverySource = peek != null && com.jjx.sales.service.SalesDeliveryWorkflowService.OUTBOUND_SOURCE.equals(peek.getSourceType());
        if (deliverySource) deliveryWorkflow.prepareShipment(peek.getSourceId());
        InventoryOutboundOrder order = outboundOrderMapper.selectByIdForUpdate(outboundId);
        if (order == null) {
            log.error("出库单不存在: outboundId={}", outboundId);
            return false;
        }

        if ("work_order".equals(order.getSourceType())
                && !InventoryOrderStatusEnum.APPROVED.getValue().equals(order.getOrderStatus())) {
            throw new BusinessException("生产领料单需审核通过后才能确认发料");
        }
        if (!InventoryOrderStatusEnum.PENDING.getValue().equals(order.getOrderStatus())
                && !InventoryOrderStatusEnum.APPROVED.getValue().equals(order.getOrderStatus())) {
            log.error("出库单状态不正确，无法确认: outboundId={}, status={}", outboundId, order.getOrderStatus());
            return false;
        }

        // 先校验绑定版本，再扣库存；避免缺口计算的兼容 catch 吞掉 BOM 关联错误。
        com.jjx.engineering.domain.entity.EngineeringBom productionBom = null;
        if ("work_order".equals(order.getSourceType()) && order.getSourceId() != null) {
            com.jjx.production.domain.entity.ProductionOrder productionOrder =
                    productionOrderMapper.selectById(order.getSourceId());
            if (productionOrder != null) productionBom = productionBomResolver.resolve(productionOrder);
        }

        // 库存操作统一发生在 confirm（DEV-651：confirm=审批+完成 单路径，approve 不再动库存）
        // 直接执行库存扣减（不经过 approve，避免状态不匹配）
        List<InventoryOutboundItem> outItems = outboundItemMapper.selectByOutboundId(outboundId);
        if (deliverySource) {
            deliveryWorkflow.verifyOutbound(order.getSourceId(), outItems);
            deliveryWorkflow.releaseOwnedReservations(outItems);
        }
        // DEV-580：销售发货出库时，先同步释放该订单的成品预留（扣减前释放，FIFO才能扣到预留部分）
        if ("SALES".equals(order.getSourceType()) && order.getSourceId() != null) {
            for (InventoryOutboundItem item : outItems) {
                if (item.getQuantity() == null || item.getQuantity().compareTo(BigDecimal.ZERO) <= 0) continue;
                try {
                    orderStockReserveService.releaseForOutbound(order.getSourceId(), item.getInventoryItemId(), item.getQuantity());
                } catch (Exception e) {
                    log.warn("出库联动释放成品预留失败（不影响扣减）: {}", e.getMessage());
                }
            }
        }
        boolean productionPick = ProductionPickAllocationService.isProductionPick(order);
        if (productionPick) pickAllocationService.validateForIssue(order, outItems);
        boolean samplePick = "sample".equals(order.getSourceType());
        List<InventoryOutboundItem> actualSampleItems = new ArrayList<>();
        for (InventoryOutboundItem item : outItems) {
            List<InventoryOutboundItem> sampleBatchItems = new ArrayList<>();
            if (item.getQuantity() == null || item.getQuantity().compareTo(BigDecimal.ZERO) <= 0) continue;
            if (item.getInventoryItemId() == null) {
                com.jjx.inventory.domain.InventoryMaterial material = materialMapper.selectById(item.getMaterialId());
                if (material == null) throw new BusinessException("出库明细缺少有效的库存物品身份");
                item.setInventoryItemId(inventoryItemService.ensure(
                        com.jjx.inventory.enums.InventoryItemTypeEnum.MATERIAL, material.getMaterialId(),
                        material.getMaterialCode(), material.getMaterialName(), material.getSpecification(),
                        material.getUnit()).getInventoryItemId());
            }

            // 生产方案 C 仅实扣指定批次；其他出库保留原预留消费逻辑。
            Map<Long,BigDecimal> consumedAllocations=java.util.Collections.emptyMap();
            if (!ProductionPickAllocationService.isProductionPick(order) && materialAllocations.hasAllocation(order,item.getMaterialId())) {
                consumedAllocations=materialAllocations.consume(order,item);
            } else if (hasPickReservation(order)) {
                releasePickStock(item.getMaterialId(), item.getQuantity());
            }

            if (productionPick) {
                InventoryStockItem stock = pickAllocationService.issueStock(order, item);
                applyOutboundDelta(stock, item.getQuantity(), order, item, operatorId, operatorName);
                outboundItemMapper.updateById(item);
                continue;
            }
            if (item.getStockItemId() != null || item.getRollNo() != null) {
                InventoryStockItem stock = rollService.issueStock(order, item);
                if (samplePick) throw new BusinessException("打样逐卷实发需要包装量与需求量分离，请使用专门的整卷领料流程");
                applyOutboundDelta(stock, item.getQuantity(), order, item, operatorId, operatorName);
                outboundItemMapper.updateById(item);
                continue;
            }
            BigDecimal remaining = item.getQuantity();
            // 先实发刚消费的自有分配批次；不得释放A批预留却由FIFO发B批。
            for(var allocation:consumedAllocations.entrySet()) {
                InventoryStockItem owned=stockItemMapper.selectByIdForUpdate(allocation.getKey());
                if(owned==null || !Objects.equals(owned.getWarehouseId(),order.getWarehouseId())
                    || (item.getLocationId()!=null && !Objects.equals(item.getLocationId(),owned.getLocationId())))
                    throw new BusinessException("自有预留批次与本单仓库/库位不符，请按预留位置领料");
                applyOutboundDelta(owned,allocation.getValue(),order,item,operatorId,operatorName);
                remaining=remaining.subtract(allocation.getValue());
            }
            // DEV-693：明细指定了库位 → 先按该库位 FIFO 扣减，不足再从全局 FIFO 补齐
            if (item.getLocationId() != null) {
                List<InventoryStockItem> locItems = stockItemMapper.selectFIFOAvailableByInventoryItemAndLocation(item.getInventoryItemId(), item.getLocationId());
                for (InventoryStockItem si : locItems) {
                    if (remaining.compareTo(BigDecimal.ZERO) <= 0) break;
                    if (si.getRollNo() != null) throw new BusinessException("物料含逐卷库存，请明确选择卷号并按整卷实发，不能自动拆卷");
                    BigDecimal deductQty = remaining.min(si.getQuantity().subtract(si.getReservedQuantity()));
                    if (deductQty.compareTo(BigDecimal.ZERO) <= 0) continue;
                    if (samplePick) {
                        InventoryOutboundItem actual = sampleIssuedBatchItem(item, si, deductQty);
                        sampleBatchItems.add(actual);
                        applyOutboundDelta(si, deductQty, order, actual, operatorId, operatorName);
                    } else {
                        applyOutboundDelta(si, deductQty, order, item, operatorId, operatorName);
                    }
                    remaining = remaining.subtract(deductQty);
                }
            }
            if (remaining.compareTo(BigDecimal.ZERO) > 0) {
                List<InventoryStockItem> fifoItems = stockItemMapper.selectFIFOAvailableByInventoryItemId(item.getInventoryItemId());
                for (InventoryStockItem si : fifoItems) {
                    if (remaining.compareTo(BigDecimal.ZERO) <= 0) break;
                    if (si.getRollNo() != null) throw new BusinessException("物料含逐卷库存，请明确选择卷号并按整卷实发，不能自动拆卷");
                    BigDecimal deductQty = remaining.min(si.getQuantity().subtract(si.getReservedQuantity()));
                    if (deductQty.compareTo(BigDecimal.ZERO) <= 0) continue;
                    if (samplePick) {
                        InventoryOutboundItem actual = sampleIssuedBatchItem(item, si, deductQty);
                        sampleBatchItems.add(actual);
                        applyOutboundDelta(si, deductQty, order, actual, operatorId, operatorName);
                    } else {
                        applyOutboundDelta(si, deductQty, order, item, operatorId, operatorName);
                    }
                    remaining = remaining.subtract(deductQty);
                }
            }
            if (remaining.compareTo(BigDecimal.ZERO) > 0) {
                throw new BusinessException("物料[" + item.getMaterialCode() + "]库存不足，缺少: " + remaining);
            }
            if (samplePick) {
                // 待发料明细按实际扣减批次拆分，总数量与预占/扣减路径保持不变。
                for (int i = 0; i < sampleBatchItems.size(); i++) {
                    InventoryOutboundItem actual = sampleBatchItems.get(i);
                    if (i == 0) {
                        actual.setItemId(item.getItemId());
                        int changed = outboundItemMapper.update(null, com.baomidou.mybatisplus.core.toolkit.Wrappers
                                .<InventoryOutboundItem>lambdaUpdate()
                                .eq(InventoryOutboundItem::getItemId, item.getItemId())
                                .set(InventoryOutboundItem::getInventoryItemId, actual.getInventoryItemId())
                                .set(InventoryOutboundItem::getQuantity, actual.getQuantity())
                                .set(InventoryOutboundItem::getUnitPrice, actual.getUnitPrice())
                                .set(InventoryOutboundItem::getAmount, actual.getAmount())
                                .set(InventoryOutboundItem::getBatchNo, actual.getBatchNo())
                                .set(InventoryOutboundItem::getLocationId, actual.getLocationId()));
                        if (changed != 1) throw new BusinessException("打样领料金额回填失败");
                    } else if (outboundItemMapper.insert(actual) != 1) {
                        throw new BusinessException("打样领料批次明细保存失败");
                    }
                    actualSampleItems.add(actual);
                }
            }
        }
        if (samplePick) {
            BigDecimal totalAmount = BigDecimal.ZERO;
            boolean missingCost = false;
            for (InventoryOutboundItem item : actualSampleItems) {
                if (item.getAmount() == null) missingCost = true;
                else totalAmount = totalAmount.add(item.getAmount());
            }
            order.setTotalAmount(missingCost ? null : totalAmount);
            // 显式写 NULL，防止 NOT_NULL 更新策略留下建单时的估价。
            if (outboundOrderMapper.update(null, com.baomidou.mybatisplus.core.toolkit.Wrappers
                    .<InventoryOutboundOrder>lambdaUpdate()
                    .eq(InventoryOutboundOrder::getOutboundId, outboundId)
                    .set(InventoryOutboundOrder::getTotalAmount, order.getTotalAmount())) != 1) {
                throw new BusinessException("打样领料总金额回填失败");
            }
        }
        // 安全库存检查（移到循环外只调一次，原实现在循环内全量重复执行）
        try {
            alertService.checkSafeStockAlert();
        } catch (Exception e) {
            log.warn("安全库存检查失败: {}", e.getMessage());
        }
        if (productionPick) {
            order.setTotalAmount(outItems.stream().anyMatch(i -> i.getAmount() == null) ? null
                    : outItems.stream().map(InventoryOutboundItem::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
            if (outboundOrderMapper.update(null, com.baomidou.mybatisplus.core.toolkit.Wrappers
                    .<InventoryOutboundOrder>lambdaUpdate().eq(InventoryOutboundOrder::getOutboundId, outboundId)
                    .set(InventoryOutboundOrder::getTotalAmount, order.getTotalAmount())) != 1)
                throw new BusinessException("生产领料实发金额回填失败");
        } else if (outItems.stream().anyMatch(i -> i.getRollNo() != null)) {
            order.setTotalAmount(outItems.stream().map(InventoryOutboundItem::getAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
        }
        order.setOrderStatus(InventoryOrderStatusEnum.COMPLETED.getValue());
        boolean updated = outboundOrderMapper.updateById(order) > 0;
        if ((samplePick || productionPick) && !updated) throw new BusinessException("领料状态更新失败");
        if (updated && "work_order".equals(order.getSourceType())
                && com.jjx.inventory.enums.ProductionSupplementReasonEnum.requiresNcr(order.getSupplementReasonType())) {
            productionTaskService.createSupplementRouteTasks(order.getSourceId(),
                    order.getSupplementProductionQuantity(), order.getSupplementNcrId(), order.getOutboundId(),
                    order.getOutboundNo(), order.getSupplementReason());
        }

        // 生产领料单确认发料后，同步更新工单领料状态（2026-08-18 多次领料修正：
        // 还有未完成发料的领料单 → 保持领料中(1)；全部确认发料 → 已领料(2)，不再确认一张就置 2）
        try {
            if ("work_order".equals(order.getSourceType()) && order.getSourceId() != null) {
                com.jjx.production.domain.entity.ProductionOrder prodOrder =
                        productionOrderMapper.selectById(order.getSourceId());
                if (prodOrder != null && (prodOrder.getMaterialStatus() == null
                        || prodOrder.getMaterialStatus() < 2)) {
                    // 2026-09-08 部分领料修正：不能仅凭"无待发料单"就置已领料——
                    // BOM 仍有剩余需求（缺口）或存在未完成(待审批)领料单 → 领料中(1)；全部领足且无在途单 → 已领料(2)
                    Long unfinishedCnt = outboundOrderMapper.selectCount(
                            new LambdaQueryWrapper<InventoryOutboundOrder>()
                                    .eq(InventoryOutboundOrder::getSourceType, "work_order")
                                    .eq(InventoryOutboundOrder::getSourceId, order.getSourceId())
                                    .in(InventoryOutboundOrder::getOrderStatus,
                                            InventoryOrderStatusEnum.PENDING.getValue(),
                                            InventoryOrderStatusEnum.APPROVED.getValue(),
                                            InventoryOrderStatusEnum.MIXED_BATCH_PENDING.getValue()));
                    boolean hasUnfinished = unfinishedCnt != null && unfinishedCnt > 0;
                    boolean hasGap = false;
                    try {
                        com.jjx.engineering.domain.entity.EngineeringBom bom = productionBom;
                        if (bom != null) {
                            List<com.jjx.engineering.domain.entity.EngineeringBomItem> bomItems = productBomItemMapper.selectList(
                                    new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                                            .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId, bom.getBomId()));
                            var demandsByItem = stockDemandsByItem(bomItems, prodOrder.getPlannedQuantity());
                            java.util.Map<Long, BigDecimal> pickedMap = sumPickedCoverageByBomItem(order.getSourceId(), bomItems);
                            for (com.jjx.engineering.domain.entity.EngineeringBomItem bomItem : bomItems) {
                                if (!isStockPickable(bomItem)) continue;
                                BigDecimal demand = demandsByItem.getOrDefault(bomItem, BigDecimal.ZERO);
                                BigDecimal picked = pickedMap.getOrDefault(bomItem.getItemId(), BigDecimal.ZERO);
                                if (demand.subtract(picked).compareTo(BigDecimal.ZERO) > 0) {
                                    hasGap = true;
                                    break;
                                }
                            }
                        }
                    } catch (Exception e) {
                        log.warn("确认发料后计算 BOM 剩余缺口失败: {}", e.getMessage());
                    }
                    if (hasGap || hasUnfinished) {
                        prodOrder.setMaterialStatus(1); // 仍有缺口或待发料单：领料中/部分领料
                        log.info("工单{}确认发料后 hasGap={} hasUnfinished={} → 领料中(1)",
                                order.getSourceId(), hasGap, hasUnfinished);
                    } else {
                        prodOrder.setMaterialStatus(2); // BOM 全部领足且无在途单：已领料
                        log.info("工单{} BOM 已全部领足 → 已领料(2)", order.getSourceId());
                    }
                    productionOrderMapper.updateById(prodOrder);
                }
            }
        } catch (Exception e) {
            log.warn("确认发料后更新工单领料状态失败: {}", e.getMessage());
        }

        // 058定稿：工单材料成本自动核算——确认发料后，按本次领料金额（数量×批次实际单价）累加到工单 materialCost
        try {
            if ("work_order".equals(order.getSourceType()) && order.getSourceId() != null) {
                com.jjx.production.domain.entity.ProductionOrder prodOrder =
                        productionOrderMapper.selectById(order.getSourceId());
                if (prodOrder != null) {
                    java.math.BigDecimal pickCost = java.math.BigDecimal.ZERO;
                    for (InventoryOutboundItem item : outItems) {
                        if (item.getQuantity() == null) continue;
                        // 取物料当前成本（标准单价），扣减时若批次带 unit_cost 则用批次价
                        java.math.BigDecimal unitCost = item.getUnitPrice() != null
                                ? item.getUnitPrice() : java.math.BigDecimal.ZERO;
                        if (unitCost.compareTo(java.math.BigDecimal.ZERO) <= 0) {
                            try {
                                com.jjx.inventory.domain.InventoryMaterial mat = materialMapper.selectById(item.getMaterialId());
                                if (mat != null && mat.getStandardPrice() != null) {
                                    unitCost = mat.getStandardPrice();
                                }
                            } catch (Exception ex) {
                                log.warn("查询物料标准单价失败: {}", ex.getMessage());
                            }
                        }
                        pickCost = pickCost.add(item.getQuantity().multiply(unitCost));
                    }
                    if (pickCost.compareTo(java.math.BigDecimal.ZERO) > 0) {
                        java.math.BigDecimal totalCost = prodOrder.getMaterialCost() != null
                                ? prodOrder.getMaterialCost() : java.math.BigDecimal.ZERO;
                        prodOrder.setMaterialCost(totalCost.add(pickCost));
                        productionOrderMapper.updateById(prodOrder);
                        log.info("工单{}材料成本累加{}（本次领料），累计{}",
                                order.getSourceId(), pickCost, prodOrder.getMaterialCost());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("工单材料成本核算失败（不影响出库）: {}", e.getMessage());
        }

        // 073定稿：销售发货出库确认后，回写订单 shipped_quantity（Σ发货量，不超订单量）
        try {
            if ("SALES".equals(order.getSourceType()) && order.getSourceId() != null) {
                com.jjx.sales.domain.entity.SalesOrder salesOrder = salesOrderMapper.selectById(order.getSourceId());
                if (salesOrder != null) {
                    java.math.BigDecimal shipped = java.math.BigDecimal.ZERO;
                    for (InventoryOutboundItem item : outItems) {
                        if (item.getQuantity() != null) {
                            shipped = shipped.add(item.getQuantity());
                        }
                    }
                    int shippedInt = shipped.intValue();
                    if (salesOrder.getShippedQuantity() == null) {
                        salesOrder.setShippedQuantity(0);
                    }
                    salesOrder.setShippedQuantity(salesOrder.getShippedQuantity() + shippedInt);
                    salesOrderMapper.updateById(salesOrder);
                    log.info("销售出库确认回写订单 shipped_quantity: orderId={}, 本次+{}，累计={}",
                            order.getSourceId(), shippedInt, salesOrder.getShippedQuantity());
                }
            }
        } catch (Exception e) {
            log.warn("销售出库回写订单 shipped_quantity 失败（不影响出库）: {}", e.getMessage());
        }

        if (deliverySource) {
            if (!updated) throw new BusinessException("出库状态更新失败");
            deliveryWorkflow.completeShipment(order.getSourceId());
        }
        publishOutboundEvent("inventory.outbound.confirmed", order.getOutboundId());
        return updated;
    }

    /** 只供打样确认发料使用；生产继续沿用原明细单价及成本累加逻辑。 */
    private InventoryOutboundItem sampleIssuedBatchItem(InventoryOutboundItem source,
            InventoryStockItem stock, BigDecimal quantity) {
        InventoryOutboundItem actual = new InventoryOutboundItem();
        org.springframework.beans.BeanUtils.copyProperties(source, actual);
        actual.setItemId(null);
        actual.setQuantity(quantity);
        actual.setBatchNo(stock.getBatchNo());
        actual.setLocationId(stock.getLocationId());
        actual.setUnitPrice(stock.getUnitCost());
        actual.setAmount(stock.getUnitCost() == null ? null : quantity.multiply(stock.getUnitCost())
                .setScale(2, java.math.RoundingMode.HALF_UP));
        return actual;
    }

    private void applyOutboundDelta(InventoryStockItem stock, BigDecimal quantity,
                                    InventoryOutboundOrder order, InventoryOutboundItem item,
                                    Long operatorId, String operatorName) {
        manufacturingAllocations.beforeIssue(order, stock, quantity);
        InventoryTransaction tx = new InventoryTransaction();
        tx.setTransactionType(com.jjx.inventory.enums.TransactionTypeEnum.OUTBOUND.getCode());
        tx.setSourceType(order.getSourceType());
        tx.setSourceId(order.getOutboundId());
        tx.setSourceNo(order.getOutboundNo());
        tx.setSourceItemId(item.getItemId());
        tx.setUnitCost(item.getUnitPrice());
        tx.setOperatorId(operatorId != null ? operatorId : SecurityUtils.getUserId());
        tx.setOperatorName(operatorName != null ? operatorName : SecurityUtils.getUsername());
        tx.setRemark("出库确认完成");
        stockMutationService.applyDelta(stock, quantity.negate(), tx);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancel(Long outboundId, String reason) {
        // DEV-651 方案A：行锁
        InventoryOutboundOrder order = outboundOrderMapper.selectByIdForUpdate(outboundId);
        if (order == null) {
            log.error("出库单不存在: outboundId={}", outboundId);
            return false;
        }

        if (InventoryOrderStatusEnum.COMPLETED.getValue().equals(order.getOrderStatus())) {
            log.error("已完成的出库单无法取消: outboundId={}", outboundId);
            return false;
        }

        // DEV-20260909-001 方案A：取消领料单释放预占
        if (hasPickReservation(order)) {
            releasePickItems(outboundId);
        }

        order.setOrderStatus(InventoryOrderStatusEnum.CANCELLED.getValue());
        order.setRemark(reason);
        boolean updated = outboundOrderMapper.updateById(order) > 0;
        if (updated) {
            publishOutboundEvent("inventory.outbound.cancelled", outboundId);
        }
        return updated;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long reverse(Long outboundId, String reason) {
        String why = reason == null ? "" : reason.trim();
        if (outboundId == null || outboundId <= 0) throw new BusinessException("出库单无效");
        if (why.isEmpty() || why.length() > 300) throw new BusinessException("红冲原因必填且不能超过300字");
        InventoryOutboundOrder order = outboundOrderMapper.selectByIdForUpdate(outboundId);
        if (order == null) throw new BusinessException("出库单不存在");
        List<InventoryOutboundOrder> existing = outboundOrderMapper.selectList(new LambdaQueryWrapper<InventoryOutboundOrder>()
                .eq(InventoryOutboundOrder::getSourceType, InventoryOutboundService.REVERSAL_SOURCE)
                .eq(InventoryOutboundOrder::getSourceId, outboundId));
        if (!existing.isEmpty()) return existing.getFirst().getOutboundId();
        if (!InventoryOrderStatusEnum.COMPLETED.getValue().equals(order.getOrderStatus()))
            throw new BusinessException("只有已完成的出库单才能红冲，未完成请先取消");

        List<InventoryOutboundItem> originalItems = outboundItemMapper.selectList(new LambdaQueryWrapper<InventoryOutboundItem>()
                .eq(InventoryOutboundItem::getOutboundId, outboundId).orderByAsc(InventoryOutboundItem::getItemId));
        if (originalItems.isEmpty()) throw new BusinessException("出库单没有明细，不能红冲");
        for (InventoryOutboundItem item : originalItems) {
            if (item.getRollNo() != null) throw new BusinessException("卷材出库请走余卷退料红冲入口");
            if (item.getReversalOfItemId() != null) throw new BusinessException("红冲单不能再红冲");
            if (item.getQuantity() == null || item.getQuantity().signum() <= 0)
                throw new BusinessException("原出库明细数量异常，不能红冲");
        }

        LambdaQueryWrapper<InventoryTransaction> flowQuery = new LambdaQueryWrapper<InventoryTransaction>()
                .eq(InventoryTransaction::getSourceId, outboundId)
                .eq(InventoryTransaction::getTransactionType, com.jjx.inventory.enums.TransactionTypeEnum.OUTBOUND.getCode())
                .lt(InventoryTransaction::getQuantity, BigDecimal.ZERO)
                .orderByAsc(InventoryTransaction::getTransactionId);
        if (order.getSourceType() != null) flowQuery.eq(InventoryTransaction::getSourceType, order.getSourceType());
        else flowQuery.isNull(InventoryTransaction::getSourceType);
        List<InventoryTransaction> originalFlows = transactionMapper.selectList(flowQuery);
        if (originalFlows.isEmpty()) throw new BusinessException("原出库流水缺失，不能红冲");
        Map<Long, BigDecimal> flowed = new HashMap<>();
        for (InventoryTransaction tx : originalFlows) {
            if (tx.getSourceItemId() == null || tx.getStockItemId() == null)
                throw new BusinessException("原出库流水缺少明细或批次身份，不能红冲");
            flowed.merge(tx.getSourceItemId(), tx.getQuantity().negate(), BigDecimal::add);
        }
        for (InventoryOutboundItem item : originalItems) {
            BigDecimal sum = flowed.getOrDefault(item.getItemId(), BigDecimal.ZERO);
            if (sum.compareTo(item.getQuantity()) != 0)
                throw new BusinessException("原出库流水与明细数量不一致，不能红冲");
        }

        String reverseNo = order.getOutboundNo() + "-R";
        if (reverseNo.length() > 50) throw new BusinessException("原出库单号过长，无法生成红冲单号");
        BigDecimal total = originalItems.stream().map(InventoryOutboundItem::getQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        InventoryOutboundOrder reverse = new InventoryOutboundOrder();
        reverse.setOutboundNo(reverseNo);
        reverse.setOutboundType(order.getOutboundType());
        reverse.setSourceType(InventoryOutboundService.REVERSAL_SOURCE);
        reverse.setSourceId(outboundId);
        reverse.setSourceNo(order.getOutboundNo());
        reverse.setWarehouseId(order.getWarehouseId());
        reverse.setOutboundDate(LocalDate.now());
        reverse.setOrderStatus(InventoryOrderStatusEnum.COMPLETED.getValue());
        reverse.setTotalQuantity(total.negate());
        reverse.setTotalAmount(order.getTotalAmount() == null ? null : order.getTotalAmount().negate());
        String tag = "红冲 " + order.getOutboundNo() + "（" + why + "）";
        reverse.setRemark(tag.length() > 500 ? tag.substring(0, 500) : tag);
        outboundOrderMapper.insert(reverse);
        Long reverseId = reverse.getOutboundId();
        if (reverseId == null) throw new BusinessException("红冲出库单保存失败");

        Map<Long, Long> reverseItemByOriginal = new HashMap<>();
        for (InventoryOutboundItem item : originalItems) {
            InventoryOutboundItem copy = new InventoryOutboundItem();
            BeanUtils.copyProperties(item, copy);
            copy.setItemId(null);
            copy.setOutboundId(reverseId);
            copy.setReversalOfItemId(item.getItemId());
            copy.setQuantity(item.getQuantity().negate());
            copy.setAmount(item.getAmount() == null ? null : item.getAmount().negate());
            String itemRemark = "红冲 " + order.getOutboundNo();
            copy.setRemark(itemRemark);
            outboundItemMapper.insert(copy);
            reverseItemByOriginal.put(item.getItemId(), copy.getItemId());
        }

        // 逐条原出库流水退回原批次/库位；原流水只增不改，新流水指向红冲单。
        for (InventoryTransaction original : originalFlows) {
            InventoryStockItem stock = stockItemMapper.selectById(original.getStockItemId());
            if (stock == null) throw new BusinessException("原出库批次不存在，不能红冲");
            InventoryTransaction tx = new InventoryTransaction();
            tx.setTransactionType(com.jjx.inventory.enums.TransactionTypeEnum.OUTBOUND.getCode());
            tx.setSourceType(InventoryOutboundService.REVERSAL_SOURCE);
            tx.setSourceId(reverseId);
            tx.setSourceNo(reverseNo);
            tx.setSourceItemId(reverseItemByOriginal.get(original.getSourceItemId()));
            tx.setUnitCost(original.getUnitCost());
            tx.setOperatorId(SecurityUtils.getUserId());
            tx.setOperatorName(SecurityUtils.getUsername());
            String remark = "红冲出库 " + order.getOutboundNo() + "（" + why + "）";
            tx.setRemark(remark.length() > 500 ? remark.substring(0, 500) : remark);
            stockMutationService.applyDelta(stock, original.getQuantity().negate(), tx);
        }

        // 原单只补反向备注，数量与已完成状态保持不动。
        String base = order.getRemark() == null ? "" : order.getRemark().trim();
        String appended = "已被 " + reverseNo + " 红冲（" + why + "）";
        String nextRemark = base.isEmpty() ? appended : base + " ｜ " + appended;
        order.setRemark(nextRemark.length() > 500 ? nextRemark.substring(0, 500) : nextRemark);
        outboundOrderMapper.updateById(order);
        return reverseId;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean submitApprove(Long outboundId) {
        // DEV-651 方案A：行锁
        InventoryOutboundOrder order = outboundOrderMapper.selectByIdForUpdate(outboundId);
        if (order == null) {
            log.error("出库单不存在: outboundId={}", outboundId);
            return false;
        }

        // DEV-651：只有草稿/已驳回/已取消状态的单才能提交审批，防止把已完成/进行中的单打回待审批
        Integer status = order.getOrderStatus();
        if (!InventoryOrderStatusEnum.DRAFT.getValue().equals(status)
                && !InventoryOrderStatusEnum.REJECTED.getValue().equals(status)
                && !InventoryOrderStatusEnum.CANCELLED.getValue().equals(status)) {
            log.error("出库单状态不允许提交审批: outboundId={}, status={}", outboundId, status);
            return false;
        }

        // DEV-20260909-001 方案A：已驳回/已取消的领料单重新提交 → 重新预占（与生成时口径一致）
        if (hasPickReservation(order)
                && (InventoryOrderStatusEnum.REJECTED.getValue().equals(status)
                    || InventoryOrderStatusEnum.CANCELLED.getValue().equals(status))) {
            reservePickItems(outboundId);
        }
        order.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        boolean updated = outboundOrderMapper.updateById(order) > 0;
        if (updated) {
            publishOutboundEvent("inventory.outbound.submitted", outboundId);
        }
        return updated;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean approve(Long outboundId, Long approverId, String approverName, String remark) {
        // DEV-651 方案A：行锁
        InventoryOutboundOrder order = outboundOrderMapper.selectByIdForUpdate(outboundId);
        if (order == null) {
            log.error("出库单不存在: outboundId={}", outboundId);
            return false;
        }

        if (!InventoryOrderStatusEnum.PENDING.getValue().equals(order.getOrderStatus())) {
            log.error("出库单状态不正确，无法审批: outboundId={}, status={}", outboundId, order.getOrderStatus());
            return false;
        }

        if (ProductionPickAllocationService.isProductionPick(order)) pickAllocationService.validateApproval(order);
        // DEV-651：审批只做状态流转，库存扣减统一由 confirm 执行（confirm=审批+完成 单路径）
        // 原实现在这里扣库存，导致：①与 confirm 重复维护扣减逻辑；②approve 后无出口到 COMPLETED，单子卡死
        order.setOrderStatus(InventoryOrderStatusEnum.APPROVED.getValue());
        if (remark != null) {
            order.setApproveRemark(remark);
        }
        boolean updated = outboundOrderMapper.updateById(order) > 0;
        if (updated) {
            publishOutboundEvent("inventory.outbound.approved", outboundId);
        }
        return updated;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean reject(Long outboundId, Long approverId, String approverName, String remark) {
        // DEV-651 方案A：行锁
        InventoryOutboundOrder order = outboundOrderMapper.selectByIdForUpdate(outboundId);
        if (order == null) {
            log.error("出库单不存在: outboundId={}", outboundId);
            return false;
        }

        if (!InventoryOrderStatusEnum.PENDING.getValue().equals(order.getOrderStatus())) {
            log.error("出库单状态不正确，无法驳回: outboundId={}, status={}", outboundId, order.getOrderStatus());
            return false;
        }

        // DEV-20260909-001 方案A：驳回领料单释放预占（库存还给可用池）
        if (hasPickReservation(order)) {
            releasePickItems(outboundId);
        }

        order.setOrderStatus(InventoryOrderStatusEnum.REJECTED.getValue());
        order.setRemark(remark);
        boolean updated = outboundOrderMapper.updateById(order) > 0;
        if (updated) {
            publishOutboundEvent("inventory.outbound.rejected", outboundId);
        }
        return updated;
    }

    @Override
    // REQUIRES_NEW（2026-08-11）：自动领料独立事务，失败只回滚自身，不污染工单开工主事务
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Long createFromProduction(Long workOrderId) {
        Long createdId = createFromProduction(workOrderId, null);
        publishOutboundEvent("inventory.outbound.created_from_production", createdId);
        return createdId;
    }

    /**
     * 2026-08-18：领料预览（BOM展开+可用量+替代料），供生成前确认弹窗展示
     *
     * @return 领料方案行：主料行 + 替代料行
     */
    @Override
    public java.util.List<java.util.Map<String, Object>> previewPick(Long workOrderId) {
        return previewPick(workOrderId, null);
    }

    @Override
    public java.util.List<java.util.Map<String, Object>> previewPick(Long workOrderId, BigDecimal supplementQuantity) {
        return previewPick(workOrderId, supplementQuantity, null);
    }

    @Override
    public java.util.List<java.util.Map<String, Object>> previewPick(Long workOrderId, BigDecimal supplementQuantity, String groupBy) {
        return previewPick(workOrderId, supplementQuantity, groupBy, false);
    }

    /** dev-20261022-019：groupBy=GROUP 时按组合聚合，默认 null/FLAT 保持原平铺；includeMfg=true 展开制造 BOM。 */
    @Override
    public java.util.List<java.util.Map<String, Object>> previewPick(Long workOrderId, BigDecimal supplementQuantity,
                                                                     String groupBy, boolean includeMfg) {
        java.util.List<java.util.Map<String, Object>> rows = new java.util.ArrayList<>();
        boolean supplementPreview = supplementQuantity != null;
        if (supplementPreview && supplementQuantity.signum() <= 0) {
            throw new BusinessException("补产数量必须大于0");
        }
        // 1. 查工单
        com.jjx.production.domain.entity.ProductionOrder prodOrder = productionOrderMapper.selectById(workOrderId);
        if (prodOrder == null) {
            throw new BusinessException("生产工单不存在: " + workOrderId);
        }
        validateProductionWorkOrder(prodOrder);
        // 2. 使用工单指定版本；未绑定版本的历史工单保持兼容取数。
        com.jjx.engineering.domain.entity.EngineeringBom bom = productionBomResolver.resolve(prodOrder);
        if (bom == null) {
            throw new BusinessException("工单产品[" + prodOrder.getProductCode() + "]无已审批的当前BOM，无法领料");
        }
        // 3. 查BOM明细
        List<com.jjx.engineering.domain.entity.EngineeringBomItem> bomItems = productBomItemMapper.selectList(
                new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                        .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId, bom.getBomId()));
        if (bomItems.isEmpty()) {
            throw new BusinessException("BOM[" + bom.getBomCode() + "]无明细，无法领料");
        }
        java.util.Map<Long, BigDecimal> ownReservations = ownManufacturingReservations(workOrderId);
        // 用料计算方案：成品/半成品抵扣后的剩余生产数量由调用方传入；旧领料预览仍按工单原数量。
        if (!supplementPreview) {
            Map<Long, BigDecimal> pickedMap = sumPickedCoverageByBomItem(prodOrder.getOrderId(), bomItems);
            return buildPreviewRows(bom, bomItems, prodOrder.getPlannedQuantity(), pickedMap, includeMfg, groupBy,
                    java.util.Map.of(), workOrderId, ownReservations);
        }
        requireStockPickableItems(bomItems);
        var demandsByItem = stockDemandsByItem(bomItems, prodOrder.getPlannedQuantity());
        // 4. 可用量预计算
        java.util.Map<Long, BigDecimal> availableMap = new java.util.HashMap<>();
        for (com.jjx.engineering.domain.entity.EngineeringBomItem bomItem : bomItems) {
            if (!isStockPickable(bomItem)) continue;
            BigDecimal available = BigDecimal.ZERO;
            try {
                List<InventoryStockItem> fifoItems = stockItemMapper.selectFIFOAvailable(bomItem.getMaterialId());
                for (InventoryStockItem si : fifoItems) {
                    available = available.add(productionPickAvailable(workOrderId, ownReservations, si));
                }
            } catch (Exception e) {
                log.warn("领料预检查询库存失败: materialId={}, err={}", bomItem.getMaterialId(), e.getMessage());
            }
            availableMap.put(bomItem.getMaterialId(), available);
        }
        // 5. 逐物料生成预览行（主料 + 替代料）
        // 2026-09-08 部分领料修正：预览按剩余需求（BOM需求 − 该工单已开领料量合计），支持分批/追加领料；
        // demand/picked 一并返回供前端展示"整单需求/已领/本次需领"
        java.util.Map<Long, BigDecimal> pickedMap = supplementPreview
                ? java.util.Collections.emptyMap() : sumPickedCoverageByBomItem(prodOrder.getOrderId(), bomItems);
        java.util.Map<Long, com.jjx.engineering.domain.entity.EngineeringBomItem> previewBomItems = new java.util.LinkedHashMap<>();
        java.util.Map<Long, BigDecimal> supplementDemandMap = supplementPreview
                ? aggregateSupplementStockDemand(bomItems, supplementQuantity) : java.util.Collections.emptyMap();
        for (com.jjx.engineering.domain.entity.EngineeringBomItem bomItem : bomItems) {
            if (!isStockPickable(bomItem)) continue;
            previewBomItems.putIfAbsent(bomItem.getMaterialId(), bomItem);
        }
        java.util.List<com.jjx.engineering.domain.entity.EngineeringBomItem> rowsToPreview = supplementPreview
                ? new java.util.ArrayList<>(previewBomItems.values()) : bomItems;
        for (com.jjx.engineering.domain.entity.EngineeringBomItem bomItem : rowsToPreview) {
            if (!isStockPickable(bomItem)) continue;
            BigDecimal demand = supplementPreview
                    ? supplementDemandMap.getOrDefault(bomItem.getMaterialId(), BigDecimal.ZERO)
                    : demandsByItem.getOrDefault(bomItem, BigDecimal.ZERO);
            BigDecimal picked = supplementPreview ? BigDecimal.ZERO
                    : pickedMap.getOrDefault(bomItem.getItemId(), BigDecimal.ZERO);
            BigDecimal remaining = demand.subtract(picked);
            if (remaining.compareTo(BigDecimal.ZERO) < 0) remaining = BigDecimal.ZERO;
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                continue; // 该物料已领足：剩余需求为 0，不再出现在预览中
            }
            BigDecimal qtyNeeded = remaining; // 需求列=剩余需求（首张领料单时=整单需求）
            BigDecimal available = availableMap.getOrDefault(bomItem.getMaterialId(), BigDecimal.ZERO);
            BigDecimal qtyPick = qtyNeeded.min(available);
            boolean insufficient = qtyPick.compareTo(qtyNeeded) < 0;
            availableMap.put(bomItem.getMaterialId(), available.subtract(qtyPick));
            // 主料行
            java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("materialId", bomItem.getMaterialId());
            row.put("bomItemId", bomItem.getItemId());
            row.put("materialCode", bomItem.getMaterialCode());
            row.put("materialName", bomItem.getMaterialName());
            row.put("processId", bomItem.getProcessId());
            row.put("processName", bomItem.getProcessName());
            row.put("specification", bomItem.getSpecification() != null ? bomItem.getSpecification() : "");
            row.put("unit", materialMapper.selectById(bomItem.getMaterialId()).getUnit());
            row.put("bomUnit", bomItem.getUnit());
            row.put("baseQty", bomItem.getBaseQty());
            row.put("moduleQty", bomItem.getModuleQty());
            row.put("lossRate", bomItem.getLossRate() != null ? bomItem.getLossRate() : 0);
            row.put("demand", demand);
            row.put("picked", picked);
            row.put("qtyNeeded", qtyNeeded);
            row.put("available", available);
            row.put("qtyPick", qtyPick);
            row.put("substitute", false);
            row.put("substituteOf", "");
            row.put("insufficient", insufficient);
            String rowKey = bom.getBomId() + ":" + bomItem.getItemId();
            row.put("rowKey", rowKey);
            row.put("level", 1);
            row.put("parentRowKey", null);
            row.put("rowType", "PRODUCT_BOM");
            row.put("sourceType", bomItem.getSourceType());
            row.put("needsProduction", isManufacturingParent(bomItem));
            row.put("expanded", false);
            row.put("claimable", !isManufacturingParent(bomItem)
                    || qtyPick.compareTo(BigDecimal.ZERO) > 0);
            rows.add(row);
            if ((includeMfg || "GROUP".equalsIgnoreCase(groupBy)) && insufficient
                    && "make".equals(bomItem.getSourceType()) && bomItem.getSubBomId() != null) {
                int before = rows.size();
                appendMfgRows(rows, bomItem, qtyNeeded.subtract(qtyPick), String.valueOf(rowKey), 1,
                        new java.util.HashSet<>(), workOrderId, ownReservations);
                if (rows.size() > before) {
                    row.put("expanded", true);
                    row.put("insufficient", false);
                }
            }
            // 首选不足 → 替代料行
            if (insufficient && bomItem.getSubstituteJson() != null && !bomItem.getSubstituteJson().isEmpty()
                    && !"[]".equals(bomItem.getSubstituteJson())) {
                try {
                    java.util.List<java.util.Map<String, Object>> subs = new com.fasterxml.jackson.databind.ObjectMapper()
                            .readValue(bomItem.getSubstituteJson(),
                                    new com.fasterxml.jackson.core.type.TypeReference<java.util.List<java.util.Map<String, Object>>>() {});
                    BigDecimal shortage = qtyNeeded.subtract(qtyPick); // qtyNeeded 已是剩余需求
                    for (java.util.Map<String, Object> sub : subs) {
                        Object subId = sub.get("materialId");
                        if (subId == null) continue;
                        Long subMaterialId = Long.valueOf(subId.toString());
                        BigDecimal ratio = sub.get("ratio") != null ? new BigDecimal(sub.get("ratio").toString()) : BigDecimal.ONE;
                        var substitute = materialMapper.selectById(subMaterialId);
                        if (substitute == null || substitute.getUnit() == null) throw new BusinessException("替代料库存档案/单位缺失");
                        if (ratio.signum() <= 0) throw new BusinessException("替代料换算比例必须大于0");
                        BigDecimal subNeed = com.jjx.production.domain.model.BomConsumptionCalculator.roundStock(
                                com.jjx.production.domain.model.ExactQuantity.fromDecimal(shortage).multiply(
                                        com.jjx.production.domain.model.ExactQuantity.fromDecimal(ratio)), substitute.getUnit());
                        BigDecimal subAvail = fifoAvailable(subMaterialId, workOrderId, ownReservations);
                        if (subAvail.compareTo(BigDecimal.ZERO) > 0) {
                            com.jjx.inventory.domain.InventoryMaterial subMat = materialMapper.selectById(subMaterialId);
                            java.util.Map<String, Object> subRow = new java.util.LinkedHashMap<>();
                            subRow.put("materialId", subMaterialId);
                            subRow.put("bomItemId", bomItem.getItemId());
                            subRow.put("materialCode", subMat != null ? subMat.getMaterialCode() : String.valueOf(subMaterialId));
                            subRow.put("materialName", subMat != null ? subMat.getMaterialName() : (sub.get("materialName") != null ? sub.get("materialName") : ""));
                            subRow.put("specification", subMat != null && subMat.getSpecification() != null ? subMat.getSpecification() : "");
                            subRow.put("unit", subMat != null && subMat.getUnit() != null ? subMat.getUnit() : "PCS");
                            subRow.put("qtyNeeded", subNeed);
                            subRow.put("available", subAvail);
                            subRow.put("qtyPick", subNeed.min(subAvail));
                            subRow.put("substitute", true);
                            subRow.put("substituteOf", bomItem.getMaterialCode());
                            subRow.put("insufficient", subNeed.compareTo(subAvail) > 0);
                            subRow.put("needsProduction", false);
                            subRow.put("expanded", false);
                            subRow.put("claimable", true);
                            rows.add(subRow);
                            break; // 只取第一个可用替代料
                        }
                    }
                } catch (Exception e) {
                    log.warn("替代料预览解析失败: {}", e.getMessage());
                }
            }
        }
        if (groupBy != null && "GROUP".equalsIgnoreCase(groupBy)) {
            return groupPreviewRowsByProcess(rows);
        }
        return rows;
    }

    /**
     * 按指定 BOM 与产出数量生成料件层默认需求行（同一套领料预览规则）。
     * 供用料计算方案在成品/半成品抵扣后复用，不改变旧工单领料预览的已领扣减口径。
     */
    @Override
    public List<Map<String, Object>> previewMaterialRows(Long bomId, BigDecimal outputQuantity, boolean includeMfg) {
        return previewMaterialRows(bomId, outputQuantity, includeMfg, Map.of());
    }

    @Override
    public List<Map<String, Object>> previewMaterialRows(Long bomId, BigDecimal outputQuantity, boolean includeMfg,
                                                         Map<Long, BigDecimal> projectRemaining) {
        if (bomId == null) throw new BusinessException("未绑定有效BOM，无法计算用料");
        if (outputQuantity == null || outputQuantity.signum() <= 0) return List.of();
        com.jjx.engineering.domain.entity.EngineeringBom bom = engineeringBomMapper.selectById(bomId);
        if (bom == null) throw new BusinessException("BOM不存在：" + bomId);
        List<com.jjx.engineering.domain.entity.EngineeringBomItem> bomItems = productBomItemMapper.selectList(
                new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                        .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId, bomId));
        if (bomItems.isEmpty()) throw new BusinessException("BOM[" + bom.getBomCode() + "]无明细");
        requireStockPickableItems(bomItems);
        return buildPreviewRows(bom, bomItems, outputQuantity, Map.of(), includeMfg, null, projectRemaining,
                null, java.util.Map.of());
    }

    /** 正常领料预览与用料方案共用的行生成规则；不处理补产专用分支。 */
    private List<Map<String, Object>> buildPreviewRows(
            com.jjx.engineering.domain.entity.EngineeringBom bom,
            List<com.jjx.engineering.domain.entity.EngineeringBomItem> bomItems,
            BigDecimal outputQuantity, Map<Long, BigDecimal> pickedMap,
            boolean includeMfg, String groupBy, Map<Long, BigDecimal> projectRemaining,
            Long workOrderId, Map<Long, BigDecimal> ownReservations) {
        requireStockPickableItems(bomItems);
        List<Map<String, Object>> rows = new ArrayList<>();
        var demandsByItem = stockDemandsByItem(bomItems, outputQuantity, projectRemaining);
        Map<Long, BigDecimal> availableMap = new HashMap<>();
        for (var bomItem : bomItems) {
            if (!isStockPickable(bomItem)) continue;
            BigDecimal available = BigDecimal.ZERO;
            try {
                for (InventoryStockItem si : stockItemMapper.selectFIFOAvailable(bomItem.getMaterialId())) {
                    available = available.add(productionPickAvailable(workOrderId, ownReservations, si));
                }
            } catch (Exception e) {
                log.warn("领料预检查询库存失败: materialId={}, err={}", bomItem.getMaterialId(), e.getMessage());
            }
            availableMap.put(bomItem.getMaterialId(), available);
        }
        for (var bomItem : bomItems) {
            if (!isStockPickable(bomItem)) continue;
            BigDecimal demand = demandsByItem.getOrDefault(bomItem, BigDecimal.ZERO);
            BigDecimal picked = pickedMap.getOrDefault(bomItem.getItemId(), BigDecimal.ZERO);
            BigDecimal remaining = demand.subtract(picked);
            if (remaining.compareTo(BigDecimal.ZERO) < 0) remaining = BigDecimal.ZERO;
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) continue;
            BigDecimal qtyNeeded = remaining;
            BigDecimal available = availableMap.getOrDefault(bomItem.getMaterialId(), BigDecimal.ZERO);
            BigDecimal qtyPick = qtyNeeded.min(available);
            boolean insufficient = qtyPick.compareTo(qtyNeeded) < 0;
            availableMap.put(bomItem.getMaterialId(), available.subtract(qtyPick));
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("materialId", bomItem.getMaterialId());
            row.put("bomItemId", bomItem.getItemId());
            row.put("materialCode", bomItem.getMaterialCode());
            row.put("materialName", bomItem.getMaterialName());
            row.put("processId", bomItem.getProcessId());
            row.put("processName", bomItem.getProcessName());
            row.put("specification", bomItem.getSpecification() != null ? bomItem.getSpecification() : "");
            row.put("unit", materialMapper.selectById(bomItem.getMaterialId()).getUnit());
            row.put("bomUnit", bomItem.getUnit());
            row.put("baseQty", bomItem.getBaseQty());
            row.put("moduleQty", bomItem.getModuleQty());
            row.put("lossRate", bomItem.getLossRate() != null ? bomItem.getLossRate() : 0);
            row.put("demand", demand);
            row.put("picked", picked);
            row.put("qtyNeeded", qtyNeeded);
            row.put("available", available);
            row.put("qtyPick", qtyPick);
            row.put("substitute", false);
            row.put("substituteOf", "");
            row.put("insufficient", insufficient);
            String rowKey = bom.getBomId() + ":" + bomItem.getItemId();
            row.put("rowKey", rowKey);
            row.put("level", 1);
            row.put("parentRowKey", null);
            row.put("rowType", "PRODUCT_BOM");
            row.put("sourceType", bomItem.getSourceType());
            row.put("needsProduction", isManufacturingParent(bomItem));
            row.put("expanded", false);
            row.put("claimable", !isManufacturingParent(bomItem)
                    || qtyPick.compareTo(BigDecimal.ZERO) > 0);
            rows.add(row);
            if ((includeMfg || "GROUP".equalsIgnoreCase(groupBy)) && insufficient
                    && "make".equals(bomItem.getSourceType()) && bomItem.getSubBomId() != null) {
                int before = rows.size();
                appendMfgRows(rows, bomItem, qtyNeeded.subtract(qtyPick), String.valueOf(rowKey), 1,
                        new java.util.HashSet<>(), workOrderId, ownReservations);
                if (rows.size() > before) {
                    row.put("expanded", true);
                    row.put("insufficient", false);
                }
            }
            if (insufficient && bomItem.getSubstituteJson() != null && !bomItem.getSubstituteJson().isEmpty()
                    && !"[]".equals(bomItem.getSubstituteJson())) {
                try {
                    List<Map<String, Object>> subs = new com.fasterxml.jackson.databind.ObjectMapper()
                            .readValue(bomItem.getSubstituteJson(),
                                    new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {});
                    BigDecimal shortage = qtyNeeded.subtract(qtyPick);
                    for (Map<String, Object> sub : subs) {
                        Object subId = sub.get("materialId");
                        if (subId == null) continue;
                        Long subMaterialId = Long.valueOf(subId.toString());
                        BigDecimal ratio = sub.get("ratio") != null
                                ? new BigDecimal(sub.get("ratio").toString()) : BigDecimal.ONE;
                        var substitute = materialMapper.selectById(subMaterialId);
                        if (substitute == null || substitute.getUnit() == null)
                            throw new BusinessException("替代料库存档案/单位缺失");
                        if (ratio.signum() <= 0) throw new BusinessException("替代料换算比例必须大于0");
                        BigDecimal subNeed = com.jjx.production.domain.model.BomConsumptionCalculator.roundStock(
                                com.jjx.production.domain.model.ExactQuantity.fromDecimal(shortage).multiply(
                                        com.jjx.production.domain.model.ExactQuantity.fromDecimal(ratio)),
                                substitute.getUnit());
                        BigDecimal subAvail = fifoAvailable(subMaterialId, workOrderId, ownReservations);
                        if (subAvail.compareTo(BigDecimal.ZERO) > 0) {
                            Map<String, Object> subRow = new java.util.LinkedHashMap<>();
                            subRow.put("materialId", subMaterialId);
                            subRow.put("bomItemId", bomItem.getItemId());
                            subRow.put("materialCode", substitute.getMaterialCode());
                            subRow.put("materialName", substitute.getMaterialName());
                            subRow.put("specification", substitute.getSpecification() != null
                                    ? substitute.getSpecification() : "");
                            subRow.put("unit", substitute.getUnit());
                            subRow.put("qtyNeeded", subNeed);
                            subRow.put("available", subAvail);
                            subRow.put("qtyPick", subNeed.min(subAvail));
                            subRow.put("substitute", true);
                            subRow.put("substituteOf", bomItem.getMaterialCode());
                            subRow.put("insufficient", subNeed.compareTo(subAvail) > 0);
                            subRow.put("needsProduction", false);
                            subRow.put("expanded", false);
                            subRow.put("claimable", true);
                            rows.add(subRow);
                            break;
                        }
                    }
                } catch (Exception e) {
                    log.warn("替代料预览解析失败: {}", e.getMessage());
                }
            }
        }
        if (groupBy != null && "GROUP".equalsIgnoreCase(groupBy)) return groupPreviewRowsByProcess(rows);
        return rows;
    }

    /**
     * dev-20261022-019：把平铺领料预览按「组合」聚合——连续且项目相同的行归为一组。
     * 半成品档案按项目名做一次匹配（分类根SEMI），匹配不到标记 semiMatched=false，由前端提示建档。
     */
    /** 按制造 BOM 展开二级原料行：只展开缺口，深度/循环/产出校验，失败不阻断本层。 */
    private void appendMfgRows(java.util.List<java.util.Map<String, Object>> rows,
                               com.jjx.engineering.domain.entity.EngineeringBomItem parent,
                               BigDecimal shortage, String parentRowKey, int level,
                               java.util.Set<Long> path,
                               Long workOrderId, java.util.Map<Long, BigDecimal> ownReservations) {
        if (shortage.signum() <= 0 || level >= 32) return;
        Long subBomId = parent.getSubBomId();
        if (subBomId == null || path.contains(subBomId)) return;
        com.jjx.engineering.domain.entity.EngineeringBom head = engineeringBomMapper.selectById(subBomId);
        if (head == null || !"MATERIAL".equalsIgnoreCase(head.getOutputType())
                || !java.util.Objects.equals(head.getOutputId(), parent.getMaterialId())) return;
        java.util.List<com.jjx.engineering.domain.entity.EngineeringBomItem> children = productBomItemMapper.selectList(
                new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                        .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId, subBomId));
        if (children.isEmpty()) return;
        path.add(subBomId);
        for (com.jjx.engineering.domain.entity.EngineeringBomItem child : children) {
            if (child.getMaterialId() == null || child.getQuantity() == null) continue;
            BigDecimal need = com.jjx.production.domain.model.BomConsumptionCalculator.roundStock(
                    com.jjx.production.domain.model.ExactQuantity.fromDecimal(shortage)
                            .multiply(com.jjx.production.domain.model.ExactQuantity.fromDecimal(child.getQuantity())),
                    child.getUnit());
            BigDecimal available = fifoAvailable(child.getMaterialId(), workOrderId, ownReservations);
            BigDecimal pick = need.min(available);
            String rowKey = parentRowKey + "/" + subBomId + ":" + child.getItemId();
            java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("rowKey", rowKey);
            row.put("level", level + 1);
            row.put("parentRowKey", parentRowKey);
            row.put("rowType", "MFG_BOM");
            row.put("bomItemId", child.getItemId());
            row.put("materialId", child.getMaterialId());
            row.put("materialCode", child.getMaterialCode());
            row.put("materialName", child.getMaterialName());
            row.put("processId", child.getProcessId());
            row.put("processName", child.getProcessName());
            row.put("specification", child.getSpecification() != null ? child.getSpecification() : "");
            row.put("unit", child.getUnit());
            row.put("pitchMm", child.getPitchMm());
            row.put("baseQty", child.getBaseQty() != null ? child.getBaseQty() : BigDecimal.ONE);
            row.put("moduleQty", child.getModuleQty());
            row.put("qtyNeeded", need);
            row.put("available", available);
            row.put("qtyPick", pick);
            row.put("substitute", false);
            row.put("substituteOf", "");
            row.put("insufficient", pick.compareTo(need) < 0);
            row.put("sourceType", child.getSourceType());
            row.put("needsProduction", isManufacturingParent(child));
            row.put("expanded", false);
            row.put("claimable", !isManufacturingParent(child)
                    || pick.compareTo(BigDecimal.ZERO) > 0);
            rows.add(row);
            if (pick.compareTo(need) < 0 && "make".equals(child.getSourceType()) && child.getSubBomId() != null) {
                int before = rows.size();
                appendMfgRows(rows, child, need.subtract(pick), rowKey, level + 1, path, workOrderId, ownReservations);
                if (rows.size() > before) {
                    row.put("expanded", true);
                    row.put("insufficient", false);
                }
            }
        }
        path.remove(subBomId);
    }

    private BigDecimal fifoAvailable(Long materialId) {
        return fifoAvailable(materialId, null, null);
    }

    private BigDecimal fifoAvailable(Long materialId, Long workOrderId,
                                     Map<Long, BigDecimal> ownReservations) {
        BigDecimal available = BigDecimal.ZERO;
        try {
            for (InventoryStockItem si : stockItemMapper.selectFIFOAvailable(materialId)) {
                available = available.add(productionPickAvailable(workOrderId, ownReservations, si));
            }
        } catch (Exception e) {
            log.warn("领料预检查询库存失败: materialId={}, err={}", materialId, e.getMessage());
        }
        return available;
    }

    /** 查询本工单已确认制造需求的自有批次预占；只读，失败按无自有预占处理，避免放宽他人占用。 */
    private Map<Long, BigDecimal> ownManufacturingReservations(Long workOrderId) {
        if (workOrderId == null || manufacturingAllocations == null) return java.util.Map.of();
        try {
            Map<Long, BigDecimal> owned = manufacturingAllocations.ownedStockQuantitiesForWorkOrder(workOrderId);
            return owned == null ? java.util.Map.of() : owned;
        } catch (Exception e) {
            log.warn("查询本工单制造需求预占失败: workOrderId={}, err={}", workOrderId, e.getMessage());
            return java.util.Map.of();
        }
    }

    /** 可用量=库存−全部预占+本工单自有制造需求预占；旧订单预留、其他工单预占仍不可用。 */
    private BigDecimal productionPickAvailable(Long workOrderId, Map<Long, BigDecimal> ownReservations,
                                               InventoryStockItem si) {
        BigDecimal quantity = si.getQuantity() == null ? BigDecimal.ZERO : si.getQuantity();
        BigDecimal reserved = si.getReservedQuantity() == null ? BigDecimal.ZERO : si.getReservedQuantity();
        if (workOrderId == null) return quantity.subtract(reserved);
        BigDecimal owned = ownReservations == null ? BigDecimal.ZERO
                : ownReservations.getOrDefault(si.getItemId(), BigDecimal.ZERO);
        BigDecimal own = owned.min(reserved).max(BigDecimal.ZERO);
        return quantity.subtract(reserved).add(own).max(BigDecimal.ZERO);
    }

    private java.util.List<java.util.Map<String, Object>> groupPreviewRowsByProcess(
            java.util.List<java.util.Map<String, Object>> rows) {
        java.util.List<java.util.Map<String, Object>> groups = new java.util.ArrayList<>();
        // 制造BOM下级原料与父行同属一个组合：先按 rowKey/parentRowKey 把平铺行归到顶层根行，
        // 顶层根行仍按原口径「连续且项目相同」聚合，避免子行被拆成“独立材料”。
        java.util.Map<java.util.Map<String, Object>, java.util.Map<String, Object>> rootOfRow =
                new java.util.IdentityHashMap<>();
        java.util.Map<String, java.util.Map<String, Object>> rowByKey = new java.util.HashMap<>();
        java.util.List<java.util.Map<String, Object>> roots = new java.util.ArrayList<>();
        for (java.util.Map<String, Object> row : rows) {
            Object parentKey = row.get("parentRowKey");
            java.util.Map<String, Object> parent = parentKey == null ? null : rowByKey.get(String.valueOf(parentKey));
            java.util.Map<String, Object> root = parent == null ? null : rootOfRow.get(parent);
            if (root == null) {
                root = row;
                roots.add(row);
            }
            rootOfRow.put(row, root);
            Object key = row.get("rowKey");
            if (key != null) rowByKey.put(String.valueOf(key), row);
        }
        java.util.Map<java.util.Map<String, Object>, java.util.List<java.util.Map<String, Object>>> rowsByRoot =
                new java.util.IdentityHashMap<>();
        for (java.util.Map<String, Object> row : rows) {
            rowsByRoot.computeIfAbsent(rootOfRow.get(row), k -> new java.util.ArrayList<>()).add(row);
        }
        int index = 0;
        while (index < roots.size()) {
            java.util.Map<String, Object> first = roots.get(index);
            String key = previewProcessKey(first);
            java.util.List<java.util.Map<String, Object>> children = new java.util.ArrayList<>();
            children.addAll(rowsByRoot.get(first));
            int next = index + 1;
            while (key != null && next < roots.size() && key.equals(previewProcessKey(roots.get(next)))) {
                children.addAll(rowsByRoot.get(roots.get(next)));
                next++;
            }
            if (key == null) {
                // 无项目的独立材料：单独成组（groupKey 为空），保持可辨认
                groups.add(singleRowGroup(first, children));
                index++;
                continue;
            }
            java.util.Map<String, Object> group = new java.util.LinkedHashMap<>();
            group.put("groupKey", key);
            group.put("processId", first.get("processId"));
            group.put("processName", first.get("processName"));
            group.put("isGroup", true);
            group.put("qtyPick", sumClaimableQtyPick(children));
            group.put("materialCount", countClaimableRows(children));
            group.put("insufficient", hasClaimableShortage(children));
            group.put("children", children);
            fillSemiMaterial(group, String.valueOf(first.get("processName")));
            groups.add(group);
            index = next;
        }
        return groups;
    }

    private java.util.Map<String, Object> singleRowGroup(
            java.util.Map<String, Object> row, java.util.List<java.util.Map<String, Object>> children) {
        java.util.Map<String, Object> group = new java.util.LinkedHashMap<>();
        group.put("groupKey", "");
        group.put("processId", null);
        group.put("processName", null);
        group.put("isGroup", false);
        group.put("qtyPick", sumClaimableQtyPick(children));
        group.put("materialCount", countClaimableRows(children));
        group.put("insufficient", hasClaimableShortage(children));
        group.put("children", children);
        group.put("semiMatched", false);
        return group;
    }

    /** 组合合计只汇总可领取行；制造父行需生产/已展开且无实发时不算可领取。 */
    private static boolean isClaimablePreviewRow(java.util.Map<String, Object> row) {
        return !Boolean.FALSE.equals(row.get("claimable"))
                && !Boolean.TRUE.equals(row.get("isBomDetail"));
    }

    private static java.math.BigDecimal sumClaimableQtyPick(java.util.List<java.util.Map<String, Object>> children) {
        java.math.BigDecimal sum = java.math.BigDecimal.ZERO;
        for (java.util.Map<String, Object> child : children) {
            if (!isClaimablePreviewRow(child)) continue;
            Object qty = child.get("qtyPick");
            if (qty instanceof java.math.BigDecimal bd) sum = sum.add(bd);
        }
        return sum;
    }

    private static int countClaimableRows(java.util.List<java.util.Map<String, Object>> children) {
        int count = 0;
        for (java.util.Map<String, Object> child : children) {
            if (isClaimablePreviewRow(child)) count++;
        }
        return count;
    }

    /** 缺料只统计真实原料行：父行（需生产/制造父行）不参与缺料。 */
    private static boolean hasClaimableShortage(java.util.List<java.util.Map<String, Object>> children) {
        for (java.util.Map<String, Object> child : children) {
            if (isClaimablePreviewRow(child) && !Boolean.TRUE.equals(child.get("needsProduction"))
                    && Boolean.TRUE.equals(child.get("insufficient"))) {
                return true;
            }
        }
        return false;
    }

    private String previewProcessKey(java.util.Map<String, Object> row) {
        Object pid = row.get("processId");
        Object pname = row.get("processName");
        if (pid != null && !String.valueOf(pid).isBlank() && !"null".equals(String.valueOf(pid))) {
            return "p:" + pid;
        }
        if (pname != null && !String.valueOf(pname).isBlank()) {
            return "n:" + String.valueOf(pname).trim();
        }
        return null;
    }

    /** 组合 -> 半成品档案匹配（按项目名 + 分类根SEMI），匹配不到时标记 semiMatched=false */
    private void fillSemiMaterial(java.util.Map<String, Object> group, String processName) {
        group.put("semiMatched", false);
        group.put("semiMaterialId", null);
        if (processName == null || processName.isBlank()) return;
        try {
            List<java.util.Map<String, Object>> found = jdbcTemplate.queryForList(
                    "SELECT m.material_id FROM inventory_material m JOIN inventory_material_category c ON c.category_id=m.category_id WHERE m.material_name=? AND SUBSTRING_INDEX(c.category_path, '/', 1)='SEMI' AND m.status=1 LIMIT 1",
                    processName.trim());
            if (!found.isEmpty()) {
                group.put("semiMatched", true);
                group.put("semiMaterialId", found.get(0).get("material_id"));
            }
        } catch (Exception e) {
            log.warn("组合半成品匹配失败: processName={}, err={}", processName, e.getMessage());
        }
    }

    /** 兼容旧调用：不传超领原因。 */
    @Override
    public Long createFromProduction(Long workOrderId, java.util.List<java.util.Map<String, Object>> adjustedItems) {
        return createFromProduction(workOrderId, adjustedItems, null);
    }

    /**
     * 2026-08-18：支持领料预览调整（adjustedItems：materialId→quantity）；允许超领（上限=可用库存），超领必须填原因并走审批。
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Long createFromProduction(Long workOrderId, java.util.List<java.util.Map<String, Object>> adjustedItems,
                                     String overIssueReason) {
        log.info("从生产工单创建出库单: workOrderId={}", workOrderId);

        // 1. 查询生产工单
        com.jjx.production.domain.entity.ProductionOrder prodOrder =
                productionOrderMapper.selectById(workOrderId);
        if (prodOrder == null) {
            throw new BusinessException("生产工单不存在: " + workOrderId);
        }
        validateProductionWorkOrder(prodOrder);

        // 2. 与预览、打印使用同一个工单 BOM 版本。
        com.jjx.engineering.domain.entity.EngineeringBom bom = productionBomResolver.resolve(prodOrder);
        if (bom == null) {
            log.warn("生产工单{}的产品{}无生效BOM，跳过自动领料", workOrderId, prodOrder.getProductCode());
            return null;
        }

        // 3. 查询BOM明细
        LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem> itemWrapper =
                new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                        .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId, bom.getBomId());
        List<com.jjx.engineering.domain.entity.EngineeringBomItem> bomItems = productBomItemMapper.selectList(itemWrapper);
        if (bomItems.isEmpty()) {
            log.warn("BOM{}无明细，无法自动领料", bom.getBomCode());
            return null;
        }

        requireStockPickableItems(bomItems);
        var demandsByItem = stockDemandsByItem(bomItems, prodOrder.getPlannedQuantity());

        // 4. 创建出库单
        // dev-20261008-018：出库单号标准化
        String outboundNo = redisSequenceService.generateBusinessNumberByType("outbound_pick", "PICK", "yyMMdd", 3);
        // 检查是否已生成
        LambdaQueryWrapper<InventoryOutboundOrder> existCheck = new LambdaQueryWrapper<InventoryOutboundOrder>()
                .eq(InventoryOutboundOrder::getOutboundNo, outboundNo);
        if (outboundOrderMapper.selectCount(existCheck) > 0) {
            log.warn("生产工单{}的领料单已存在", workOrderId);
            throw new BusinessException("该工单已生成过领料单（" + outboundNo + "），如需补领请使用「追加领料」（再次点击生成领料单按钮）");
        }

        InventoryOutboundOrder order = new InventoryOutboundOrder();
        order.setOutboundNo(outboundNo);
        order.setOutboundType(OutboundTypeEnum.PRODUCTION.getCode());
        order.setSourceType("work_order");
        order.setSourceId(workOrderId);
        order.setSourceNo(prodOrder.getOrderNo());
        order.setTraceId(prodOrder.getTraceId()); // 链路追踪（DEV-568）：工单→领料出库单继承
        order.setOutboundDate(LocalDate.now());
        // 默认取第一个启用仓库（工单无仓库字段）
        // 2026-08-18：查不到启用仓库时明确报错（原静默跳过导致 warehouse_id NULL → SQL 裸错）
        order.setWarehouseId(getDefaultWarehouseOrThrow().getWarehouseId());
        order.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        outboundOrderMapper.insert(order);

        // 5. 创建出库单明细
        int sort = 1;
        BigDecimal totalQty = BigDecimal.ZERO;
        BigDecimal overIssueQty = BigDecimal.ZERO;
        // 045定稿：领料预检按本次领料数量查可用量，不足允许部分领料开工（不再全量拦截）
        // 首领单按可用量部分领，剩余靠追加领料(033 createProductionPick)补
        java.util.Map<Long, BigDecimal> ownReservations = ownManufacturingReservations(workOrderId);
        java.util.Map<Long, BigDecimal> availableMap = new java.util.HashMap<>();
        for (com.jjx.engineering.domain.entity.EngineeringBomItem bomItem : bomItems) {
            if (!isStockPickable(bomItem)) continue;
            BigDecimal available = BigDecimal.ZERO;
            try {
                List<InventoryStockItem> fifoItems = stockItemMapper.selectFIFOAvailable(bomItem.getMaterialId());
                for (InventoryStockItem si : fifoItems) {
                    available = available.add(productionPickAvailable(workOrderId, ownReservations, si));
                }
            } catch (Exception e) {
                log.warn("领料预检查询库存失败: materialId={}, err={}", bomItem.getMaterialId(), e.getMessage());
            }
            availableMap.put(bomItem.getMaterialId(), available);
        }

        for (com.jjx.engineering.domain.entity.EngineeringBomItem bomItem : bomItems) {
            if (!isStockPickable(bomItem)) continue;

            BigDecimal qtyNeeded = demandsByItem.getOrDefault(bomItem, BigDecimal.ZERO);

            // 034/048定稿：首选料可用不足时，按 substitute_json 优先级尝试替代料（模数换算：替代需求量=原需求量×ratio）
            BigDecimal available = availableMap.getOrDefault(bomItem.getMaterialId(), BigDecimal.ZERO);
            Long pickMaterialId = bomItem.getMaterialId();
            String pickCode = bomItem.getMaterialCode();
            String pickName = bomItem.getMaterialName();
            String pickSpec = bomItem.getSpecification();
            String pickUnit = materialMapper.selectById(bomItem.getMaterialId()).getUnit();
            BigDecimal qtyPick = qtyNeeded.min(available);
            // 预览调整：0 ≤ 调整 ≤ 可用库存；超过需求的部分为超领，需填原因并走审批
            if (adjustedItems != null) {
                for (java.util.Map<String, Object> adj : adjustedItems) {
                    if (adj.get("materialId") == null || adj.get("quantity") == null) continue;
                    if (bomItem.getMaterialId().longValue() == ((Number) adj.get("materialId")).longValue()) {
                        BigDecimal adjQty = new BigDecimal(String.valueOf(adj.get("quantity")));
                        qtyPick = adjQty.max(BigDecimal.ZERO).min(available);
                        break;
                    }
                }
            }
            if (qtyPick.compareTo(qtyNeeded) > 0) {
                overIssueQty = overIssueQty.add(qtyPick.subtract(qtyNeeded));
            }
            if (qtyPick.compareTo(qtyNeeded) < 0) {
                // 首选料不足 → 尝试替代料（034：A料缺货用B料替代，按模数换算）
                BigDecimal shortage = qtyNeeded.subtract(qtyPick);
                try {
                    if (bomItem.getSubstituteJson() != null && !bomItem.getSubstituteJson().isEmpty()
                            && !"[]".equals(bomItem.getSubstituteJson())) {
                        java.util.List<java.util.Map<String, Object>> subs =
                                com.fasterxml.jackson.databind.ObjectMapper.class.cast(
                                        new com.fasterxml.jackson.databind.ObjectMapper())
                                        .readValue(bomItem.getSubstituteJson(),
                                                new com.fasterxml.jackson.core.type.TypeReference<java.util.List<java.util.Map<String, Object>>>() {});
                        if (subs != null) {
                            for (java.util.Map<String, Object> sub : subs) {
                                Object subId = sub.get("materialId");
                                if (subId == null) continue;
                                Long subMaterialId = Long.valueOf(subId.toString());
                                BigDecimal ratio = sub.get("ratio") != null
                                        ? new BigDecimal(sub.get("ratio").toString()) : BigDecimal.ONE;
                                var substitute = materialMapper.selectById(subMaterialId);
                        if (substitute == null || substitute.getUnit() == null) throw new BusinessException("替代料库存档案/单位缺失");
                        if (ratio.signum() <= 0) throw new BusinessException("替代料换算比例必须大于0");
                        BigDecimal subNeed = com.jjx.production.domain.model.BomConsumptionCalculator.roundStock(
                                com.jjx.production.domain.model.ExactQuantity.fromDecimal(shortage).multiply(
                                        com.jjx.production.domain.model.ExactQuantity.fromDecimal(ratio)), substitute.getUnit());
                                BigDecimal subAvail = fifoAvailable(subMaterialId, workOrderId, ownReservations);
                                if (subAvail.compareTo(BigDecimal.ZERO) > 0) {
                                    BigDecimal subPick = subNeed.min(subAvail);
                                    com.jjx.inventory.domain.InventoryMaterial subMat = materialMapper.selectById(subMaterialId);
                                    // 替代料明细（替换留痕：remark 标原物料）
                                    InventoryOutboundItem subItem = new InventoryOutboundItem();
                                    subItem.setOutboundId(order.getOutboundId());
                                    subItem.setMaterialId(subMaterialId);
                                    subItem.setMaterialCode(subMat != null ? subMat.getMaterialCode() : String.valueOf(subMaterialId));
                                    subItem.setMaterialName(subMat != null ? subMat.getMaterialName() : (String) sub.get("materialName"));
                                    subItem.setQuantity(subPick);
                                    subItem.setUnit(subMat.getUnit());
                                    subItem.setSourceBomItemId(bomItem.getItemId());
                                    subItem.setCoverageQuantity(subPick.divide(ratio, 4, java.math.RoundingMode.HALF_UP));
                                    subItem.setSortOrder(sort++);
                                    subItem.setRemark("替代料替换[" + pickCode + "]（模数" + ratio + "）");
                                    try {
                                        List<InventoryStockItem> subFifo2 = stockItemMapper.selectFIFOAvailable(subMaterialId);
                                        if (!subFifo2.isEmpty() && subFifo2.get(0).getLocationId() != null) {
                                            subItem.setLocationId(subFifo2.get(0).getLocationId());
                                        }
                                    } catch (Exception e) {
                                        log.warn("替代料推荐库位失败: {}", e.getMessage());
                                    }
                                    outboundItemMapper.insert(subItem);
                                    totalQty = totalQty.add(subPick);
                                    log.info("034替代料替换：{}缺{}，用替代料{}领{}（模数{}）",
                                            pickCode, shortage, subItem.getMaterialCode(), subPick, ratio);
                                    break; // 替代成功即停
                                }
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("替代料解析/领料失败（不影响主料领料）: {}", e.getMessage());
                }
            }
            // 首选料仍领可用部分（可为0：全部由替代料覆盖则跳过）
            if (qtyPick.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            if (qtyPick.compareTo(qtyNeeded) < 0) {
                log.warn("物料[{}]库存不足（需{}可用{}），本次按可用量领{}，剩余可追加领料",
                        pickCode, qtyNeeded, available, qtyPick);
            }

            availableMap.put(bomItem.getMaterialId(), available.subtract(qtyPick));
            InventoryOutboundItem outItem = new InventoryOutboundItem();
            outItem.setOutboundId(order.getOutboundId());
            outItem.setMaterialId(pickMaterialId);
            outItem.setMaterialCode(pickCode);
            outItem.setMaterialName(pickName);
            outItem.setSpecification(pickSpec);
            outItem.setUnit(pickUnit);
            outItem.setQuantity(qtyPick);
            outItem.setSourceBomItemId(bomItem.getItemId());
            outItem.setCoverageQuantity(qtyPick);
            outItem.setSortOrder(sort++);
            // DEV-693：预填 FIFO 推荐库位（最早批次所在库位），供仓管按位拣货；确认时优先从该库位扣减
            try {
                List<InventoryStockItem> fifoItems = stockItemMapper.selectFIFOAvailable(bomItem.getMaterialId());
                if (!fifoItems.isEmpty() && fifoItems.get(0).getLocationId() != null) {
                    outItem.setLocationId(fifoItems.get(0).getLocationId());
                }
            } catch (Exception e) {
                log.warn("领料单推荐库位失败(跳过): materialId={}, err={}", bomItem.getMaterialId(), e.getMessage());
            }
            totalQty = totalQty.add(qtyPick);
            outboundItemMapper.insert(outItem);
        }

        // 超领：必须填写原因；单据保持待审批，审批通过后才能发料
        if (overIssueQty.signum() > 0) {
            if (overIssueReason == null || overIssueReason.isBlank()) {
                throw new BusinessException("存在超领，必须填写超领原因");
            }
            order.setRemark("超领原因：" + overIssueReason.trim());
        }

        // 6. 2026-08-18：明细为空（所有物料可用量 0，库存不足）→ 不建空壳单，回滚并明确提示
        if (sort == 1) {
            throw new BusinessException("库存不足，无法自动领料（请先入库或到生产领料页手工领料）");
        }

        // 7. 汇总并更新工单领料状态（待发料）
        order.setTotalQuantity(totalQty);
        outboundOrderMapper.updateById(order);
        prodOrder.setMaterialStatus(1);
        productionOrderMapper.updateById(prodOrder);

        // 方案 C：生产单完成建单后分配批次，不预占。
        reservePickItems(order.getOutboundId());

        log.info("生产领料单已生成(待发料): workOrderId={}, outboundId={}", workOrderId, order.getOutboundId());
        return order.getOutboundId();
    }

    @Override
    public java.util.List<java.util.Map<String, Object>> getPickRemaining(Long workOrderId) {
        java.util.List<java.util.Map<String, Object>> result = new java.util.ArrayList<>();
        com.jjx.production.domain.entity.ProductionOrder prodOrder = productionOrderMapper.selectById(workOrderId);
        if (prodOrder == null) {
            return result;
        }
        // BOM 需求量必须与本工单生成领料单时的版本一致。
        com.jjx.engineering.domain.entity.EngineeringBom bom = productionBomResolver.resolve(prodOrder);
        if (bom == null) {
            return result;
        }
        List<com.jjx.engineering.domain.entity.EngineeringBomItem> bomItems = productBomItemMapper.selectList(
                new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                        .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId, bom.getBomId()));
        var demandsByItem = stockDemandsByItem(bomItems, prodOrder.getPlannedQuantity());
        java.util.Map<Long, BigDecimal> pickedMap = sumPickedCoverageByBomItem(workOrderId, bomItems);
        for (com.jjx.engineering.domain.entity.EngineeringBomItem bomItem : bomItems) {
            if (!isStockPickable(bomItem)) continue;
            BigDecimal demand = demandsByItem.getOrDefault(bomItem, BigDecimal.ZERO);
            BigDecimal picked = pickedMap.getOrDefault(bomItem.getItemId(), BigDecimal.ZERO);
            BigDecimal remaining = demand.subtract(picked);
            if (remaining.compareTo(BigDecimal.ZERO) < 0) remaining = BigDecimal.ZERO;
            java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("materialId", bomItem.getMaterialId());
            row.put("materialCode", bomItem.getMaterialCode());
            row.put("materialName", bomItem.getMaterialName());
            row.put("demand", demand);
            row.put("picked", picked);
            row.put("remaining", remaining);
            row.put("unit", materialMapper.selectById(bomItem.getMaterialId()).getUnit());
            result.add(row);
        }
        return result;
    }

    /** 制造件父行：仅作分组/需生产行，库存不足时由制造BOM下级原料承接缺口。 */
    private static boolean isManufacturingParent(com.jjx.engineering.domain.entity.EngineeringBomItem item) {
        return item != null && "make".equals(item.getSourceType()) && item.getSubBomId() != null;
    }

    /** 本层领物料库存；下层BOM决定缺口补做方案，不排除已有半成品。 */
    private static boolean isStockPickable(com.jjx.engineering.domain.entity.EngineeringBomItem item) {
        return item != null && item.getMaterialId() != null
                && ("buy".equals(item.getSourceType())
                || "make".equals(item.getSourceType()));
    }

    private static void requireStockPickableItems(
            List<com.jjx.engineering.domain.entity.EngineeringBomItem> items) {
        if (items.stream().noneMatch(InventoryOutboundServiceImpl::isStockPickable)) {
            throw new BusinessException("BOM 无可直接领料的物料，请检查本层物料身份及来源类型");
        }
    }

    static java.util.Map<Long, BigDecimal> aggregateSupplementDemand(
            List<com.jjx.engineering.domain.entity.EngineeringBomItem> bomItems, BigDecimal supplementQuantity) {
        java.util.Map<Long, BigDecimal> demandByMaterial = new java.util.LinkedHashMap<>();
        if (bomItems == null || supplementQuantity == null || supplementQuantity.signum() <= 0) {
            return demandByMaterial;
        }
        for (com.jjx.engineering.domain.entity.EngineeringBomItem bomItem : bomItems) {
            if (!isStockPickable(bomItem)) continue;
            demandByMaterial.merge(bomItem.getMaterialId(), batchDemand(bomItem, supplementQuantity), BigDecimal::add);
        }
        return demandByMaterial;
    }

    /** 原始比例优先；只有缺少比例的历史行才读取旧单位用量快照。 */
    private static com.jjx.production.domain.model.ExactQuantity exactBatchDemand(
            com.jjx.engineering.domain.entity.EngineeringBomItem item, BigDecimal output) {
        return com.jjx.production.domain.model.BomConsumptionCalculator.appliedDemand(output,
                item.getBaseQty(), item.getModuleQty(), item.getQuantity(), item.getActualIssueQty(),
                item.getLossRate(), item.getMinIssueQty());
    }

    /** 同料先汇总精确耗用，仅终点按库存单位取整；分行分配保留BOM行追踪。 */
    private Map<com.jjx.engineering.domain.entity.EngineeringBomItem, BigDecimal> stockDemandsByItem(
            List<com.jjx.engineering.domain.entity.EngineeringBomItem> items, BigDecimal output) {
        return stockDemandsByItem(items, output, Map.of());
    }

    private Map<com.jjx.engineering.domain.entity.EngineeringBomItem, BigDecimal> stockDemandsByItem(
            List<com.jjx.engineering.domain.entity.EngineeringBomItem> items, BigDecimal output,
            Map<Long, BigDecimal> projectRemaining) {
        var exact = new java.util.IdentityHashMap<com.jjx.engineering.domain.entity.EngineeringBomItem,
                com.jjx.production.domain.model.ExactQuantity>();
        Map<Long, List<com.jjx.engineering.domain.entity.EngineeringBomItem>> groups = new java.util.LinkedHashMap<>();
        Map<Long, com.jjx.inventory.domain.InventoryMaterial> materials = new HashMap<>();
        for (var item : items) {
            if (!isStockPickable(item)) continue;
            validateStockPickScheme(item);
            var material = materials.computeIfAbsent(item.getMaterialId(), materialMapper::selectById);
            if (material == null || material.getUnit() == null || material.getUnit().isBlank())
                throw new BusinessException("BOM材料[" + item.getMaterialCode() + "]库存档案/单位缺失");
            BigDecimal itemOutput = output;
            if (projectRemaining != null && item.getProcessId() != null
                    && projectRemaining.get(item.getProcessId()) != null) {
                itemOutput = projectRemaining.get(item.getProcessId());
            }
            exact.put(item, exactBatchDemand(item, itemOutput).multiply(stockUnitFactor(item, material)));
            groups.computeIfAbsent(item.getMaterialId(), id -> new ArrayList<>()).add(item);
        }
        Map<com.jjx.engineering.domain.entity.EngineeringBomItem, BigDecimal> result = new java.util.IdentityHashMap<>();
        groups.forEach((id, group) -> {
            group.sort(java.util.Comparator.comparing(com.jjx.engineering.domain.entity.EngineeringBomItem::getItemId,
                    java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
            var total = com.jjx.production.domain.model.ExactQuantity.ZERO;
            for (var item : group) total = total.add(exact.get(item));
            BigDecimal left = com.jjx.production.domain.model.BomConsumptionCalculator.roundStock(total, materials.get(id).getUnit());
            for (int i = 0; i < group.size(); i++) {
                var item = group.get(i);
                BigDecimal allocated = i == group.size() - 1 ? left
                        : com.jjx.production.domain.model.BomConsumptionCalculator.roundStock(exact.get(item), materials.get(id).getUnit()).min(left);
                result.put(item, allocated); left = left.subtract(allocated);
            }
        });
        return result;
    }

    private void validateStockPickScheme(com.jjx.engineering.domain.entity.EngineeringBomItem item) {
        if ("make".equals(item.getSourceType()) && item.getSubBomId() != null)
            productionBomResolver.requireMaterialScheme(item.getSubBomId(), item.getMaterialId());
    }

    private com.jjx.production.domain.model.ExactQuantity stockUnitFactor(
            com.jjx.engineering.domain.entity.EngineeringBomItem item, com.jjx.inventory.domain.InventoryMaterial material) {
        return com.jjx.production.domain.model.BomConsumptionCalculator.conversion(item.getUnit(), material.getUnit(),
                item.getUnitFactor(), item.getUnitFactorBasis(), item.getUnitFactorSource(), material.getWidthMm(),
                material.getLengthMm(), "BOM材料[" + item.getMaterialCode() + "]").factor();
    }

    private Map<Long, BigDecimal> aggregateSupplementStockDemand(
            List<com.jjx.engineering.domain.entity.EngineeringBomItem> items, BigDecimal output) {
        Map<Long, BigDecimal> result = new java.util.LinkedHashMap<>();
        stockDemandsByItem(items, output).forEach((item, demand) -> result.merge(item.getMaterialId(), demand, BigDecimal::add));
        return result;
    }


    private static BigDecimal batchDemand(com.jjx.engineering.domain.entity.EngineeringBomItem item, BigDecimal output) {
        return com.jjx.production.domain.model.BomConsumptionCalculator.roundStock(exactBatchDemand(item, output), item.getUnit());
    }

    /**
     * 2026-09-08 部分领料修正：统计工单全部领料出库单（不区分单据状态）已开明细数量，按物料聚合。
     * 口径与 getPickRemaining 保持一致。
     */
    private java.util.Map<Long, BigDecimal> sumPickedByMaterial(Long workOrderId) {
        java.util.Map<Long, BigDecimal> pickedMap = new java.util.HashMap<>();
        try {
            List<InventoryOutboundOrder> pickOrders = outboundOrderMapper.selectList(
                    new LambdaQueryWrapper<InventoryOutboundOrder>()
                            .eq(InventoryOutboundOrder::getSourceType, "work_order")
                            .eq(InventoryOutboundOrder::getSourceId, workOrderId));
            for (InventoryOutboundOrder po : pickOrders) {
                List<InventoryOutboundItem> items = outboundItemMapper.selectByOutboundId(po.getOutboundId());
                for (InventoryOutboundItem it : items) {
                    if (it.getQuantity() != null) {
                        pickedMap.merge(it.getMaterialId(), it.getQuantity(), BigDecimal::add);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("查询已领料量失败: {}", e.getMessage());
        }
        return pickedMap;
    }

    /** 方案 C 生产领料不预占、不释放；仅打样沿用原预占生命周期。 */
    private boolean hasPickReservation(InventoryOutboundOrder order) {
        return "sample".equals(order.getSourceType());
    }

    /**
     * 2026-09-09 dev-20260909-001 方案A：生成领料单（PENDING）即按 FIFO 预占库存，确认发料转实扣、取消/驳回释放。
     * 行锁（FOR UPDATE）串行化，防并发超占；预占不足直接抛错回滚（单据不落库）。
     */
    private void reservePickStock(Long materialId, BigDecimal qty) {
        if (materialId == null || qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        BigDecimal remaining = qty;
        List<InventoryStockItem> fifo = stockItemMapper.selectFIFOAvailableForUpdate(materialId);
        for (InventoryStockItem si : fifo) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            BigDecimal batchAvail = si.getQuantity().subtract(si.getReservedQuantity());
            if (batchAvail.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            BigDecimal reserveQty = remaining.min(batchAvail);
            stockItemMapper.addReserved(si.getItemId(), reserveQty);
            remaining = remaining.subtract(reserveQty);
        }
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessException("物料库存不足，预占失败，缺少: " + remaining);
        }
        stockMapper.refreshSummary(materialId);
    }

    /**
     * 2026-09-09 dev-20260909-001 方案A：按 FIFO 释放本单预占并刷新汇总。
     * 释放不足额仅告警不阻断（兼容修复前历史 PENDING 领料单无预占：确认/取消时找不到预占属正常）。
     */
    private void releasePickStock(Long materialId, BigDecimal qty) {
        if (materialId == null || qty == null || qty.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        BigDecimal remaining = qty;
        List<InventoryStockItem> reservedItems = stockItemMapper.selectFIFOReservedForUpdate(materialId);
        for (InventoryStockItem si : reservedItems) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            BigDecimal releaseQty = remaining.min(si.getReservedQuantity().subtract(materialAllocations.protectedQuantity(si.getItemId())).max(BigDecimal.ZERO));
            if (releaseQty.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            stockItemMapper.releaseReserved(si.getItemId(), releaseQty);
            remaining = remaining.subtract(releaseQty);
        }
        if (remaining.compareTo(BigDecimal.ZERO) > 0) {
            log.warn("释放预占不足额：materialId={}, 需释放 {}, 实际找到 {}（历史无预占单属正常）",
                    materialId, qty, qty.subtract(remaining));
        }
        stockMapper.refreshSummary(materialId);
    }

    /** 单据级预占（按明细逐料） */
    private void reservePickItems(Long outboundId) {
        // 方案 C：生产单只分配；打样仍沿用原预占生命周期。
        InventoryOutboundOrder pickOrder = outboundOrderMapper.selectById(outboundId);
        if (ProductionPickAllocationService.isProductionPick(pickOrder)) {
            pickAllocationService.allocate(outboundId);
            return;
        }
        List<InventoryOutboundItem> items = outboundItemMapper.selectByOutboundId(outboundId);
        InventoryOutboundOrder order=outboundOrderMapper.selectById(outboundId);
        for (InventoryOutboundItem it : items) {
            if(!materialAllocations.hasAllocation(order,it.getMaterialId())) reservePickStock(it.getMaterialId(), it.getQuantity());
        }
    }

    /** 单据级释放预占（按明细逐料） */
    private void releasePickItems(Long outboundId) {
        List<InventoryOutboundItem> items = outboundItemMapper.selectByOutboundId(outboundId);
        InventoryOutboundOrder order=outboundOrderMapper.selectById(outboundId);
        for (InventoryOutboundItem it : items) {
            if(!materialAllocations.hasAllocation(order,it.getMaterialId())) releasePickStock(it.getMaterialId(), it.getQuantity());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public java.util.List<java.util.Map<String, Object>> previewSamplePick(Long sampleOrderId) {
        // 入参沿用 sales_order.order_id，与 BOM、出库来源一致，并非样品扩展表主键。
        com.jjx.sales.domain.entity.SalesSampleOrder sample = sampleOrderMapper.selectByOrderId(sampleOrderId);
        if (sample == null) throw new BusinessException("样品单不存在: " + sampleOrderId);
        // 生成领料单前置（dev-20261110-003）：状态必须是工程打样中，且当前轮次已有 BOM 行。
        validateSamplePickReady(sampleOrderId, sample);
        try {
            inventoryAlertService.checkSampleShortage(sampleOrderId);
        } catch (Exception e) {
            log.warn("样品单[{}]刷新缺料预警失败，继续领料预览", sampleOrderId, e);
        }
        return buildSamplePickPreview(sampleOrderId, sample);
    }

    /**
     * 打样领料前置校验（dev-20261110-003）：状态须为「工程打样中」，当前轮次须已有打样 BOM。
     * 只校验"能不能生成领料单"，不校验库存是否充足——缺料由预警提示、不阻断流程。
     */
    private void validateSamplePickReady(Long sampleOrderId, com.jjx.sales.domain.entity.SalesSampleOrder sample) {
        if (!com.jjx.sales.enums.SampleOrderStatusEnum.ENGINEERING.getValue().equals(sample.getSampleStatus())) {
            String current = java.util.Arrays.stream(com.jjx.sales.enums.SampleOrderStatusEnum.values())
                    .filter(item -> item.getValue().equals(sample.getSampleStatus()))
                    .map(com.jjx.sales.enums.SampleOrderStatusEnum::getLabel).findFirst().orElse("未知状态");
            throw new BusinessException("只有「工程打样中」的样品单可以生成领料单，当前状态：" + current);
        }
        Integer roundNo = Objects.requireNonNullElse(sample.getSampleRound(), 1);
        Long bomRows = sampleBomMapper.selectCount(new LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesSampleBom>()
                .eq(com.jjx.sales.domain.entity.SalesSampleBom::getOrderId, sampleOrderId)
                .eq(com.jjx.sales.domain.entity.SalesSampleBom::getRoundNo, roundNo));
        if (bomRows == null || bomRows == 0) {
            throw new BusinessException("当前轮次 Round" + roundNo + " 还没有打样 BOM，请先编制打样材料后再生成领料单");
        }
    }

    /**
     * 打样备料状态（dev-20261110-003）：由 source_type=sample 的出库单派生，不新增字段。
     * NONE=未备料（无单）/ PARTIAL=备料中（有单但未全部完成）/ FULL=齐套（全部已完成）；已取消单不计入。
     */
    @Override
    public java.util.Map<String, Object> samplePickStatus(Long sampleOrderId) {
        com.jjx.sales.domain.entity.SalesSampleOrder sample = sampleOrderMapper.selectByOrderId(sampleOrderId);
        if (sample == null) throw new BusinessException("样品单不存在: " + sampleOrderId);
        List<InventoryOutboundOrder> orders = outboundOrderMapper.selectList(new LambdaQueryWrapper<InventoryOutboundOrder>()
                .eq(InventoryOutboundOrder::getSourceType, "sample")
                .eq(InventoryOutboundOrder::getSourceId, sampleOrderId)
                .orderByAsc(InventoryOutboundOrder::getOutboundId));
        List<Map<String, Object>> items = new ArrayList<>();
        int completed = 0;
        int cancelled = 0;
        for (InventoryOutboundOrder order : orders) {
            if (InventoryOrderStatusEnum.CANCELLED.getValue().equals(order.getOrderStatus())) {
                cancelled++;
                continue;
            }
            if (InventoryOrderStatusEnum.COMPLETED.getValue().equals(order.getOrderStatus())) completed++;
            Map<String, Object> row = new HashMap<>();
            row.put("outboundId", order.getOutboundId());
            row.put("outboundNo", order.getOutboundNo());
            row.put("status", order.getOrderStatus());
            var statusEnum = InventoryOrderStatusEnum.getByValue(order.getOrderStatus());
            row.put("statusLabel", statusEnum == null ? "未知" : statusEnum.getLabel());
            items.add(row);
        }
        String state = items.isEmpty() ? "NONE" : completed == items.size() ? "FULL" : "PARTIAL";
        String label = "NONE".equals(state) ? "未备料" : "FULL".equals(state) ? "齐套" : "备料中";
        Map<String, Object> result = new HashMap<>();
        result.put("state", state);
        result.put("label", label);
        result.put("orderCount", items.size());
        result.put("completedCount", completed);
        result.put("cancelledCount", cancelled);
        result.put("orders", items);
        result.put("roundNo", Objects.requireNonNullElse(sample.getSampleRound(), 1));
        return result;
    }

    private List<Map<String, Object>> buildSamplePickPreview(
            Long sampleOrderId, com.jjx.sales.domain.entity.SalesSampleOrder sample) {
        // 优先按物料档案汇总，只有历史明细缺少物料 ID 时才按名称兜底。
        Map<Long, BigDecimal> issuedByMaterial = new HashMap<>();
        java.util.Map<String, BigDecimal> issuedByName = new HashMap<>();
        for (InventoryOutboundOrder o : outboundOrderMapper.selectList(
                new LambdaQueryWrapper<InventoryOutboundOrder>()
                        .eq(InventoryOutboundOrder::getSourceType, "sample")
                        .eq(InventoryOutboundOrder::getSourceId, sampleOrderId))) {
            for (InventoryOutboundItem it : outboundItemMapper.selectByOutboundId(o.getOutboundId())) {
                BigDecimal issued = Objects.requireNonNullElse(it.getQuantity(), BigDecimal.ZERO);
                if (it.getMaterialId() != null) {
                    issuedByMaterial.merge(it.getMaterialId(), issued, BigDecimal::add);
                } else {
                    issuedByName.merge(it.getMaterialName(), issued, BigDecimal::add);
                }
            }
        }
        List<java.util.Map<String, Object>> result = new ArrayList<>();
        for (com.jjx.sales.domain.entity.SalesSampleBom row : sampleBomMapper.selectList(
                new LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesSampleBom>()
                        .eq(com.jjx.sales.domain.entity.SalesSampleBom::getOrderId, sampleOrderId)
                        .eq(com.jjx.sales.domain.entity.SalesSampleBom::getRoundNo,
                                Objects.requireNonNullElse(sample.getSampleRound(), 1))
                        .orderByAsc(com.jjx.sales.domain.entity.SalesSampleBom::getBomId))) {
            java.util.Map<String, Object> m = new HashMap<>();
            // 新 BOM 优先用档案 ID，历史无 ID 的行沿用名称匹配；未匹配行由页面禁用。
            com.jjx.inventory.domain.InventoryMaterial mat = row.getMaterialId() != null
                    ? materialMapper.selectById(row.getMaterialId()) : materialMapper.selectOne(
                    new LambdaQueryWrapper<com.jjx.inventory.domain.InventoryMaterial>()
                            .eq(com.jjx.inventory.domain.InventoryMaterial::getMaterialName, row.getMaterialName())
                            .last("LIMIT 1"));
            m.put("materialId", mat == null ? null : mat.getMaterialId());
            m.put("materialCode", mat == null ? null : mat.getMaterialCode());
            m.put("materialName", row.getMaterialName());
            m.put("specification", row.getSpecification());
            m.put("unit", row.getUnit());
            m.put("baseQty", row.getBaseQty());
            m.put("moduleQty", row.getModuleQty());
            BigDecimal unitQuantity = InventoryAlertServiceImpl.sampleUnitQuantity(row);
            m.put("unitQuantity", unitQuantity);
            // 样品 BOM 无 loss_rate / min_issue_qty：损耗按 0，不加最低投料量下限。
            BigDecimal demand = InventoryAlertServiceImpl.sampleDemand(row, sample.getSampleQty());
            m.put("quantity", demand);
            BigDecimal issued = mat == null ? BigDecimal.ZERO
                    : issuedByMaterial.getOrDefault(mat.getMaterialId(), BigDecimal.ZERO);
            m.put("issuedQuantity", issued.add(issuedByName.getOrDefault(row.getMaterialName(), BigDecimal.ZERO)));
            BigDecimal available = BigDecimal.ZERO;
            if (mat != null) {
                InventoryStock stock = stockMapper.selectByMaterialId(mat.getMaterialId());
                available = stock == null ? BigDecimal.ZERO
                        : Objects.requireNonNullElse(stock.getAvailableQuantity(), BigDecimal.ZERO);
            }
            m.put("availableQuantity", available);
            m.put("gap", InventoryAlertServiceImpl.sampleGap(demand, available));
            result.add(m);
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createSamplePick(Long sampleOrderId, java.util.List<java.util.Map<String, Object>> items) {
        // 同一样品单串行建单，锁后再读需求和已领，避免两个请求同时通过剩余量校验。
        com.jjx.sales.domain.entity.SalesOrder srcOrder = salesOrderMapper.selectByIdForUpdate(sampleOrderId);
        com.jjx.sales.domain.entity.SalesSampleOrder sample = sampleOrderMapper.selectByOrderId(sampleOrderId);
        if (sample == null) throw new BusinessException("样品单不存在: " + sampleOrderId);
        if (items == null || items.isEmpty()) throw new BusinessException("打样领料明细不能为空");
        validateSamplePickReady(sampleOrderId, sample);
        validateSamplePickItems(buildSamplePickPreview(sampleOrderId, sample), items);
        // 样品单号 = 关联订单号
        String sampleNo = srcOrder != null && srcOrder.getOrderNo() != null
                ? srcOrder.getOrderNo() : ("SP" + sampleOrderId);
        InventoryOutboundOrder order = new InventoryOutboundOrder();
        // dev-20261008-018：出库单号标准化（打样领料 SPK + yyMMdd + 流水）
        order.setOutboundNo(redisSequenceService.generateBusinessNumberByType("outbound_sample_pick", "SPK", "yyMMdd", 3));
        order.setOutboundType(OutboundTypeEnum.SAMPLE.getCode());
        order.setSourceType("sample");
        order.setSourceId(sampleOrderId);
        order.setSourceNo(sampleNo);
        order.setOutboundDate(LocalDate.now());
        order.setWarehouseId(getDefaultWarehouseOrThrow().getWarehouseId());
        order.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        order.setRemark("[sampleRound=" + Objects.requireNonNullElse(sample.getSampleRound(), 1) + "]");
        outboundOrderMapper.insert(order);
        int sort = 1;
        BigDecimal totalQty = BigDecimal.ZERO;
        BigDecimal totalAmount = BigDecimal.ZERO;
        boolean missingCost = false;
        Map<Long, BigDecimal> allocatedByBatch = new HashMap<>();
        for (java.util.Map<String, Object> item : items) {
            if (item.get("materialId") == null) throw new BusinessException("领料明细缺少物料（请先选定物料）");
            Long materialId = ((Number) item.get("materialId")).longValue();
            BigDecimal qty = new BigDecimal(String.valueOf(item.get("quantity")));
            List<InventoryStockItem> fifo = stockItemMapper.selectFIFOAvailableForUpdate(materialId);
            Long locationId = fifo.isEmpty() ? null : fifo.getFirst().getLocationId();
            // 沿用确认发料的「推荐库位内 FIFO，再全局 FIFO」，只拆金额明细，总需求不变。
            List<InventoryStockItem> costBatches = new ArrayList<>();
            if (locationId != null) {
                fifo.stream().filter(batch -> locationId.equals(batch.getLocationId())).forEach(costBatches::add);
                fifo.stream().filter(batch -> !locationId.equals(batch.getLocationId())).forEach(costBatches::add);
            } else costBatches.addAll(fifo);
            BigDecimal remaining = qty;
            for (InventoryStockItem batch : costBatches) {
                BigDecimal available = batch.getQuantity().subtract(batch.getReservedQuantity())
                        .subtract(allocatedByBatch.getOrDefault(batch.getItemId(), BigDecimal.ZERO));
                BigDecimal allocated = remaining.min(available);
                if (allocated.signum() <= 0) continue;
                InventoryOutboundItem outItem = samplePickCostItem(order, item, materialId,
                        allocated, locationId, batch, sort++);
                outboundItemMapper.insert(outItem);
                if (outItem.getAmount() == null) missingCost = true;
                else totalAmount = totalAmount.add(outItem.getAmount());
                allocatedByBatch.merge(batch.getItemId(), allocated, BigDecimal::add);
                remaining = remaining.subtract(allocated);
                if (remaining.signum() == 0) break;
            }
            if (remaining.signum() > 0) {
                // 沿用后续预占入口判断库存不足并回滚；没有批次时不猜零成本。
                outboundItemMapper.insert(samplePickCostItem(order, item, materialId,
                        remaining, locationId, null, sort++));
                missingCost = true;
            }
            totalQty = totalQty.add(qty);
        }
        if (totalQty.signum() <= 0) throw new BusinessException("打样领料明细数量均为 0");
        order.setTotalQuantity(totalQty);
        order.setTotalAmount(missingCost ? null : totalAmount);
        outboundOrderMapper.updateById(order);
        if (missingCost) {
            // 表默认值为 0，实体的 NOT_NULL 更新策略不能清空，须显式写 NULL。
            // 用字符串列名更新：lambda 写法依赖实体 TableInfo，隔离/单测环境未扫描 mapper 时会抛
            // "can not find lambda cache for this entity"（dev-20261110-003 一并修好）。
            outboundOrderMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<InventoryOutboundOrder>()
                    .eq("outbound_id", order.getOutboundId())
                    .set("total_amount", null));
        }
        reservePickItems(order.getOutboundId());
        log.info("打样领料单已生成(待发料): sampleOrderId={}, outboundId={}, no={}", sampleOrderId, order.getOutboundId(), order.getOutboundNo());
        return order.getOutboundId();
    }

    private InventoryOutboundItem samplePickCostItem(InventoryOutboundOrder order, Map<String, Object> source,
            Long materialId, BigDecimal quantity, Long locationId, InventoryStockItem batch, int sort) {
        InventoryOutboundItem item = new InventoryOutboundItem();
        item.setOutboundId(order.getOutboundId());
        item.setMaterialId(materialId);
        item.setMaterialCode((String) source.get("materialCode"));
        item.setMaterialName((String) source.get("materialName"));
        item.setQuantity(quantity);
        item.setLocationId(locationId);
        item.setSortOrder(sort);
        item.setRemark(order.getRemark());
        if (batch != null) {
            item.setBatchNo(batch.getBatchNo());
            item.setUnitPrice(batch.getUnitCost());
            if (batch.getUnitCost() != null) item.setAmount(quantity.multiply(batch.getUnitCost())
                    .setScale(2, java.math.RoundingMode.HALF_UP));
        }
        return item;
    }

    private void validateSamplePickItems(List<Map<String, Object>> preview, List<Map<String, Object>> items) {
        Map<Long, BigDecimal> demandByMaterial = new HashMap<>();
        Map<Long, BigDecimal> issuedByMaterial = new HashMap<>();
        for (Map<String, Object> row : preview) {
            if (row.get("materialId") == null) continue;
            Long materialId = ((Number) row.get("materialId")).longValue();
            demandByMaterial.merge(materialId, (BigDecimal) row.get("quantity"), BigDecimal::add);
            // 同一物料可在多个 BOM 行出现；已领是物料合计，只扣一次。
            issuedByMaterial.put(materialId, (BigDecimal) row.get("issuedQuantity"));
        }
        Map<Long, BigDecimal> requestedByMaterial = new HashMap<>();
        for (Map<String, Object> item : items) {
            if (item == null || !(item.get("materialId") instanceof Number)) {
                throw new BusinessException("领料明细缺少物料（请先选定物料）");
            }
            Long materialId = ((Number) item.get("materialId")).longValue();
            BigDecimal quantity;
            try {
                quantity = new BigDecimal(String.valueOf(item.get("quantity")));
            } catch (NumberFormatException e) {
                throw new BusinessException("打样领料数量必须大于 0");
            }
            if (quantity.signum() <= 0) throw new BusinessException("打样领料数量必须大于 0");
            requestedByMaterial.merge(materialId, quantity, BigDecimal::add);
        }
        for (Map.Entry<Long, BigDecimal> entry : requestedByMaterial.entrySet()) {
            Long materialId = entry.getKey();
            BigDecimal remaining = demandByMaterial.getOrDefault(materialId, BigDecimal.ZERO)
                    .subtract(issuedByMaterial.getOrDefault(materialId, BigDecimal.ZERO)).max(BigDecimal.ZERO);
            if (entry.getValue().compareTo(remaining) > 0) {
                throw new BusinessException("打样领料超出剩余需求：物料 " + materialId + "，剩余可领 " + remaining);
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createProductionPick(Long workOrderId, java.util.List<java.util.Map<String, Object>> items) {
        return createProductionPickInternal(workOrderId, items, null, null, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public java.util.Map<String, Object> allocateProductionPick(Long outboundId) {
        return pickAllocationService.allocate(outboundId);
    }

    private java.util.Map<Long, BigDecimal> sumPickedCoverageByBomItem(
            Long workOrderId, List<com.jjx.engineering.domain.entity.EngineeringBomItem> bomItems) {
        java.util.Map<Long, BigDecimal> result = new HashMap<>();
        try {
            List<InventoryOutboundOrder> orders = outboundOrderMapper.selectList(new LambdaQueryWrapper<InventoryOutboundOrder>()
                    .eq(InventoryOutboundOrder::getSourceType, "work_order").eq(InventoryOutboundOrder::getSourceId, workOrderId));
            for (InventoryOutboundOrder order : orders) {
                for (InventoryOutboundItem item : outboundItemMapper.selectByOutboundId(order.getOutboundId())) {
                    if (item.getSourceBomItemId() != null) {
                        result.merge(item.getSourceBomItemId(), item.getCoverageQuantity() == null ? BigDecimal.ZERO : item.getCoverageQuantity(), BigDecimal::add);
                    } else if (item.getMaterialId() != null) {
                        bomItems.stream().filter(bi -> item.getMaterialId().equals(bi.getMaterialId())).findFirst()
                                .ifPresent(bi -> result.merge(bi.getItemId(), item.getQuantity(), BigDecimal::add));
                    }
                }
            }
        } catch (Exception e) {
            log.warn("查询BOM抵扣量失败: workOrderId={}, err={}", workOrderId, e.getMessage());
        }
        return result;
    }

    /**
     * 同一工单存在未进入终态的领料单时拒绝再次按用料计算生成，避免重复领料/重复占用二级原料需求。
     * 终态（已驳回/已关闭/已取消/已完成）不在此拦截，其中已驳回/已取消不消耗累计抵扣量。
     */
    private void assertNoActiveProductionPick(Long workOrderId) {
        List<InventoryOutboundOrder> active = outboundOrderMapper.selectList(
                new LambdaQueryWrapper<InventoryOutboundOrder>()
                        .eq(InventoryOutboundOrder::getSourceType, "work_order")
                        .eq(InventoryOutboundOrder::getSourceId, workOrderId)
                        .notIn(InventoryOutboundOrder::getOrderStatus,
                                InventoryOrderStatusEnum.REJECTED.getValue(),
                                InventoryOrderStatusEnum.CLOSED.getValue(),
                                InventoryOrderStatusEnum.CANCELLED.getValue(),
                                InventoryOrderStatusEnum.COMPLETED.getValue())
                        .orderByAsc(InventoryOutboundOrder::getOutboundId));
        if (active == null || active.isEmpty()) return;
        String outboundNos = active.stream()
                .map(InventoryOutboundOrder::getOutboundNo)
                .filter(no -> no != null && !no.isBlank())
                .distinct()
                .collect(java.util.stream.Collectors.joining("、"));
        throw new BusinessException("该生产工单已存在未完成的领料单"
                + (outboundNos.isEmpty() ? "" : "：" + outboundNos) + "，请先处理后再生成，避免重复领料");
    }

    /** 已驳回/已取消的领料单未实际领料，不计入累计抵扣量，允许重新生成。 */
    private static boolean countsTowardPickedCoverage(Integer orderStatus) {
        return !InventoryOrderStatusEnum.REJECTED.getValue().equals(orderStatus)
                && !InventoryOrderStatusEnum.CANCELLED.getValue().equals(orderStatus);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Long createCalculatedProductionPick(Long workOrderId, java.util.List<java.util.Map<String, Object>> items) {
        // 锁定工单行：并发/重复点击时串行处理，后到的请求能看到先到请求已生成的领料单并被拦截。
        com.jjx.production.domain.entity.ProductionOrder prodOrder = productionOrderMapper.selectForUpdate(workOrderId);
        if (prodOrder == null) throw new BusinessException("生产工单不存在");
        validateProductionWorkOrder(prodOrder);
        if (items == null || items.isEmpty()) throw new BusinessException("本次用料分配不能为空");
        assertNoActiveProductionPick(workOrderId);
        com.jjx.engineering.domain.entity.EngineeringBom bom = productionBomResolver.resolve(prodOrder);
        if (bom == null) throw new BusinessException("工单未绑定有效 BOM，无法生成领料单");
        List<com.jjx.engineering.domain.entity.EngineeringBomItem> bomItems = productBomItemMapper.selectList(
                new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                        .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId, bom.getBomId()));
        Map<Long, com.jjx.engineering.domain.entity.EngineeringBomItem> bomById = new HashMap<>();
        Map<Long, BigDecimal> pickedCoverage = new HashMap<>();
        java.util.Set<Long> childItemIds = new java.util.HashSet<>();
        Map<Long, Long> childParentItemId = new HashMap<>();
        for (com.jjx.engineering.domain.entity.EngineeringBomItem bi : bomItems) bomById.put(bi.getItemId(), bi);
        // 制造BOM二级行：把 make 件的子 BOM 明细纳入可识别范围，供用料计算分配原料
        for (com.jjx.engineering.domain.entity.EngineeringBomItem bi : bomItems) {
            if ("make".equals(bi.getSourceType()) && bi.getSubBomId() != null) {
                java.util.List<com.jjx.engineering.domain.entity.EngineeringBomItem> children =
                        productBomItemMapper.selectList(
                                new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                                        .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId,
                                                bi.getSubBomId()));
                for (com.jjx.engineering.domain.entity.EngineeringBomItem child : children) {
                    bomById.put(child.getItemId(), child);
                    childItemIds.add(child.getItemId());
                    childParentItemId.put(child.getItemId(), bi.getItemId());
                }
            }
        }
        List<InventoryOutboundOrder> previous = outboundOrderMapper.selectList(new LambdaQueryWrapper<InventoryOutboundOrder>()
                .eq(InventoryOutboundOrder::getSourceType, "work_order").eq(InventoryOutboundOrder::getSourceId, workOrderId));
        for (InventoryOutboundOrder oldOrder : previous) {
            // 已驳回/已取消的领料单未实际领料，不计入累计抵扣量，终态后允许重新按用料计算生成。
            if (!countsTowardPickedCoverage(oldOrder.getOrderStatus())) continue;
            for (InventoryOutboundItem oldItem : outboundItemMapper.selectByOutboundId(oldOrder.getOutboundId())) {
                if (oldItem.getSourceBomItemId() != null) {
                    pickedCoverage.merge(oldItem.getSourceBomItemId(),
                            oldItem.getCoverageQuantity() == null ? BigDecimal.ZERO : oldItem.getCoverageQuantity(), BigDecimal::add);
                } else if (oldItem.getMaterialId() != null) {
                    bomItems.stream().filter(bi -> oldItem.getMaterialId().equals(bi.getMaterialId())).findFirst()
                            .ifPresent(bi -> pickedCoverage.merge(bi.getItemId(), oldItem.getQuantity(), BigDecimal::add));
                }
            }
        }
        Map<Long, BigDecimal> stockAvailable = new HashMap<>();
        java.util.Map<Long, BigDecimal> ownReservations = ownManufacturingReservations(workOrderId);
        for (Map<String, Object> item : items) {
            Long materialId = Long.valueOf(String.valueOf(item.get("materialId")));
            if (!stockAvailable.containsKey(materialId)) {
                stockAvailable.put(materialId, fifoAvailable(materialId, workOrderId, ownReservations));
            }
        }
        Map<Long, BigDecimal> requestedByMaterial = new HashMap<>();
        var demandsByItem = stockDemandsByItem(bomItems, prodOrder.getPlannedQuantity());
        // 二级原料需求量 = 上级 make 件剩余需求（上级需求 − 已按上级抵扣） × 子 BOM 用量；上级已领足时二级需求为 0。
        Map<Long, BigDecimal> childDemands = new HashMap<>();
        for (Map.Entry<Long, Long> childParent : childParentItemId.entrySet()) {
            com.jjx.engineering.domain.entity.EngineeringBomItem child = bomById.get(childParent.getKey());
            com.jjx.engineering.domain.entity.EngineeringBomItem parent = bomById.get(childParent.getValue());
            if (child == null || parent == null || child.getQuantity() == null || child.getUnit() == null) continue;
            BigDecimal parentRemaining = demandsByItem.getOrDefault(parent, BigDecimal.ZERO)
                    .subtract(pickedCoverage.getOrDefault(parent.getItemId(), BigDecimal.ZERO))
                    .max(BigDecimal.ZERO);
            BigDecimal childDemand = com.jjx.production.domain.model.BomConsumptionCalculator.roundStock(
                    com.jjx.production.domain.model.ExactQuantity.fromDecimal(parentRemaining)
                            .multiply(com.jjx.production.domain.model.ExactQuantity.fromDecimal(child.getQuantity())),
                    child.getUnit());
            childDemands.merge(child.getItemId(), childDemand, BigDecimal::add);
        }
        Map<Long, BigDecimal> coverageByBom = new HashMap<>();
        Map<Long, BigDecimal> coverageByChildItem = new HashMap<>();
        for (Map<String, Object> item : items) {
            Long bomItemId = Long.valueOf(String.valueOf(item.get("bomItemId")));
            Long materialId = Long.valueOf(String.valueOf(item.get("materialId")));
            BigDecimal qty = new BigDecimal(String.valueOf(item.get("quantity")));
            BigDecimal coverage = new BigDecimal(String.valueOf(item.get("coverageQuantity")));
            if (qty.signum() <= 0 || coverage.signum() <= 0) throw new BusinessException("领料数量和抵扣需求必须大于0");
            BigDecimal ratio = item.get("allocationRatio") == null ? BigDecimal.ONE
                    : new BigDecimal(String.valueOf(item.get("allocationRatio")));
            BigDecimal lossRate = item.get("allocationLossRate") == null ? BigDecimal.ZERO
                    : new BigDecimal(String.valueOf(item.get("allocationLossRate")));
            if (ratio.signum() <= 0 || lossRate.signum() < 0 || lossRate.compareTo(BigDecimal.valueOf(100)) > 0)
                throw new BusinessException("换算系数必须大于0，损耗率须在0到100之间");
            BigDecimal expectedCoverage = qty.multiply(ratio).divide(
                    BigDecimal.ONE.add(lossRate.divide(BigDecimal.valueOf(100), 12, java.math.RoundingMode.HALF_UP)),
                    8, java.math.RoundingMode.HALF_UP);
            if (coverage.subtract(expectedCoverage).compareTo(new BigDecimal("0.0001")) > 0)
                throw new BusinessException("抵扣需求不能超过实际领料量按换算系数及损耗率计算的抵扣上限");
            com.jjx.engineering.domain.entity.EngineeringBomItem bi = bomById.get(bomItemId);
            if (!isStockPickable(bi)) throw new BusinessException("BOM需求项已变化，请重新计算");
            requestedByMaterial.merge(materialId, qty, BigDecimal::add);
            // 二级原料行按上级 make 件的子 BOM 用量计算需求量，与产品BOM行一样校验累计抵扣上限。
            if (!childItemIds.contains(bomItemId)) {
                coverageByBom.merge(bomItemId, coverage, BigDecimal::add);
            } else {
                coverageByChildItem.merge(bomItemId, coverage, BigDecimal::add);
            }
            if (materialId.equals(bi.getMaterialId())
                    && qty.subtract(coverage).abs().compareTo(new BigDecimal("0.0001")) > 0) {
                throw new BusinessException("原 BOM 材料按 1:1 抵扣，领料量必须与抵扣需求一致");
            }
        }
        for (Map.Entry<Long, BigDecimal> e : coverageByBom.entrySet()) {
            com.jjx.engineering.domain.entity.EngineeringBomItem bi = bomById.get(e.getKey());
            BigDecimal need = demandsByItem.getOrDefault(bi, BigDecimal.ZERO);
            BigDecimal remaining = need.subtract(pickedCoverage.getOrDefault(e.getKey(), BigDecimal.ZERO)).max(BigDecimal.ZERO);
            if (e.getValue().compareTo(remaining) > 0) throw new BusinessException("BOM材料[" + bi.getMaterialCode() + "]抵扣量超过剩余需求 " + remaining);
        }
        for (Map.Entry<Long, BigDecimal> e : coverageByChildItem.entrySet()) {
            com.jjx.engineering.domain.entity.EngineeringBomItem bi = bomById.get(e.getKey());
            BigDecimal need = childDemands.getOrDefault(e.getKey(), BigDecimal.ZERO);
            BigDecimal remaining = need.subtract(pickedCoverage.getOrDefault(e.getKey(), BigDecimal.ZERO)).max(BigDecimal.ZERO);
            if (e.getValue().compareTo(remaining) > 0) throw new BusinessException("二级原料[" + bi.getMaterialCode() + "]抵扣量超过剩余需求 " + remaining);
        }
        for (Map.Entry<Long, BigDecimal> e : requestedByMaterial.entrySet()) {
            if (e.getValue().compareTo(stockAvailable.getOrDefault(e.getKey(), BigDecimal.ZERO)) > 0)
                throw new BusinessException("实际材料 ID " + e.getKey() + " 可用库存不足");
        }

        InventoryOutboundOrder order = new InventoryOutboundOrder();
        order.setOutboundNo(redisSequenceService.generateBusinessNumberByType("outbound_pick", "PICK", "yyMMdd", 3));
        order.setOutboundType(OutboundTypeEnum.PRODUCTION.getCode());
        order.setSourceType("work_order"); order.setSourceId(workOrderId); order.setSourceNo(prodOrder.getOrderNo());
        order.setTraceId(prodOrder.getTraceId()); order.setOutboundDate(LocalDate.now());
        order.setWarehouseId(getDefaultWarehouseOrThrow().getWarehouseId());
        order.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        outboundOrderMapper.insert(order);
        int sort = 1; BigDecimal total = BigDecimal.ZERO;
        for (Map<String, Object> item : items) {
            Long materialId = Long.valueOf(String.valueOf(item.get("materialId")));
            Long bomItemId = Long.valueOf(String.valueOf(item.get("bomItemId")));
            BigDecimal qty = new BigDecimal(String.valueOf(item.get("quantity")));
            BigDecimal coverage = new BigDecimal(String.valueOf(item.get("coverageQuantity")));
            com.jjx.engineering.domain.entity.EngineeringBomItem bi = bomById.get(bomItemId);
            com.jjx.inventory.domain.InventoryMaterial actual = materialMapper.selectById(materialId);
            if (actual == null) throw new BusinessException("实际材料不存在: " + materialId);
            InventoryOutboundItem out = new InventoryOutboundItem();
            out.setOutboundId(order.getOutboundId()); out.setMaterialId(materialId);
            out.setMaterialCode(actual.getMaterialCode()); out.setMaterialName(actual.getMaterialName());
            out.setSpecification(actual.getSpecification()); out.setUnit(actual.getUnit()); out.setQuantity(qty);
            out.setSortOrder(sort++); out.setSourceBomItemId(bomItemId); out.setCoverageQuantity(coverage);
            out.setSubstituteOfMaterialId(materialId.equals(bi.getMaterialId()) ? null : bi.getMaterialId());
            out.setAllocationRatio(item.get("allocationRatio") == null ? BigDecimal.ONE : new BigDecimal(String.valueOf(item.get("allocationRatio"))));
            out.setAllocationLossRate(item.get("allocationLossRate") == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(item.get("allocationLossRate"))));
            out.setAllocationReason(null);
            out.setRemark(materialId.equals(bi.getMaterialId()) ? null : "替代 BOM 材料 " + bi.getMaterialCode() + "；抵扣需求 " + coverage + " " + bi.getUnit());
            try {
                List<InventoryStockItem> fifo = stockItemMapper.selectFIFOAvailable(materialId);
                if (!fifo.isEmpty() && fifo.get(0).getLocationId() != null) out.setLocationId(fifo.get(0).getLocationId());
            } catch (Exception e) {
                log.warn("用料计算领料单推荐库位失败(跳过): materialId={}", materialId);
            }
            outboundItemMapper.insert(out); total = total.add(qty);
        }
        order.setTotalQuantity(total); outboundOrderMapper.updateById(order);
        prodOrder.setMaterialStatus(1); productionOrderMapper.updateById(prodOrder);
        reservePickItems(order.getOutboundId());
        return order.getOutboundId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createProductionSupplement(Long workOrderId, String reasonType, String reason, Long ncrId,
                                           BigDecimal productionQuantity,
                                           java.util.List<java.util.Map<String, Object>> items) {
        if (com.jjx.inventory.enums.ProductionSupplementReasonEnum.getByCode(reasonType) == null) {
            throw new BusinessException("不支持的补料来源类型：" + reasonType
                    + "（支持：生产超耗/现场缺料、报废后补产、试制调机、来料不良）");
        }
        if (reason == null || reason.isBlank()) throw new BusinessException("Supplement reason is required");
        if (productionQuantity == null || productionQuantity.signum() <= 0) {
            throw new BusinessException("Supplement production quantity must be greater than zero");
        }
        if (com.jjx.inventory.enums.ProductionSupplementReasonEnum.requiresNcr(reasonType) && ncrId == null) {
            throw new BusinessException("报废补产必须关联质量不良单（dev-20260923-025）");
        }
        if (com.jjx.inventory.enums.ProductionSupplementReasonEnum.requiresNcr(reasonType)) {
            Long ncrOrderId = jdbcTemplate.query("SELECT order_id FROM quality_ncr WHERE ncr_id = ? AND del_flag = 0",
                    rs -> rs.next() ? rs.getLong(1) : null, ncrId);
            if (ncrOrderId == null || !ncrOrderId.equals(workOrderId)) {
                throw new BusinessException("所选不良单不存在或不属于当前工单");
            }
            BigDecimal scrapQty = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(SUM(quantity),0) FROM quality_ncr_action WHERE ncr_id=? AND del_flag=0 AND action_type='SCRAP' AND status='DONE'",
                    BigDecimal.class, ncrId);
            BigDecimal requestedQty = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(SUM(supplement_production_quantity),0) FROM inventory_outbound_order"
                            + " WHERE supplement_ncr_id=? AND supplement_reason_type='SCRAP_REPLENISHMENT' AND order_status NOT IN (3,9)",
                    BigDecimal.class, ncrId);
            BigDecimal allowance = replacementAllowance(scrapQty, requestedQty);
            if (scrapQty == null || scrapQty.signum() <= 0 || productionQuantity.compareTo(allowance) > 0) {
                throw new BusinessException("补产量超过该不良单已完成报废且尚未申请替补的数量，可申请 "
                        + allowance.stripTrailingZeros().toPlainString());
            }
        }
        Long outboundId = createProductionPickInternal(workOrderId, items, reasonType, reason.trim(), ncrId);
        InventoryOutboundOrder supplement = outboundOrderMapper.selectById(outboundId);
        supplement.setSupplementProductionQuantity(productionQuantity);
        outboundOrderMapper.updateById(supplement);
        // dev-20260924-002（剩余半张）：报废补产在同一事务里生成补产任务（挂工单末道工序，独立派工/报工）。
        // 其它来源（超耗/试制调机/来料不良）只补料、不补产 —— 货已经做出来了，没有要补做的数量。
        return outboundId;
    }

    static BigDecimal replacementAllowance(BigDecimal completedScrap, BigDecimal activeOrCompletedRequests) {
        return (completedScrap == null ? BigDecimal.ZERO : completedScrap)
                .subtract(activeOrCompletedRequests == null ? BigDecimal.ZERO : activeOrCompletedRequests)
                .max(BigDecimal.ZERO);
    }

    private Long createProductionPickInternal(Long workOrderId,
                                              java.util.List<java.util.Map<String, Object>> items,
                                              String reasonType, String reason, Long ncrId) {
        log.info("追加领料: workOrderId={}, items={}", workOrderId, items);
        com.jjx.production.domain.entity.ProductionOrder prodOrder = productionOrderMapper.selectById(workOrderId);
        if (prodOrder == null) {
            throw new BusinessException("生产工单不存在: " + workOrderId);
        }
        validateProductionWorkOrder(prodOrder);
        if (items == null || items.isEmpty()) {
            throw new BusinessException("本次领料明细不能为空");
        }
        // 剩余量校验：Σ本次领料 ≤ 剩余需求量（033定稿：可改小不可改大）
        boolean supplement = reasonType != null;
        java.util.Map<Long, BigDecimal> ownReservations = ownManufacturingReservations(workOrderId);
        java.util.Map<Long, BigDecimal> remainingMap = new java.util.HashMap<>();
        if (!supplement) {
            for (java.util.Map<String, Object> rem : getPickRemaining(workOrderId)) {
                remainingMap.put(((Number) rem.get("materialId")).longValue(), (BigDecimal) rem.get("remaining"));
            }
        }
        // 制造BOM二级原料：不在产品BOM剩余量里，按自身可用库存校验（dev-20261123-010）
        java.util.Set<Long> childMaterialIds = new java.util.HashSet<>();
        java.util.Map<Long, com.jjx.engineering.domain.entity.EngineeringBomItem> controlledPickItems = new java.util.LinkedHashMap<>();
        com.jjx.engineering.domain.entity.EngineeringBom pickBom = productionBomResolver.resolve(prodOrder);
        if (pickBom != null) {
            java.util.List<com.jjx.engineering.domain.entity.EngineeringBomItem> pickBomItems =
                    productBomItemMapper.selectList(
                            new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                                    .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId,
                                            pickBom.getBomId()));
            for (com.jjx.engineering.domain.entity.EngineeringBomItem bi : pickBomItems) {
                controlledPickItems.put(bi.getItemId(), bi);
                if ("make".equals(bi.getSourceType()) && bi.getSubBomId() != null) {
                    for (com.jjx.engineering.domain.entity.EngineeringBomItem child : productBomItemMapper.selectList(
                            new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                                    .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId,
                                            bi.getSubBomId()))) {
                        controlledPickItems.put(child.getItemId(), child);
                        if (child.getMaterialId() != null) childMaterialIds.add(child.getMaterialId());
                    }
                }
            }
        }
        java.util.List<java.util.Map<String, Object>> validItems = new java.util.ArrayList<>();
        for (java.util.Map<String, Object> item : items) {
            Long materialId = ((Number) item.get("materialId")).longValue();
            BigDecimal qty = new BigDecimal(String.valueOf(item.get("quantity")));
            if (qty.compareTo(BigDecimal.ZERO) <= 0) continue;
            BigDecimal remaining = remainingMap.getOrDefault(materialId, BigDecimal.ZERO);
            if (!supplement && remaining.compareTo(BigDecimal.ZERO) <= 0 && childMaterialIds.contains(materialId)) {
                BigDecimal available = fifoAvailable(materialId, workOrderId, ownReservations);
                if (qty.compareTo(available) > 0) {
                    throw new BusinessException("物料[" + item.get("materialCode") + "]本次领料" + qty
                            + "超过可用库存" + available);
                }
                validItems.add(item);
                continue;
            }
            if (supplement) {
                validItems.add(item);
                continue;
            }
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                // dev-20260923-026（超领口径）：定额是基准不是天花板 —— 超出定额走「补料通道」（原因+授权+留痕），
                // 正常领料仍按剩余定额硬卡；此处只把"去哪办"说清楚，不做静默放行。
                throw new BusinessException("物料[" + item.get("materialCode") + "]剩余可领量为0（已按 BOM 定额领满）："
                        + "如确需超领/补料，请到「生产管理 → 生产订单 → 申请补料」走补料通道（需填原因，报废补产需关联不良单）");
            }
            if (qty.compareTo(remaining) > 0) {
                throw new BusinessException("物料[" + item.get("materialCode") + "]本次领料" + qty + "超过剩余可领量" + remaining
                        + "（BOM 定额 − 已领；超领请走「申请补料」通道，带原因与来源单据）");
            }
            validItems.add(item);
        }
        if (validItems.isEmpty()) {
            throw new BusinessException("没有可领的物料明细");
        }
        // dev-20261008-018：出库单号标准化（追加领料 PICK + yyMMdd + 流水，走统一序列）
        InventoryOutboundOrder order = new InventoryOutboundOrder();
        order.setOutboundNo(redisSequenceService.generateBusinessNumberByType("outbound_pick", "PICK", "yyMMdd", 3));
        order.setOutboundType(OutboundTypeEnum.PRODUCTION.getCode());
        order.setSourceType("work_order");
        order.setSourceId(workOrderId);
        order.setSourceNo(prodOrder.getOrderNo());
        order.setTraceId(prodOrder.getTraceId());
        order.setOutboundDate(LocalDate.now());
        // 2026-08-18：查不到启用仓库时明确报错（原静默跳过导致 warehouse_id NULL → SQL 裸错）
        order.setWarehouseId(getDefaultWarehouseOrThrow().getWarehouseId());
        order.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        if (supplement) {
            order.setSupplementReasonType(reasonType);
            order.setSupplementReason(reason);
            order.setSupplementNcrId(ncrId);
        }
        outboundOrderMapper.insert(order);

        int sort = 1;
        BigDecimal totalQty = BigDecimal.ZERO;
        for (java.util.Map<String, Object> item : validItems) {
            Long materialId = ((Number) item.get("materialId")).longValue();
            BigDecimal qty = new BigDecimal(String.valueOf(item.get("quantity")));
            InventoryOutboundItem outItem = new InventoryOutboundItem();
            outItem.setOutboundId(order.getOutboundId());
            outItem.setMaterialId(materialId);
            outItem.setMaterialCode((String) item.get("materialCode"));
            outItem.setMaterialName((String) item.get("materialName"));
            outItem.setQuantity(qty);
            if (item.get("bomItemId") != null) outItem.setSourceBomItemId(Long.valueOf(item.get("bomItemId").toString()));
            com.jjx.engineering.domain.entity.EngineeringBomItem identity = outItem.getSourceBomItemId() == null
                    ? controlledPickItems.values().stream().filter(bi -> materialId.equals(bi.getMaterialId())).findFirst().orElse(null)
                    : controlledPickItems.get(outItem.getSourceBomItemId());
            if (outItem.getSourceBomItemId() != null && (identity == null || !materialId.equals(identity.getMaterialId())))
                throw new BusinessException("领料物料与工单受控BOM明细不一致");
            if (identity != null) {
                outItem.setSourceBomItemId(identity.getItemId());
                outItem.setSpecification(identity.getSpecification());
                outItem.setUnit(identity.getUnit());
                outItem.setCoverageQuantity(qty);
            } else {
                var material = materialMapper.selectById(materialId);
                if (material != null) {outItem.setUnit(material.getUnit()); outItem.setSpecification(material.getSpecification());}
            }
            outItem.setSortOrder(sort++);
            try {
                List<InventoryStockItem> fifoItems = stockItemMapper.selectFIFOAvailable(materialId);
                if (!fifoItems.isEmpty() && fifoItems.get(0).getLocationId() != null) {
                    outItem.setLocationId(fifoItems.get(0).getLocationId());
                }
            } catch (Exception e) {
                log.warn("追加领料推荐库位失败(跳过): materialId={}", materialId);
            }
            totalQty = totalQty.add(qty);
            outboundItemMapper.insert(outItem);
        }
        order.setTotalQuantity(totalQty);
        outboundOrderMapper.updateById(order);
        prodOrder.setMaterialStatus(1);
        productionOrderMapper.updateById(prodOrder);
        // 方案 C：追加领料单生成后只分配批次。
        reservePickItems(order.getOutboundId());
        log.info("追加领料单已生成(待发料): workOrderId={}, outboundId={}, no={}", workOrderId, order.getOutboundId(), order.getOutboundNo());
        return order.getOutboundId();
    }

    /** 按制造BOM展开行创建领料单：行由预览返回（rowKey/materialId/quantity/bomItemId）。 */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public Long createFromProductionExpanded(Long workOrderId, java.util.List<java.util.Map<String, Object>> items,
                                             String overIssueReason) {
        com.jjx.production.domain.entity.ProductionOrder prodOrder = productionOrderMapper.selectById(workOrderId);
        if (prodOrder == null) throw new BusinessException("生产工单不存在: " + workOrderId);
        validateProductionWorkOrder(prodOrder);
        if (items == null || items.isEmpty()) throw new BusinessException("领料明细不能为空");
        com.jjx.engineering.domain.entity.EngineeringBom bom = productionBomResolver.resolve(prodOrder);
        if (bom == null) {
            throw new BusinessException("工单产品[" + prodOrder.getProductCode() + "]无已审批的当前BOM，无法领料");
        }
        java.util.Map<Long, BigDecimal> ownReservations = ownManufacturingReservations(workOrderId);

        String outboundNo = redisSequenceService.generateBusinessNumberByType("outbound_pick", "PICK", "yyMMdd", 3);
        InventoryOutboundOrder order = new InventoryOutboundOrder();
        order.setOutboundNo(outboundNo);
        order.setOutboundType(OutboundTypeEnum.PRODUCTION.getCode());
        order.setSourceType("work_order");
        order.setSourceId(workOrderId);
        order.setSourceNo(prodOrder.getOrderNo());
        order.setTraceId(prodOrder.getTraceId());
        order.setOutboundDate(LocalDate.now());
        order.setWarehouseId(getDefaultWarehouseOrThrow().getWarehouseId());
        order.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        if (overIssueReason != null && !overIssueReason.isBlank()) {
            order.setRemark("超领原因：" + overIssueReason.trim());
        }
        outboundOrderMapper.insert(order);

        BigDecimal totalQty = BigDecimal.ZERO;
        int sort = 1;
        for (java.util.Map<String, Object> item : items) {
            Object materialValue = item.get("materialId");
            Object quantityValue = item.get("quantity");
            if (!(materialValue instanceof Number) || quantityValue == null) {
                throw new BusinessException("领料明细物料和数量必须有效");
            }
            Long materialId = ((Number) materialValue).longValue();
            BigDecimal quantity = new BigDecimal(String.valueOf(quantityValue));
            if (quantity.signum() <= 0) throw new BusinessException("领料数量必须大于0");
            com.jjx.inventory.domain.InventoryMaterial material = materialMapper.selectById(materialId);
            if (material == null) throw new BusinessException("物料不存在: " + materialId);
            BigDecimal available = fifoAvailable(materialId, workOrderId, ownReservations);
            if (quantity.compareTo(available) > 0) {
                throw new BusinessException("物料[" + material.getMaterialCode() + "]领料数量超过可用库存");
            }
            InventoryOutboundItem outItem = new InventoryOutboundItem();
            outItem.setOutboundId(order.getOutboundId());
            outItem.setMaterialId(materialId);
            outItem.setMaterialCode(material.getMaterialCode());
            outItem.setMaterialName(material.getMaterialName());
            outItem.setSpecification(material.getSpecification());
            outItem.setUnit(material.getUnit());
            outItem.setQuantity(quantity);
            Object bomItemId = item.get("bomItemId");
            if (bomItemId instanceof Number) outItem.setSourceBomItemId(((Number) bomItemId).longValue());
            outItem.setCoverageQuantity(quantity);
            outItem.setSortOrder(sort++);
            outboundItemMapper.insert(outItem);
            totalQty = totalQty.add(quantity);
        }
        if (sort == 1) throw new BusinessException("领料明细不能为空");
        order.setTotalQuantity(totalQty);
        outboundOrderMapper.updateById(order);
        prodOrder.setMaterialStatus(1);
        productionOrderMapper.updateById(prodOrder);
        reservePickItems(order.getOutboundId());
        log.info("按制造BOM展开创建领料单: workOrderId={}, outboundId={}", workOrderId, order.getOutboundId());
        return order.getOutboundId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createReworkSupplement(Long workOrderId, Long ncrId, String approvedBy,
                                       java.util.List<java.util.Map<String, Object>> items) {
        if (ncrId == null || org.apache.commons.lang3.StringUtils.isBlank(approvedBy)) {
            throw new BusinessException("返工补料必须关联不良单并填写审批人");
        }
        com.jjx.production.domain.entity.ProductionOrder prodOrder = productionOrderMapper.selectById(workOrderId);
        if (prodOrder == null) {
            throw new BusinessException("生产工单不存在: " + workOrderId);
        }
        validateProductionWorkOrder(prodOrder);
        if (items == null || items.isEmpty()) {
            throw new BusinessException("补料明细不能为空");
        }
        long seq = outboundOrderMapper.selectCount(new LambdaQueryWrapper<InventoryOutboundOrder>()
                .eq(InventoryOutboundOrder::getSourceType, "quality_ncr")
                .eq(InventoryOutboundOrder::getSourceId, ncrId)) + 1;
        InventoryOutboundOrder order = new InventoryOutboundOrder();
        order.setOutboundNo(redisSequenceService.generateBusinessNumberByType("outbound_supplement", "SUPP", "yyMMdd", 3));
        order.setOutboundType(OutboundTypeEnum.PRODUCTION.getCode());
        order.setSourceType("quality_ncr");
        order.setSourceId(ncrId);
        order.setSourceNo(prodOrder.getOrderNo());
        order.setTraceId(prodOrder.getTraceId());
        order.setOutboundDate(LocalDate.now());
        order.setWarehouseId(getDefaultWarehouseOrThrow().getWarehouseId());
        order.setOrderStatus(InventoryOrderStatusEnum.APPROVED.getValue());
        order.setApproveStatus(InventoryOrderStatusEnum.APPROVED.getValue());
        order.setApproverName(approvedBy.trim());
        order.setApproveTime(LocalDateTime.now());
        order.setApproveRemark("返工补料，已明确越过 BOM 定额校验；NCR=" + ncrId);
        outboundOrderMapper.insert(order);

        BigDecimal total = BigDecimal.ZERO;
        int sort = 1;
        for (java.util.Map<String, Object> item : items) {
            Object materialValue = item.get("materialId");
            BigDecimal quantity = new BigDecimal(String.valueOf(item.get("quantity")));
            if (!(materialValue instanceof Number) || quantity.signum() <= 0) {
                throw new BusinessException("补料物料和数量必须有效");
            }
            Long materialId = ((Number) materialValue).longValue();
            com.jjx.inventory.domain.InventoryMaterial material = materialMapper.selectById(materialId);
            if (material == null) {
                throw new BusinessException("补料物料不存在: " + materialId);
            }
            InventoryOutboundItem outItem = new InventoryOutboundItem();
            outItem.setOutboundId(order.getOutboundId());
            outItem.setMaterialId(materialId);
            outItem.setMaterialCode(material.getMaterialCode());
            outItem.setMaterialName(material.getMaterialName());
            outItem.setQuantity(quantity);
            outItem.setSortOrder(sort++);
            List<InventoryStockItem> fifo = stockItemMapper.selectFIFOAvailable(materialId);
            if (!fifo.isEmpty()) {
                outItem.setLocationId(fifo.get(0).getLocationId());
            }
            outboundItemMapper.insert(outItem);
            total = total.add(quantity);
        }
        order.setTotalQuantity(total);
        outboundOrderMapper.updateById(order);
        reservePickItems(order.getOutboundId());
        log.info("返工补料单已生成: workOrderId={}, ncrId={}, outboundId={}, approvedBy={}",
                workOrderId, ncrId, order.getOutboundId(), approvedBy);
        return order.getOutboundId();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createFromSales(Long salesOrderId) {
        log.info("从销售订单创建出库单: salesOrderId={}", salesOrderId);

        // 1. 查询销售订单
        com.jjx.sales.domain.entity.SalesOrder salesOrder = salesOrderMapper.selectById(salesOrderId);
        if (salesOrder == null) {
            throw new BusinessException("销售订单不存在: " + salesOrderId);
        }

        // 2. 查询订单产品
        LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesOrderProduct> itemWrapper =
                new LambdaQueryWrapper<com.jjx.sales.domain.entity.SalesOrderProduct>()
                        .eq(com.jjx.sales.domain.entity.SalesOrderProduct::getOrderId, salesOrderId);
        List<com.jjx.sales.domain.entity.SalesOrderProduct> products = salesOrderProductMapper.selectList(itemWrapper);
        if (products.isEmpty()) {
            throw new BusinessException("销售订单无产品明细，无法出库");
        }

        // 3. 创建出库单（dev-20261008-018：单号标准化 前缀+yyMMdd+流水）
        InventoryOutboundOrder order = new InventoryOutboundOrder();
        order.setOutboundNo(redisSequenceService.generateBusinessNumberByType("outbound_ship", "SHIP", "yyMMdd", 3));
        order.setOutboundType("SALES_SHIP");
        order.setSourceType("SALES");
        order.setSourceId(salesOrderId);
        order.setSourceNo(salesOrder.getOrderNo());
        order.setTraceId(salesOrder.getTraceId()); // 链路追踪（DEV-568）：销售订单→发货出库单继承
        order.setOutboundDate(LocalDate.now());
        // DEV-932修复：销售发货出库单必须带仓库，参考 createFromProduction 取默认启用仓库（warehouse_id NOT NULL 无默认值）
        // 2026-08-18：查不到启用仓库时明确报错（原静默跳过导致 warehouse_id NULL → SQL 裸错）
        order.setWarehouseId(getDefaultWarehouseOrThrow().getWarehouseId());
        order.setOrderStatus(InventoryOrderStatusEnum.DRAFT.getValue());
        outboundOrderMapper.insert(order);

        // 4. 创建出库单明细（成品物料映射：产品→inventory_material.product_id）
        // 073分批：本次发货量 = min(产品订单量 - Σ已发货量, 产品库存可用量)，不足提示
        int sort = 1;
        for (com.jjx.sales.domain.entity.SalesOrderProduct product : products) {
            InventoryOutboundItem outItem = new InventoryOutboundItem();
            // 查成品物料档案（发布时自动创建，分类根FINISHED）
            com.jjx.inventory.domain.InventoryItem inventoryItem = inventoryItemService.ensure(
                    com.jjx.inventory.enums.InventoryItemTypeEnum.PRODUCT, product.getProductId(),
                    product.getProductCode(), product.getProductName(), null, "PCS");
            // 已发货量（该订单所有销售出库单明细合计）
            BigDecimal shipped = BigDecimal.ZERO;
            try {
                List<InventoryOutboundOrder> shipOrders = outboundOrderMapper.selectList(
                        new LambdaQueryWrapper<InventoryOutboundOrder>()
                                .eq(InventoryOutboundOrder::getSourceType, "SALES")
                                .eq(InventoryOutboundOrder::getSourceId, salesOrderId));
                for (InventoryOutboundOrder so : shipOrders) {
                    List<InventoryOutboundItem> soItems = outboundItemMapper.selectByOutboundId(so.getOutboundId());
                    for (InventoryOutboundItem si : soItems) {
                        if (inventoryItem.getInventoryItemId().equals(si.getInventoryItemId()) && si.getQuantity() != null) {
                            shipped = shipped.add(si.getQuantity());
                        }
                    }
                }
            } catch (Exception e) {
                log.warn("查询已发货量失败: {}", e.getMessage());
            }
            BigDecimal orderQty = BigDecimal.valueOf(product.getQuantity() == null ? 0 : product.getQuantity());
            BigDecimal remaining = orderQty.subtract(shipped);
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                continue; // 该产品已发完，本单跳过
            }
            // 产品库存可用量（096产品维度）
            BigDecimal productAvailable = BigDecimal.ZERO;
            InventoryStock productStock = stockMapper.selectByInventoryItemId(inventoryItem.getInventoryItemId());
            if (productStock != null && productStock.getTotalQuantity() != null) {
                productAvailable = productStock.getTotalQuantity().subtract(
                        productStock.getTotalReserved() == null ? BigDecimal.ZERO : productStock.getTotalReserved());
            }
            BigDecimal shipQty = remaining.min(productAvailable);
            if (shipQty.compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException("产品[" + product.getProductCode() + "]库存不足，无法发货（还需" + remaining.stripTrailingZeros().toPlainString() + "，可用" + productAvailable.stripTrailingZeros().toPlainString() + "）");
            }
            outItem.setOutboundId(order.getOutboundId());
            outItem.setInventoryItemId(inventoryItem.getInventoryItemId());
            outItem.setMaterialCode(inventoryItem.getItemCode());
            outItem.setMaterialName(inventoryItem.getItemName());
            outItem.setQuantity(shipQty);
            outItem.setUnitPrice(product.getUnitPrice());
            outItem.setSortOrder(sort++);
            // DEV-693：预填 FIFO 推荐库位（最早批次所在库位）
            try {
                List<InventoryStockItem> fifoItems = stockItemMapper.selectFIFOAvailableByInventoryItemId(inventoryItem.getInventoryItemId());
                if (!fifoItems.isEmpty() && fifoItems.get(0).getLocationId() != null) {
                    outItem.setLocationId(fifoItems.get(0).getLocationId());
                }
            } catch (Exception e) {
                log.warn("销售出库推荐库位失败(跳过): inventoryItemId={}, err={}", inventoryItem.getInventoryItemId(), e.getMessage());
            }
            outboundItemMapper.insert(outItem);
        }

        // 5. 提交审批并自动审批
        order.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        outboundOrderMapper.updateById(order);
        approve(order.getOutboundId(), null, null, "销售发货出库");

        // 021/073定稿：销售发货出库必须扣库存——approve 后立即 confirm（confirm=审批+完成 单路径，库存扣减在 confirm）
        // 原实现只 approve 不 confirm → 库存永远不扣（最严重 bug）
        try {
            confirm(order.getOutboundId(), null, "销售发货出库");
            log.info("销售发货出库已自动确认并扣库存: outboundId={}", order.getOutboundId());
        } catch (Exception e) {
            log.error("销售发货出库自动确认失败（需人工处理）: outboundId={}, err={}", order.getOutboundId(), e.getMessage());
            throw new BusinessException("销售发货出库确认失败：" + e.getMessage());
        }

        log.info("销售发货出库完成: salesOrderId={}, outboundId={}", salesOrderId, order.getOutboundId());
        publishOutboundEvent("inventory.outbound.created_from_sales", order.getOutboundId());
        return order.getOutboundId();
    }

    /**
     * 销售出库（按发货单明细，2026-09-21 dev-20260921-039 分批发货）。
     *
     * <p>与 {@link #createFromSales(Long)} 的差别：只出「本次发货明细」的数量，不按“订单量-已发量”自动推算，
     * 出库数量与发货单完全一致（库存不足直接报错，不静默少发）。历史发货单（无明细）自动退回全量逻辑。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long createFromSalesByDelivery(Long deliveryId) {
        List<com.jjx.sales.domain.entity.SalesDeliveryItem> deliveryItems = deliveryWorkflow.prepareShipment(deliveryId);
        com.jjx.sales.domain.entity.SalesDelivery delivery = salesDeliveryMapper.selectById(deliveryId);
        List<InventoryOutboundOrder> existing = outboundOrderMapper.selectList(new LambdaQueryWrapper<InventoryOutboundOrder>()
            .eq(InventoryOutboundOrder::getSourceType, com.jjx.sales.service.SalesDeliveryWorkflowService.OUTBOUND_SOURCE)
            .eq(InventoryOutboundOrder::getSourceId, deliveryId)
            .ne(InventoryOutboundOrder::getOrderStatus, InventoryOrderStatusEnum.CANCELLED.getValue()));
        if (!existing.isEmpty()) return existing.get(0).getOutboundId();
        Map<Long, com.jjx.sales.domain.entity.SalesOrder> sourceOrders = deliveryWorkflow.lockSourceOrders(deliveryItems);
        com.jjx.sales.domain.entity.SalesOrder salesOrder = sourceOrders.values().iterator().next();

        InventoryOutboundOrder order = new InventoryOutboundOrder();
        // dev-20261008-018：出库单号标准化（前缀+yyMMdd+流水，走统一序列）
        order.setOutboundNo(redisSequenceService.generateBusinessNumberByType("outbound_ship", "SHIP", "yyMMdd", 3));
        order.setOutboundType("SALES_SHIP");
        order.setSourceType(com.jjx.sales.service.SalesDeliveryWorkflowService.OUTBOUND_SOURCE);
        order.setSourceId(deliveryId);
        order.setSourceNo(delivery.getDeliveryNo());
        order.setCustomerId(delivery.getCustomerId()); order.setCustomerName(delivery.getCustomerName());
        order.setTraceId(salesOrder.getTraceId());
        order.setOutboundDate(LocalDate.now());
        order.setWarehouseId(getDefaultWarehouseOrThrow().getWarehouseId());
        order.setOrderStatus(InventoryOrderStatusEnum.DRAFT.getValue());
        order.setRemark("发货单 " + delivery.getDeliveryNo());
        outboundOrderMapper.insert(order);

        // 本订单实预留可用于本订单发货；其他订单预留仍不可占用。
        Map<Long, BigDecimal> ownReserved = new java.util.HashMap<>();
        for (Long sourceOrderId : sourceOrders.keySet())
            orderStockReserveService.getReservedQty(sourceOrderId).forEach((productId, quantity) -> ownReserved.merge(productId, quantity, BigDecimal::add));
        Map<Long, BigDecimal> remainingAvailable = new java.util.HashMap<>();
        int sort = 1;
        BigDecimal totalQty = BigDecimal.ZERO;
        for (com.jjx.sales.domain.entity.SalesDeliveryItem item : deliveryItems) {
            BigDecimal requirement = BigDecimal.valueOf(item.getQuantity() == null ? 0 : item.getQuantity());
            if (requirement.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            totalQty = totalQty.add(requirement);
            com.jjx.inventory.domain.InventoryItem inventoryItem = inventoryItemService.ensure(
                    com.jjx.inventory.enums.InventoryItemTypeEnum.PRODUCT, item.getProductId(),
                    item.getProductCode(), item.getProductName(), null,
                    item.getUnit() == null || item.getUnit().isBlank() ? "PCS" : item.getUnit());
            BigDecimal available = remainingAvailable.get(inventoryItem.getInventoryItemId());
            if (available == null) {
                available = BigDecimal.ZERO;
                InventoryStock stock = stockMapper.selectByInventoryItemId(inventoryItem.getInventoryItemId());
                if (stock != null && stock.getTotalQuantity() != null) {
                    BigDecimal reserved = stock.getTotalReserved() == null ? BigDecimal.ZERO : stock.getTotalReserved();
                    BigDecimal owned = ownReserved.getOrDefault(item.getProductId(), BigDecimal.ZERO).min(reserved);
                    available = stock.getTotalQuantity().subtract(reserved).add(owned);
                }
            }
            if (available.compareTo(requirement) < 0) {
                throw new BusinessException("产品[" + item.getProductCode() + "]库存不足，无法发货（需 "
                        + requirement.stripTrailingZeros().toPlainString() + "，可用 "
                        + available.stripTrailingZeros().toPlainString() + "）");
            }
            remainingAvailable.put(inventoryItem.getInventoryItemId(), available.subtract(requirement));
            InventoryOutboundItem outItem = new InventoryOutboundItem();
            outItem.setOutboundId(order.getOutboundId());
            outItem.setDeliveryItemId(item.getItemId());
            outItem.setUnit(item.getUnit()); outItem.setSpecification(item.getSpecification());
            outItem.setAmount(item.getAmount());
            outItem.setInventoryItemId(inventoryItem.getInventoryItemId());
            outItem.setMaterialCode(inventoryItem.getItemCode());
            outItem.setMaterialName(inventoryItem.getItemName());
            outItem.setQuantity(requirement);
            outItem.setUnitPrice(item.getUnitPrice());
            outItem.setSortOrder(sort++);
            try {
                List<InventoryStockItem> fifoItems = stockItemMapper
                        .selectFIFOAvailableByInventoryItemId(inventoryItem.getInventoryItemId());
                if (!fifoItems.isEmpty() && fifoItems.get(0).getLocationId() != null) {
                    outItem.setLocationId(fifoItems.get(0).getLocationId());
                }
            } catch (Exception e) {
                log.warn("销售出库推荐库位失败(跳过): inventoryItemId={}, err={}",
                        inventoryItem.getInventoryItemId(), e.getMessage());
            }
            outboundItemMapper.insert(outItem);
        }

        // dev-20261008-018：改为「仓库确认出库」——建单停在「已批准·待确认出库」，
        // 由仓库在出库管理点「确认出库」才扣库存 + 回写订单已发数量（与生产领料对齐）。
        order.setTotalQuantity(totalQty);
        order.setOrderStatus(InventoryOrderStatusEnum.APPROVED.getValue());
        outboundOrderMapper.updateById(order);
        log.info("销售发货出库已创建（待仓库确认出库）: outboundId={}, deliveryNo={}, 数量={}",
                order.getOutboundId(), delivery.getDeliveryNo(), totalQty);
        publishOutboundEvent("inventory.outbound.created_from_sales", order.getOutboundId());
        return order.getOutboundId();
    }

    @Override
    public List<OutboundVO> getPendingApproval() {
        List<InventoryOutboundOrder> orders = outboundOrderMapper.selectList(
                new LambdaQueryWrapper<InventoryOutboundOrder>()
                        .eq(InventoryOutboundOrder::getOrderStatus, InventoryOrderStatusEnum.PENDING.getValue())
                        .orderByAsc(InventoryOutboundOrder::getCreateTime)
        );
        return convertToVOList(orders);
    }

    @Override
    public List<OutboundVO> getByDateRange(String startDate, String endDate) {
        LambdaQueryWrapper<InventoryOutboundOrder> wrapper = new LambdaQueryWrapper<>();
        if (startDate != null && !startDate.isEmpty()) {
            wrapper.ge(InventoryOutboundOrder::getCreateTime, startDate);
        }
        if (endDate != null && !endDate.isEmpty()) {
            wrapper.le(InventoryOutboundOrder::getCreateTime, endDate);
        }
        wrapper.orderByDesc(InventoryOutboundOrder::getCreateTime);

        List<InventoryOutboundOrder> orders = outboundOrderMapper.selectList(wrapper);
        return convertToVOList(orders);
    }

    @Override
    public OutboundVO getBySource(String sourceType, Long sourceId) {
        LambdaQueryWrapper<InventoryOutboundOrder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(InventoryOutboundOrder::getSourceType, sourceType)
                .eq(InventoryOutboundOrder::getSourceId, sourceId);
        InventoryOutboundOrder order = outboundOrderMapper.selectOne(wrapper);
        return convertToVO(order);
    }

    @Override
    public java.util.List<java.util.Map<String, Object>> listPickByProduct(Long productId) {
        if (productId == null) return java.util.List.of();
        return outboundOrderMapper.selectPickByProduct(productId);
    }

    @Override
    public long countPickOrders(Long workOrderId) {
        return outboundOrderMapper.selectCount(
                new LambdaQueryWrapper<InventoryOutboundOrder>()
                        .eq(InventoryOutboundOrder::getSourceType, "work_order")
                        .eq(InventoryOutboundOrder::getSourceId, workOrderId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateStatus(Long outboundId, Integer status) {
        // DEV-651 方案A：行锁
        InventoryOutboundOrder order = outboundOrderMapper.selectByIdForUpdate(outboundId);
        if (order == null) {
            log.error("出库单不存在: outboundId={}", outboundId);
            return false;
        }

        order.setOrderStatus(status);
        if (ProductionPickAllocationService.isProductionPick(order)) throw new BusinessException("生产领料请通过审核、混批审批或确认发料执行状态流转");
        return outboundOrderMapper.updateById(order) > 0;
    }

    @Override
    public IPage<InventoryOutboundOrder> pageQuery(Map<String, Object> params) {
        String outboundNo = (String) params.get("outboundNo");
        String startDate = (String) params.get("startDate");
        String endDate = (String) params.get("endDate");
        Integer pageNum = (Integer) params.getOrDefault("pageNum", 1);
        Integer pageSize = (Integer) params.getOrDefault("pageSize", 10);

        LambdaQueryWrapper<InventoryOutboundOrder> wrapper = new LambdaQueryWrapper<>();
        if (outboundNo != null && !outboundNo.isEmpty()) {
            wrapper.like(InventoryOutboundOrder::getOutboundNo, outboundNo);
        }

        if (startDate != null && !startDate.isEmpty()) {
            wrapper.ge(InventoryOutboundOrder::getCreateTime, startDate);
        }
        if (endDate != null && !endDate.isEmpty()) {
            wrapper.le(InventoryOutboundOrder::getCreateTime, endDate);
        }
        wrapper.orderByDesc(InventoryOutboundOrder::getCreateTime);

        Page<InventoryOutboundOrder> page = new Page<>(pageNum, pageSize);
        return outboundOrderMapper.selectPage(page, wrapper);
    }

    @Override
    public Map<String, Object> getDetail(Map<String, Object> params) {
        if (params != null && params.get("outboundId") != null) {
            Long outboundId = Long.valueOf(params.get("outboundId").toString());
            OutboundVO detail = getDetail(outboundId);
            if (detail != null) {
                return Map.of("code", 200, "data", detail);
            }
        }
        return Map.of("code", 404, "message", "出库单不存在");
    }

    private List<OutboundVO> convertToVOList(List<InventoryOutboundOrder> orders) {
        List<OutboundVO> result = new ArrayList<>();
        for (InventoryOutboundOrder order : orders) {
            result.add(convertToVO(order));
        }
        return result;
    }

    private OutboundVO convertToVO(InventoryOutboundOrder order) {
        if (order == null) {
            return null;
        }

        OutboundVO vo = new OutboundVO();
        BeanUtils.copyProperties(order, vo);

        // dev-20261008-018：补填仓库名（原来只 copy warehouseId，列表"仓库"列恒空）
        if (order.getWarehouseId() != null) {
            com.jjx.inventory.domain.InventoryWarehouse wh =
                    outboundWarehouseMapper.selectById(order.getWarehouseId());
            if (wh != null) {
                vo.setWarehouseName(wh.getWarehouseName());
            }
        }

        // 设置类型名称与状态名称
        OutboundTypeEnum typeEnum = OutboundTypeEnum.getByCode(order.getOutboundType());
        vo.setOutboundTypeName(typeEnum != null ? typeEnum.getLabel() : order.getOutboundType());
        // dev-20260923-025：补料来源展示（三类来源补齐：超耗 / 报废补产 / 试制调机 / 来料不良）
        if (order.getSupplementReasonType() != null && !order.getSupplementReasonType().isBlank()) {
            vo.setSupplementReasonTypeName(
                    com.jjx.inventory.enums.ProductionSupplementReasonEnum.labelOf(order.getSupplementReasonType()));
        }
        InventoryOrderStatusEnum statusEnum = InventoryOrderStatusEnum.getByValue(order.getOrderStatus());
        vo.setStatus(order.getOrderStatus());
        if (statusEnum != null) {
            // 生产领料单：待审批显示"待发料"，已完成显示"已发料"
            if (OutboundTypeEnum.PRODUCTION.getCode().equals(order.getOutboundType())) {
                if (InventoryOrderStatusEnum.PENDING.getValue().equals(order.getOrderStatus())) {
                    vo.setStatusName("待发料");
                } else if (InventoryOrderStatusEnum.COMPLETED.getValue().equals(order.getOrderStatus())) {
                    vo.setStatusName("已发料");
                } else {
                    vo.setStatusName(statusEnum.getLabel());
                }
            } else {
                vo.setStatusName(statusEnum.getLabel());
            }
        }

        return vo;
    }

    /**
     * DEV-660：判断是否领料单（production 类型或 PICK- 单号前缀）
     */
    private static boolean isPickOrder(OutboundVO vo) {
        if (vo == null) return false;
        if (OutboundTypeEnum.PRODUCTION.getCode().equals(vo.getOutboundType())) return true;
        return vo.getOutboundNo() != null && vo.getOutboundNo().startsWith("PICK");
    }

    /** 领料单详情：按产品BOM+制造BOM补展示字段，并补出未领用的半成品父行。 */
    private void enrichPickDetailItems(OutboundVO vo, InventoryOutboundOrder order) {
        if (!"work_order".equals(order.getSourceType()) || order.getSourceId() == null) return;
        com.jjx.production.domain.entity.ProductionOrder prodOrder =
                productionOrderMapper.selectById(order.getSourceId());
        if (prodOrder == null) return;
        com.jjx.engineering.domain.entity.EngineeringBom bom = productionBomResolver.resolve(prodOrder);
        if (bom == null) return;
        java.util.List<com.jjx.engineering.domain.entity.EngineeringBomItem> productItems =
                productBomItemMapper.selectList(
                        new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                                .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId, bom.getBomId()));
        java.util.Map<Long, java.util.List<com.jjx.engineering.domain.entity.EngineeringBomItem>> childrenByParent =
                new java.util.HashMap<>();
        for (com.jjx.engineering.domain.entity.EngineeringBomItem bi : productItems) {
            if ("make".equals(bi.getSourceType()) && bi.getSubBomId() != null) {
                childrenByParent.put(bi.getItemId(), productBomItemMapper.selectList(
                        new LambdaQueryWrapper<com.jjx.engineering.domain.entity.EngineeringBomItem>()
                                .eq(com.jjx.engineering.domain.entity.EngineeringBomItem::getBomId, bi.getSubBomId())));
            }
        }
        java.util.Map<com.jjx.engineering.domain.entity.EngineeringBomItem, BigDecimal> demands =
                stockDemandsByItem(productItems, prodOrder.getPlannedQuantity());
        java.util.Map<Long, com.jjx.engineering.domain.entity.EngineeringBomItem> byItemId = new java.util.HashMap<>();
        java.util.Map<Long, Long> parentOfChild = new java.util.HashMap<>();
        java.util.Set<Long> productItemIds = new java.util.HashSet<>();
        for (com.jjx.engineering.domain.entity.EngineeringBomItem bi : productItems) {
            byItemId.put(bi.getItemId(), bi);
            productItemIds.add(bi.getItemId());
        }
        for (java.util.Map.Entry<Long, java.util.List<com.jjx.engineering.domain.entity.EngineeringBomItem>> entry
                : childrenByParent.entrySet()) {
            for (com.jjx.engineering.domain.entity.EngineeringBomItem child : entry.getValue()) {
                byItemId.put(child.getItemId(), child);
                parentOfChild.put(child.getItemId(), entry.getKey());
            }
        }
        // 只展开“有实际领用”的分支：父行自身有领用或有子行被领用才展示，不列整张BOM
        java.util.Map<Long, java.util.List<OutboundItemVO>> byBom = new java.util.LinkedHashMap<>();
        java.util.List<OutboundItemVO> others = new java.util.ArrayList<>();
        for (OutboundItemVO item : vo.getItems()) {
            if (item.getSourceBomItemId() != null) byBom.computeIfAbsent(item.getSourceBomItemId(), k -> new java.util.ArrayList<>()).add(item);
            else others.add(item);
        }
        java.util.List<OutboundItemVO> result = new java.util.ArrayList<>();
        for (com.jjx.engineering.domain.entity.EngineeringBomItem parent : productItems) {
            if (!isStockPickable(parent)) continue;
            java.util.List<com.jjx.engineering.domain.entity.EngineeringBomItem> children =
                    childrenByParent.getOrDefault(parent.getItemId(), java.util.Collections.emptyList());
            boolean parentIssued = byBom.containsKey(parent.getItemId());
            boolean anyChildIssued = false;
            for (com.jjx.engineering.domain.entity.EngineeringBomItem child : children) {
                if (byBom.containsKey(child.getItemId())) { anyChildIssued = true; break; }
            }
            if (!parentIssued && !anyChildIssued) continue;
            String parentKey = bom.getBomId() + ":" + parent.getItemId();
            java.util.List<OutboundItemVO> parentRows = byBom.remove(parent.getItemId());
            if (parentRows == null) parentRows = java.util.List.of(newDetailItemVO(parent));
            for (OutboundItemVO parentVO : parentRows) {
                fillDetailBomFields(parentVO, parent, parentKey, null, 1, demands.getOrDefault(parent, BigDecimal.ZERO));
                result.add(parentVO);
            }
            for (com.jjx.engineering.domain.entity.EngineeringBomItem child : children) {
                java.util.List<OutboundItemVO> childRows = byBom.remove(child.getItemId());
                if (childRows == null) continue;
                String childKey = parentKey + "/" + child.getBomId() + ":" + child.getItemId();
                for (OutboundItemVO childVO : childRows) {
                    BigDecimal need = childVO.getCoverageQuantity() != null ? childVO.getCoverageQuantity() : child.getQuantity();
                    fillDetailBomFields(childVO, child, childKey, parentKey, 2, need);
                    result.add(childVO);
                }
            }
        }
        byBom.values().forEach(result::addAll);
        result.addAll(others);
        vo.setItems(result);
    }

    private OutboundItemVO newDetailItemVO(com.jjx.engineering.domain.entity.EngineeringBomItem bi) {
        OutboundItemVO vo = new OutboundItemVO();
        vo.setMaterialId(bi.getMaterialId());
        vo.setMaterialCode(bi.getMaterialCode());
        vo.setMaterialName(bi.getMaterialName());
        vo.setSpecification(bi.getSpecification());
        vo.setUnit(bi.getUnit());
        vo.setSourceBomItemId(bi.getItemId());
        return vo;
    }

    private void fillDetailBomFields(OutboundItemVO vo,
                                     com.jjx.engineering.domain.entity.EngineeringBomItem bi,
                                     String rowKey, String parentRowKey, int level, BigDecimal qtyNeeded) {
        if (vo.getMaterialCode() == null || vo.getMaterialCode().isBlank()) vo.setMaterialCode(bi.getMaterialCode());
        if (vo.getMaterialName() == null || vo.getMaterialName().isBlank()) vo.setMaterialName(bi.getMaterialName());
        if (vo.getSpecification() == null || vo.getSpecification().isBlank()) vo.setSpecification(bi.getSpecification());
        if (vo.getUnit() == null || vo.getUnit().isBlank()) vo.setUnit(bi.getUnit());
        vo.setProcessName(bi.getProcessName());
        vo.setModuleQty(bi.getModuleQty());
        vo.setBaseQty(bi.getBaseQty());
        vo.setPitchMm(bi.getPitchMm());
        vo.setQtyNeeded(qtyNeeded);
        vo.setAvailableQuantity(fifoAvailable(bi.getMaterialId()));
        vo.setLevel(level);
        vo.setParentRowKey(parentRowKey);
        vo.setRowKey(rowKey);
    }

    private static List<OutboundItemVO> convertToItemVOList(List<InventoryOutboundItem> items, com.jjx.inventory.mapper.InventoryStorageLocationMapper locMapper) {
        if (items == null || items.isEmpty()) return new ArrayList<>();
        List<OutboundItemVO> result = new ArrayList<>();
        for (InventoryOutboundItem item : items) result.add(convertToItemVO(item, locMapper));
        return result;
    }

    private static OutboundItemVO convertToItemVO(InventoryOutboundItem item, com.jjx.inventory.mapper.InventoryStorageLocationMapper locMapper) {
        if (item == null) return null;
        OutboundItemVO vo = new OutboundItemVO();
        vo.setStockItemId(item.getStockItemId()); vo.setRollNo(item.getRollNo());
        vo.setReversalOfItemId(item.getReversalOfItemId());
        vo.setOutboundItemId(item.getItemId());
        vo.setOutboundId(item.getOutboundId());
        vo.setMaterialId(item.getMaterialId());
        vo.setMaterialCode(item.getMaterialCode());
        vo.setMaterialName(item.getMaterialName());
        vo.setSpecification(item.getSpecification());
        vo.setUnit(item.getUnit());
        vo.setQuantity(item.getQuantity());
        vo.setUnitPrice(item.getUnitPrice());
        vo.setAmount(item.getAmount());
        vo.setBatchNo(item.getBatchNo());
        vo.setLocationId(item.getLocationId());
        // DEV-693：回填库位名称（拣货指导）
        if (item.getLocationId() != null && locMapper != null) {
            try {
                InventoryStorageLocation loc = locMapper.selectById(item.getLocationId());
                if (loc != null) vo.setLocationName(loc.getLocationName());
            } catch (Exception e) {
                // 忽略库位名称填充失败
            }
        }
        vo.setSortOrder(item.getSortOrder());
        vo.setSourceBomItemId(item.getSourceBomItemId());
        vo.setCoverageQuantity(item.getCoverageQuantity());
        return vo;
    }

}
