package com.jjx.engineering.printing.ink;

import java.math.BigDecimal;

public final class InkUsageCommands {
    private InkUsageCommands() {}

    /** 工单用墨登记：requestId 幂等；grams 为本次用量（克）。 */
    public record Record(String requestId, Long orderId, Long batchId, BigDecimal grams, String remark) {}
}
