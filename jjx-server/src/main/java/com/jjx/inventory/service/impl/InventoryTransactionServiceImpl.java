package com.jjx.inventory.service.impl;
import org.springframework.beans.BeanUtils;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.jjx.inventory.domain.InventoryTransaction;
import com.jjx.inventory.dto.query.TransactionQueryDTO;
import com.jjx.inventory.dto.vo.TransactionVO;
import com.jjx.inventory.enums.TransactionTypeEnum;
import com.jjx.inventory.mapper.InventoryTransactionMapper;
import com.jjx.inventory.service.InventoryTransactionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 库存流水服务实现类
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryTransactionServiceImpl extends ServiceImpl<InventoryTransactionMapper, InventoryTransaction>
        implements InventoryTransactionService {

    private final InventoryTransactionMapper transactionMapper;

    @Override
    public IPage<TransactionVO> page(TransactionQueryDTO query) {
        Page<TransactionVO> page = new Page<>(query.getCurrent(), query.getSize());
        Page<TransactionVO> result = transactionMapper.selectTransactionPage(page, query);
        result.getRecords().forEach(this::enrichDisplayNames);
        return result;
    }

    @Override
    public void recordTransaction(InventoryTransaction transaction) {
        if (transaction == null) {
            log.error("库存流水记录为空");
            return;
        }

        if (transaction.getTransactionTime() == null) {
            transaction.setTransactionTime(LocalDateTime.now());
        }

        try {
            transactionMapper.insert(transaction);
            log.info("记录库存流水成功: transactionId={}, materialId={}, type={}, quantity={}",
                    transaction.getTransactionId(), transaction.getMaterialId(),
                    transaction.getTransactionType(), transaction.getQuantity());
        } catch (Exception e) {
            log.error("记录库存流水失败: {}", e.getMessage(), e);
            throw new RuntimeException("记录库存流水失败", e);
        }
    }

    @Override
    public List<TransactionVO> getBySource(String sourceType, Long sourceId) {
        LambdaQueryWrapper<InventoryTransaction> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(InventoryTransaction::getSourceType, sourceType)
                .eq(InventoryTransaction::getSourceId, sourceId)
                .orderByDesc(InventoryTransaction::getTransactionTime);

        List<InventoryTransaction> transactions = transactionMapper.selectList(wrapper);
        return convertToVOList(transactions);
    }

    @Override
    public List<TransactionVO> getByDocNo(String docNo) {
        if (docNo == null || docNo.isBlank()) {
            return new java.util.ArrayList<>();
        }
        LambdaQueryWrapper<InventoryTransaction> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(InventoryTransaction::getSourceNo, docNo)
                .orderByDesc(InventoryTransaction::getTransactionTime);

        List<InventoryTransaction> transactions = transactionMapper.selectList(wrapper);
        return convertToVOList(transactions);
    }

    /**
     * 按批次查流水（dev-20260923-017）：批次明细「变动流水」抽屉，按时间正序。
     */
    @Override
    public List<TransactionVO> getByBatch(Long inventoryItemId, String batchNo) {
        if (inventoryItemId == null || batchNo == null || batchNo.isBlank()) {
            return new java.util.ArrayList<>();
        }
        return convertToVOList(transactionMapper.selectByBatch(inventoryItemId, batchNo));
    }

    /**
     * 批次收发存聚合（dev-20260923-017）：以流水为唯一真源 → 入库合计 / 出库合计 / 结存。
     * 返回的结存应与 inventory_stock_item.quantity 一致（不一致即为“两本账”，可巡检）。
     */
    @Override
    public List<Map<String, Object>> batchFlowSummary(Long inventoryItemId) {
        if (inventoryItemId == null) {
            return new java.util.ArrayList<>();
        }
        return transactionMapper.selectBatchFlowSummary(inventoryItemId);
    }

    @Override
    public List<TransactionVO> getByMaterial(Long materialId, int limit) {
        LambdaQueryWrapper<InventoryTransaction> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(InventoryTransaction::getMaterialId, materialId)
                .orderByDesc(InventoryTransaction::getTransactionTime)
                .last("LIMIT " + limit);

        List<InventoryTransaction> transactions = transactionMapper.selectList(wrapper);
        return convertToVOList(transactions);
    }

    @Override
    public List<TransactionVO> getByTimeRange(String startTime, String endTime) {
        LambdaQueryWrapper<InventoryTransaction> wrapper = new LambdaQueryWrapper<>();

        if (startTime != null && !startTime.isEmpty()) {
            LocalDateTime start = parseDateTime(startTime);
            wrapper.ge(InventoryTransaction::getTransactionTime, start);
        }

        if (endTime != null && !endTime.isEmpty()) {
            LocalDateTime end = parseDateTime(endTime);
            wrapper.le(InventoryTransaction::getTransactionTime, end);
        }

        wrapper.orderByDesc(InventoryTransaction::getTransactionTime);

        List<InventoryTransaction> transactions = transactionMapper.selectList(wrapper);
        return convertToVOList(transactions);
    }

    @Override
    public Map<String, Object> statByMaterial(Long materialId, String startTime) {
        Map<String, Object> result = new HashMap<>();

        LambdaQueryWrapper<InventoryTransaction> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(InventoryTransaction::getMaterialId, materialId);

        if (startTime != null && !startTime.isEmpty()) {
            LocalDateTime start = parseDateTime(startTime);
            wrapper.ge(InventoryTransaction::getTransactionTime, start);
        }

        List<InventoryTransaction> transactions = transactionMapper.selectList(wrapper);

        double inboundQuantity = 0;
        double outboundQuantity = 0;
        double inboundAmount = 0;
        double outboundAmount = 0;

        for (InventoryTransaction transaction : transactions) {
            double quantity = transaction.getQuantity() != null ? transaction.getQuantity().doubleValue() : 0;
            double amount = transaction.getAmount() != null ? transaction.getAmount().doubleValue() : 0;

            if ("inbound".equals(transaction.getTransactionType()) || "transfer_in".equals(transaction.getTransactionType())) {
                inboundQuantity += Math.abs(quantity);
                inboundAmount += Math.abs(amount);
            } else if ("outbound".equals(transaction.getTransactionType()) || "transfer_out".equals(transaction.getTransactionType())) {
                outboundQuantity += Math.abs(quantity);
                outboundAmount += Math.abs(amount);
            }
        }

        result.put("materialId", materialId);
        result.put("inboundQuantity", inboundQuantity);
        result.put("outboundQuantity", outboundQuantity);
        result.put("inboundAmount", inboundAmount);
        result.put("outboundAmount", outboundAmount);
        result.put("netQuantity", inboundQuantity - outboundQuantity);
        result.put("netAmount", inboundAmount - outboundAmount);
        result.put("transactionCount", transactions.size());

        return result;
    }

    @Override
    public TransactionVO getById(Long transactionId) {
        InventoryTransaction transaction = transactionMapper.selectById(transactionId);
        if (transaction == null) {
            return null;
        }
        return convertToVO(transaction);
    }

    @Override
    public IPage<InventoryTransaction> pageQuery(Map<String, Object> params) {
        Long materialId = (Long) params.get("materialId");
        Long warehouseId = (Long) params.get("warehouseId");
        String transactionType = (String) params.get("transactionType");
        String sourceType = (String) params.get("sourceType");
        String startTime = (String) params.get("startTime");
        String endTime = (String) params.get("endTime");
        Integer pageNum = (Integer) params.getOrDefault("pageNum", 1);
        Integer pageSize = (Integer) params.getOrDefault("pageSize", 10);

        LambdaQueryWrapper<InventoryTransaction> wrapper = new LambdaQueryWrapper<>();
        if (materialId != null) {
            wrapper.eq(InventoryTransaction::getMaterialId, materialId);
        }
        if (warehouseId != null) {
            wrapper.eq(InventoryTransaction::getWarehouseId, warehouseId);
        }
        if (transactionType != null && !transactionType.isEmpty()) {
            wrapper.eq(InventoryTransaction::getTransactionType, transactionType);
        }
        if (sourceType != null && !sourceType.isEmpty()) {
            wrapper.eq(InventoryTransaction::getSourceType, sourceType);
        }
        if (startTime != null && !startTime.isEmpty()) {
            LocalDateTime start = parseDateTime(startTime);
            wrapper.ge(InventoryTransaction::getTransactionTime, start);
        }
        if (endTime != null && !endTime.isEmpty()) {
            LocalDateTime end = parseDateTime(endTime);
            wrapper.le(InventoryTransaction::getTransactionTime, end);
        }
        wrapper.orderByDesc(InventoryTransaction::getTransactionTime);

        Page<InventoryTransaction> page = new Page<>(pageNum, pageSize);
        return transactionMapper.selectPage(page, wrapper);
    }

    private LocalDateTime parseDateTime(String dateTimeStr) {
        try {
            if (dateTimeStr.length() == 10) {
                // yyyy-MM-dd
                return LocalDateTime.parse(dateTimeStr + "T00:00:00");
            } else {
                // yyyy-MM-dd HH:mm:ss
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
                return LocalDateTime.parse(dateTimeStr, formatter);
            }
        } catch (Exception e) {
            log.error("解析时间字符串失败: {}", dateTimeStr, e);
            return LocalDateTime.now();
        }
    }

    private List<TransactionVO> convertToVOList(List<InventoryTransaction> transactions) {
        List<TransactionVO> result = new ArrayList<>();
        for (InventoryTransaction transaction : transactions) {
            result.add(convertToVO(transaction));
        }
        return result;
    }

    private TransactionVO convertToVO(InventoryTransaction transaction) {
        if (transaction == null) {
            return null;
        }

        TransactionVO vo = new TransactionVO();
        BeanUtils.copyProperties(transaction, vo);

        enrichDisplayNames(vo);

        return vo;
    }

    private void enrichDisplayNames(TransactionVO vo) {
        vo.setTransactionTypeName(getTransactionTypeName(vo.getTransactionType()));
        vo.setSourceTypeName(getSourceTypeName(vo.getSourceType()));
    }

    private String getTransactionTypeName(String transactionType) {
        if (transactionType == null) {
            return "";
        }
        TransactionTypeEnum type = TransactionTypeEnum.getByCode(transactionType.toLowerCase());
        return type == null ? transactionType : type.getLabel();
    }

    private String getSourceTypeName(String sourceType) {
        if (sourceType == null) {
            return "";
        }
        switch (sourceType.toLowerCase()) {
            case "purchase":
            case "purchase_order": return "采购入库";
            case "production":
            case "work_order": return "生产工单";
            case "sales":
            case "sales_order": return "销售订单";
            case "stocktake": return "盘点单";
            case "transfer": return "调拨单";
            case "ink_batch": return "油墨调配单";
            default: return sourceType;
        }
    }
}
