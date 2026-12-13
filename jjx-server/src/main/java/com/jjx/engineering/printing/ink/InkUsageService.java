package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 工单用墨：登记一条即扣减该罐剩余量；requestId 幂等，重复提交不重复扣。 */
@Service
@RequiredArgsConstructor
public class InkUsageService {
    private final InkUsageRepository repository;
    private final InkUsageQuery query;
    private final InkLedgerService ledger;
    /** 009：写 OUT 之后在同一事务内回填工单需求（PLANNED→POSTED），不重复记账。 */
    private final InkDemandService demands;

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> record(InkUsageCommands.Record input) {
        if (input == null) throw new BusinessException("用墨内容不能为空");
        String requestId = text(input.requestId(), 64, "请求编号", true);
        if (input.orderId() == null || input.orderId() <= 0) throw new BusinessException("工单无效");
        if (input.batchId() == null || input.batchId() <= 0) throw new BusinessException("油墨罐无效");
        BigDecimal grams = input.grams();
        if (grams == null || grams.signum() <= 0 || grams.scale() > 3 || grams.setScale(3).precision() > 15)
            throw new BusinessException("用量须大于0，单位克，最多12位整数和3位小数");
        Map<String, Object> existing = query.byRequest(requestId);
        if (existing != null) return existing;
        Map<String, Object> order = query.order(input.orderId());
        if (order == null) throw new BusinessException(404, "工单不存在");
        Map<String, Object> batch = query.batch(input.batchId());
        if (batch == null) throw new BusinessException(404, "油墨罐不存在");
        if (!InkBatchStatus.AVAILABLE.name().equals(Objects.toString(batch.get("status"), "")))
            throw new BusinessException("该油墨罐已用完或已作废，不能登记用墨");
        BigDecimal remaining = (BigDecimal) batch.get("remainingGrams");
        if (remaining == null || remaining.compareTo(grams) < 0)
            throw new BusinessException("剩余量不足：当前 " + (remaining == null ? "0" : remaining.stripTrailingZeros().toPlainString()) + "g");
        String actor = SecurityUtils.getUsername();
        if (actor == null || actor.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        String remark = text(input.remark(), 300, "备注", false);
        long usageId;
        try {
            usageId = repository.insert(requestId, input.batchId(), input.orderId(),
                    Objects.toString(order.get("orderNo"), null), Objects.toString(batch.get("tankNo"), ""),
                    Objects.toString(batch.get("colorNo"), ""), grams, actor, LocalDateTime.now(), remark);
        } catch (DuplicateKeyException error) {
            // 只有用墨记录本身按 requestId 幂等；账本/需求分配的重复键必须暴露，不能吞掉。
            Map<String, Object> duplicate = query.byRequest(requestId);
            if (duplicate != null) return duplicate;
            throw new BusinessException(409, "用墨记录重复，请刷新后重试");
        }
        // 007：扣减改为写 OUT 流水并按账本重算，与用墨记录同事务。
        ledger.writeOutbound(input.batchId(), input.orderId(), Objects.toString(order.get("orderNo"), null),
                requestId, grams, remark, actor);
        // 009：工单需求回填（关闭的需求在此拒绝，异常回滚用墨与流水）。
        Map<String, Object> backfill = demands.usageRecorded(input.orderId(), input.batchId(), requestId, grams);
        Map<String, Object> result = new LinkedHashMap<>(query.byId(usageId));
        result.put("demandBackfill", backfill);
        return result;
    }

    public List<Map<String, Object>> byOrder(long orderId) {
        if (orderId <= 0) throw new BusinessException("工单无效");
        return query.byOrder(orderId);
    }

    private String text(String raw, int max, String name, boolean required) {
        String value = raw == null ? "" : raw.trim();
        if ((required && value.isEmpty()) || value.length() > max) throw new BusinessException(name + "必填且不能超过" + max + "字");
        return value.isEmpty() ? null : value;
    }
}
