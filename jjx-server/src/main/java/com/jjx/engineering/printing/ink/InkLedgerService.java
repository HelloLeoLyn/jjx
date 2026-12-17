package com.jjx.engineering.printing.ink;

import com.jjx.common.exception.BusinessException;
import com.jjx.system.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 油墨账本写入唯一入口：任何 remaining_grams 变化都先写 ink_ledger 再按账本重算回写。
 * 流水只增不改；纠错只走 REVERSE（红冲引用原流水），不 UPDATE/DELETE 流水行。
 */
@Service
@RequiredArgsConstructor
public class InkLedgerService {
    private final InkLedgerRepository ledger;
    private final InkBatchRepository batches;
    private org.springframework.context.ApplicationEventPublisher demandEvents;
    @org.springframework.beans.factory.annotation.Autowired
    public void setDemandEvents(org.springframework.context.ApplicationEventPublisher publisher){this.demandEvents=publisher;}

    /** 调配入库：新建调配按配方总重入账。 */
    @Transactional(rollbackFor = Exception.class)
    public void writeInbound(long batchId, String colorNo, BigDecimal grams, String actor, String remark) {
        requirePositive(grams);
        long ledgerId=ledger.insert(new InkLedgerRepository.Write("INK-IN-" + batchId, batchId, InkBatchService.color(colorNo),
                1, InkLedgerType.IN, grams, null, "MIXING", batchId, null, operatorId(), displayName(actor),
                LocalDateTime.now(), remark, null));
        recompute(batchId, actor);
        // dev-20261213-008：只通知显式关联的备货需求；监听失败回滚整个入库事务。
        if(demandEvents!=null)demandEvents.publishEvent(new InkDemandEvents.InboundPosted(batchId,ledgerId));
    }

    /** 作废/报废出库：按当前罐结存一次清零，再把派生剩余量归零。 */
    @Transactional(rollbackFor = Exception.class)
    public void writeOff(long batchId, String actor, String reason) {
        var batch = ledger.lock(batchId);
        BigDecimal balance = ledger.balance(batchId);
        if (balance.signum() > 0) {
            ledger.insert(new InkLedgerRepository.Write("INK-WRITE-OFF-" + batchId, batchId, batch.colorNo(), -1,
                    InkLedgerType.WRITE_OFF, balance, null, "MANUAL", batchId, null, operatorId(), displayName(actor),
                    LocalDateTime.now(), text(reason, 300, "作废原因"), null));
            recompute(batchId, actor);
        }
    }

    /** 工单/打样领用出库：requestId 幂等（沿用 InkUsageService 的原 request_id）。 */
    @Transactional(rollbackFor = Exception.class)
    public void writeOutbound(long batchId, long orderId, String orderNo, String requestId, BigDecimal grams,
                              String remark, String actor) {
        writeOutboundForSource(batchId, orderId, "PRODUCTION_ORDER", orderId, orderNo, requestId, grams, remark, actor);
    }

    /** 显式来源领用出库：生产传 PRODUCTION_ORDER + 工单ID；打样传 ENGINEERING_SAMPLE + 样品单ID，orderId 为空。 */
    @Transactional(rollbackFor = Exception.class)
    public long writeOutboundForSource(long batchId, Long orderId, String sourceType, Long sourceId, String sourceNo,
                                       String requestId, BigDecimal grams, String remark, String actor) {
        requirePositive(grams);
        if (sourceType == null || sourceType.isBlank()) throw new BusinessException("领用来源不能为空");
        var batch = ledger.lock(batchId);
        if (!InkBatchStatus.AVAILABLE.name().equals(batch.status()))
            throw new BusinessException("该油墨罐已用完、已报废或已撤销，不能登记用墨");
        BigDecimal balance = ledger.balance(batchId);
        if (balance.compareTo(grams) < 0)
            throw new BusinessException("剩余量不足：当前 " + plain(balance) + "g");
        long ledgerId = ledger.insert(new InkLedgerRepository.Write(requestId, batchId, batch.colorNo(), -1,
                InkLedgerType.OUT, grams, orderId, sourceType, sourceId, sourceNo, operatorId(), displayName(actor),
                LocalDateTime.now(), remark, null, null));
        recompute(batchId, actor);
        return ledgerId;
    }

    /**
     * 按原领用流水退回未使用油墨：写一条 RETURN 入库回补结存，引用原 OUT；原流水保留。
     * 累计退回量不超过原领用量，并拒绝已红冲原流水/终态批次；重复请求由外层 usage requestId 幂等挡住。
     */
    @Transactional(rollbackFor = Exception.class)
    public long writeReturn(long originalLedgerId, BigDecimal grams, String requestId, Long orderId,
                            String sourceType, Long sourceId, String sourceNo, String remark, String actor) {
        requirePositive(grams);
        if (sourceType == null || sourceType.isBlank()) throw new BusinessException("退回来源不能为空");
        var original = ledger.find(originalLedgerId);
        if (original.type() != InkLedgerType.OUT) throw new BusinessException("只能按原领用流水退回");
        var batch = ledger.lock(original.batchId());
        if (!InkBatchStatus.AVAILABLE.name().equals(batch.status())
                && !InkBatchStatus.EXHAUSTED.name().equals(batch.status()))
            throw new BusinessException("该油墨罐已报废或已撤销，不能退回");
        if (ledger.reversed(originalLedgerId)) throw new BusinessException("原领用流水已红冲，不能退回");
        if (ledger.returned(originalLedgerId).add(grams).compareTo(original.grams()) > 0)
            throw new BusinessException("退回量超过原领用可退量");
        long ledgerId = ledger.insert(new InkLedgerRepository.Write(requestId, original.batchId(), original.colorNo(), 1,
                InkLedgerType.RETURN, grams, orderId, sourceType, sourceId, sourceNo, operatorId(), displayName(actor),
                LocalDateTime.now(), remark, null, originalLedgerId));
        recompute(original.batchId(), actor);
        return ledgerId;
    }

    /** 盘点：把罐结存调整到实际盘点数；差异写 ADJUST 并留原因。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> adjust(InkLedgerCommands.Adjust input) {
        if (input == null) throw new BusinessException("盘点内容不能为空");
        if (input.batchId() == null || input.batchId() <= 0) throw new BusinessException("油墨罐无效");
        if (input.expectedRevision() == null) throw new BusinessException("请刷新罐信息后重试");
        BigDecimal target = input.targetGrams();
        if (target == null || target.signum() < 0 || target.scale() > 3 || target.setScale(3).precision() > 15)
            throw new BusinessException("盘点数须为非负克数，最多12位整数和3位小数");
        String reason = text(input.reason(), 300, "盘点原因");
        String actor = actor();
        var batch = ledger.lock(input.batchId());
        String requestId = "INK-ADJ-" + batch.batchId() + "-" + input.expectedRevision() + "-" + target.setScale(3).toPlainString();
        if (ledger.existsRequest(requestId)) return state(batch.batchId());
        if (batch.revision() != input.expectedRevision()) throw new BusinessException(409, "油墨罐已变化，请刷新后重试");
        if (InkBatchStatus.VOID.name().equals(batch.status())||InkBatchStatus.CANCELLED.name().equals(batch.status()))
            throw new BusinessException("已报废或已撤销批次不能盘点");
        BigDecimal balance = ledger.balance(batch.batchId());
        BigDecimal delta = target.subtract(balance);
        if (delta.signum() == 0) return state(batch.batchId());
        ledger.insert(new InkLedgerRepository.Write(requestId, batch.batchId(), batch.colorNo(), delta.signum(),
                InkLedgerType.ADJUST, delta.abs(), null, "STOCKTAKE", batch.batchId(), null, operatorId(),
                displayName(actor), LocalDateTime.now(), reason, null));
        recompute(batch.batchId(), actor);
        return state(batch.batchId());
    }

    /** 红冲：引用原流水反向记账；原行永久保留。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> reverse(long ledgerId, InkLedgerCommands.Reverse input) {
        if (input == null) throw new BusinessException("红冲原因不能为空");
        String reason = text(input.reason(), 300, "红冲原因");
        String actor = actor();
        var original = ledger.find(ledgerId);
        var batch = ledger.lock(original.batchId());
        if (InkBatchStatus.VOID.name().equals(batch.status())||InkBatchStatus.CANCELLED.name().equals(batch.status()))
            throw new BusinessException("已报废或已撤销批次不能红冲流水");
        if (original.type() == InkLedgerType.REVERSE) throw new BusinessException("红冲流水不能再红冲");
        if (original.type() == InkLedgerType.RETURN) throw new BusinessException("退回流水不可红冲；如需重新领用请登记用墨");
        if (original.type() == InkLedgerType.WRITE_OFF) throw new BusinessException("作废出库流水不可红冲；如作废有误请另建调配记录");
        if (ledger.reversed(ledgerId)) throw new BusinessException("该流水已红冲，不能重复红冲");
        String requestId = "INK-REVERSE-" + ledgerId;
        if (ledger.existsRequest(requestId)) return state(batch.batchId());
        BigDecimal balance = ledger.balance(batch.batchId());
        int direction = -original.direction();
        BigDecimal result = balance.add(original.grams().multiply(BigDecimal.valueOf(direction)));
        if (result.signum() < 0) throw new BusinessException("红冲后结存为负，请先处理后续出库流水");
        ledger.insert(new InkLedgerRepository.Write(requestId, batch.batchId(), original.colorNo(), direction,
                InkLedgerType.REVERSE, original.grams(), original.orderId(), "REVERSE", ledgerId, "REV-" + ledgerId,
                operatorId(), displayName(actor), LocalDateTime.now(), reason, ledgerId));
        recompute(batch.batchId(), actor);
        return state(batch.batchId());
    }

    /**
     * 撤销调配：红冲当前有效入库流水（引用原 IN，原流水保留）。
     * 只在结存仍等于该入库量时允许，避免覆盖已发生的领用/盘点；调用方外层事务失败时整体回滚。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> reverseActiveInbound(long batchId, String reason) {
        var active = ledger.activeInbound(batchId);
        if (active == null) throw new BusinessException("调配入库流水缺失或已红冲，不能撤销调配");
        BigDecimal balance = ledger.balance(batchId);
        if (balance.compareTo(active.grams()) != 0)
            throw new BusinessException("该调配单已有领用或盘点流水，不能撤销调配，只能报废");
        return reverse(active.ledgerId(), new InkLedgerCommands.Reverse(reason));
    }

    /**
     * 调配配方/色号纠错：红冲原入库再按新总重/新色号入库；不修改历史流水。
     * 仅允许在“尚未发生出入库”或新总重不小于已出库量时纠错。
     */
    @Transactional(rollbackFor = Exception.class)
    public void correctInbound(long batchId, String newColor, BigDecimal newTotal, String reason, String actor) {
        requirePositive(newTotal);
        var active = ledger.activeInbound(batchId);
        if (active == null) throw new BusinessException("调配入库流水缺失，不能修改配方/色号");
        String normalizedColor = InkBatchService.color(newColor);
        boolean colorChanged = !active.colorNo().equals(normalizedColor);
        if (colorChanged && ledger.count(batchId) > 1)
            throw new BusinessException("该批次已有出入库流水，不能改色号；请作废后新建");
        BigDecimal balance = ledger.balance(batchId);
        BigDecimal consumed = active.grams().subtract(balance);
        if (newTotal.compareTo(consumed) < 0) throw new BusinessException("新配方总重小于已出库量，不能修改");
        if (newTotal.compareTo(active.grams()) == 0 && !colorChanged) return;
        ledger.insert(new InkLedgerRepository.Write("INK-REVERSE-" + active.ledgerId(), batchId, active.colorNo(),
                -active.direction(), InkLedgerType.REVERSE, active.grams(), active.orderId(), "CORRECTION",
                active.ledgerId(), "REV-" + active.ledgerId(), operatorId(), displayName(actor), LocalDateTime.now(),
                "配方/色号纠正：" + text(reason, 300, "修改原因"), active.ledgerId()));
        ledger.insert(new InkLedgerRepository.Write("INK-IN-" + batchId + "-C" + active.ledgerId(), batchId,
                normalizedColor, 1, InkLedgerType.IN, newTotal, null, "MIXING", batchId, null, operatorId(),
                displayName(actor), LocalDateTime.now(), text(reason, 300, "修改原因"), null));
        recompute(batchId, actor);
    }

    /** 按请求号读取流水快照（只读辅助，供打样领用/退回校验原流水）。 */
    public InkLedgerRepository.Row findByRequest(String requestId){return ledger.findByRequest(requestId);}
    public boolean reversed(long ledgerId){return ledger.reversed(ledgerId);}
    public BigDecimal returned(long ledgerId){return ledger.returned(ledgerId);}

    /** 按账本重算罐结存并回写派生列，任何业务入口不得直接改 remaining_grams。 */
    private void recompute(long batchId, String actor) {
        batches.applyDerivedRemaining(batchId, ledger.balance(batchId), actor);
    }

    private Map<String, Object> state(long batchId) {
        var batch = ledger.lock(batchId);
        BigDecimal balance = ledger.balance(batchId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("batchId", batchId);
        result.put("status", batch.status());
        result.put("revision", batch.revision());
        result.put("balanceGrams", balance);
        result.put("remainingGrams", balance);
        return result;
    }

    private void requirePositive(BigDecimal grams) {
        if (grams == null || grams.signum() <= 0 || grams.scale() > 3 || grams.setScale(3).precision() > 15)
            throw new BusinessException("油墨重量须大于0，单位克，最多12位整数和3位小数");
    }

    private String text(String raw, int max, String name) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty() || value.length() > max) throw new BusinessException(name + "必填且不能超过" + max + "字");
        return value;
    }

    private String actor() {
        String actor = SecurityUtils.getUsername();
        if (actor == null || actor.isBlank()) throw new BusinessException(403, "无法确认当前操作人");
        return actor;
    }

    /** 显示名优先昵称/姓名；审计字段取不到登录上下文时退回账号名，不阻断业务。 */
    private String displayName(String actor) {
        try {
            String name = SecurityUtils.getDisplayName();
            return name == null || name.isBlank() ? actor : name;
        } catch (RuntimeException error) {
            return actor;
        }
    }

    /** 操作人ID为审计辅助信息，匿名/测试上下文取不到时留空。 */
    private Long operatorId() {
        try {
            return SecurityUtils.getUserId();
        } catch (RuntimeException error) {
            return null;
        }
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
