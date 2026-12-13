package com.jjx.inventory.service.impl;

import com.jjx.inventory.enums.InventoryOrderStatusEnum;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.jjx.common.exception.BusinessException;
import com.jjx.inventory.domain.InventoryStockItem;
import com.jjx.inventory.domain.InventoryStorageLocation;
import com.jjx.inventory.domain.InventoryTransaction;
import com.jjx.inventory.domain.InventoryTransferItem;
import com.jjx.inventory.domain.InventoryTransferOrder;
import com.jjx.inventory.domain.InventoryWarehouse;
import com.jjx.inventory.dto.query.TransferQueryDTO;
import com.jjx.inventory.dto.vo.TransferItemVO;
import com.jjx.inventory.dto.vo.TransferVO;
import com.jjx.inventory.mapper.InventoryStockItemMapper;
import com.jjx.inventory.mapper.InventoryStorageLocationMapper;
import com.jjx.inventory.mapper.InventoryStockMapper;
import com.jjx.inventory.mapper.InventoryTransactionMapper;
import com.jjx.inventory.mapper.InventoryTransferItemMapper;
import com.jjx.inventory.mapper.InventoryTransferOrderMapper;
import com.jjx.inventory.mapper.InventoryWarehouseMapper;
import com.jjx.inventory.service.InventoryTransferService;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.jjx.system.annotation.Event;

/**
 * 调拨服务实现类
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryTransferServiceImpl extends ServiceImpl<InventoryTransferOrderMapper, InventoryTransferOrder>
        implements InventoryTransferService {

    private final InventoryTransferOrderMapper transferOrderMapper;
    private final InventoryTransferStockService transferStocks;
    /** 2026-09-21（dev-20260921-013）：库存事件改手写 payload。 */
    private final com.jjx.event.EventPublisher eventPublisher;
    private final InventoryTransferItemMapper transferItemMapper;
    private final InventoryStockItemMapper stockItemMapper;
    private final InventoryStockMapper stockMapper;
    private final InventoryTransactionMapper transactionMapper;
    private final com.jjx.inventory.service.InventoryStockMutationService stockMutationService;
    private final InventoryWarehouseMapper transferWarehouseMapper;
    private final InventoryStorageLocationMapper transferLocationMapper;

    /** 格内序号（dev-20261213-017）；setter 注入保持既有构造签名。 */
    private com.jjx.inventory.service.impl.InventorySlotNoService slotNos;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSlotNos(com.jjx.inventory.service.impl.InventorySlotNoService slotNos) { this.slotNos = slotNos; }

    /**
     * Transfer类事件统一发布（2026-09-21 dev-20260921-013 库存批 2/3）：
     * 手写 payload，bizNo 取调拨单号（原注解 bizId 只能带内部编号）。
     */
    private void publishTransferEvent(String eventCode, Long id) {
        InventoryTransferOrder order = id == null ? null : transferOrderMapper.selectById(id);
        java.util.Map<String, Object> payload = com.jjx.event.EventPublishSupport.payload(
                "inventory", id, order == null ? null : order.getTransferNo());
        if (order != null) {
            payload.put("transferNo", order.getTransferNo());
            // 调拨单上是「发出仓 / 接收仓」两个字段，没有笼统的 warehouseId（2026-09-21 dev-20260921-023 修复）
            payload.put("fromWarehouseId", order.getFromWarehouseId());
            payload.put("toWarehouseId", order.getToWarehouseId());
        }
        com.jjx.event.EventPublishSupport.fireAfterCommit(eventPublisher, eventCode, payload);
    }

    @Override
    public IPage<TransferVO> page(TransferQueryDTO query) {
        // DEV-694：实现真实分页查询（原为空实现，导致调拨列表永远空白）
        LambdaQueryWrapper<InventoryTransferOrder> wrapper = new LambdaQueryWrapper<>();

        if (query.getTransferNo() != null && !query.getTransferNo().isEmpty()) {
            wrapper.like(InventoryTransferOrder::getTransferNo, query.getTransferNo());
        }
        if (query.getTransferType() != null && !query.getTransferType().isEmpty()) {
            wrapper.eq(InventoryTransferOrder::getTransferType, query.getTransferType());
        }
        if (query.getFromWarehouseId() != null) {
            wrapper.eq(InventoryTransferOrder::getFromWarehouseId, query.getFromWarehouseId());
        }
        if (query.getToWarehouseId() != null) {
            wrapper.eq(InventoryTransferOrder::getToWarehouseId, query.getToWarehouseId());
        }
        if (query.getOrderStatus() != null && !query.getOrderStatus().isEmpty()) {
            wrapper.eq(InventoryTransferOrder::getOrderStatus, query.getOrderStatus());
        }
        if (query.getApproveStatus() != null && !query.getApproveStatus().isEmpty()) {
            wrapper.eq(InventoryTransferOrder::getApproveStatus, query.getApproveStatus());
        }
        if (query.getTransferDateStart() != null) {
            wrapper.ge(InventoryTransferOrder::getTransferDate, query.getTransferDateStart());
        }
        if (query.getTransferDateEnd() != null) {
            wrapper.le(InventoryTransferOrder::getTransferDate, query.getTransferDateEnd());
        }

        if (query.getOrderBy() != null && !query.getOrderBy().isEmpty()) {
            boolean isAsc = "asc".equalsIgnoreCase(query.getOrderDirection());
            if ("transferNo".equals(query.getOrderBy())) {
                wrapper.orderBy(true, isAsc, InventoryTransferOrder::getTransferNo);
            } else {
                wrapper.orderBy(true, isAsc, InventoryTransferOrder::getCreateTime);
            }
        } else {
            wrapper.orderByDesc(InventoryTransferOrder::getCreateTime).orderByDesc(InventoryTransferOrder::getTransferId);
        }

        Page<InventoryTransferOrder> orderPage = new Page<>(query.getCurrent(), query.getSize());
        IPage<InventoryTransferOrder> orderResult = transferOrderMapper.selectPage(orderPage, wrapper);

        Page<TransferVO> voPage = new Page<>(query.getCurrent(), query.getSize());
        voPage.setTotal(orderResult.getTotal());
        voPage.setPages(orderResult.getPages());
        voPage.setRecords(convertToVOList(orderResult.getRecords()));
        return voPage;
    }

    @Override
    public TransferVO getDetail(Long transferId) {
        InventoryTransferOrder order = transferOrderMapper.selectById(transferId);
        if (order == null) {
            log.error("调拨单不存在: transferId={}", transferId);
            return null;
        }
        TransferVO vo = convertToVO(order);
        List<InventoryTransferItem> items = transferItemMapper.selectByTransferId(transferId);
        if (items != null && !items.isEmpty()) {
            vo.setItems(convertToItemVOList(items));
        }
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Long create(Map<String, Object> params) {
        log.info("创建普通移库调拨单");

        // 1. 校验必有字段
        if (params.get("fromWarehouseId") == null) {
            throw new BusinessException("调出仓库不能为空");
        }
        if (params.get("toWarehouseId") == null) {
            throw new BusinessException("调入仓库不能为空");
        }
        if (!(params.get("items") instanceof List<?> requestedItems) || requestedItems.isEmpty() || requestedItems.size() > 500) {
            throw new BusinessException("请选择1至500条具体库存明细");
        }

        // 2. 解析基础字段
        InventoryTransferOrder order = new InventoryTransferOrder();
        String transferNo = (String) params.get("transferNo");
        if (transferNo == null || transferNo.isEmpty()) {
            // 自动生成调拨单号：TR + yyyyMMdd + 4位流水
            transferNo = "TR" + java.util.UUID.randomUUID().toString().replace("-", "");
        }
        if (transferNo.startsWith("LS")) throw new BusinessException("LS单号仅用于库位细分凭证");
        order.setTransferNo(transferNo);
        order.setTransferType((String) params.getOrDefault("transferType", "normal"));
        if (!java.util.Set.of("normal", "location", "urgent").contains(order.getTransferType())) throw new BusinessException("调拨类型无效");
        order.setFromWarehouseId(Long.valueOf(params.get("fromWarehouseId").toString()));
        order.setToWarehouseId(Long.valueOf(params.get("toWarehouseId").toString()));
        if (params.get("fromLocationId") != null) {
            order.setFromLocationId(Long.valueOf(params.get("fromLocationId").toString()));
        }
        if (params.get("toLocationId") != null) {
            order.setToLocationId(Long.valueOf(params.get("toLocationId").toString()));
        }
        // 处理 transferDate
        if (params.get("transferDate") != null) {
            String dateStr = params.get("transferDate").toString();
            order.setTransferDate(LocalDate.parse(dateStr));
        } else {
            order.setTransferDate(LocalDate.now());
        }
        // 处理 expectedDate
        if (params.get("expectedDate") != null) {
            String dateStr = params.get("expectedDate").toString();
            order.setExpectedDate(LocalDate.parse(dateStr));
        }
        order.setOrderStatus(InventoryOrderStatusEnum.DRAFT.getValue());
        order.setRemark((String) params.get("remark"));

        transferStocks.lockWarehouses(order.getFromWarehouseId(), order.getToWarehouseId());
        transferStocks.requireLeaf(order.getFromWarehouseId(), order.getFromLocationId());
        transferStocks.requireLeaf(order.getToWarehouseId(), order.getToLocationId());
        if (order.getFromWarehouseId().equals(order.getToWarehouseId()) && order.getFromLocationId().equals(order.getToLocationId()))
            throw new BusinessException("源库位和目标库位不能相同");
        order.setApproveStatus(InventoryOrderStatusEnum.DRAFT.getValue());

        // 3. 解析明细列表
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> itemMaps = (List<Map<String, Object>>) params.get("items");
        List<InventoryTransferItem> items = new ArrayList<>();
        BigDecimal totalQty = BigDecimal.ZERO;
        BigDecimal totalAmt = BigDecimal.ZERO;

        var selected = new java.util.HashSet<Long>();
        boolean unknownCost = false;
        for (Map<String, Object> itemMap : itemMaps) {
            InventoryTransferItem item = transferStocks.prepare(order, itemMap);
            if (!selected.add(item.getSourceStockItemId())) throw new BusinessException("同一源库存行不能重复添加");
            totalQty = totalQty.add(item.getQuantity());
            if (item.getAmount() == null) unknownCost = true;
            else totalAmt = totalAmt.add(item.getAmount());
            items.add(item);
        }

        if (items.isEmpty()) {
            throw new BusinessException("调拨明细不能为空");
        }

        boolean mixedUnits = items.stream().map(InventoryTransferItem::getUnit).distinct().count() > 1;
        order.setTotalQuantity(mixedUnits ? null : totalQty);
        order.setTotalAmount(unknownCost ? null : totalAmt);

        // 4. 插入主记录
        transferOrderMapper.insert(order);
        Long transferId = order.getTransferId();
        if ((unknownCost || mixedUnits) && transferOrderMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<InventoryTransferOrder>()
                .eq("transfer_id", transferId).set(unknownCost, "total_amount", null).set(mixedUnits, "total_quantity", null)) != 1)
            throw new BusinessException("保存未知成本或分单位数量失败");

        // 5. 插入明细
        for (InventoryTransferItem item : items) {
            item.setTransferId(transferId);
            transferItemMapper.insert(item);
        }

        log.info("调拨单创建成功: transferId={}, transferNo={}", transferId, transferNo);
        publishTransferEvent("inventory.transfer.created", transferId);
        return transferId;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public boolean submitApprove(Long transferId) {
        var order = transferStocks.lockOrder(transferId);
        if (!InventoryOrderStatusEnum.DRAFT.getValue().equals(order.getOrderStatus())) return false;
        order.setOrderStatus(InventoryOrderStatusEnum.PENDING.getValue());
        order.setApproveStatus(InventoryOrderStatusEnum.PENDING.getValue());
        saveTransition(order, "inventory.transfer.submitted");
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public boolean approve(Long transferId, Long approverId, String approverName, String remark) {
        return review(transferId, approverId, approverName, remark, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public boolean reject(Long transferId, Long approverId, String approverName, String remark) {
        return review(transferId, approverId, approverName, remark, false);
    }

    private boolean review(Long id, Long user, String name, String remark, boolean approved) {
        var order = transferStocks.lockOrder(id);
        if (!InventoryOrderStatusEnum.PENDING.getValue().equals(order.getOrderStatus())
                || !InventoryOrderStatusEnum.PENDING.getValue().equals(order.getApproveStatus())) return false;
        order.setApproveStatus((approved ? InventoryOrderStatusEnum.APPROVED : InventoryOrderStatusEnum.REJECTED).getValue());
        order.setOrderStatus((approved ? InventoryOrderStatusEnum.APPROVED : InventoryOrderStatusEnum.CANCELLED).getValue());
        order.setApproverId(user); order.setApproverName(name); order.setApproveRemark(remark); order.setApproveTime(LocalDateTime.now());
        saveTransition(order, approved ? "inventory.transfer.approved" : "inventory.transfer.rejected");
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public boolean confirmOut(Long transferId, Long operatorId, String operatorName) {
        var order = transferStocks.lockOrder(transferId);
        if (!InventoryOrderStatusEnum.APPROVED.getValue().equals(order.getOrderStatus())
                || !InventoryOrderStatusEnum.APPROVED.getValue().equals(order.getApproveStatus())) return false;
        var items = requiredItems(transferId);
        for (var item : items) transferStocks.out(order, item, operatorId, operatorName);
        BigDecimal amount = items.stream().anyMatch(item -> item.getAmount() == null) ? null
                : items.stream().map(InventoryTransferItem::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (transferOrderMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<InventoryTransferOrder>()
                .eq("transfer_id", transferId).set("total_amount", amount)) != 1) throw new BusinessException("更新移库成本失败");
        if (transferOrderMapper.confirmOut(transferId, operatorName, InventoryOrderStatusEnum.APPROVED.getValue(),
                InventoryOrderStatusEnum.OUT_CONFIRM.getValue()) != 1) throw new BusinessException("调拨状态已变化，出库事务已回滚");
        publishTransferEvent("inventory.transfer.confirmed_out", transferId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public boolean confirmIn(Long transferId, Long operatorId, String operatorName) {
        return confirmIn(transferId, operatorId, operatorName, null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public boolean confirmIn(Long transferId, Long operatorId, String operatorName,
                             java.util.Map<Long, Integer> slotByItem) {
        var order = transferStocks.lockOrder(transferId);
        if (!InventoryOrderStatusEnum.OUT_CONFIRM.getValue().equals(order.getOrderStatus())) return false;
        var items = requiredItems(transferId);
        if (slotByItem != null && !slotByItem.isEmpty()) {
            var ids = items.stream().map(InventoryTransferItem::getItemId)
                    .collect(java.util.stream.Collectors.toSet());
            for (var entry : slotByItem.entrySet()) {
                if (!ids.contains(entry.getKey())) throw new BusinessException("格内序号与调拨明细不匹配");
                requireSlotNos().requireValid(entry.getValue());
            }
        }
        for (var item : items) transferStocks.in(order, item, operatorId, operatorName, false,
                slotByItem == null ? null : slotByItem.get(item.getItemId()));
        if (transferOrderMapper.confirmIn(transferId, operatorName, InventoryOrderStatusEnum.OUT_CONFIRM.getValue(),
                InventoryOrderStatusEnum.COMPLETED.getValue()) != 1) throw new BusinessException("调拨状态已变化，入库事务已回滚");
        publishTransferEvent("inventory.transfer.confirmed_in", transferId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public boolean cancel(Long transferId, String reason) {
        var order = transferStocks.lockOrder(transferId);
        var state = InventoryOrderStatusEnum.getByValue(order.getOrderStatus());
        if (state == InventoryOrderStatusEnum.CANCELLED) return false;
        if (state == InventoryOrderStatusEnum.OUT_CONFIRM) {
            for (var item : requiredItems(transferId)) transferStocks.in(order, item, SecurityUtils.getUserId(), SecurityUtils.getDisplayName(), true);
        } else if (state != InventoryOrderStatusEnum.DRAFT && state != InventoryOrderStatusEnum.PENDING
                && state != InventoryOrderStatusEnum.APPROVED) return false;
        order.setOrderStatus(InventoryOrderStatusEnum.CANCELLED.getValue()); order.setRemark(reason);
        saveTransition(order, "inventory.transfer.cancelled");
        return true;
    }

    @Override
    public List<java.util.Map<String, Object>> slotPreview(Long transferId) {
        var order = transferOrderMapper.selectById(transferId);
        if (order == null) throw new BusinessException("调拨单不存在");
        var slotNo = requireSlotNos();
        var usedByLocation = new java.util.HashMap<Long, java.util.TreeSet<Integer>>();
        List<java.util.Map<String, Object>> result = new ArrayList<>();
        for (var item : transferItemMapper.selectByTransferId(transferId)) {
            Long location = item.getToLocationId() != null ? item.getToLocationId() : order.getToLocationId();
            var used = location == null ? new java.util.TreeSet<Integer>()
                    : usedByLocation.computeIfAbsent(location, key -> slotNo.usedSlots(key, null));
            Integer suggested = null;
            for (int i = 1; i <= 99; i++) {
                if (!used.contains(i)) { suggested = i; break; }
            }
            if (suggested != null) used.add(suggested);
            var row = new java.util.LinkedHashMap<String, Object>();
            row.put("transferItemId", item.getItemId());
            row.put("sourceStockItemId", item.getSourceStockItemId());
            row.put("materialCode", item.getMaterialCode());
            row.put("materialName", item.getMaterialName());
            row.put("batchNo", item.getBatchNo());
            row.put("quantity", item.getOutQuantity() == null ? item.getQuantity() : item.getOutQuantity());
            row.put("toLocationId", location);
            row.put("suggestedSlot", suggested);
            row.put("usedSlots", new ArrayList<>(slotNo.usedSlots(location, null)));
            result.add(row);
        }
        return result;
    }

    private com.jjx.inventory.service.impl.InventorySlotNoService requireSlotNos() {
        if (slotNos == null) throw new BusinessException("格内序号服务不可用");
        return slotNos;
    }

    private List<InventoryTransferItem> requiredItems(Long id) {
        var items = transferItemMapper.selectByTransferId(id);
        if (items == null || items.isEmpty()) throw new BusinessException("调拨单明细为空");
        return items;
    }

    private void saveTransition(InventoryTransferOrder order, String event) {
        if (transferOrderMapper.updateById(order) != 1) throw new BusinessException("保存调拨单状态失败");
        publishTransferEvent(event, order.getTransferId());
    }

    @Override
    public List<TransferVO> getPendingApproval() {
        List<InventoryTransferOrder> orders = transferOrderMapper.selectList(
                new LambdaQueryWrapper<InventoryTransferOrder>()
                        .eq(InventoryTransferOrder::getApproveStatus, InventoryOrderStatusEnum.PENDING.getValue())
                        .orderByAsc(InventoryTransferOrder::getCreateTime)
        );
        return convertToVOList(orders);
    }

    @Override
    public List<TransferVO> getProcessing() {
        List<InventoryTransferOrder> orders = transferOrderMapper.selectList(
                new LambdaQueryWrapper<InventoryTransferOrder>()
                        .in(InventoryTransferOrder::getOrderStatus, InventoryOrderStatusEnum.APPROVED.getValue(), InventoryOrderStatusEnum.OUT_CONFIRM.getValue())
                        .orderByAsc(InventoryTransferOrder::getCreateTime)
        );
        return convertToVOList(orders);
    }

    @Override
    public boolean updateStatus(Long transferId, Integer status) {
        // 旧入口不得绕过审批、实物收发与事务校验，防止重开已过账凭证。
        throw new BusinessException("请使用提交审批、审批、确认调出、确认调入或取消操作，不能直接修改调拨状态");
    }

    @Override
    public IPage<InventoryTransferOrder> pageQuery(Map<String, Object> params) {
        String transferNo = (String) params.get("transferNo");
        String startDate = (String) params.get("startDate");
        String endDate = (String) params.get("endDate");
        Integer pageNum = (Integer) params.getOrDefault("pageNum", 1);
        Integer pageSize = (Integer) params.getOrDefault("pageSize", 10);

        LambdaQueryWrapper<InventoryTransferOrder> wrapper = new LambdaQueryWrapper<>();
        if (transferNo != null && !transferNo.isEmpty()) {
            wrapper.like(InventoryTransferOrder::getTransferNo, transferNo);
        }

        if (startDate != null && !startDate.isEmpty()) {
            wrapper.ge(InventoryTransferOrder::getCreateTime, startDate);
        }
        if (endDate != null && !endDate.isEmpty()) {
            wrapper.le(InventoryTransferOrder::getCreateTime, endDate);
        }
        wrapper.orderByDesc(InventoryTransferOrder::getCreateTime).orderByDesc(InventoryTransferOrder::getTransferId);

        Page<InventoryTransferOrder> page = new Page<>(pageNum, pageSize);
        return transferOrderMapper.selectPage(page, wrapper);
    }

    @Override
    public Map<String, Object> getDetail(Map<String, Object> params) {
        if (params != null && params.get("transferId") != null) {
            Long transferId = Long.valueOf(params.get("transferId").toString());
            TransferVO detail = getDetail(transferId);
            if (detail != null) {
                return Map.of("code", 200, "data", detail);
            }
        }
        return Map.of("code", 404, "message", "调拨单不存在");
    }

    private List<TransferVO> convertToVOList(List<InventoryTransferOrder> orders) {
        List<TransferVO> result = new ArrayList<>();
        for (InventoryTransferOrder order : orders) {
            result.add(convertToVO(order));
        }
        return result;
    }

    private TransferVO convertToVO(InventoryTransferOrder order){
        if (order == null) {
            return null;
        }
        TransferVO vo = new TransferVO();
        BeanUtils.copyProperties(order, vo);

        // DEV-694：回填仓库名与库位名（实体只有ID，前端需要名称显示）
        try {
            if (order.getFromWarehouseId() != null) {
                InventoryWarehouse fromWh = transferWarehouseMapper.selectById(order.getFromWarehouseId());
                if (fromWh != null) vo.setFromWarehouseName(fromWh.getWarehouseName());
            }
            if (order.getToWarehouseId() != null) {
                InventoryWarehouse toWh = transferWarehouseMapper.selectById(order.getToWarehouseId());
                if (toWh != null) vo.setToWarehouseName(toWh.getWarehouseName());
            }
            if (order.getFromLocationId() != null) {
                InventoryStorageLocation fromLoc = transferLocationMapper.selectById(order.getFromLocationId());
                if (fromLoc != null) vo.setFromLocationName(fromLoc.getLocationName());
            }
            if (order.getToLocationId() != null) {
                InventoryStorageLocation toLoc = transferLocationMapper.selectById(order.getToLocationId());
                if (toLoc != null) vo.setToLocationName(toLoc.getLocationName());
            }
        } catch (Exception e) {
            log.warn("回填调拨仓库/库位名称失败: transferId={}, err={}", order.getTransferId(), e.getMessage());
        }

        return vo;
    }

    /**
     * 将 InventoryTransferItem 列表转换为 TransferItemVO 列表
     */
    private static List<TransferItemVO> convertToItemVOList(List<InventoryTransferItem> items) {
        if (items == null || items.isEmpty()) {
            return new ArrayList<>();
        }
        List<TransferItemVO> result = new ArrayList<>();
        for (InventoryTransferItem item : items) {
            result.add(convertToItemVO(item));
        }
        return result;
    }

    /**
     * 将 InventoryTransferItem 转换为 TransferItemVO
     */
    private static TransferItemVO convertToItemVO(InventoryTransferItem item) {
        if (item == null) {
            return null;
        }
        TransferItemVO vo = new TransferItemVO();
        vo.setTransferItemId(item.getItemId());
        vo.setTransferId(item.getTransferId());
        vo.setSourceStockItemId(item.getSourceStockItemId());
        vo.setInventoryItemId(item.getInventoryItemId());
        vo.setFromLocationId(item.getFromLocationId()); vo.setToLocationId(item.getToLocationId());
        vo.setOutQuantity(item.getOutQuantity()); vo.setInQuantity(item.getInQuantity());
        vo.setMaterialId(item.getMaterialId());
        vo.setMaterialCode(item.getMaterialCode());
        vo.setMaterialName(item.getMaterialName());
        vo.setSpecification(item.getSpecification());
        vo.setUnit(item.getUnit());
        vo.setQuantity(item.getQuantity());
        vo.setUnitCost(item.getUnitCost());
        vo.setAmount(item.getAmount());
        vo.setBatchNo(item.getBatchNo());
        vo.setRemark(item.getRemark());
        return vo;
    }

}
