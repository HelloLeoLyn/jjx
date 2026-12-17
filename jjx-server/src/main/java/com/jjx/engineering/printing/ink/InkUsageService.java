package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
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
    private InkSampleSourcePolicy sampleSource;
    @org.springframework.beans.factory.annotation.Autowired
    public void setSampleSource(InkSampleSourcePolicy sampleSource){this.sampleSource=sampleSource;}
    private InkSampleSourcePolicy samplePolicy(){if(sampleSource==null)throw new BusinessException("打样来源校验未配置");return sampleSource;}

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

    /**
     * 打样记用墨：按真实样品单+当前轮次+印刷工序+需求行写 OUT；同事务回填需求行，
     * order_id 保持为空，不把样品单ID冒充生产工单ID。
     */
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> recordSample(InkUsageCommands.SampleRecord input) {
        if (input == null) throw new BusinessException("打样用墨内容不能为空");
        String requestId = text(input.requestId(), 64, "请求编号", true);
        if (input.sampleOrderId() == null || input.sampleOrderId() <= 0) throw new BusinessException("样品单无效");
        if (input.roundNo() == null || input.roundNo() <= 0) throw new BusinessException("打样轮次无效");
        if (input.processId() == null || input.processId() <= 0) throw new BusinessException("打样印刷工序无效");
        if (input.lineId() == null || input.lineId() <= 0) throw new BusinessException("打样油墨需求行无效");
        if (input.batchId() == null || input.batchId() <= 0) throw new BusinessException("油墨罐无效");
        BigDecimal grams = input.grams();
        requireGrams(grams);
        Map<String, Object> existing = query.sampleUsageByRequest(requestId);
        if (existing != null) {
            requireSameUse(existing, input, grams);
            return new LinkedHashMap<>(existing);
        }
        InkSampleSourcePolicy policy = samplePolicy();
        var context = policy.requireOperable(input.sampleOrderId(), input.roundNo(), input.processId());
        Map<String, Object> line = demands.sampleLineContext(input.lineId(), input.sampleOrderId(), input.roundNo(), input.processId());
        String color = ColorCode.normalize(Objects.toString(line.get("colorNo"), ""));
        policy.requireColor(context, color);
        policy.requireActiveColor(color);
        Map<String, Object> batch = query.batch(input.batchId());
        if (batch == null) throw new BusinessException(404, "油墨罐不存在");
        if (!InkBatchStatus.AVAILABLE.name().equals(Objects.toString(batch.get("status"), "")))
            throw new BusinessException("该油墨罐已用完或已作废，不能登记用墨");
        if (!color.equals(ColorCode.normalize(Objects.toString(batch.get("colorNo"), ""))))
            throw new BusinessException("油墨罐色号与打样工序色号不一致");
        BigDecimal remaining = (BigDecimal) batch.get("remainingGrams");
        if (remaining == null || remaining.compareTo(grams) < 0)
            throw new BusinessException("剩余量不足：当前 " + (remaining == null ? "0" : remaining.stripTrailingZeros().toPlainString()) + "g");
        String actor = SecurityUtils.getUsername();
        if (actor == null || actor.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        String remark = text(input.remark(), 300, "备注", false);
        long usageId;
        try {
            usageId = repository.insertSample(requestId, input.batchId(), Objects.toString(batch.get("tankNo"), ""),
                    Objects.toString(batch.get("colorNo"), ""), grams, actor, LocalDateTime.now(), remark,
                    input.sampleOrderId(), context.sampleOrderNo(), input.roundNo(), input.processId(), input.lineId());
        } catch (DuplicateKeyException error) {
            Map<String, Object> duplicate = query.sampleUsageByRequest(requestId);
            if (duplicate != null) { requireSameUse(duplicate, input, grams); return new LinkedHashMap<>(duplicate); }
            throw new BusinessException(409, "打样用墨记录重复，请刷新后重试");
        }
        long ledgerId = ledger.writeOutboundForSource(input.batchId(), null, "ENGINEERING_SAMPLE",
                input.sampleOrderId(), context.sampleOrderNo(), requestId, grams, remark, actor);
        demands.allocate(input.lineId(), new InkDemandCommands.Allocate(input.batchId(), ledgerId, grams, requestId));
        Map<String, Object> result = new LinkedHashMap<>(query.sampleUsageById(usageId));
        result.put("ledgerId", ledgerId);
        return result;
    }

    /** 按原打样领用记录退回：新记一条 RETURN 并回补账本；累计不超可退量，原记录/原流水保留。 */
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> returnSample(long usageId, InkUsageCommands.Return input) {
        if (input == null) throw new BusinessException("退回内容不能为空");
        if (usageId <= 0) throw new BusinessException("原领用记录无效");
        String requestId = text(input.requestId(), 64, "请求编号", true);
        BigDecimal grams = input.grams();
        requireGrams(grams);
        Map<String, Object> existing = query.sampleUsageByRequest(requestId);
        if (existing != null) {
            requireSameReturn(existing, usageId, grams);
            return new LinkedHashMap<>(existing);
        }
        Map<String, Object> original = query.sampleUsageById(usageId);
        if (original == null || !"USE".equals(Objects.toString(original.get("usageKind"), ""))
                || !"ENGINEERING_SAMPLE".equals(Objects.toString(original.get("sourceType"), "")))
            throw new BusinessException("打样用墨记录不存在或不可退回");
        Long sampleOrderId = optionalLong(original.get("sourceId"));
        Long processId = optionalLong(original.get("sourceProcessId"));
        Long lineId = optionalLong(original.get("demandLineId"));
        if (sampleOrderId == null || processId == null || lineId == null)
            throw new BusinessException("打样用墨记录缺少来源信息，不能退回");
        InkSampleSourcePolicy policy = samplePolicy();
        policy.requireSampleExists(sampleOrderId);
        String originalRequest = Objects.toString(original.get("requestId"), "");
        var flow = ledger.findByRequest(originalRequest);
        if (flow == null || flow.type() != InkLedgerType.OUT || flow.batchId() != optionalNumber(original.get("batchId")))
            throw new BusinessException("原领用流水不存在或不可退回");
        if (ledger.reversed(flow.ledgerId())) throw new BusinessException("原领用流水已红冲，不能退回");
        BigDecimal gross = original.get("grams") instanceof BigDecimal value ? value : BigDecimal.ZERO;
        BigDecimal available = gross.subtract(ledger.returned(flow.ledgerId())).max(BigDecimal.ZERO);
        if (grams.compareTo(available) > 0)
            throw new BusinessException("退回量超过可退量：当前可退 " + available.stripTrailingZeros().toPlainString() + "g");
        String actor = SecurityUtils.getUsername();
        if (actor == null || actor.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        String remark = text(input.remark(), 300, "备注", false);
        String sourceNo = Objects.toString(original.get("sourceNo"), "");
        // 先写退回流水（按罐锁检查累计可退量），再写 RETURN 用墨记录；若记录重复则整体回滚，
        // 不能因为捕获重复而留下一条未配对的新流水。顺序重放已在上方 requestId 幂等分支返回。
        long ledgerId = ledger.writeReturn(flow.ledgerId(), grams, requestId, null, "ENGINEERING_SAMPLE",
                sampleOrderId, sourceNo, remark, actor);
        long returnUsageId = repository.insertReturn(requestId, usageId, flow.batchId(),
                Objects.toString(original.get("tankNo"), ""), Objects.toString(original.get("colorNo"), ""),
                grams, actor, LocalDateTime.now(), remark, sampleOrderId, sourceNo,
                optionalInt(original.get("sourceRoundNo")), processId, lineId);
        demands.refreshByLine(lineId);
        Map<String, Object> result = new LinkedHashMap<>(query.sampleUsageById(returnUsageId));
        result.put("ledgerId", ledgerId);
        return result;
    }

    public List<Map<String, Object>> byOrder(long orderId) {
        if (orderId <= 0) throw new BusinessException("工单无效");
        return query.byOrder(orderId);
    }

    public List<Map<String, Object>> sampleList(long sampleOrderId, int roundNo, Long processId) {
        if (sampleOrderId <= 0) throw new BusinessException("样品单无效");
        if (roundNo <= 0) throw new BusinessException("打样轮次无效");
        return query.sampleList(sampleOrderId, roundNo, processId);
    }

    private void requireSameUse(Map<String, Object> existing, InkUsageCommands.SampleRecord input, BigDecimal grams) {
        boolean same = "USE".equals(Objects.toString(existing.get("usageKind"), ""))
                && "ENGINEERING_SAMPLE".equals(Objects.toString(existing.get("sourceType"), ""))
                && sameNumber(existing.get("sourceId"), input.sampleOrderId())
                && sameNumber(existing.get("sourceRoundNo"), input.roundNo() == null ? null : input.roundNo().longValue())
                && sameNumber(existing.get("sourceProcessId"), input.processId())
                && sameNumber(existing.get("demandLineId"), input.lineId())
                && sameNumber(existing.get("batchId"), input.batchId())
                && existing.get("grams") instanceof BigDecimal value && value.compareTo(grams) == 0;
        if (!same) throw new BusinessException("请求编号已用于不同记录");
    }

    private void requireSameReturn(Map<String, Object> existing, long usageId, BigDecimal grams) {
        boolean same = "RETURN".equals(Objects.toString(existing.get("usageKind"), ""))
                && sameNumber(existing.get("returnOfUsageId"), usageId)
                && existing.get("grams") instanceof BigDecimal value && value.compareTo(grams) == 0;
        if (!same) throw new BusinessException("请求编号已用于不同记录");
    }

    private void requireGrams(BigDecimal grams) {
        if (grams == null || grams.signum() <= 0 || grams.scale() > 3 || grams.setScale(3).precision() > 15)
            throw new BusinessException("用量须大于0，单位克，最多12位整数和3位小数");
    }

    private boolean sameNumber(Object value, Long expected) {
        return value instanceof Number n && expected != null && n.longValue() == expected;
    }

    private Long optionalLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.longValue();
        try { return Long.valueOf(Objects.toString(value, "")); } catch (Exception e) { return null; }
    }

    private Integer optionalInt(Object value) {
        Long number = optionalLong(value);
        return number == null ? null : number.intValue();
    }

    private long optionalNumber(Object value) {
        Long number = optionalLong(value);
        return number == null ? 0L : number;
    }

    private String text(String raw, int max, String name, boolean required) {
        String value = raw == null ? "" : raw.trim();
        if ((required && value.isEmpty()) || value.length() > max) throw new BusinessException(name + "必填且不能超过" + max + "字");
        return value.isEmpty() ? null : value;
    }
}
