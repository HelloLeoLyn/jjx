package com.jjx.engineering.printing.ink;

import java.math.BigDecimal;

public final class InkUsageCommands {
    private InkUsageCommands() {}

    /** 工单用墨登记：requestId 幂等；grams 为本次用量（克）。 */
    public record Record(String requestId, Long orderId, Long batchId, BigDecimal grams, String remark) {}
    /** 打样用墨登记：真实样品单+轮次+印刷工序+需求行，不填生产工单。 */
    public record SampleRecord(String requestId, Long sampleOrderId, Integer roundNo, Long processId, Long lineId,
                               Long batchId, BigDecimal grams, String remark) {}
    /** 按原打样领用记录退回：usageId 在路径，requestId 幂等；grams 为本次退回量。 */
    public record Return(String requestId, BigDecimal grams, String remark) {}
}
